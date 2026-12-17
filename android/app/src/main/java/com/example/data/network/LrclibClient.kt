package com.example.data.network

import com.example.data.local.LyricsCacheEntity
import com.example.data.local.parseLrc
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okio.ByteString.Companion.decodeBase64
import okio.ByteString.Companion.toByteString
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import kotlin.coroutines.resume
import kotlin.math.abs

/**
 * Multi-source Lyrics Engine racing independent providers in parallel with
 * instant first-synced-LRC exit and true HTTP call cancellation:
 * 1. LRCLIB (exact + no-duration exact + structured + fuzzy + Cyrillic translit — parallel race)
 * 2. Yandex Music Synced Lyrics v2 (HMAC-signed LRC) + Supplement fallback when signed in
 * 3. NetEase Cloud Music (synced LRC, works in RU/CIS without VPN)
 * 4. Kugou Music Lyrics (synced LRC, works in RU/CIS without VPN)
 * 5. Genius Web API + HTML container extractor (strong Russian/CIS & global catalog)
 * 6. Lyrics.ovh REST API (fast zero-auth plain-text fallback)
 */
class LrclibClient(
    httpClient: OkHttpClient,
    private val lrclibBaseUrl: String = LRCLIB_BASE_URL
) {

    // Tight per-source timeouts so a slow or ISP-throttled provider never stalls UI or leaks sockets
    private val fastClient: OkHttpClient = httpClient.newBuilder()
        .connectTimeout(4000, TimeUnit.MILLISECONDS)
        .readTimeout(6000, TimeUnit.MILLISECONDS)
        .writeTimeout(4000, TimeUnit.MILLISECONDS)
        .callTimeout(7500, TimeUnit.MILLISECONDS)
        .followRedirects(true)
        .retryOnConnectionFailure(false)
        .build()

    internal suspend fun executeHttpGet(req: Request): String? =
        suspendCancellableCoroutine { cont ->
            val call = fastClient.newCall(req)
            cont.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (cont.isActive) cont.resume(null)
                }

                override fun onResponse(call: Call, response: Response) {
                    val body = response.use { resp ->
                        if (resp.isSuccessful) runCatching { resp.body?.string() }.getOrNull() else null
                    }
                    if (cont.isActive) cont.resume(body)
                }
            })
        }

    internal suspend fun executeHttpPost(url: String, jsonBody: String, headers: Map<String, String> = emptyMap()): String? {
        val builder = Request.Builder()
            .url(url)
            .header("User-Agent", DESKTOP_CHROME_UA)
            .header("Content-Type", "application/json")
        headers.forEach { (k, v) -> builder.header(k, v) }
        val req = builder.post(jsonBody.toRequestBody(JSON_MEDIA_TYPE)).build()
        return executeHttpGet(req)
    }

    suspend fun fetchLyrics(
        trackId: String,
        artist: String,
        title: String,
        album: String,
        durationMs: Long,
        yandexToken: String? = null,
        yandexTrackId: String? = null
    ): LyricsCacheEntity? = withContext(Dispatchers.IO) {
        var cleanTitle = cleanLyricsTitle(title)
        var cleanArtist = cleanLyricsArtist(artist)
        val isGenericArtist = cleanArtist.isBlank() ||
            cleanArtist.equals("YouTube", ignoreCase = true) ||
            cleanArtist.equals("YouTube Music", ignoreCase = true) ||
            cleanArtist.equals("SoundCloud", ignoreCase = true) ||
            cleanArtist.equals("Audius", ignoreCase = true) ||
            cleanArtist.equals("Unknown", ignoreCase = true) ||
            cleanArtist.contains("неизвестный", ignoreCase = true)
        if (isGenericArtist && (cleanTitle.contains(" - ") || cleanTitle.contains(" — "))) {
            val sep = if (cleanTitle.contains(" — ")) " — " else " - "
            val left = cleanTitle.substringBefore(sep).trim()
            val right = cleanTitle.substringAfter(sep).trim()
            if (left.length >= 2 && right.length >= 2) {
                cleanArtist = cleanLyricsArtist(left)
                cleanTitle = cleanLyricsTitle(right)
            }
        }
        val durationSec = (durationMs / 1000L).toInt()

        if (cleanTitle.isBlank()) return@withContext null

        val chosen = raceMultiSourceLyrics(
            cleanArtist = cleanArtist,
            cleanTitle = cleanTitle,
            rawArtist = artist,
            album = album,
            durationSec = durationSec,
            yandexToken = yandexToken,
            yandexTrackId = yandexTrackId
        ) ?: return@withContext null

        val validSynced = chosen.syncedLyrics?.takeIf { parseLrc(it).isNotEmpty() }
        val validPlain = chosen.plainLyrics?.trim()?.takeIf { it.length >= 16 }
        if (validSynced == null && validPlain == null && !chosen.instrumental) {
            return@withContext null
        }

        LyricsCacheEntity(
            trackId = trackId,
            syncedLyricsRaw = validSynced,
            plainLyrics = validPlain,
            isInstrumental = chosen.instrumental,
            fetchedAt = System.currentTimeMillis()
        )
    }

    private suspend fun raceMultiSourceLyrics(
        cleanArtist: String,
        cleanTitle: String,
        rawArtist: String,
        album: String,
        durationSec: Int,
        yandexToken: String?,
        yandexTrackId: String?
    ): LrcPayload? {
        val providers: List<suspend () -> LrcPayload?> = buildList {
            // 1. LRCLIB fast-race (returns immediately on first valid synced LRC!)
            add { fetchLrclibFastRace(cleanArtist, cleanTitle, album, durationSec) }
            // 2. Yandex Music official synced LRC v2 + supplement fallback (direct ID or metadata search)
            if (!yandexToken.isNullOrBlank() && !yandexTrackId.isNullOrBlank()) {
                add { fetchYandexSyncedV2Lyrics(yandexToken, yandexTrackId) }
                add { fetchYandexSupplementLyrics(yandexToken, yandexTrackId) }
            } else if (!yandexToken.isNullOrBlank() && cleanTitle.isNotBlank()) {
                add { fetchYandexLyricsBySearch(yandexToken, cleanArtist, cleanTitle, durationSec) }
            }
            // 3. NetEase Cloud Music (synced LRC, works in RU/CIS without VPN)
            add { fetchNetEaseLyrics(cleanArtist, cleanTitle, durationSec) }
            // 4. Kugou Music (synced LRC, works in RU/CIS without VPN)
            add { fetchKugouLyrics(cleanArtist, cleanTitle, durationSec) }
            // 5. Genius search + clean lyrics container scrape (great for Russian/CIS & global hits)
            add { fetchGeniusLyrics(cleanArtist, cleanTitle, rawArtist) }
            // 6. Lyrics.ovh REST API (fast clean fallback)
            add { fetchLyricsOvh(cleanArtist, cleanTitle) }
        }
        return raceLyricsProviders(timeoutMs = 9_500L, plainGraceMs = 3_600L, tasks = providers)
    }

    /**
     * Races [tasks] under [supervisorScope], returning on the first valid synced LRC or falling back
     * to the longest plain lyrics after [plainGraceMs]. Cancels all remaining jobs/HTTP calls immediately.
     */
    internal suspend fun raceLyricsProviders(
        timeoutMs: Long,
        plainGraceMs: Long,
        tasks: List<suspend () -> LrcPayload?>
    ): LrcPayload? = supervisorScope {
        if (tasks.isEmpty()) return@supervisorScope null
        val channel = Channel<LrcPayload?>(capacity = tasks.size)
        val jobs = tasks.map { task ->
            launch(Dispatchers.IO) {
                val res = try {
                    task()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    null
                }
                channel.trySend(res)
            }
        }

        var bestPlain: LrcPayload? = null
        var receivedCount = 0

        val winner = withTimeoutOrNull(timeoutMs) {
            while (receivedCount < jobs.size) {
                val item = if (bestPlain != null) {
                    withTimeoutOrNull(plainGraceMs) { channel.receive() } ?: break
                } else {
                    channel.receive()
                }
                receivedCount++
                if (item == null) continue
                if (!item.syncedLyrics.isNullOrBlank() && parseLrc(item.syncedLyrics).isNotEmpty()) {
                    return@withTimeoutOrNull item
                }
                if (bestPlain == null || (item.plainLyrics?.length ?: 0) > (bestPlain?.plainLyrics?.length ?: 0)) {
                    bestPlain = item
                }
            }
            bestPlain
        } ?: bestPlain

        jobs.forEach { it.cancel() }
        channel.close()
        winner
    }

    // -------------------------------------------------------------------------
    // Source 1: LRCLIB Fast Parallel Race (instant exit on first synced LRC!)
    // -------------------------------------------------------------------------
    private suspend fun fetchLrclibFastRace(
        artist: String,
        title: String,
        album: String,
        durationSec: Int
    ): LrcPayload? {
        val subTasks: List<suspend () -> LrcPayload?> = buildList {
            add { fetchLrclibExact(artist, title, album, durationSec) }
            if (durationSec > 0 || album.isNotBlank()) {
                add { fetchLrclibExact(artist, title, "", 0) }
            }
            add { fetchLrclibSearch(artist, title, durationSec, structured = true) }
            add { fetchLrclibSearch(artist, title, durationSec, structured = false) }
            if (artist.isNotBlank() && title.length >= 3) {
                add { fetchLrclibSearch(artist, title, durationSec, structured = false, titleQueryOnly = true) }
            }
            // Race Cyrillic-to-Latin transliteration IN PARALLEL instead of sequentially after timeouts!
            if (containsCyrillic(title) || containsCyrillic(artist)) {
                val latinTitle = transliterateCyrillic(title)
                val latinArtist = transliterateCyrillic(artist)
                add { fetchLrclibSearch(latinArtist, latinTitle, durationSec, structured = false) }
            }
        }
        return raceLyricsProviders(timeoutMs = 7_200L, plainGraceMs = 3_200L, tasks = subTasks)
    }

    private suspend fun fetchLrclibExact(
        artist: String,
        title: String,
        album: String,
        durationSec: Int
    ): LrcPayload? = runCatching {
        val builder = "$lrclibBaseUrl/api/get".toHttpUrl().newBuilder()
            .addQueryParameter("artist_name", artist)
            .addQueryParameter("track_name", title)
        val cleanAlbum = album.trim()
        if (cleanAlbum.isNotBlank() &&
            !cleanAlbum.equals("Single", ignoreCase = true) &&
            !cleanAlbum.equals(title, ignoreCase = true)
        ) {
            builder.addQueryParameter("album_name", cleanAlbum)
        }
        if (durationSec in 20..1200) {
            builder.addQueryParameter("duration", durationSec.toString())
        }

        val req = Request.Builder()
            .url(builder.build())
            .header("User-Agent", LRCLIB_USER_AGENT)
            .get()
            .build()

        val body = executeHttpGet(req) ?: return@runCatching null
        parseLrclibObject(JSONObject(body))
    }.getOrNull()

    private suspend fun fetchLrclibSearch(
        artist: String,
        title: String,
        durationSec: Int,
        structured: Boolean,
        titleQueryOnly: Boolean = false
    ): LrcPayload? = runCatching {
        val urlBuilder = "$lrclibBaseUrl/api/search".toHttpUrl().newBuilder()
        if (structured && artist.isNotBlank()) {
            urlBuilder.addQueryParameter("track_name", title)
            urlBuilder.addQueryParameter("artist_name", artist)
        } else if (titleQueryOnly) {
            urlBuilder.addQueryParameter("q", title)
        } else {
            urlBuilder.addQueryParameter("q", "$artist $title".trim())
        }

        val req = Request.Builder()
            .url(urlBuilder.build())
            .header("User-Agent", LRCLIB_USER_AGENT)
            .get()
            .build()

        val body = executeHttpGet(req) ?: return@runCatching null
        val arr = JSONArray(body)
        val scored = buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val payload = parseLrclibObject(obj) ?: continue
                val candTitle = obj.optString("trackName")
                val candArtist = obj.optString("artistName")
                val matchScore = computeMatchScore(candArtist, candTitle, artist, title)
                if (matchScore < 34) continue

                var total = matchScore
                if (!payload.syncedLyrics.isNullOrBlank() && parseLrc(payload.syncedLyrics).isNotEmpty()) {
                    total += 70
                } else if (!payload.plainLyrics.isNullOrBlank()) {
                    total += 20
                }
                if (durationSec > 0 && payload.durationSec > 0) {
                    val diff = abs(payload.durationSec - durationSec)
                    total += when {
                        diff <= 5 -> 35
                        diff <= 14 -> 15
                        diff > 45 -> -30
                        else -> 0
                    }
                }
                add(payload to total)
            }
        }
        scored.maxByOrNull { it.second }?.first
    }.getOrNull()

    private fun parseLrclibObject(obj: JSONObject): LrcPayload? {
        val synced = obj.optString("syncedLyrics").takeIf { it.isNotBlank() && it != "null" }
        val plain = obj.optString("plainLyrics").takeIf { it.isNotBlank() && it != "null" }
        val instrumental = obj.optBoolean("instrumental", false)
        if (synced == null && plain == null && !instrumental) return null
        return LrcPayload(
            syncedLyrics = synced,
            plainLyrics = plain,
            instrumental = instrumental,
            durationSec = obj.optDouble("duration", 0.0).toInt()
        )
    }

    // -------------------------------------------------------------------------
    // Source 2: Yandex Music Synced Lyrics v2 (HMAC-SHA256 signed LRC endpoint)
    // -------------------------------------------------------------------------
    private suspend fun fetchYandexSyncedV2Lyrics(
        token: String,
        yandexTrackId: String
    ): LrcPayload? = runCatching {
        val cleanId = yandexTrackId.substringBefore(":")
        if (cleanId.isBlank()) return@runCatching null
        val timestampSec = System.currentTimeMillis() / 1000L
        val sign = computeYandexLyricsSign(cleanId, timestampSec)

        val metaUrl = "https://api.music.yandex.net/tracks/$cleanId/lyrics".toHttpUrl().newBuilder()
            .addQueryParameter("format", "LRC")
            .addQueryParameter("timeStamp", timestampSec.toString())
            .addQueryParameter("sign", sign)
            .build()

        val metaReq = Request.Builder()
            .url(metaUrl)
            .header("Authorization", "OAuth $token")
            .header("Accept-Language", "ru")
            .header("X-Yandex-Music-Client", "YandexMusicAndroid/24023621")
            .get()
            .build()

        val metaBody = executeHttpGet(metaReq) ?: return@runCatching null
        val downloadUrl = JSONObject(metaBody)
            .optJSONObject("result")
            ?.optString("downloadUrl")
            ?.takeIf { it.startsWith("http") }
            ?: return@runCatching null

        val lrcReq = Request.Builder()
            .url(downloadUrl)
            .header("User-Agent", MultiSourceAudioClient.WEB_USER_AGENT)
            .get()
            .build()

        val rawText = executeHttpGet(lrcReq)?.trim() ?: return@runCatching null
        if (rawText.length < 16 || isYandexPaywallText(rawText)) return@runCatching null
        val parsed = parseLrc(rawText)
        if (parsed.size >= 3) {
            LrcPayload(
                syncedLyrics = rawText,
                plainLyrics = parsed.joinToString("\n") { it.text },
                instrumental = false,
                durationSec = 0
            )
        } else {
            LrcPayload(
                syncedLyrics = null,
                plainLyrics = rawText,
                instrumental = false,
                durationSec = 0
            )
        }
    }.getOrNull()

    private fun computeYandexLyricsSign(trackId: String, timestampSec: Long): String {
        val data = "$trackId$timestampSec".toByteArray(Charsets.UTF_8)
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(YANDEX_LYRICS_HMAC_KEY.toByteArray(Charsets.UTF_8), "HmacSHA256"))
        return mac.doFinal(data).toByteString().base64()
    }

    // -------------------------------------------------------------------------
    // Source 3: NetEase Cloud Music (synced LRC, works in Russia without VPN)
    // -------------------------------------------------------------------------
    private suspend fun fetchNetEaseLyrics(
        artist: String,
        title: String,
        durationSec: Int
    ): LrcPayload? = runCatching {
        val query = "$artist $title".trim()
        val searchUrl = "https://music.163.com/api/search/get".toHttpUrl().newBuilder()
            .addQueryParameter("s", query)
            .addQueryParameter("type", "1")
            .addQueryParameter("limit", "6")
            .addQueryParameter("offset", "0")
            .build()

        val searchReq = Request.Builder()
            .url(searchUrl)
            .header("User-Agent", MultiSourceAudioClient.WEB_USER_AGENT)
            .header("Referer", "https://music.163.com/")
            .get()
            .build()

        val searchBody = executeHttpGet(searchReq) ?: return@runCatching null
        val songs = JSONObject(searchBody).optJSONObject("result")?.optJSONArray("songs")
            ?: return@runCatching null

        var bestId: Long? = null
        var bestScore = 0
        for (i in 0 until songs.length()) {
            val song = songs.optJSONObject(i) ?: continue
            val id = song.optLong("id", -1L)
            if (id <= 0L) continue
            val candTitle = song.optString("name")
            val artistsArr = song.optJSONArray("artists")
            val candArtist = buildString {
                if (artistsArr != null) {
                    for (j in 0 until artistsArr.length()) {
                        val name = artistsArr.optJSONObject(j)?.optString("name").orEmpty()
                        if (name.isNotBlank()) {
                            if (isNotEmpty()) append(", ")
                            append(name)
                        }
                    }
                }
            }
            var score = computeMatchScore(candArtist, candTitle, artist, title)
            if (score < 40) continue
            val candDurSec = (song.optLong("duration", 0L) / 1000L).toInt()
            if (durationSec > 0 && candDurSec > 0) {
                val diff = abs(candDurSec - durationSec)
                if (diff <= 6) score += 25 else if (diff > 45) score -= 25
            }
            if (score > bestScore) {
                bestScore = score
                bestId = id
            }
        }
        val bestSongId = bestId ?: return@runCatching null

        val lrcUrl = "https://music.163.com/api/song/lyric".toHttpUrl().newBuilder()
            .addQueryParameter("id", bestSongId.toString())
            .addQueryParameter("lv", "-1")
            .addQueryParameter("tv", "-1")
            .build()

        val lrcReq = Request.Builder()
            .url(lrcUrl)
            .header("User-Agent", MultiSourceAudioClient.WEB_USER_AGENT)
            .header("Referer", "https://music.163.com/")
            .get()
            .build()

        val lrcBody = executeHttpGet(lrcReq) ?: return@runCatching null
        val root = JSONObject(lrcBody)
        val rawLrc = root.optJSONObject("lrc")?.optString("lyric")
            ?.takeIf { it.isNotBlank() && it != "null" }
            ?: return@runCatching null

        if (rawLrc.contains("纯音乐") && parseLrc(rawLrc).size <= 2) {
            return@runCatching LrcPayload(
                syncedLyrics = null,
                plainLyrics = null,
                instrumental = true,
                durationSec = durationSec
            )
        }

        val parsed = parseLrc(rawLrc)
        if (parsed.size >= 4) {
            LrcPayload(
                syncedLyrics = rawLrc,
                plainLyrics = parsed.joinToString("\n") { it.text },
                instrumental = false,
                durationSec = durationSec
            )
        } else {
            val cleanedPlain = rawLrc.replace(Regex("""\[[^\]]*]"""), "").trim()
            if (cleanedPlain.length >= 24) {
                LrcPayload(
                    syncedLyrics = null,
                    plainLyrics = cleanedPlain,
                    instrumental = false,
                    durationSec = durationSec
                )
            } else null
        }
    }.getOrNull()

    // -------------------------------------------------------------------------
    // Source 4: Kugou Music Lyrics (synced LRC, works in RU/CIS without VPN)
    // -------------------------------------------------------------------------
    private suspend fun fetchKugouLyrics(
        artist: String,
        title: String,
        durationSec: Int
    ): LrcPayload? = runCatching {
        if (title.isBlank()) return@runCatching null
        val keyword = if (artist.isNotBlank()) "$artist - $title" else title
        val searchBuilder = "https://lyrics.kugou.com/search".toHttpUrl().newBuilder()
            .addQueryParameter("ver", "1")
            .addQueryParameter("man", "yes")
            .addQueryParameter("client", "pc")
            .addQueryParameter("keyword", keyword)
        if (durationSec in 20..1200) {
            searchBuilder.addQueryParameter("duration", (durationSec * 1000L).toString())
        }

        val searchReq = Request.Builder()
            .url(searchBuilder.build())
            .header("User-Agent", DESKTOP_CHROME_UA)
            .get()
            .build()

        val searchBody = executeHttpGet(searchReq) ?: return@runCatching null
        val candidates = JSONObject(searchBody).optJSONArray("candidates") ?: return@runCatching null

        var bestCandidate: Pair<String, String>? = null
        var bestScore = 0
        for (i in 0 until candidates.length()) {
            val cand = candidates.optJSONObject(i) ?: continue
            val id = cand.optString("id").takeIf { it.isNotBlank() } ?: continue
            val accesskey = cand.optString("accesskey").takeIf { it.isNotBlank() } ?: continue
            val candArtist = cand.optString("singer")
            val candTitle = cand.optString("song")
            var score = computeMatchScore(candArtist, candTitle, artist, title)
            if (score < 40) continue
            val candDurSec = (cand.optLong("duration", 0L) / 1000L).toInt()
            if (durationSec > 0 && candDurSec > 0) {
                val diff = abs(candDurSec - durationSec)
                if (diff <= 6) score += 25 else if (diff > 45) score -= 25
            }
            if (score > bestScore) {
                bestScore = score
                bestCandidate = id to accesskey
            }
        }
        val (cid, key) = bestCandidate ?: return@runCatching null

        val downloadUrl = "https://lyrics.kugou.com/download".toHttpUrl().newBuilder()
            .addQueryParameter("ver", "1")
            .addQueryParameter("client", "pc")
            .addQueryParameter("id", cid)
            .addQueryParameter("accesskey", key)
            .addQueryParameter("fmt", "lrc")
            .addQueryParameter("charset", "utf8")
            .build()

        val dlReq = Request.Builder()
            .url(downloadUrl)
            .header("User-Agent", DESKTOP_CHROME_UA)
            .get()
            .build()

        val dlBody = executeHttpGet(dlReq) ?: return@runCatching null
        val b64Content = JSONObject(dlBody).optString("content").takeIf { it.isNotBlank() }
            ?: return@runCatching null
        val rawLrc = b64Content.decodeBase64()?.utf8()?.trim() ?: return@runCatching null
        if (rawLrc.contains("纯音乐") && parseLrc(rawLrc).size <= 2) return@runCatching null

        val parsed = parseLrc(rawLrc)
        if (parsed.size >= 4) {
            LrcPayload(
                syncedLyrics = rawLrc,
                plainLyrics = parsed.joinToString("\n") { it.text },
                instrumental = false,
                durationSec = durationSec
            )
        } else null
    }.getOrNull()

    // -------------------------------------------------------------------------
    // Source 5: Yandex Music Supplement API (plain lyrics fallback)
    // -------------------------------------------------------------------------
    private suspend fun fetchYandexSupplementLyrics(
        token: String,
        yandexTrackId: String
    ): LrcPayload? = runCatching {
        val cleanId = yandexTrackId.substringBefore(":")
        val req = Request.Builder()
            .url("https://api.music.yandex.net/tracks/$cleanId/supplement")
            .header("Authorization", "OAuth $token")
            .header("Accept-Language", "ru")
            .header("X-Yandex-Music-Client", "YandexMusicAndroid/24023621")
            .get()
            .build()

        val body = executeHttpGet(req) ?: return@runCatching null
        val lyricsObj = JSONObject(body).optJSONObject("result")?.optJSONObject("lyrics")
            ?: return@runCatching null
        val fullLyrics = lyricsObj.optString("fullLyrics")
            .takeIf { it.isNotBlank() && it != "null" }
            ?: return@runCatching null
        if (isYandexPaywallText(fullLyrics)) return@runCatching null
        LrcPayload(
            syncedLyrics = null,
            plainLyrics = fullLyrics.trim(),
            instrumental = false,
            durationSec = 0
        )
    }.getOrNull()

    private suspend fun fetchYandexLyricsBySearch(
        token: String,
        artist: String,
        title: String,
        durationSec: Int
    ): LrcPayload? = withTimeoutOrNull(3_200L) {
        runCatching {
            val query = "$artist $title".trim()
            if (query.isBlank()) return@runCatching null
            val searchUrl = "https://api.music.yandex.net/search".toHttpUrl().newBuilder()
                .addQueryParameter("text", query)
                .addQueryParameter("type", "track")
                .addQueryParameter("page", "0")
                .build()
            val req = Request.Builder()
                .url(searchUrl)
                .header("Authorization", "OAuth $token")
                .header("Accept-Language", "ru")
                .header("X-Yandex-Music-Client", "YandexMusicAndroid/24023621")
                .get()
                .build()
            val body = executeHttpGet(req) ?: return@runCatching null
            val results = JSONObject(body)
                .optJSONObject("result")
                ?.optJSONObject("tracks")
                ?.optJSONArray("results")
                ?: return@runCatching null

            var bestId: String? = null
            var bestScore = 0
            for (i in 0 until results.length().coerceAtMost(6)) {
                val cand = results.optJSONObject(i) ?: continue
                val id = cand.optString("id").takeIf { it.isNotBlank() } ?: continue
                val artistsArr = cand.optJSONArray("artists")
                val candArtist = buildList {
                    if (artistsArr != null) {
                        for (j in 0 until artistsArr.length()) {
                            artistsArr.optJSONObject(j)?.optString("name")?.trim()?.takeIf { it.isNotBlank() }?.let(::add)
                        }
                    }
                }.joinToString(", ")
                val candTitle = cand.optString("title")
                var score = computeMatchScore(candArtist, candTitle, artist, title)
                if (score < 40) continue
                val candSec = (cand.optLong("durationMs", 0L) / 1000L).toInt()
                if (durationSec > 0 && candSec > 0) {
                    val diff = abs(candSec - durationSec)
                    if (diff <= 6) score += 25 else if (diff > 20) score -= 30
                }
                if (score > bestScore) {
                    bestScore = score
                    bestId = id
                }
            }
            val matchedId = bestId ?: return@runCatching null
            fetchYandexSyncedV2Lyrics(token, matchedId) ?: fetchYandexSupplementLyrics(token, matchedId)
        }.getOrNull()
    }

    // -------------------------------------------------------------------------
    // Source 6: Genius Web Search + HTML Lyrics Container Extractor
    // -------------------------------------------------------------------------
    private suspend fun fetchGeniusLyrics(
        artist: String,
        title: String,
        rawArtist: String
    ): LrcPayload? = runCatching {
        val query = "$artist $title".trim()
        val searchUrl = "https://genius.com/api/search/song".toHttpUrl().newBuilder()
            .addQueryParameter("per_page", "6")
            .addQueryParameter("q", query)
            .build()

        val searchReq = Request.Builder()
            .url(searchUrl)
            .header("User-Agent", DESKTOP_CHROME_UA)
            .header("Accept", "application/json, text/plain, */*")
            .header("Accept-Language", "ru-RU,ru;q=0.9,en-US;q=0.8,en;q=0.7")
            .header("Referer", "https://genius.com/")
            .get()
            .build()

        val searchBody = executeHttpGet(searchReq) ?: return@runCatching null
        val sections = JSONObject(searchBody).optJSONObject("response")?.optJSONArray("sections")
            ?: return@runCatching null

        var bestUrl: String? = null
        var bestScore = 0
        var topHitUrl: String? = null
        var topHitTitleMatch = false
        for (s in 0 until sections.length()) {
            val hits = sections.optJSONObject(s)?.optJSONArray("hits") ?: continue
            for (h in 0 until hits.length()) {
                val result = hits.optJSONObject(h)?.optJSONObject("result") ?: continue
                val candTitle = result.optString("title")
                val candArtist = result.optString("artist_names").ifBlank {
                    result.optJSONObject("primary_artist")?.optString("name").orEmpty()
                }
                val url = result.optString("url").takeIf { it.startsWith("https://genius.com/") }
                    ?: continue

                val lowerTitle = candTitle.lowercase()
                var score = computeMatchScore(candArtist, candTitle, artist, title)
                if (rawArtist.isNotBlank()) {
                    score = maxOf(score, computeMatchScore(candArtist, candTitle, rawArtist, title))
                }
                if (lowerTitle.contains("translation") || lowerTitle.contains("romanized")) {
                    score -= 30
                }
                if (s == 0 && h == 0 && topHitUrl == null &&
                    !lowerTitle.contains("translation") &&
                    candTitle.lowercase().contains(title.lowercase().take(4)) &&
                    title.length >= 4
                ) {
                    topHitUrl = url
                    topHitTitleMatch = true
                }
                if (score >= 40 && score > bestScore) {
                    bestScore = score
                    bestUrl = url
                }
            }
        }
        val songUrl = bestUrl ?: topHitUrl?.takeIf { topHitTitleMatch }
            ?: return@runCatching null

        val pageReq = Request.Builder()
            .url(songUrl)
            .header("User-Agent", DESKTOP_CHROME_UA)
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            .header("Accept-Language", "ru-RU,ru;q=0.9,en-US;q=0.8,en;q=0.7")
            .header("Referer", "https://genius.com/")
            .get()
            .build()

        val html = executeHttpGet(pageReq) ?: return@runCatching null
        val extracted = extractGeniusHtmlLyrics(html) ?: return@runCatching null
        LrcPayload(
            syncedLyrics = null,
            plainLyrics = extracted,
            instrumental = false,
            durationSec = 0
        )
    }.getOrNull()

    internal fun extractGeniusHtmlLyrics(html: String): String? {
        if (html.isBlank()) return null
        val chunks = mutableListOf<String>()
        var searchFrom = 0
        val marker = "data-lyrics-container=\"true\""

        while (true) {
            val idx = html.indexOf(marker, searchFrom)
            if (idx < 0) break
            val openEnd = html.indexOf('>', idx)
            if (openEnd < 0) break

            var depth = 1
            var pos = openEnd + 1
            while (pos < html.length && depth > 0) {
                val nextOpen = html.indexOf("<div", pos, ignoreCase = true)
                val nextClose = html.indexOf("</div>", pos, ignoreCase = true)
                if (nextClose < 0) break
                if (nextOpen in 0 until nextClose) {
                    depth++
                    pos = nextOpen + 4
                } else {
                    depth--
                    if (depth == 0) {
                        chunks.add(html.substring(openEnd + 1, nextClose))
                    }
                    pos = nextClose + 6
                }
            }
            searchFrom = pos
        }

        if (chunks.isEmpty()) return null

        val combined = chunks.joinToString("\n\n") { rawChunk ->
            val withoutHeader = stripExcludedDivs(rawChunk)
            withoutHeader
                .replace(Regex("""<br\s*/?>""", RegexOption.IGNORE_CASE), "\n")
                .replace(Regex("""</(?:p|div|li|h\d)>""", RegexOption.IGNORE_CASE), "\n")
                .replace(Regex("""<[^>]+>"""), "")
                .let(::decodeHtmlEntities)
                .trim()
        }

        val normalized = combined
            .replace(Regex("""\r\n?"""), "\n")
            .replace(Regex("""^\s*\d+\s+Contributors?[^\n]*Lyrics\s*""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\n{3,}"""), "\n\n")
            .trim()

        return normalized.takeIf { it.length >= 24 }
    }

    private fun stripExcludedDivs(fragment: String): String {
        var out = fragment
        val markerRe = Regex("""<div[^>]*data-exclude-from-selection="true"[^>]*>""", RegexOption.IGNORE_CASE)
        while (true) {
            val m = markerRe.find(out) ?: break
            val start = m.range.first
            var pos = m.range.last + 1
            var depth = 1
            while (pos < out.length && depth > 0) {
                val nextOpen = out.indexOf("<div", pos, ignoreCase = true)
                val nextClose = out.indexOf("</div>", pos, ignoreCase = true)
                if (nextClose < 0) break
                if (nextOpen in 0 until nextClose) {
                    depth++
                    pos = nextOpen + 4
                } else {
                    depth--
                    pos = nextClose + 6
                }
            }
            if (depth != 0) break
            out = out.substring(0, start) + out.substring(pos)
        }
        return out
    }

    // -------------------------------------------------------------------------
    // Source 7: Lyrics.ovh REST API (fast clean plain lyrics fallback)
    // -------------------------------------------------------------------------
    private suspend fun fetchLyricsOvh(artist: String, title: String): LrcPayload? = runCatching {
        if (artist.isBlank() || title.isBlank()) return@runCatching null
        val encArtist = URLEncoder.encode(artist, "UTF-8").replace("+", "%20")
        val encTitle = URLEncoder.encode(title, "UTF-8").replace("+", "%20")
        val req = Request.Builder()
            .url("https://api.lyrics.ovh/v1/$encArtist/$encTitle")
            .header("User-Agent", LRCLIB_USER_AGENT)
            .get()
            .build()

        val body = executeHttpGet(req) ?: return@runCatching null
        val raw = JSONObject(body).optString("lyrics").takeIf { it.isNotBlank() && it != "null" }
            ?: return@runCatching null
        val cleaned = raw
            .replace(Regex("""^Paroles de la chanson[^\r\n]*[\r\n]+""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\r\n?"""), "\n")
            .replace(Regex("""\n{3,}"""), "\n\n")
            .trim()
        if (cleaned.length < 24) return@runCatching null
        LrcPayload(
            syncedLyrics = null,
            plainLyrics = cleaned,
            instrumental = false,
            durationSec = 0
        )
    }.getOrNull()

    // -------------------------------------------------------------------------
    // Normalization & Relevance Scoring Helpers
    // -------------------------------------------------------------------------
    private fun cleanLyricsTitle(title: String): String {
        return InnerTubeClient.cleanTrackTitle(title)
            .replace(Regex("""\((?:feat\.?|ft\.?|prod\.?|with|на\s+площадках|remaster(?:ed)?|deluxe|explicit|clean|bonus|version|edit|sped up|slowed)[^)]*\)""", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("""\[(?:feat\.?|ft\.?|prod\.?|official|video|audio|lyrics?|remaster(?:ed)?|explicit|deluxe)[^\]]*]""", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("""\s*[-–—]\s*(?:Single|Remix|Live|Acoustic|Radio Edit|Original Mix|Remaster(?:ed)?|Deluxe|Bonus Track|Sped Up|Slowed).*$""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s+"""), " ")
            .trim()
            .ifBlank { title.trim() }
    }

    private fun cleanLyricsArtist(artist: String): String {
        return InnerTubeClient.cleanArtistName(artist)
            .substringBefore(" & ")
            .substringBefore(" x ")
            .substringBefore(" X ")
            .substringBefore(" × ")
            .substringBefore(",")
            .trim()
            .ifBlank { artist.trim() }
    }

    private fun containsCyrillic(text: String): Boolean =
        text.any { it in '\u0400'..'\u04FF' }

    private fun transliterateCyrillic(text: String): String {
        val sb = StringBuilder(text.length * 2)
        for (ch in text) {
            val mapped = when (ch.lowercaseChar()) {
                'а' -> "a"; 'б' -> "b"; 'в' -> "v"; 'г' -> "g"; 'д' -> "d"
                'е' -> "e"; 'ё' -> "e"; 'ж' -> "zh"; 'з' -> "z"; 'и' -> "i"
                'й' -> "y"; 'к' -> "k"; 'л' -> "l"; 'м' -> "m"; 'н' -> "n"
                'о' -> "o"; 'п' -> "p"; 'р' -> "r"; 'с' -> "s"; 'т' -> "t"
                'у' -> "u"; 'ф' -> "f"; 'х' -> "kh"; 'ц' -> "ts"; 'ч' -> "ch"
                'ш' -> "sh"; 'щ' -> "shch"; 'ъ' -> ""; 'ы' -> "y"; 'ь' -> ""
                'э' -> "e"; 'ю' -> "yu"; 'я' -> "ya"
                else -> ch.toString()
            }
            sb.append(mapped)
        }
        return sb.toString()
    }

    private fun computeMatchScore(
        candArtist: String,
        candTitle: String,
        targetArtist: String,
        targetTitle: String
    ): Int = computeLyricsMatchScore(candArtist, candTitle, targetArtist, targetTitle)

    private fun decodeHtmlEntities(input: String): String {
        val basic = input
            .replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&#x27;", "'")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&nbsp;", " ")
            .replace("&mdash;", "—")
            .replace("&ndash;", "–")
        return NUMERIC_ENTITY_REGEX.replace(basic) { match ->
            val hex = match.groupValues[1]
            val dec = match.groupValues[2]
            val codePoint = if (hex.isNotEmpty()) hex.toIntOrNull(16) else dec.toIntOrNull(10)
            if (codePoint != null && codePoint in 32..0xFFFF) codePoint.toChar().toString() else ""
        }
    }

    internal data class LrcPayload(
        val syncedLyrics: String?,
        val plainLyrics: String?,
        val instrumental: Boolean,
        val durationSec: Int
    )

    data class LyricSnippetCandidate(
        val artist: String,
        val title: String,
        val matchedLine: String,
        val source: String,
        val album: String = "",
        val durationMs: Long = 0L,
        val coverUrl: String? = null,
        val youtubeVideoId: String? = null
    )

    /**
     * Lyrics Shazam: races Deezer, NetEase lyrics search (type=1006), YouTube/YT Music,
     * LRCLIB, and Genius (optional fallback — may 403 behind Cloudflare) in parallel with
     * strict per-source timeouts so broken/blocked Genius never stalls recognition.
     */
    suspend fun searchByLyricsSnippet(snippet: String): List<LyricSnippetCandidate> = withContext(Dispatchers.IO) {
        val cleanQuery = snippet.replace(Regex("""\s+"""), " ").trim()
        if (cleanQuery.length < 3) return@withContext emptyList()

        supervisorScope {
            val deezerDeferred = async { withTimeoutOrNull(3_500L) { searchDeezerSnippet(cleanQuery) }.orEmpty() }
            val neteaseDeferred = async { withTimeoutOrNull(3_500L) { searchNetEaseSnippet(cleanQuery) }.orEmpty() }
            val lrclibDeferred = async { withTimeoutOrNull(3_600L) { searchLrclibSnippet(cleanQuery) }.orEmpty() }
            val youtubeDeferred = async { withTimeoutOrNull(3_800L) { searchYouTubeSnippet(cleanQuery) }.orEmpty() }
            val geniusDeferred = async { withTimeoutOrNull(3_500L) { searchGeniusSnippet(cleanQuery) }.orEmpty() }

            val combined = (
                deezerDeferred.await() +
                    neteaseDeferred.await() +
                    lrclibDeferred.await() +
                    youtubeDeferred.await() +
                    geniusDeferred.await()
                )
            combined.distinctBy {
                "${it.artist.lowercase().replace('ё', 'е').trim()}|${it.title.lowercase().replace('ё', 'е').trim()}"
            }.take(12)
        }
    }

    private suspend fun searchDeezerSnippet(query: String): List<LyricSnippetCandidate> = runCatching {
        val url = "https://api.deezer.com/search".toHttpUrl().newBuilder()
            .addQueryParameter("q", query)
            .addQueryParameter("limit", "8")
            .build()
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", DESKTOP_CHROME_UA)
            .get()
            .build()
        val body = executeHttpGet(req) ?: return@runCatching emptyList()
        val data = JSONObject(body).optJSONArray("data") ?: return@runCatching emptyList()
        buildList {
            for (i in 0 until data.length().coerceAtMost(6)) {
                val item = data.optJSONObject(i) ?: continue
                val title = item.optString("title").trim()
                val artist = item.optJSONObject("artist")?.optString("name")?.trim().orEmpty()
                if (title.isBlank() || artist.isBlank()) continue
                val albumObj = item.optJSONObject("album")
                val album = albumObj?.optString("title")?.trim().orEmpty().ifBlank { "Deezer" }
                val durationMs = item.optLong("duration", 0L) * 1000L
                val coverUrl = albumObj?.optString("cover_xl")?.takeIf { it.startsWith("http") }
                    ?: albumObj?.optString("cover_big")?.takeIf { it.startsWith("http") }
                    ?: albumObj?.optString("cover_medium")?.takeIf { it.startsWith("http") }
                add(
                    LyricSnippetCandidate(
                        artist = artist,
                        title = title,
                        matchedLine = query,
                        source = "Deezer",
                        album = album,
                        durationMs = durationMs,
                        coverUrl = coverUrl
                    )
                )
            }
        }
    }.getOrDefault(emptyList())

    private suspend fun searchNetEaseSnippet(query: String): List<LyricSnippetCandidate> = runCatching {
        val url = "https://music.163.com/api/search/get".toHttpUrl().newBuilder()
            .addQueryParameter("s", query)
            .addQueryParameter("type", "1006")
            .addQueryParameter("limit", "6")
            .addQueryParameter("offset", "0")
            .build()
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", DESKTOP_CHROME_UA)
            .header("Referer", "https://music.163.com/")
            .get()
            .build()
        val body = executeHttpGet(req) ?: return@runCatching emptyList()
        val songs = JSONObject(body).optJSONObject("result")?.optJSONArray("songs") ?: return@runCatching emptyList()
        val normNeedle = query.lowercase().replace('ё', 'е')
        buildList {
            for (i in 0 until songs.length().coerceAtMost(5)) {
                val song = songs.optJSONObject(i) ?: continue
                val title = song.optString("name").trim()
                val artistsArr = song.optJSONArray("artists")
                val artist = buildList {
                    if (artistsArr != null) {
                        for (a in 0 until artistsArr.length()) {
                            artistsArr.optJSONObject(a)?.optString("name")?.trim()?.takeIf { it.isNotBlank() }?.let(::add)
                        }
                    }
                }.joinToString(", ")
                if (title.isBlank() || artist.isBlank()) continue

                val lyricsObj = song.optJSONObject("lyrics")
                val lyricArr = lyricsObj?.optJSONArray("txt")
                var matchedLine = ""
                if (lyricArr != null) {
                    for (j in 0 until lyricArr.length()) {
                        val ln = lyricArr.optString(j).trim()
                        if (ln.isNotBlank() && ln.lowercase().replace('ё', 'е').contains(normNeedle)) {
                            matchedLine = ln
                            break
                        }
                    }
                    if (matchedLine.isBlank() && lyricArr.length() > 0) {
                        matchedLine = lyricArr.optString(0).trim()
                    }
                } else {
                    val rawTxt = lyricsObj?.optString("txt")?.takeIf { it.isNotBlank() && it != "null" }
                    if (rawTxt != null) {
                        matchedLine = rawTxt.lines()
                            .map { it.trim() }
                            .firstOrNull { it.lowercase().replace('ё', 'е').contains(normNeedle) }
                            ?: rawTxt.lines().firstOrNull { it.isNotBlank() }?.trim().orEmpty()
                    }
                }

                val albumObj = song.optJSONObject("album")
                val album = albumObj?.optString("name")?.trim().orEmpty().ifBlank { "NetEase" }
                val coverUrl = albumObj?.optString("picUrl")?.takeIf { it.startsWith("http") }
                val durationMs = song.optLong("duration", 0L)
                add(
                    LyricSnippetCandidate(
                        artist = artist,
                        title = title,
                        matchedLine = matchedLine.ifBlank { query },
                        source = "NetEase",
                        album = album,
                        durationMs = durationMs,
                        coverUrl = coverUrl
                    )
                )
            }
        }
    }.getOrDefault(emptyList())

    private suspend fun searchYouTubeSnippet(query: String): List<LyricSnippetCandidate> = runCatching {
        val payload = JSONObject().apply {
            put("query", query)
            put(
                "context",
                JSONObject().put(
                    "client",
                    JSONObject().apply {
                        put("clientName", "WEB")
                        put("clientVersion", "2.20250310.01.00")
                        put("hl", "ru")
                        put("gl", "RU")
                    }
                )
            )
        }.toString()

        val body = executeHttpPost(
            url = "https://www.youtube.com/youtubei/v1/search?prettyPrint=false",
            jsonBody = payload
        ) ?: return@runCatching emptyList()

        val root = JSONObject(body)
        val out = mutableListOf<LyricSnippetCandidate>()
        val seenIds = mutableSetOf<String>()

        fun extractRuns(obj: JSONObject?): String {
            if (obj == null) return ""
            val simple = obj.optString("simpleText")
            if (simple.isNotBlank()) return simple.trim()
            val runs = obj.optJSONArray("runs") ?: return ""
            return buildString {
                for (i in 0 until runs.length()) {
                    append(runs.optJSONObject(i)?.optString("text").orEmpty())
                }
            }.trim()
        }

        fun walk(node: Any?) {
            if (node == null || out.size >= 5) return
            when (node) {
                is JSONObject -> {
                    val vr = node.optJSONObject("videoRenderer")
                    if (vr != null) {
                        val vid = vr.optString("videoId").trim()
                        val rawTitle = extractRuns(vr.optJSONObject("title"))
                        val channel = extractRuns(vr.optJSONObject("ownerText")).ifBlank { "YouTube" }
                        if (vid.isNotBlank() && rawTitle.isNotBlank() && seenIds.add(vid)) {
                            val cleaned = rawTitle.replace(Regex("""\s*\|.*$"""), "").trim()
                            val sepMatch = YT_ARTIST_SEP_REGEX.find(cleaned)
                            val artist = if (sepMatch != null) {
                                cleaned.substring(0, sepMatch.range.first).trim().ifBlank { channel }
                            } else {
                                channel
                            }
                            val title = if (sepMatch != null) {
                                cleaned.substring(sepMatch.range.last + 1)
                                    .replace(YT_CLIP_NOISE_REGEX, "")
                                    .trim()
                                    .ifBlank { cleaned }
                            } else {
                                cleaned
                            }
                            out.add(
                                LyricSnippetCandidate(
                                    artist = artist,
                                    title = title,
                                    matchedLine = query,
                                    source = "YouTube",
                                    album = "YouTube",
                                    coverUrl = "https://i.ytimg.com/vi/$vid/hqdefault.jpg",
                                    youtubeVideoId = vid
                                )
                            )
                        }
                        if (out.size >= 5) return
                    }
                    val keys = node.keys()
                    while (keys.hasNext() && out.size < 5) {
                        walk(node.opt(keys.next()))
                    }
                }
                is JSONArray -> {
                    for (i in 0 until node.length()) {
                        if (out.size >= 5) break
                        walk(node.opt(i))
                    }
                }
            }
        }

        walk(root)
        out
    }.getOrDefault(emptyList())

    private suspend fun searchGeniusSnippet(query: String): List<LyricSnippetCandidate> = runCatching {
        val url = "https://genius.com/api/search/multi".toHttpUrl().newBuilder()
            .addQueryParameter("q", query)
            .build()
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", DESKTOP_CHROME_UA)
            .header("Accept", "application/json, text/plain, */*")
            .header("Accept-Language", "ru-RU,ru;q=0.9,en-US;q=0.8,en;q=0.7")
            .header("Referer", "https://genius.com/")
            .get()
            .build()
        val body = executeHttpGet(req) ?: return@runCatching emptyList()
        val sections = JSONObject(body).optJSONObject("response")?.optJSONArray("sections")
            ?: return@runCatching emptyList()

        buildList {
            for (s in 0 until sections.length()) {
                val sec = sections.optJSONObject(s) ?: continue
                val secType = sec.optString("type")
                if (secType !in setOf("lyric", "top_hit", "song")) continue
                val hits = sec.optJSONArray("hits") ?: continue
                for (h in 0 until hits.length().coerceAtMost(6)) {
                    val hitObj = hits.optJSONObject(h) ?: continue
                    val res = hitObj.optJSONObject("result") ?: continue
                    val title = res.optString("title").trim()
                    val artist = res.optString("artist_names").ifBlank {
                        res.optJSONObject("primary_artist")?.optString("name").orEmpty()
                    }.trim()
                    if (title.isBlank() || artist.isBlank()) continue
                    if (title.contains("translation", ignoreCase = true)) continue

                    var snippetLine = ""
                    val highlights = hitObj.optJSONArray("highlights")
                    if (highlights != null && highlights.length() > 0) {
                        snippetLine = highlights.optJSONObject(0)?.optString("value").orEmpty()
                            .replace(Regex("""\s+"""), " ")
                            .trim()
                    }
                    if (snippetLine.isBlank()) {
                        snippetLine = if (secType == "lyric") query else "$artist — $title"
                    }
                    val album = res.optJSONObject("album")?.optString("name")?.trim().orEmpty().ifBlank { "Genius" }
                    val coverUrl = res.optString("song_art_image_thumbnail_url")
                        .takeIf { it.startsWith("http") }
                        ?: res.optString("header_image_thumbnail_url").takeIf { it.startsWith("http") }
                    add(
                        LyricSnippetCandidate(
                            artist = artist,
                            title = title,
                            matchedLine = snippetLine,
                            source = "Genius",
                            album = album,
                            coverUrl = coverUrl
                        )
                    )
                }
            }
        }
    }.getOrDefault(emptyList())

    private suspend fun searchLrclibSnippet(query: String): List<LyricSnippetCandidate> = runCatching {
        val url = "$lrclibBaseUrl/api/search".toHttpUrl().newBuilder()
            .addQueryParameter("q", query)
            .build()
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", LRCLIB_USER_AGENT)
            .get()
            .build()
        val body = executeHttpGet(req) ?: return@runCatching emptyList()
        val arr = JSONArray(body)
        val normNeedle = query.lowercase().replace('ё', 'е')
        val qTokens = tok(query)
        buildList {
            for (i in 0 until arr.length().coerceAtMost(8)) {
                val obj = arr.optJSONObject(i) ?: continue
                val title = obj.optString("trackName").trim()
                val artist = obj.optString("artistName").trim()
                if (title.isBlank() || artist.isBlank()) continue
                val plain = obj.optString("plainLyrics").takeIf { it.isNotBlank() && it != "null" }
                    ?: obj.optString("syncedLyrics").takeIf { it.isNotBlank() && it != "null" }
                        ?.replace(Regex("""\[[^\]]*]"""), "")
                    ?: ""
                val lines = plain.lines().map { it.trim() }.filter { it.isNotBlank() }
                val matchedLine = lines.firstOrNull { it.lowercase().replace('ё', 'е').contains(normNeedle) }
                    ?: lines.firstOrNull { ln ->
                        val lower = ln.lowercase().replace('ё', 'е')
                        qTokens.isNotEmpty() && qTokens.all { lower.contains(it) }
                    }
                    ?: lines.firstOrNull { ln ->
                        val lower = ln.lowercase().replace('ё', 'е')
                        qTokens.any { lower.contains(it) }
                    }
                    ?: query
                val album = obj.optString("albumName").trim().ifBlank { "LRCLIB" }
                val durationMs = (obj.optDouble("duration", 0.0) * 1000.0).toLong().coerceAtLeast(0L)
                add(
                    LyricSnippetCandidate(
                        artist = artist,
                        title = title,
                        matchedLine = matchedLine,
                        source = "LRCLIB",
                        album = album,
                        durationMs = durationMs
                    )
                )
            }
        }
    }.getOrDefault(emptyList())

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private const val LRCLIB_BASE_URL = "https://lrclib.net"
        private const val LRCLIB_USER_AGENT = "qwsturs-music/1.2 (https://qwsturs.music)"
        private const val DESKTOP_CHROME_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/135.0.0.0 Safari/537.36"
        private const val YANDEX_LYRICS_HMAC_KEY = "p93jhgh689SBReK6ghtw62"
        private val NUMERIC_ENTITY_REGEX = Regex("""&#(?:x([0-9a-fA-F]+)|(\d+));""")
        private val YANDEX_PAYWALL_REGEX = Regex("""подключите\s+подписку|подписку\s+(?:на\s+)?плюс|чтобы\s+видеть\s+текст""", RegexOption.IGNORE_CASE)
        private val GENIUS_HEADER_REGEX = Regex("""^\s*\d+\s+Contributors?""", RegexOption.IGNORE_CASE)
        private val YT_ARTIST_SEP_REGEX = Regex("""\s+[–—-]\s+""")
        private val YT_CLIP_NOISE_REGEX = Regex("""\s*\([^)]*clip[^)]*\)""", RegexOption.IGNORE_CASE)

        fun isYandexPaywallText(text: String?): Boolean =
            !text.isNullOrBlank() && YANDEX_PAYWALL_REGEX.containsMatchIn(text)

        fun isStaleBadLyricsCache(syncedRaw: String?, plainLyrics: String?): Boolean {
            if (isYandexPaywallText(plainLyrics) || isYandexPaywallText(syncedRaw)) return true
            if (!plainLyrics.isNullOrBlank() && GENIUS_HEADER_REGEX.containsMatchIn(plainLyrics)) return true
            return false
        }

        fun computeLyricsMatchScore(
            candArtist: String,
            candTitle: String,
            targetArtist: String,
            targetTitle: String
        ): Int {
            val tTitleNorm = targetTitle.lowercase().replace('ё', 'е').trim()
            val cTitleNorm = candTitle.lowercase().replace('ё', 'е')
                .replace(Regex("""\([^)]*\)|\[[^\]]*]"""), " ")
                .replace(Regex("""\s+"""), " ")
                .trim()
            val tTitleTokens = tok(tTitleNorm)
            val cTitleTokens = tok(cTitleNorm)

            val titleScore = when {
                cTitleNorm == tTitleNorm || candTitle.lowercase().replace('ё', 'е').trim() == tTitleNorm -> 60
                tTitleNorm.length >= 2 && (cTitleNorm.contains(tTitleNorm) || tTitleNorm.contains(cTitleNorm)) -> 48
                tTitleTokens.isNotEmpty() -> {
                    val overlap = tTitleTokens.intersect(cTitleTokens).size
                    ((overlap.toFloat() / tTitleTokens.size.toFloat()) * 50f).toInt()
                }
                else -> 0
            }
            if (titleScore < 20) return 0

            val tArtLower = targetArtist.lowercase().replace('ё', 'е').trim()
            val isKnownArtist = tArtLower.isNotBlank() &&
                !tArtLower.contains("неизвестный исполнитель") &&
                !tArtLower.contains("unknown")
            if (!isKnownArtist) return titleScore + 20

            val cArtLower = candArtist.lowercase().replace('ё', 'е').trim()
            val tArtistTokens = tok(tArtLower)
            val cArtistTokens = tok(cArtLower)
            val trTarget = tok(translit(tArtLower))
            val trCand = tok(translit(cArtLower))

            val artistMatched = cArtLower.contains(tArtLower) ||
                tArtLower.contains(cArtLower) ||
                (tArtistTokens.isNotEmpty() && tArtistTokens.intersect(cArtistTokens).isNotEmpty()) ||
                (trTarget.isNotEmpty() && trTarget.intersect(trCand).isNotEmpty())
            if (!artistMatched) return 0

            return titleScore + 35
        }

        private fun tok(text: String): Set<String> = text
            .lowercase()
            .replace('ё', 'е')
            .replace(Regex("""[^\p{L}\p{Nd}\s]"""), " ")
            .split(Regex("""\s+"""))
            .filter { it.length >= 2 }
            .toSet()

        private fun translit(text: String): String {
            val sb = StringBuilder(text.length * 2)
            for (ch in text) {
                sb.append(
                    when (ch.lowercaseChar()) {
                        'а' -> "a"; 'б' -> "b"; 'в' -> "v"; 'г' -> "g"; 'д' -> "d"
                        'е', 'ё' -> "e"; 'ж' -> "zh"; 'з' -> "z"; 'и' -> "i"; 'й' -> "y"
                        'к' -> "k"; 'л' -> "l"; 'м' -> "m"; 'н' -> "n"; 'о' -> "o"
                        'п' -> "p"; 'р' -> "r"; 'с' -> "s"; 'т' -> "t"; 'у' -> "u"
                        'ф' -> "f"; 'х' -> "kh"; 'ц' -> "ts"; 'ч' -> "ch"; 'ш' -> "sh"
                        'щ' -> "shch"; 'ъ', 'ь' -> ""; 'ы' -> "y"; 'э' -> "e"
                        'ю' -> "yu"; 'я' -> "ya"
                        else -> ch.toString()
                    }
                )
            }
            return sb.toString()
        }
    }
}
