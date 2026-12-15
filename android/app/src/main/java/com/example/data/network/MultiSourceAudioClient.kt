package com.example.data.network

import android.util.LruCache
import com.example.data.model.AudioQuality
import com.example.data.model.ResolvedStream
import com.example.data.model.StreamSource
import com.example.data.model.Track
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import kotlin.math.abs

sealed interface MultiSourceStreamOutcome {
    data class Success(val stream: ResolvedStream) : MultiSourceStreamOutcome
    data class GeoBlocked(val httpCode: Int = 451, val reason: String) : MultiSourceStreamOutcome
    data object NotFound : MultiSourceStreamOutcome
}

/**
 * Multi-provider open audio search & stream resolver engineered for fast, reliable
 * playback and downloads across all regions (including networks where YouTube/SoundCloud are throttled):
 * - Hitmo MP3 open catalog (direct 320kbps HTTPS MP3s, full Russian + international chart coverage)
 * - JioSaavn public JSON API (direct 320/160kbps HTTPS AAC/MP4 streams)
 * - SoundCloud (public v2 API with dynamic client_id discovery, progressive MP3 & HLS)
 * - Piped (parallel multi-instance YouTube Music audio relay)
 * - Invidious (parallel multi-instance YouTube adaptive audio relay)
 * - Audius (open decentralized full-track HTTPS catalog & streams)
 */
class MultiSourceAudioClient(httpClient: OkHttpClient) {

    // Fast-fail OkHttp clone so blocked or overloaded hosts never stall search or stream resolution
    private val fastHttpClient: OkHttpClient = httpClient.newBuilder()
        .connectTimeout(1500, TimeUnit.MILLISECONDS)
        .readTimeout(1900, TimeUnit.MILLISECONDS)
        .callTimeout(2300, TimeUnit.MILLISECONDS)
        .retryOnConnectionFailure(false)
        .build()

    // Direct stream URLs already discovered during Hitmo/Saavn searches -> instant 0ms resolve on tap!
    private val preResolvedUrls = LruCache<String, ResolvedStream>(160)

    fun getPreResolvedStream(trackId: String): ResolvedStream? =
        synchronized(preResolvedUrls) { preResolvedUrls.get(trackId) }

    @Volatile
    private var cachedSoundCloudClientId: String? = null
    @Volatile
    private var soundCloudClientIdFetchedAt: Long = 0L
    @Volatile
    private var soundCloudClientIdNegativeUntil: Long = 0L
    private val soundCloudIdLock = Any()
    @Volatile
    private var inFlightSoundCloudId: CompletableDeferred<String?>? = null

    suspend fun warmUpInBackground() {
        runCatching { getOrFetchSoundCloudClientId() }
    }

    /**
     * Searches across Hitmo, Saavn, SoundCloud, Audius, and optionally Piped in parallel.
     */
    suspend fun searchAcrossServices(
        query: String,
        limitPerService: Int = 12,
        includePiped: Boolean = false
    ): List<Track> = withContext(Dispatchers.IO) {
        coroutineScope {
            val hitmoDeferred = async { searchHitmoTracks(query, limitPerService) }
            val saavnDeferred = async { searchSaavnTracks(query, (limitPerService / 2).coerceAtLeast(6)) }
            val scDeferred = async { searchSoundCloudTracks(query, limitPerService) }
            val audiusDeferred = async { searchAudiusTracks(query, (limitPerService / 2).coerceAtLeast(5)) }
            val pipedDeferred = async {
                if (includePiped) searchPipedTracks(query, limitPerService) else emptyList()
            }

            val combined = buildList {
                addAll(hitmoDeferred.await())
                addAll(saavnDeferred.await())
                addAll(pipedDeferred.await())
                addAll(scDeferred.await())
                addAll(audiusDeferred.await())
            }
            combined.distinctBy { "${it.artist.lowercase().trim()}|${it.title.lowercase().trim()}" }
        }
    }

    // -------------------------------------------------------------------------
    // 1. Hitmo Open MP3 Catalog (rus.hitmotop.com / eu.hitmotop.com)
    // -------------------------------------------------------------------------

    private data class HitmoCandidate(
        val id: String,
        val title: String,
        val artist: String,
        val mp3Url: String,
        val coverUrl: String?,
        val durationMs: Long
    )

    suspend fun searchHitmoTracks(query: String, limit: Int = 12): List<Track> = withContext(Dispatchers.IO) {
        fetchHitmoCandidates(query, limit).map { c ->
            val trackId = "hm_${c.id}"
            synchronized(preResolvedUrls) {
                preResolvedUrls.put(
                    trackId,
                    ResolvedStream(
                        audioUrl = c.mp3Url,
                        source = StreamSource.HITMO,
                        mimeType = "audio/mpeg"
                    )
                )
            }
            Track(
                id = trackId,
                title = c.title,
                artist = c.artist,
                album = "Hitmo",
                durationMs = c.durationMs,
                coverUrl = c.coverUrl,
                source = "HITMO"
            )
        }
    }

    suspend fun resolveHitmoStream(
        artist: String,
        title: String,
        targetDurationMs: Long
    ): MultiSourceStreamOutcome = withContext(Dispatchers.IO) {
        val cleanTitle = InnerTubeClient.cleanTrackTitle(title)
        val cleanArtist = InnerTubeClient.cleanArtistName(artist)
        val query = "$cleanArtist $cleanTitle".trim()

        var candidates = fetchHitmoCandidates(query, 12)
        if (candidates.isEmpty() && cleanTitle.length >= 3 && cleanArtist.isNotBlank()) {
            // Fallback search by title alone if artist contains unusual symbols/collabs
            candidates = fetchHitmoCandidates(cleanTitle, 12)
        }
        if (candidates.isEmpty()) return@withContext MultiSourceStreamOutcome.NotFound

        val ranked = candidates.map { c ->
            c to scoreCandidate(
                candTitle = c.title,
                candArtist = c.artist,
                candDurationMs = c.durationMs,
                targetTitle = title,
                cleanTitle = cleanTitle,
                cleanArtist = cleanArtist,
                targetDurationMs = targetDurationMs
            )
        }.sortedByDescending { it.second }

        val best = ranked.firstOrNull { it.second >= 40 }?.first
            ?: return@withContext MultiSourceStreamOutcome.NotFound
        MultiSourceStreamOutcome.Success(
            ResolvedStream(
                audioUrl = best.mp3Url,
                source = StreamSource.HITMO,
                mimeType = "audio/mpeg"
            )
        )
    }

    private suspend fun fetchHitmoCandidates(query: String, limit: Int): List<HitmoCandidate> {
        val encoded = runCatching { URLEncoder.encode(query, "UTF-8") }.getOrDefault(query)
        return raceFirstNonEmpty(HITMO_HOSTS) { host ->
            runCatching {
                val req = Request.Builder()
                    .url("$host/search?q=$encoded")
                    .header("User-Agent", WEB_USER_AGENT)
                    .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                    .header("Accept-Language", "ru-RU,ru;q=0.9,en;q=0.7")
                    .header("Referer", "$host/")
                    .get()
                    .build()

                fastHttpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@runCatching emptyList<HitmoCandidate>()
                    val html = resp.body?.string().orEmpty()
                    parseHitmoHtml(html, host, limit)
                }
            }.getOrDefault(emptyList())
        }
    }

    private fun parseHitmoHtml(html: String, baseHost: String, limit: Int): List<HitmoCandidate> {
        if (html.isBlank()) return emptyList()
        val results = mutableListOf<HitmoCandidate>()
        val seenUrls = mutableSetOf<String>()

        val matches = HITMO_MUSMETA_REGEX.findAll(html)
        for (match in matches) {
            if (results.size >= limit) break
            val rawJson = (match.groupValues[1].ifEmpty { match.groupValues[2] })
                .replace("&quot;", "\"")
                .replace("&#039;", "'")
                .replace("&amp;", "&")
                .trim()
            val obj = runCatching { JSONObject(rawJson) }.getOrNull() ?: continue
            val rawUrl = obj.optString("url").trim()
            if (rawUrl.isBlank()) continue
            val fullUrl = when {
                rawUrl.startsWith("https://") -> rawUrl
                rawUrl.startsWith("http://") -> rawUrl.replaceFirst("http://", "https://")
                rawUrl.startsWith("//") -> "https:$rawUrl"
                rawUrl.startsWith("/") -> "$baseHost$rawUrl"
                else -> "$baseHost/$rawUrl"
            }
            if (!fullUrl.startsWith("https://") || !seenUrls.add(fullUrl)) continue

            val title = decodeHtmlEntities(obj.optString("title")).ifBlank { continue }
            val artist = decodeHtmlEntities(obj.optString("artist")).ifBlank { "Unknown" }
            val id = obj.optString("id").ifBlank { fullUrl.hashCode().toUInt().toString(16) }
            val rawImg = obj.optString("img").trim()
            val coverUrl = when {
                rawImg.startsWith("https://") -> rawImg
                rawImg.startsWith("//") -> "https:$rawImg"
                rawImg.startsWith("/") -> "$baseHost$rawImg"
                else -> null
            }

            // Try to extract track duration from JSON or nearby track__fulltime tag in HTML
            var durationMs = obj.optLong("duration", 0L) * 1000L
            if (durationMs <= 0L) {
                val windowEnd = (match.range.last + 1200).coerceAtMost(html.length)
                val snippet = html.substring(match.range.last, windowEnd)
                val durMatch = HITMO_DURATION_REGEX.find(snippet)
                if (durMatch != null) {
                    durationMs = parseMinutesSecondsMs(durMatch.groupValues[1])
                }
            }

            results.add(
                HitmoCandidate(
                    id = id,
                    title = title,
                    artist = artist,
                    mp3Url = fullUrl,
                    coverUrl = coverUrl,
                    durationMs = durationMs
                )
            )
        }
        return results
    }

    // -------------------------------------------------------------------------
    // 2. JioSaavn Public JSON API (Direct 320/160kbps AAC/MP4 Streams)
    // -------------------------------------------------------------------------

    private data class SaavnCandidate(
        val id: String,
        val title: String,
        val artist: String,
        val album: String,
        val durationMs: Long,
        val coverUrl: String?,
        val streamUrl: String
    )

    suspend fun searchSaavnTracks(query: String, limit: Int = 8): List<Track> = withContext(Dispatchers.IO) {
        fetchSaavnCandidates(query, limit, AudioQuality.HIGH).map { c ->
            val trackId = "sv_${c.id}"
            synchronized(preResolvedUrls) {
                preResolvedUrls.put(
                    trackId,
                    ResolvedStream(
                        audioUrl = c.streamUrl,
                        source = StreamSource.SAAVN,
                        mimeType = "audio/mp4"
                    )
                )
            }
            Track(
                id = trackId,
                title = c.title,
                artist = c.artist,
                album = c.album,
                durationMs = c.durationMs,
                coverUrl = c.coverUrl,
                source = "SAAVN"
            )
        }
    }

    suspend fun resolveSaavnStream(
        artist: String,
        title: String,
        targetDurationMs: Long,
        quality: AudioQuality
    ): MultiSourceStreamOutcome = withContext(Dispatchers.IO) {
        val cleanTitle = InnerTubeClient.cleanTrackTitle(title)
        val cleanArtist = InnerTubeClient.cleanArtistName(artist)
        val candidates = fetchSaavnCandidates("$cleanArtist $cleanTitle".trim(), 8, quality)
        if (candidates.isEmpty()) return@withContext MultiSourceStreamOutcome.NotFound

        val ranked = candidates.map { c ->
            c to scoreCandidate(
                candTitle = c.title,
                candArtist = c.artist,
                candDurationMs = c.durationMs,
                targetTitle = title,
                cleanTitle = cleanTitle,
                cleanArtist = cleanArtist,
                targetDurationMs = targetDurationMs
            )
        }.sortedByDescending { it.second }

        val best = ranked.firstOrNull { it.second >= 65 }?.first
            ?: return@withContext MultiSourceStreamOutcome.NotFound
        MultiSourceStreamOutcome.Success(
            ResolvedStream(
                audioUrl = best.streamUrl,
                source = StreamSource.SAAVN,
                mimeType = "audio/mp4"
            )
        )
    }

    private suspend fun fetchSaavnCandidates(
        query: String,
        limit: Int,
        quality: AudioQuality
    ): List<SaavnCandidate> {
        return raceFirstNonEmpty(SAAVN_HOSTS) { host ->
            runCatching {
                val url = "$host/api/search/songs".toHttpUrl().newBuilder()
                    .addQueryParameter("query", query)
                    .addQueryParameter("limit", limit.toString())
                    .build()
                val req = Request.Builder()
                    .url(url)
                    .header("User-Agent", WEB_USER_AGENT)
                    .header("Accept", "application/json")
                    .get()
                    .build()
                fastHttpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@runCatching emptyList<SaavnCandidate>()
                    val root = JSONObject(resp.body?.string().orEmpty())
                    val results = root.optJSONObject("data")?.optJSONArray("results") ?: JSONArray()
                    val preferredQualities = when (quality) {
                        AudioQuality.HIGH -> listOf("320kbps", "160kbps", "96kbps")
                        AudioQuality.BALANCED -> listOf("160kbps", "320kbps", "96kbps")
                        AudioQuality.DATA_SAVER -> listOf("96kbps", "160kbps", "48kbps")
                    }
                    buildList {
                        for (i in 0 until results.length()) {
                            val item = results.optJSONObject(i) ?: continue
                            val id = item.optString("id").takeIf { it.isNotBlank() } ?: continue
                            val title = decodeHtmlEntities(item.optString("name")).takeIf { it.isNotBlank() } ?: continue
                            val durationSec = item.optLong("duration", 0L)
                            if (durationSec < 30L) continue

                            val primaryArtists = item.optJSONObject("artists")?.optJSONArray("primary")
                            val artist = buildString {
                                if (primaryArtists != null) {
                                    for (j in 0 until primaryArtists.length()) {
                                        val name = primaryArtists.optJSONObject(j)?.optString("name")
                                        if (!name.isNullOrBlank()) {
                                            if (isNotEmpty()) append(", ")
                                            append(decodeHtmlEntities(name))
                                        }
                                    }
                                }
                            }.ifBlank { "Saavn" }

                            val album = decodeHtmlEntities(item.optJSONObject("album")?.optString("name").orEmpty())
                            val images = item.optJSONArray("image")
                            val coverUrl = images?.optJSONObject(images.length() - 1)?.optString("url")
                                ?.takeIf { it.startsWith("https://") }

                            val downloads = item.optJSONArray("downloadUrl") ?: continue
                            val urlByQuality = mutableMapOf<String, String>()
                            var anyUrl: String? = null
                            for (k in 0 until downloads.length()) {
                                val dl = downloads.optJSONObject(k) ?: continue
                                val q = dl.optString("quality")
                                val u = dl.optString("url").takeIf { it.startsWith("https://") } ?: continue
                                urlByQuality[q] = u
                                anyUrl = u
                            }
                            val chosenUrl = preferredQualities.firstNotNullOfOrNull { urlByQuality[it] } ?: anyUrl ?: continue

                            add(
                                SaavnCandidate(
                                    id = id,
                                    title = title,
                                    artist = artist,
                                    album = album,
                                    durationMs = durationSec * 1000L,
                                    coverUrl = coverUrl,
                                    streamUrl = chosenUrl
                                )
                            )
                        }
                    }
                }
            }.getOrDefault(emptyList())
        }
    }

    // -------------------------------------------------------------------------
    // 3. SoundCloud (api-v2.soundcloud.com)
    // -------------------------------------------------------------------------

    suspend fun searchSoundCloudTracks(query: String, limit: Int = 12): List<Track> = withContext(Dispatchers.IO) {
        val clientId = getOrFetchSoundCloudClientId() ?: return@withContext emptyList()
        runCatching {
            val url = "https://api-v2.soundcloud.com/search/tracks".toHttpUrl().newBuilder()
                .addQueryParameter("q", query)
                .addQueryParameter("client_id", clientId)
                .addQueryParameter("limit", limit.toString())
                .build()
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", WEB_USER_AGENT)
                .header("Accept", "application/json")
                .get()
                .build()

            fastHttpClient.newCall(req).execute().use { response ->
                if (!response.isSuccessful) {
                    if (response.code == 401 || response.code == 403) {
                        cachedSoundCloudClientId = null
                    }
                    return@runCatching emptyList()
                }
                val root = JSONObject(response.body?.string().orEmpty())
                val collection = root.optJSONArray("collection") ?: JSONArray()
                buildList {
                    for (i in 0 until collection.length()) {
                        val item = collection.optJSONObject(i) ?: continue
                        parseSoundCloudTrack(item)?.let { add(it) }
                    }
                }
            }
        }.getOrDefault(emptyList())
    }

    suspend fun resolveSoundCloudById(
        scTrackId: String,
        progressiveOnly: Boolean = false
    ): MultiSourceStreamOutcome = withContext(Dispatchers.IO) {
        val clientId = getOrFetchSoundCloudClientId() ?: return@withContext MultiSourceStreamOutcome.NotFound
        runCatching {
            val url = "https://api-v2.soundcloud.com/tracks/$scTrackId".toHttpUrl().newBuilder()
                .addQueryParameter("client_id", clientId)
                .build()
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", WEB_USER_AGENT)
                .get()
                .build()
            fastHttpClient.newCall(req).execute().use { response ->
                if (response.code == 451) {
                    return@withContext MultiSourceStreamOutcome.GeoBlocked(451, "Ограничение SoundCloud в вашем регионе (HTTP 451)")
                }
                if (!response.isSuccessful) return@withContext MultiSourceStreamOutcome.NotFound
                val obj = JSONObject(response.body?.string().orEmpty())
                resolveSoundCloudTranscoding(obj, clientId, progressiveOnly)
            }
        }.getOrDefault(MultiSourceStreamOutcome.NotFound)
    }

    suspend fun resolveSoundCloudStream(
        artist: String,
        title: String,
        targetDurationMs: Long,
        progressiveOnly: Boolean = false
    ): MultiSourceStreamOutcome = withContext(Dispatchers.IO) {
        val clientId = getOrFetchSoundCloudClientId() ?: return@withContext MultiSourceStreamOutcome.NotFound
        val cleanTitle = InnerTubeClient.cleanTrackTitle(title)
        val cleanArtist = InnerTubeClient.cleanArtistName(artist)
        val query = "$cleanArtist $cleanTitle".trim()

        var sawGeoBlock = false
        val candidatesJson = runCatching {
            val url = "https://api-v2.soundcloud.com/search/tracks".toHttpUrl().newBuilder()
                .addQueryParameter("q", query)
                .addQueryParameter("client_id", clientId)
                .addQueryParameter("limit", "10")
                .build()
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", WEB_USER_AGENT)
                .get()
                .build()
            fastHttpClient.newCall(req).execute().use { response ->
                if (response.code == 451) {
                    sawGeoBlock = true
                    return@runCatching emptyList<JSONObject>()
                }
                if (!response.isSuccessful) return@runCatching emptyList<JSONObject>()
                val arr = JSONObject(response.body?.string().orEmpty()).optJSONArray("collection") ?: JSONArray()
                buildList {
                    for (i in 0 until arr.length()) {
                        arr.optJSONObject(i)?.let { add(it) }
                    }
                }
            }
        }.getOrDefault(emptyList())

        if (sawGeoBlock) {
            return@withContext MultiSourceStreamOutcome.GeoBlocked(451, "SoundCloud ограничил доступ в вашем регионе (HTTP 451)")
        }
        if (candidatesJson.isEmpty()) return@withContext MultiSourceStreamOutcome.NotFound

        val ranked = candidatesJson.mapNotNull { obj ->
            val policy = obj.optString("policy", "ALLOW")
            if (policy.equals("BLOCK", ignoreCase = true)) {
                sawGeoBlock = true
                return@mapNotNull null
            }
            if (policy.equals("SNIP", ignoreCase = true)) return@mapNotNull null
            val duration = obj.optLong("duration", 0L)
            if (duration < 35_000L) return@mapNotNull null

            val candTitle = obj.optString("title")
            val candArtist = obj.optJSONObject("user")?.optString("username").orEmpty()
            val score = scoreCandidate(
                candTitle = candTitle,
                candArtist = candArtist,
                candDurationMs = duration,
                targetTitle = title,
                cleanTitle = cleanTitle,
                cleanArtist = cleanArtist,
                targetDurationMs = targetDurationMs
            )
            obj to score
        }.sortedByDescending { it.second }

        for ((candidate, score) in ranked.take(3)) {
            if (score < 45) continue
            when (val outcome = resolveSoundCloudTranscoding(candidate, clientId, progressiveOnly)) {
                is MultiSourceStreamOutcome.Success -> return@withContext outcome
                is MultiSourceStreamOutcome.GeoBlocked -> sawGeoBlock = true
                MultiSourceStreamOutcome.NotFound -> Unit
            }
        }

        if (sawGeoBlock) {
            MultiSourceStreamOutcome.GeoBlocked(451, "Трек заблокирован правообладателем на SoundCloud в вашем регионе")
        } else {
            MultiSourceStreamOutcome.NotFound
        }
    }

    private fun resolveSoundCloudTranscoding(
        trackObj: JSONObject,
        clientId: String,
        progressiveOnly: Boolean
    ): MultiSourceStreamOutcome {
        val policy = trackObj.optString("policy", "ALLOW")
        if (policy.equals("BLOCK", ignoreCase = true)) {
            return MultiSourceStreamOutcome.GeoBlocked(451, "Трек заблокирован на SoundCloud в вашем регионе")
        }
        val transcodings = trackObj.optJSONObject("media")?.optJSONArray("transcodings")
            ?: return MultiSourceStreamOutcome.NotFound

        val ordered = buildList {
            for (i in 0 until transcodings.length()) {
                val t = transcodings.optJSONObject(i) ?: continue
                val url = t.optString("url").takeIf { it.startsWith("https://") } ?: continue
                val protocol = t.optJSONObject("format")?.optString("protocol").orEmpty()
                val mime = t.optJSONObject("format")?.optString("mime_type").orEmpty()
                val isProgressive = protocol.equals("progressive", ignoreCase = true)
                val isHls = protocol.equals("hls", ignoreCase = true)
                if (isProgressive || (!progressiveOnly && isHls)) {
                    val normalizedMime = if (isHls) "application/x-mpegURL" else mime
                    add(Triple(url, isProgressive, normalizedMime))
                }
            }
        }.sortedByDescending { it.second }

        for ((transcodingUrl, _, mime) in ordered) {
            val streamOutcome = runCatching {
                val resolvedReqUrl = transcodingUrl.toHttpUrl().newBuilder()
                    .addQueryParameter("client_id", clientId)
                    .build()
                val req = Request.Builder()
                    .url(resolvedReqUrl)
                    .header("User-Agent", WEB_USER_AGENT)
                    .get()
                    .build()
                fastHttpClient.newCall(req).execute().use { resp ->
                    if (resp.code == 451) {
                        return@runCatching MultiSourceStreamOutcome.GeoBlocked(451, "Региональное ограничение SoundCloud (HTTP 451)")
                    }
                    if (!resp.isSuccessful) return@runCatching MultiSourceStreamOutcome.NotFound
                    val finalUrl = JSONObject(resp.body?.string().orEmpty())
                        .optString("url")
                        .takeIf { it.startsWith("https://") }
                        ?: return@runCatching MultiSourceStreamOutcome.NotFound
                    MultiSourceStreamOutcome.Success(
                        ResolvedStream(
                            audioUrl = finalUrl,
                            source = StreamSource.SOUNDCLOUD,
                            mimeType = mime.ifBlank { "audio/mpeg" }
                        )
                    )
                }
            }.getOrDefault(MultiSourceStreamOutcome.NotFound)

            if (streamOutcome is MultiSourceStreamOutcome.Success || streamOutcome is MultiSourceStreamOutcome.GeoBlocked) {
                return streamOutcome
            }
        }
        return MultiSourceStreamOutcome.NotFound
    }

    private fun parseSoundCloudTrack(obj: JSONObject): Track? {
        val id = obj.optLong("id", 0L).takeIf { it > 0L } ?: return null
        val policy = obj.optString("policy", "ALLOW")
        if (policy.equals("SNIP", ignoreCase = true) || policy.equals("BLOCK", ignoreCase = true)) return null
        val title = obj.optString("title").takeIf { it.isNotBlank() } ?: return null
        val duration = obj.optLong("duration", 0L)
        if (duration < 30_000L) return null
        val artist = obj.optJSONObject("user")?.optString("username")?.ifBlank { "SoundCloud" } ?: "SoundCloud"
        val rawArtwork = obj.optString("artwork_url").takeIf { it.startsWith("https://") }
            ?: obj.optJSONObject("user")?.optString("avatar_url")?.takeIf { it.startsWith("https://") }
        val highResCover = rawArtwork?.replace("-large.", "-t500x500.")

        return Track(
            id = "sc_$id",
            title = title,
            artist = artist,
            album = obj.optString("genre", "SoundCloud"),
            durationMs = duration,
            coverUrl = highResCover,
            source = "SOUNDCLOUD"
        )
    }

    private suspend fun getOrFetchSoundCloudClientId(): String? {
        val now = System.currentTimeMillis()
        val existing = cachedSoundCloudClientId
        if (!existing.isNullOrBlank() && now - soundCloudClientIdFetchedAt < 4 * 60 * 60 * 1000L) {
            return existing
        }
        if (now < soundCloudClientIdNegativeUntil) return null

        var shouldFetch = false
        val deferred = synchronized(soundCloudIdLock) {
            val active = inFlightSoundCloudId
            if (active != null && active.isActive) {
                active
            } else {
                shouldFetch = true
                CompletableDeferred<String?>().also { inFlightSoundCloudId = it }
            }
        }
        if (!shouldFetch) {
            return runCatching { deferred.await() }.getOrNull()
        }

        val found = try {
            runCatching {
                val homeReq = Request.Builder()
                    .url("https://soundcloud.com/")
                    .header("User-Agent", DESKTOP_USER_AGENT)
                    .header("Accept", "text/html,application/xhtml+xml")
                    .header("Accept-Language", "en-US,en;q=0.9")
                    .get()
                    .build()
                val html = fastHttpClient.newCall(homeReq).execute().use { resp ->
                    if (!resp.isSuccessful) return@runCatching null
                    resp.body?.string().orEmpty()
                }
                val scriptUrls = SC_SCRIPT_REGEX.findAll(html).map { it.groupValues[1] }.toList().asReversed().take(5)
                if (scriptUrls.isEmpty()) return@runCatching null

                coroutineScope {
                    val winner = CompletableDeferred<String?>()
                    val jobs = scriptUrls.map { scriptUrl ->
                        launch(Dispatchers.IO) {
                            val js = runCatching {
                                val jsReq = Request.Builder()
                                    .url(scriptUrl)
                                    .header("User-Agent", DESKTOP_USER_AGENT)
                                    .get()
                                    .build()
                                fastHttpClient.newCall(jsReq).execute().use { resp ->
                                    if (!resp.isSuccessful) "" else resp.body?.string().orEmpty()
                                }
                            }.getOrDefault("")
                            val cid = SC_CLIENT_ID_REGEX.find(js)?.groupValues?.getOrNull(1)
                            if (!cid.isNullOrBlank() && cid.length >= 20) {
                                winner.complete(cid)
                            }
                        }
                    }
                    launch {
                        jobs.forEach { it.join() }
                        if (!winner.isCompleted) winner.complete(null)
                    }
                    val cid = winner.await()
                    coroutineContext.cancelChildren()
                    cid
                }
            }.getOrNull()
        } finally {
            synchronized(soundCloudIdLock) {
                inFlightSoundCloudId = null
            }
        }

        val doneAt = System.currentTimeMillis()
        if (!found.isNullOrBlank()) {
            cachedSoundCloudClientId = found
            soundCloudClientIdFetchedAt = doneAt
            soundCloudClientIdNegativeUntil = 0L
        } else {
            soundCloudClientIdNegativeUntil = doneAt + 180_000L
        }
        deferred.complete(found)
        return found
    }

    // -------------------------------------------------------------------------
    // 4. Piped Multi-Instance Parallel API (YouTube Music Relay / Geo-Bypass)
    // -------------------------------------------------------------------------

    suspend fun searchPipedTracks(query: String, limit: Int = 15): List<Track> = withContext(Dispatchers.IO) {
        raceFirstNonEmpty(PIPED_INSTANCES) { instance ->
            runCatching {
                val url = "$instance/search".toHttpUrl().newBuilder()
                    .addQueryParameter("q", query)
                    .addQueryParameter("filter", "music_songs")
                    .build()
                val req = Request.Builder()
                    .url(url)
                    .header("User-Agent", WEB_USER_AGENT)
                    .get()
                    .build()
                fastHttpClient.newCall(req).execute().use { response ->
                    if (!response.isSuccessful) return@runCatching emptyList<Track>()
                    val items = JSONObject(response.body?.string().orEmpty()).optJSONArray("items") ?: JSONArray()
                    buildList {
                        for (i in 0 until items.length().coerceAtMost(limit)) {
                            val obj = items.optJSONObject(i) ?: continue
                            val rawUrl = obj.optString("url")
                            val videoId = rawUrl.substringAfter("v=", "").substringBefore("&")
                                .takeIf { it.isNotBlank() } ?: continue
                            val title = obj.optString("title").takeIf { it.isNotBlank() } ?: continue
                            val artist = obj.optString("uploaderName").ifBlank { "YouTube Music" }
                            val durationSec = obj.optLong("duration", 0L).coerceAtLeast(0L)
                            val thumb = obj.optString("thumbnail").takeIf { it.startsWith("https://") }
                                ?: "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"
                            add(
                                Track(
                                    id = "yt_$videoId",
                                    youtubeVideoId = videoId,
                                    title = title,
                                    artist = artist,
                                    durationMs = durationSec * 1000L,
                                    coverUrl = thumb,
                                    source = "PIPED"
                                )
                            )
                        }
                    }
                }
            }.getOrDefault(emptyList())
        }
    }

    suspend fun resolvePipedStream(
        videoId: String?,
        artist: String,
        title: String,
        targetDurationMs: Long,
        quality: AudioQuality
    ): MultiSourceStreamOutcome = withContext(Dispatchers.IO) {
        val targetVideoId = videoId ?: run {
            val cleanQuery = "${InnerTubeClient.cleanArtistName(artist)} ${InnerTubeClient.cleanTrackTitle(title)}".trim()
            val candidates = searchPipedTracks(cleanQuery, 8)
            candidates.minByOrNull { c ->
                if (targetDurationMs > 0L && c.durationMs > 0L) abs(c.durationMs - targetDurationMs) else 0L
            }?.youtubeVideoId
        } ?: return@withContext MultiSourceStreamOutcome.NotFound

        val targetBps = quality.targetBitrateKbps * 1000
        raceStreamInstances(PIPED_INSTANCES) { instance ->
            runCatching {
                val req = Request.Builder()
                    .url("$instance/streams/$targetVideoId")
                    .header("User-Agent", WEB_USER_AGENT)
                    .get()
                    .build()
                fastHttpClient.newCall(req).execute().use { resp ->
                    val bodyStr = resp.body?.string().orEmpty()
                    if (resp.code == 451 || isGeoBlockText(bodyStr)) {
                        return@runCatching MultiSourceStreamOutcome.GeoBlocked(
                            httpCode = if (resp.code == 451) 451 else resp.code,
                            reason = "Поток ограничен по региону на источнике Piped"
                        )
                    }
                    if (!resp.isSuccessful) return@runCatching MultiSourceStreamOutcome.NotFound
                    val root = JSONObject(bodyStr)
                    val audioStreams = root.optJSONArray("audioStreams") ?: return@runCatching MultiSourceStreamOutcome.NotFound

                    var bestUrl: String? = null
                    var bestMime: String? = null
                    var bestScore = Int.MIN_VALUE

                    for (i in 0 until audioStreams.length()) {
                        val s = audioStreams.optJSONObject(i) ?: continue
                        val streamUrl = s.optString("url").takeIf { it.startsWith("https://") } ?: continue
                        val mime = s.optString("mimeType")
                        val bitrate = s.optInt("bitrate", 128_000)
                        val codecBonus = when {
                            mime.contains("mp4a") || mime.contains("m4a") -> 25
                            mime.contains("opus") || mime.contains("webm") -> 20
                            else -> 5
                        }
                        val score = 100 + codecBonus - abs(bitrate - targetBps) / 10_000
                        if (score > bestScore) {
                            bestScore = score
                            bestUrl = streamUrl
                            bestMime = mime.substringBefore(";")
                        }
                    }

                    val finalUrl = bestUrl ?: return@runCatching MultiSourceStreamOutcome.NotFound
                    if (!verifyPlayableAudioUrl(finalUrl)) {
                        return@runCatching MultiSourceStreamOutcome.NotFound
                    }
                    MultiSourceStreamOutcome.Success(
                        ResolvedStream(
                            audioUrl = finalUrl,
                            source = StreamSource.PIPED,
                            youtubeVideoId = targetVideoId,
                            mimeType = bestMime
                        )
                    )
                }
            }.getOrDefault(MultiSourceStreamOutcome.NotFound)
        }
    }

    // -------------------------------------------------------------------------
    // 5. Invidious Public API Parallel Race (YouTube Adaptive Audio Relay)
    // -------------------------------------------------------------------------

    suspend fun resolveInvidiousStream(
        videoId: String,
        quality: AudioQuality
    ): MultiSourceStreamOutcome = withContext(Dispatchers.IO) {
        val targetBps = quality.targetBitrateKbps * 1000
        raceStreamInstances(INVIDIOUS_INSTANCES) { instance ->
            runCatching {
                val req = Request.Builder()
                    .url("$instance/api/v1/videos/$videoId?fields=adaptiveFormats,error")
                    .header("User-Agent", WEB_USER_AGENT)
                    .get()
                    .build()
                fastHttpClient.newCall(req).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (resp.code == 451 || isGeoBlockText(body)) {
                        return@runCatching MultiSourceStreamOutcome.GeoBlocked(
                            httpCode = if (resp.code == 451) 451 else resp.code,
                            reason = "Региональное ограничение на Invidious"
                        )
                    }
                    if (!resp.isSuccessful) return@runCatching MultiSourceStreamOutcome.NotFound
                    val formats = JSONObject(body).optJSONArray("adaptiveFormats")
                        ?: return@runCatching MultiSourceStreamOutcome.NotFound

                    var bestUrl: String? = null
                    var bestMime: String? = null
                    var bestScore = Int.MIN_VALUE

                    for (i in 0 until formats.length()) {
                        val f = formats.optJSONObject(i) ?: continue
                        val type = f.optString("type")
                        if (!type.startsWith("audio/")) continue
                        val url = f.optString("url").takeIf { it.startsWith("https://") } ?: continue
                        val bitrate = f.optString("bitrate").toIntOrNull() ?: 128_000
                        val score = 100 - abs(bitrate - targetBps) / 10_000
                        if (score > bestScore) {
                            bestScore = score
                            bestUrl = url
                            bestMime = type.substringBefore(";")
                        }
                    }

                    val finalUrl = bestUrl ?: return@runCatching MultiSourceStreamOutcome.NotFound
                    if (!verifyPlayableAudioUrl(finalUrl)) {
                        return@runCatching MultiSourceStreamOutcome.NotFound
                    }
                    MultiSourceStreamOutcome.Success(
                        ResolvedStream(
                            audioUrl = finalUrl,
                            source = StreamSource.INVIDIOUS,
                            youtubeVideoId = videoId,
                            mimeType = bestMime
                        )
                    )
                }
            }.getOrDefault(MultiSourceStreamOutcome.NotFound)
        }
    }

    // -------------------------------------------------------------------------
    // 6. Audius Open Music Network (Full-Length Global HTTPS Streams)
    // -------------------------------------------------------------------------

    suspend fun searchAudiusTracks(query: String, limit: Int = 8): List<Track> = withContext(Dispatchers.IO) {
        runCatching {
            val url = "$AUDIUS_HOST/v1/tracks/search".toHttpUrl().newBuilder()
                .addQueryParameter("query", query)
                .addQueryParameter("app_name", "qwsturs_music")
                .build()
            val req = Request.Builder()
                .url(url)
                .header("Accept", "application/json")
                .get()
                .build()
            fastHttpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching emptyList()
                val arr = JSONObject(resp.body?.string().orEmpty()).optJSONArray("data") ?: JSONArray()
                buildList {
                    for (i in 0 until arr.length().coerceAtMost(limit)) {
                        val item = arr.optJSONObject(i) ?: continue
                        if (!item.optBoolean("is_streamable", true)) continue
                        val id = item.optString("id").takeIf { it.isNotBlank() } ?: continue
                        val title = item.optString("title").takeIf { it.isNotBlank() } ?: continue
                        val artist = item.optJSONObject("user")?.optString("name")?.ifBlank { "Audius" } ?: "Audius"
                        val durationSec = item.optLong("duration", 0L).coerceAtLeast(0L)
                        if (durationSec < 30L) continue
                        val artwork = item.optJSONObject("artwork")
                        val cover = artwork?.optString("480x480")?.takeIf { it.startsWith("https://") }
                            ?: artwork?.optString("150x150")?.takeIf { it.startsWith("https://") }

                        add(
                            Track(
                                id = "au_$id",
                                title = title,
                                artist = artist,
                                album = item.optString("genre", "Audius"),
                                durationMs = durationSec * 1000L,
                                coverUrl = cover,
                                source = "AUDIUS"
                            )
                        )
                    }
                }
            }
        }.getOrDefault(emptyList())
    }

    suspend fun resolveAudiusById(audiusId: String): MultiSourceStreamOutcome = withContext(Dispatchers.IO) {
        val streamUrl = "$AUDIUS_HOST/v1/tracks/$audiusId/stream?app_name=qwsturs_music"
        runCatching {
            val probe = Request.Builder()
                .url(streamUrl)
                .header("User-Agent", WEB_USER_AGENT)
                .header("Range", "bytes=0-1")
                .get()
                .build()
            fastHttpClient.newCall(probe).execute().use { resp ->
                if (resp.code == 451) {
                    return@withContext MultiSourceStreamOutcome.GeoBlocked(451, "Региональное ограничение Audius (HTTP 451)")
                }
                if (resp.isSuccessful || resp.code == 206 || resp.code in 300..399) {
                    MultiSourceStreamOutcome.Success(
                        ResolvedStream(
                            audioUrl = streamUrl,
                            source = StreamSource.AUDIUS,
                            mimeType = "audio/mpeg"
                        )
                    )
                } else {
                    MultiSourceStreamOutcome.NotFound
                }
            }
        }.getOrDefault(MultiSourceStreamOutcome.NotFound)
    }

    suspend fun resolveAudiusStream(
        artist: String,
        title: String,
        targetDurationMs: Long
    ): MultiSourceStreamOutcome = withContext(Dispatchers.IO) {
        val cleanTitle = InnerTubeClient.cleanTrackTitle(title)
        val cleanArtist = InnerTubeClient.cleanArtistName(artist)
        val candidates = searchAudiusTracks("$cleanArtist $cleanTitle".trim(), limit = 6)
        if (candidates.isEmpty()) return@withContext MultiSourceStreamOutcome.NotFound

        val best = candidates.map { c ->
            c to scoreCandidate(
                candTitle = c.title,
                candArtist = c.artist,
                candDurationMs = c.durationMs,
                targetTitle = title,
                cleanTitle = cleanTitle,
                cleanArtist = cleanArtist,
                targetDurationMs = targetDurationMs
            )
        }.maxByOrNull { it.second }

        if (best == null || best.second < 95) return@withContext MultiSourceStreamOutcome.NotFound
        val audiusId = best.first.id.removePrefix("au_")
        resolveAudiusById(audiusId)
    }

    // -------------------------------------------------------------------------
    // Helpers: Parallel Racing, Candidate Scoring, Playability Probe
    // -------------------------------------------------------------------------

    private suspend fun <T> raceFirstNonEmpty(
        items: List<String>,
        block: suspend (String) -> List<T>
    ): List<T> = coroutineScope {
        val winner = CompletableDeferred<List<T>>()
        val jobs = items.map { item ->
            launch {
                val result = block(item)
                if (result.isNotEmpty()) {
                    winner.complete(result)
                }
            }
        }
        launch {
            jobs.forEach { it.join() }
            if (!winner.isCompleted) winner.complete(emptyList())
        }
        val out = winner.await()
        coroutineContext.cancelChildren()
        out
    }

    private suspend fun raceStreamInstances(
        instances: List<String>,
        block: suspend (String) -> MultiSourceStreamOutcome
    ): MultiSourceStreamOutcome = coroutineScope {
        val winner = CompletableDeferred<MultiSourceStreamOutcome>()
        var lastGeo: MultiSourceStreamOutcome.GeoBlocked? = null
        val jobs = instances.map { instance ->
            launch {
                val res = block(instance)
                when (res) {
                    is MultiSourceStreamOutcome.Success -> winner.complete(res)
                    is MultiSourceStreamOutcome.GeoBlocked -> lastGeo = res
                    MultiSourceStreamOutcome.NotFound -> Unit
                }
            }
        }
        launch {
            jobs.forEach { it.join() }
            if (!winner.isCompleted) {
                winner.complete(lastGeo ?: MultiSourceStreamOutcome.NotFound)
            }
        }
        val result = winner.await()
        coroutineContext.cancelChildren()
        result
    }

    private fun verifyPlayableAudioUrl(url: String): Boolean = runCatching {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", WEB_USER_AGENT)
            .header("Accept", "*/*")
            .header("Range", "bytes=0-1")
            .get()
            .build()
        fastHttpClient.newCall(req).execute().use { resp ->
            if (resp.code !in 200..299 && resp.code != 206) return@runCatching false
            val ct = resp.header("Content-Type")?.lowercase().orEmpty()
            !ct.contains("text/html") && !ct.contains("application/json")
        }
    }.getOrDefault(false)

    internal fun scoreCandidate(
        candTitle: String,
        candArtist: String,
        candDurationMs: Long,
        targetTitle: String,
        cleanTitle: String,
        cleanArtist: String,
        targetDurationMs: Long
    ): Int = Companion.scoreCandidate(
        candTitle = candTitle,
        candArtist = candArtist,
        candDurationMs = candDurationMs,
        targetTitle = targetTitle,
        cleanTitle = cleanTitle,
        cleanArtist = cleanArtist,
        targetDurationMs = targetDurationMs
    )

    private fun parseMinutesSecondsMs(text: String): Long {
        val parts = text.trim().split(":").mapNotNull { it.toLongOrNull() }
        return when (parts.size) {
            2 -> (parts[0] * 60L + parts[1]) * 1000L
            3 -> (parts[0] * 3600L + parts[1] * 60L + parts[2]) * 1000L
            else -> 0L
        }
    }

    private fun decodeHtmlEntities(input: String): String {
        return input
            .replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&#039;", "'")
            .replace("&#39;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .trim()
    }

    companion object {
        const val WEB_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/134.0.0.0 Mobile Safari/537.36"
        private const val DESKTOP_USER_AGENT =
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/135.0.0.0 Safari/537.36"

        private const val AUDIUS_HOST = "https://discoveryprovider.audius.co"

        private val HITMO_HOSTS = listOf(
            "https://rus.hitmotop.com",
            "https://eu.hitmotop.com"
        )

        private val SAAVN_HOSTS = listOf(
            "https://saavn.sumit.co",
            "https://jiosaavn-api-privatecvc2.vercel.app"
        )

        private val PIPED_INSTANCES = listOf(
            "https://pipedapi.kavin.rocks",
            "https://pipedapi.leptons.xyz",
            "https://pipedapi.adminforge.de",
            "https://api.piped.yt",
            "https://pipedapi.ducks.party",
            "https://api.piped.private.coffee"
        )

        private val INVIDIOUS_INSTANCES = listOf(
            "https://inv.nadeko.net",
            "https://invidious.nerdvpn.de",
            "https://invidious.tiekoetter.com"
        )

        private val HITMO_MUSMETA_REGEX =
            Regex("""data-musmeta=(?:'([^']+)'|"([^"]+)")""", RegexOption.IGNORE_CASE)
        private val HITMO_DURATION_REGEX =
            Regex("""track__fulltime[^>]*>\s*(\d{1,2}:\d{2})\s*<""", RegexOption.IGNORE_CASE)
        private val TOKEN_SPLIT_REGEX = Regex("""[\s\-_,./()\[\]&+]+""")

        private val SC_SCRIPT_REGEX = Regex("""src="(https://a-v2\.sndcdn\.com/assets/[^"]+\.js)"""")
        private val SC_CLIENT_ID_REGEX = Regex("""client_id\s*:\s*"([a-zA-Z0-9_-]{20,40})"""")

        fun isGeoBlockText(text: String): Boolean {
            val lower = text.lowercase()
            return lower.contains("451") ||
                lower.contains("not available in your country") ||
                lower.contains("not made this video available in your country") ||
                lower.contains("geo") && lower.contains("block") ||
                lower.contains("region") && lower.contains("restrict") ||
                lower.contains("недоступно в вашей стране") ||
                lower.contains("недоступен в вашей стране") ||
                lower.contains("ограничено в вашем регионе")
        }

        fun scoreCandidate(
            candTitle: String,
            candArtist: String,
            candDurationMs: Long,
            targetTitle: String,
            cleanTitle: String,
            cleanArtist: String,
            targetDurationMs: Long
        ): Int {
            val originalLower = targetTitle.lowercase()
            val cTitle = candTitle.lowercase()
            val cArtist = candArtist.lowercase()
            val tTitle = cleanTitle.lowercase()
            val tArtist = cleanArtist.lowercase()

            val isKnownArtist = tArtist.isNotBlank() &&
                !tArtist.contains("неизвестный исполнитель") &&
                !tArtist.contains("unknown")
            if (isKnownArtist) {
                val trTargetArtist = transliterateCyrillic(tArtist)
                val trCandCombined = transliterateCyrillic("$cArtist $cTitle")
                val artistTokens = trTargetArtist.split(TOKEN_SPLIT_REGEX).filter { it.length >= 2 }
                val matchedArtistTokens = artistTokens.count { trCandCombined.contains(it) }
                val directMatch = cArtist.contains(tArtist) ||
                    tArtist.contains(cArtist) ||
                    cTitle.contains(tArtist) ||
                    (trTargetArtist.length >= 2 && trCandCombined.contains(trTargetArtist))
                if (!directMatch && matchedArtistTokens == 0) {
                    return -500
                }
            }

            var score = 100
            val badKeywords = listOf("cover", "кавер", "karaoke", "караоке", "8d", "slowed", "nightcore", "sped up", "reverb", "минус", "minus", "ringtone", "рингтон")
            badKeywords.forEach { kw ->
                if (cTitle.contains(kw) && !originalLower.contains(kw)) score -= 50
            }
            if (Regex("\\b(?:clean|censored|radio\\s*edit)\\b|без\\s+мата|цензур").containsMatchIn(cTitle) &&
                !Regex("\\b(?:clean|censored)\\b|без\\s+мата|цензур").containsMatchIn(originalLower)) {
                score -= 40
            }
            if (Regex("\\b(?:explicit|uncensored)\\b|без\\s+цензуры|оригинал").containsMatchIn(cTitle)) {
                score += 18
            }

            if (targetDurationMs > 0L && candDurationMs > 0L) {
                val diff = abs(candDurationMs - targetDurationMs)
                score += when {
                    diff <= 5_000L -> 65
                    diff <= 12_000L -> 25
                    diff <= 25_000L -> -15
                    else -> -75
                }
            }

            val trCandTitle = transliterateCyrillic(cTitle)
            val titleTokens = transliterateCyrillic(tTitle).split(TOKEN_SPLIT_REGEX).filter { it.length >= 2 }
            if (titleTokens.isNotEmpty()) {
                val matched = titleTokens.count { trCandTitle.contains(it) }
                score += (matched * 35) / titleTokens.size
                if (matched == 0) score -= 45
            }
            val artistTokens = transliterateCyrillic(tArtist).split(TOKEN_SPLIT_REGEX).filter { it.length >= 2 }
            if (artistTokens.isNotEmpty()) {
                val trCandCombined = transliterateCyrillic("$cArtist $cTitle")
                val matched = artistTokens.count { trCandCombined.contains(it) }
                score += (matched * 30) / artistTokens.size
            }

            return score
        }

        private fun transliterateCyrillic(text: String): String {
            val sb = StringBuilder(text.length * 2)
            for (ch in text.lowercase()) {
                sb.append(
                    when (ch) {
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
