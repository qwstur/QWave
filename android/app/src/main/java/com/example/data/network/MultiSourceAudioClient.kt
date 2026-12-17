package com.example.data.network

import android.util.LruCache
import com.example.data.model.AudioQuality
import com.example.data.model.ResolvedStream
import com.example.data.model.StreamSource
import com.example.data.model.Track
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.URLEncoder
import java.security.MessageDigest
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
 * - SoundCloud (public v2 API with dynamic client_id discovery, progressive MP3 & HLS fMP4/MP3)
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

    // Probe client with enough headroom for 1MB + tail PoToken verification
    private val probeHttpClient: OkHttpClient = httpClient.newBuilder()
        .connectTimeout(2000, TimeUnit.MILLISECONDS)
        .readTimeout(4500, TimeUnit.MILLISECONDS)
        .callTimeout(5000, TimeUnit.MILLISECONDS)
        .retryOnConnectionFailure(false)
        .build()

    // Dedicated client for SoundCloud HLS playlist & segment downloads
    private val hlsHttpClient: OkHttpClient = httpClient.newBuilder()
        .connectTimeout(4000, TimeUnit.MILLISECONDS)
        .readTimeout(8000, TimeUnit.MILLISECONDS)
        .callTimeout(25000, TimeUnit.MILLISECONDS)
        .retryOnConnectionFailure(true)
        .build()

    // Direct stream URLs already discovered during Hitmo/Saavn searches -> instant 0ms resolve on tap!
    private val preResolvedUrls = LruCache<String, ResolvedStream>(160)
    private val streamHeadersCache = LruCache<String, Map<String, String>>(160)

    fun getPreResolvedStream(trackId: String): ResolvedStream? =
        synchronized(preResolvedUrls) { preResolvedUrls.get(trackId) }

    fun getHeadersForUrl(url: String): Map<String, String> {
        synchronized(streamHeadersCache) {
            streamHeadersCache.get(url)?.let { return it }
        }
        val lower = url.lowercase()
        if (lower.contains("hitmotop.com") || lower.contains("hitmcdn.com")) {
            val origin = url.toHttpUrlOrNull()?.let { "${it.scheme}://${it.host}/" } ?: "https://eu.hitmotop.com/"
            return mapOf(
                "User-Agent" to WEB_USER_AGENT,
                "Referer" to origin
            )
        }
        return mapOf("User-Agent" to WEB_USER_AGENT)
    }

    private fun recordStreamHeaders(url: String, headers: Map<String, String>) {
        if (url.isBlank() || headers.isEmpty()) return
        synchronized(streamHeadersCache) {
            streamHeadersCache.put(url, headers)
        }
    }

    @Volatile
    private var cachedSoundCloudClientId: String? = FALLBACK_SOUNDCLOUD_CLIENT_ID
    @Volatile
    private var soundCloudClientIdFetchedAt: Long = System.currentTimeMillis() - (5L * 3600_000L + 30L * 60_000L)
    @Volatile
    private var soundCloudClientIdNegativeUntil: Long = 0L
    private val soundCloudIdLock = Any()
    @Volatile
    private var inFlightSoundCloudId: CompletableDeferred<String?>? = null

    suspend fun warmUpInBackground() {
        runCatching { getOrFetchSoundCloudClientId(forceRefresh = true) }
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
    // 1. Hitmo Open MP3 Catalog (eu.hitmotop.com / rus.hitmotop.com)
    // -------------------------------------------------------------------------

    private data class HitmoCandidate(
        val id: String,
        val title: String,
        val artist: String,
        val mp3Url: String,
        val refererHost: String,
        val coverUrl: String?,
        val durationMs: Long
    )

    suspend fun searchHitmoTracks(query: String, limit: Int = 12): List<Track> = withContext(Dispatchers.IO) {
        fetchHitmoCandidates(query, limit).map { c ->
            val trackId = "hm_${c.id}"
            recordStreamHeaders(
                c.mp3Url,
                mapOf("User-Agent" to WEB_USER_AGENT, "Referer" to c.refererHost)
            )
            synchronized(preResolvedUrls) {
                preResolvedUrls.put(
                    trackId,
                    ResolvedStream(
                        audioUrl = c.mp3Url,
                        audioUserAgent = WEB_USER_AGENT,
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
        targetDurationMs: Long,
        preferUncensored: Boolean = true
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
                targetDurationMs = targetDurationMs,
                preferUncensored = preferUncensored
            )
        }.sortedByDescending { it.second }

        for ((cand, score) in ranked.take(3)) {
            if (score < 38) break
            val urlOptions = buildHitmoUrlVariants(cand.mp3Url, cand.refererHost)
            for ((candUrl, ref) in urlOptions) {
                val hdrs = mapOf("User-Agent" to WEB_USER_AGENT, "Referer" to ref)
                if (verifyStreamPlayable(candUrl, targetDurationMs, hdrs)) {
                    recordStreamHeaders(candUrl, hdrs)
                    return@withContext MultiSourceStreamOutcome.Success(
                        ResolvedStream(
                            audioUrl = candUrl,
                            audioUserAgent = WEB_USER_AGENT,
                            source = StreamSource.HITMO,
                            mimeType = "audio/mpeg"
                        )
                    )
                }
            }
        }
        MultiSourceStreamOutcome.NotFound
    }

    private fun buildHitmoUrlVariants(url: String, defaultReferer: String): List<Pair<String, String>> {
        val originRef = url.toHttpUrlOrNull()?.let { "${it.scheme}://${it.host}/" } ?: defaultReferer
        val variants = mutableListOf(url to originRef)
        if (url.contains("rus.hitmotop.com", ignoreCase = true)) {
            variants.add(url.replace("rus.hitmotop.com", "eu.hitmotop.com", ignoreCase = true) to "https://eu.hitmotop.com/")
        } else if (url.contains("eu.hitmotop.com", ignoreCase = true)) {
            variants.add(url.replace("eu.hitmotop.com", "rus.hitmotop.com", ignoreCase = true) to "https://rus.hitmotop.com/")
        }
        return variants.distinctBy { it.first }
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
            }.getOrElse { e ->
                if (e is CancellationException) throw e
                emptyList()
            }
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
                .replace("&#39;", "'")
                .replace("&#x27;", "'")
                .replace("&apos;", "'")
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
            if (!fullUrl.startsWith("https://") || fullUrl.contains("/get/cuts/") || !seenUrls.add(fullUrl)) continue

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

            val refererOrigin = fullUrl.toHttpUrlOrNull()?.let { "${it.scheme}://${it.host}/" } ?: "$baseHost/"
            results.add(
                HitmoCandidate(
                    id = id,
                    title = title,
                    artist = artist,
                    mp3Url = fullUrl,
                    refererHost = refererOrigin,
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

    private data class SoundCloudTranscodingChoice(
        val url: String,
        val isProgressive: Boolean,
        val isHls: Boolean,
        val mimeType: String,
        val priority: Int
    )

    suspend fun searchSoundCloudTracks(query: String, limit: Int = 12): List<Track> = withContext(Dispatchers.IO) {
        for (attempt in 0..1) {
            val clientId = getOrFetchSoundCloudClientId(forceRefresh = attempt > 0) ?: return@withContext emptyList()
            var needRetry = false
            val res = runCatching {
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
                    if (response.code == 401 || response.code == 403) {
                        invalidateSoundCloudClientId()
                        needRetry = true
                        return@runCatching emptyList()
                    }
                    if (!response.isSuccessful) return@runCatching emptyList()
                    val root = JSONObject(response.body?.string().orEmpty())
                    val collection = root.optJSONArray("collection") ?: JSONArray()
                    buildList {
                        for (i in 0 until collection.length()) {
                            val item = collection.optJSONObject(i) ?: continue
                            parseSoundCloudTrack(item)?.let { add(it) }
                        }
                    }
                }
            }.getOrElse { e ->
                if (e is CancellationException) throw e
                emptyList()
            }
            if (!needRetry) return@withContext res
        }
        emptyList()
    }

    suspend fun resolveSoundCloudById(
        scTrackId: String,
        progressiveOnly: Boolean = false,
        preferUncensored: Boolean = true
    ): MultiSourceStreamOutcome = withContext(Dispatchers.IO) {
        for (attempt in 0..1) {
            val clientId = getOrFetchSoundCloudClientId(forceRefresh = attempt > 0)
                ?: return@withContext MultiSourceStreamOutcome.NotFound
            var needRetry = false
            val outcome = runCatching {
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
                        return@runCatching MultiSourceStreamOutcome.GeoBlocked(451, "Ограничение SoundCloud в вашем регионе (HTTP 451)")
                    }
                    if (response.code == 401 || response.code == 403) {
                        invalidateSoundCloudClientId()
                        needRetry = true
                        return@runCatching MultiSourceStreamOutcome.NotFound
                    }
                    if (!response.isSuccessful) return@runCatching MultiSourceStreamOutcome.NotFound
                    val obj = JSONObject(response.body?.string().orEmpty())
                    val durMs = obj.optLong("duration", 0L)
                    resolveSoundCloudTranscoding(obj, clientId, progressiveOnly, durMs)
                }
            }.getOrElse { e ->
                if (e is CancellationException) throw e
                MultiSourceStreamOutcome.NotFound
            }
            if (!needRetry) return@withContext outcome
        }
        MultiSourceStreamOutcome.NotFound
    }

    suspend fun resolveSoundCloudStream(
        artist: String,
        title: String,
        targetDurationMs: Long,
        progressiveOnly: Boolean = false,
        preferUncensored: Boolean = true
    ): MultiSourceStreamOutcome = withContext(Dispatchers.IO) {
        val cleanTitle = InnerTubeClient.cleanTrackTitle(title)
        val cleanArtist = InnerTubeClient.cleanArtistName(artist)
        val query = "$cleanArtist $cleanTitle".trim()
        if (query.isBlank()) return@withContext MultiSourceStreamOutcome.NotFound

        var sawGeoBlock = false
        var activeClientId: String? = null
        var candidatesJson: List<JSONObject> = emptyList()

        for (attempt in 0..1) {
            val clientId = getOrFetchSoundCloudClientId(forceRefresh = attempt > 0)
                ?: return@withContext MultiSourceStreamOutcome.NotFound
            activeClientId = clientId
            var needRetry = false
            candidatesJson = runCatching {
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
                    if (response.code == 401 || response.code == 403) {
                        invalidateSoundCloudClientId()
                        needRetry = true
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
            }.getOrElse { e ->
                if (e is CancellationException) throw e
                emptyList()
            }
            if (!needRetry) break
        }

        if (sawGeoBlock) {
            return@withContext MultiSourceStreamOutcome.GeoBlocked(451, "SoundCloud ограничил доступ в вашем регионе (HTTP 451)")
        }
        val cid = activeClientId ?: return@withContext MultiSourceStreamOutcome.NotFound
        if (candidatesJson.isEmpty()) return@withContext MultiSourceStreamOutcome.NotFound

        val ranked = candidatesJson.mapNotNull { obj ->
            val policy = obj.optString("policy", "ALLOW")
            if (policy.equals("BLOCK", ignoreCase = true)) {
                sawGeoBlock = true
                return@mapNotNull null
            }
            if (policy.equals("SNIP", ignoreCase = true)) return@mapNotNull null
            val duration = obj.optLong("duration", 0L)
            if (duration < 45_000L && (targetDurationMs <= 0L || targetDurationMs >= 55_000L)) return@mapNotNull null

            val candTitle = obj.optString("title")
            val candArtist = obj.optJSONObject("user")?.optString("username").orEmpty()
            val score = scoreCandidate(
                candTitle = candTitle,
                candArtist = candArtist,
                candDurationMs = duration,
                targetTitle = title,
                cleanTitle = cleanTitle,
                cleanArtist = cleanArtist,
                targetDurationMs = targetDurationMs,
                preferUncensored = preferUncensored
            )
            obj to score
        }.sortedByDescending { it.second }

        for ((candidate, score) in ranked.take(5)) {
            if (score < 38) break
            when (val outcome = resolveSoundCloudTranscoding(candidate, cid, progressiveOnly, targetDurationMs)) {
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

    private fun selectSoundCloudTranscodings(transcodings: JSONArray?): List<SoundCloudTranscodingChoice> {
        if (transcodings == null) return emptyList()
        return buildList {
            for (i in 0 until transcodings.length()) {
                val t = transcodings.optJSONObject(i) ?: continue
                if (t.optBoolean("snipped", false)) continue
                val url = t.optString("url").takeIf { it.startsWith("https://") } ?: continue
                if (url.contains("/preview/", ignoreCase = true)) continue
                val fmt = t.optJSONObject("format")
                val protocol = fmt?.optString("protocol").orEmpty().lowercase()
                val mime = fmt?.optString("mime_type").orEmpty().lowercase()

                when (protocol) {
                    "progressive" -> add(
                        SoundCloudTranscodingChoice(
                            url = url,
                            isProgressive = true,
                            isHls = false,
                            mimeType = mime.ifBlank { "audio/mpeg" },
                            priority = 3
                        )
                    )
                    "hls" -> {
                        // Support clear fMP4 AAC (aac_160k / aac_96k) and MP3 HLS; skip DRM/encrypted or unsupported ogg/opus HLS
                        val isMp4 = mime.contains("mp4")
                        val isMpeg = mime.contains("mpeg")
                        if (isMp4 || isMpeg) {
                            add(
                                SoundCloudTranscodingChoice(
                                    url = url,
                                    isProgressive = false,
                                    isHls = true,
                                    mimeType = if (isMp4) "audio/mp4" else "audio/mpeg",
                                    priority = if (isMp4) 2 else 1
                                )
                            )
                        }
                    }
                }
            }
        }.sortedByDescending { it.priority }
    }

    private suspend fun resolveSoundCloudTranscoding(
        trackObj: JSONObject,
        clientId: String,
        progressiveOnly: Boolean,
        targetDurationMs: Long = 0L
    ): MultiSourceStreamOutcome {
        val policy = trackObj.optString("policy", "ALLOW")
        if (policy.equals("BLOCK", ignoreCase = true)) {
            return MultiSourceStreamOutcome.GeoBlocked(451, "Трек заблокирован на SoundCloud в вашем регионе")
        }
        val transcodings = trackObj.optJSONObject("media")?.optJSONArray("transcodings")
            ?: return MultiSourceStreamOutcome.NotFound
        val ordered = selectSoundCloudTranscodings(transcodings)
        if (ordered.isEmpty()) return MultiSourceStreamOutcome.NotFound

        val trackDurMs = trackObj.optLong("duration", 0L).takeIf { it > 0L } ?: targetDurationMs
        val minBytes = if (trackDurMs >= 75_000L) MIN_LONG_TRACK_BYTES else 16_384L

        for (choice in ordered) {
            val streamOutcome = runCatching {
                val resolvedReqUrl = choice.url.toHttpUrl().newBuilder()
                    .addQueryParameter("client_id", clientId)
                    .build()
                val req = Request.Builder()
                    .url(resolvedReqUrl)
                    .header("User-Agent", WEB_USER_AGENT)
                    .get()
                    .build()
                val finalUrl = fastHttpClient.newCall(req).execute().use { resp ->
                    if (resp.code == 451) {
                        return@runCatching MultiSourceStreamOutcome.GeoBlocked(451, "Региональное ограничение SoundCloud (HTTP 451)")
                    }
                    if (resp.code == 401 || resp.code == 403) {
                        invalidateSoundCloudClientId()
                        return@runCatching MultiSourceStreamOutcome.NotFound
                    }
                    if (!resp.isSuccessful) return@runCatching MultiSourceStreamOutcome.NotFound
                    JSONObject(resp.body?.string().orEmpty())
                        .optString("url")
                        .takeIf { it.startsWith("https://") }
                } ?: return@runCatching MultiSourceStreamOutcome.NotFound

                if (choice.isProgressive) {
                    if (!verifyStreamPlayable(finalUrl, trackDurMs)) {
                        return@runCatching MultiSourceStreamOutcome.NotFound
                    }
                    MultiSourceStreamOutcome.Success(
                        ResolvedStream(
                            audioUrl = finalUrl,
                            audioUserAgent = WEB_USER_AGENT,
                            source = StreamSource.SOUNDCLOUD,
                            mimeType = choice.mimeType
                        )
                    )
                } else {
                    val parsed = when (val plRes = parseHlsPlaylist(hlsHttpClient, finalUrl, choice.mimeType)) {
                        is ParsedHlsOutcome.GeoBlocked -> return@runCatching MultiSourceStreamOutcome.GeoBlocked(
                            451,
                            "Региональное ограничение SoundCloud HLS (HTTP 451)"
                        )
                        is ParsedHlsOutcome.Invalid -> return@runCatching MultiSourceStreamOutcome.NotFound
                        is ParsedHlsOutcome.Success -> plRes.playlist
                    }

                    if (!progressiveOnly) {
                        MultiSourceStreamOutcome.Success(
                            ResolvedStream(
                                audioUrl = finalUrl,
                                audioUserAgent = WEB_USER_AGENT,
                                source = StreamSource.SOUNDCLOUD,
                                mimeType = "application/x-mpegURL"
                            )
                        )
                    } else {
                        val cacheDir = resolveHlsCacheDir() ?: return@runCatching MultiSourceStreamOutcome.NotFound
                        val ext = if (parsed.isMp4) "m4a" else "mp3"
                        val keyHash = sha256Hex("${trackObj.optLong("id", 0L)}|$finalUrl").take(24)
                        val targetFile = File(cacheDir, "sc_hls_${keyHash}.$ext")
                        if (targetFile.exists() && targetFile.length() >= minBytes) {
                            runCatching { targetFile.setLastModified(System.currentTimeMillis()) }
                            return@runCatching MultiSourceStreamOutcome.Success(
                                ResolvedStream(
                                    audioUrl = targetFile.toURI().toString(),
                                    source = StreamSource.SOUNDCLOUD,
                                    mimeType = if (parsed.isMp4) "audio/mp4" else "audio/mpeg"
                                )
                            )
                        }
                        val partFile = File(cacheDir, "sc_hls_${keyHash}_${System.currentTimeMillis()}.part")
                        val dlRes = downloadParsedHlsToFile(
                            client = hlsHttpClient,
                            playlist = parsed,
                            partFile = partFile,
                            targetFile = targetFile,
                            headers = mapOf("User-Agent" to WEB_USER_AGENT),
                            minBytes = minBytes,
                            maxBytes = MAX_CACHEABLE_TRACK_BYTES
                        )
                        if (dlRes.isSuccess) {
                            pruneHlsCacheDirIfNeeded(cacheDir)
                            MultiSourceStreamOutcome.Success(
                                ResolvedStream(
                                    audioUrl = targetFile.toURI().toString(),
                                    source = StreamSource.SOUNDCLOUD,
                                    mimeType = if (parsed.isMp4) "audio/mp4" else "audio/mpeg"
                                )
                            )
                        } else {
                            MultiSourceStreamOutcome.NotFound
                        }
                    }
                }
            }.getOrElse { e ->
                if (e is CancellationException) throw e
                MultiSourceStreamOutcome.NotFound
            }

            if (streamOutcome is MultiSourceStreamOutcome.Success || streamOutcome is MultiSourceStreamOutcome.GeoBlocked) {
                return streamOutcome
            }
        }
        return MultiSourceStreamOutcome.NotFound
    }

    suspend fun downloadHlsStreamToFile(
        m3u8Url: String,
        partFile: File,
        targetFile: File,
        headers: Map<String, String> = emptyMap(),
        minBytes: Long = 16_384L,
        maxBytes: Long = MAX_CACHEABLE_TRACK_BYTES,
        onBytesWritten: ((Long) -> Unit)? = null
    ): Result<ResolvedStream> = withContext(Dispatchers.IO) {
        downloadHlsToFileWithClient(
            client = hlsHttpClient,
            m3u8Url = m3u8Url,
            partFile = partFile,
            targetFile = targetFile,
            headers = headers,
            minBytes = minBytes,
            maxBytes = maxBytes,
            onBytesWritten = onBytesWritten
        )
    }

    private fun parseSoundCloudTrack(obj: JSONObject): Track? {
        val id = obj.optLong("id", 0L).takeIf { it > 0L } ?: return null
        val policy = obj.optString("policy", "ALLOW")
        if (policy.equals("SNIP", ignoreCase = true) || policy.equals("BLOCK", ignoreCase = true)) return null
        val title = obj.optString("title").takeIf { it.isNotBlank() } ?: return null
        val duration = obj.optLong("duration", 0L)
        if (duration < 45_000L) return null
        if (selectSoundCloudTranscodings(obj.optJSONObject("media")?.optJSONArray("transcodings")).isEmpty()) {
            return null
        }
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

    private fun invalidateSoundCloudClientId() {
        cachedSoundCloudClientId = null
        soundCloudClientIdFetchedAt = 0L
    }

    private suspend fun getOrFetchSoundCloudClientId(forceRefresh: Boolean = false): String? {
        val now = System.currentTimeMillis()
        val existing = cachedSoundCloudClientId
        if (!forceRefresh && !existing.isNullOrBlank() && now - soundCloudClientIdFetchedAt < 6 * 60 * 60 * 1000L) {
            return existing
        }
        if (!forceRefresh && now < soundCloudClientIdNegativeUntil) return null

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
            return runCatching { deferred.await() }.getOrElse { e ->
                if (e is CancellationException) throw e
                null
            }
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
                                probeHttpClient.newCall(jsReq).execute().use { resp ->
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
            }.getOrElse { e ->
                if (e is CancellationException) throw e
                null
            }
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
            soundCloudClientIdNegativeUntil = doneAt + 60_000L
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

                    val rankedStreams = buildList {
                        for (i in 0 until audioStreams.length()) {
                            val s = audioStreams.optJSONObject(i) ?: continue
                            val streamUrl = s.optString("url").takeIf { it.startsWith("https://") } ?: continue
                            if (streamUrl.contains(".m3u8", ignoreCase = true)) continue
                            val mime = s.optString("mimeType")
                            val bitrate = s.optInt("bitrate", 128_000)
                            val codecBonus = when {
                                mime.contains("mp4a") || mime.contains("m4a") -> 25
                                mime.contains("opus") || mime.contains("webm") -> 20
                                else -> 5
                            }
                            val score = 100 + codecBonus - abs(bitrate - targetBps) / 10_000
                            add(Triple(streamUrl, mime.substringBefore(";"), score))
                        }
                    }.sortedByDescending { it.third }

                    for ((candUrl, candMime, _) in rankedStreams.take(3)) {
                        if (verifyStreamPlayable(candUrl, targetDurationMs)) {
                            return@runCatching MultiSourceStreamOutcome.Success(
                                ResolvedStream(
                                    audioUrl = candUrl,
                                    audioUserAgent = WEB_USER_AGENT,
                                    source = StreamSource.PIPED,
                                    youtubeVideoId = targetVideoId,
                                    mimeType = candMime
                                )
                            )
                        }
                    }
                    MultiSourceStreamOutcome.NotFound
                }
            }.getOrElse { e ->
                if (e is CancellationException) throw e
                MultiSourceStreamOutcome.NotFound
            }
        }
    }

    // -------------------------------------------------------------------------
    // 5. Invidious Public API Parallel Race (YouTube Adaptive Audio Relay)
    // -------------------------------------------------------------------------

    suspend fun resolveInvidiousStream(
        videoId: String,
        quality: AudioQuality,
        targetDurationMs: Long = 0L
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

                    val rankedFormats = buildList {
                        for (i in 0 until formats.length()) {
                            val f = formats.optJSONObject(i) ?: continue
                            val type = f.optString("type")
                            if (!type.startsWith("audio/")) continue
                            val url = f.optString("url").takeIf { it.startsWith("https://") } ?: continue
                            if (url.contains(".m3u8", ignoreCase = true)) continue
                            val bitrate = f.optString("bitrate").toIntOrNull() ?: 128_000
                            val codecBonus = if (type.contains("mp4a")) 25 else 15
                            val score = 100 + codecBonus - abs(bitrate - targetBps) / 10_000
                            add(Triple(url, type.substringBefore(";"), score))
                        }
                    }.sortedByDescending { it.third }

                    for ((candUrl, candMime, _) in rankedFormats.take(3)) {
                        if (verifyStreamPlayable(candUrl, targetDurationMs)) {
                            return@runCatching MultiSourceStreamOutcome.Success(
                                ResolvedStream(
                                    audioUrl = candUrl,
                                    audioUserAgent = WEB_USER_AGENT,
                                    source = StreamSource.INVIDIOUS,
                                    youtubeVideoId = videoId,
                                    mimeType = candMime
                                )
                            )
                        }
                    }
                    MultiSourceStreamOutcome.NotFound
                }
            }.getOrElse { e ->
                if (e is CancellationException) throw e
                MultiSourceStreamOutcome.NotFound
            }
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

    private fun verifyStreamPlayable(
        url: String,
        targetDurationMs: Long = 0L,
        extraHeaders: Map<String, String> = emptyMap()
    ): Boolean = runCatching {
        if (!url.startsWith("https://", ignoreCase = true) || url.contains(".m3u8", ignoreCase = true)) {
            return@runCatching false
        }
        val baseHeaders = buildMap {
            put("User-Agent", WEB_USER_AGENT)
            put("Accept", "*/*")
            putAll(extraHeaders)
        }
        val reqBuilder = Request.Builder()
            .url(url)
            .header("Range", "bytes=0-1023")
            .get()
        baseHeaders.forEach { (k, v) -> reqBuilder.header(k, v) }

        val totalBytes = probeHttpClient.newCall(reqBuilder.build()).execute().use { resp ->
            if (!resp.isSuccessful && resp.code != 206) return@runCatching false
            val ct = resp.header("Content-Type")?.lowercase().orEmpty()
            if (ct.contains("text/html") || ct.contains("application/json")) return@runCatching false
            val cr = resp.header("Content-Range").orEmpty()
            val totalFromCr = if (cr.contains("/")) cr.substringAfterLast("/").trim().toLongOrNull() ?: 0L else 0L
            val cl = resp.header("Content-Length")?.trim()?.toLongOrNull() ?: 0L
            if (totalFromCr > 0L) totalFromCr else if (resp.code == 200) cl else 0L
        }

        if (totalBytes in 1L..19_999L) return@runCatching false
        if (targetDurationMs >= 130_000L && totalBytes in 1L..849_999L) return@runCatching false
        if (targetDurationMs >= 65_000L && totalBytes in 1L..249_999L) return@runCatching false

        if (url.contains("googlevideo.com", ignoreCase = true)) {
            if (totalBytes > 1_100_000L) {
                val p1m = Request.Builder().url(url).header("Range", "bytes=1048576-1049599").get()
                baseHeaders.forEach { (k, v) -> p1m.header(k, v) }
                if (!probeHttpClient.newCall(p1m.build()).execute().use { it.isSuccessful || it.code == 206 }) {
                    return@runCatching false
                }
                val probeEnd = totalBytes - 1L
                val probeStart = (totalBytes - 1024L).coerceIn(0L, probeEnd)
                val pTail = Request.Builder().url(url).header("Range", "bytes=$probeStart-$probeEnd").get()
                baseHeaders.forEach { (k, v) -> pTail.header(k, v) }
                if (!probeHttpClient.newCall(pTail.build()).execute().use { it.isSuccessful || it.code == 206 }) {
                    return@runCatching false
                }
            } else if (totalBytes > 1024L) {
                val probeEnd = totalBytes - 1L
                val probeStart = (totalBytes - 1024L).coerceIn(0L, probeEnd)
                val pTail = Request.Builder().url(url).header("Range", "bytes=$probeStart-$probeEnd").get()
                baseHeaders.forEach { (k, v) -> pTail.header(k, v) }
                if (!probeHttpClient.newCall(pTail.build()).execute().use { it.isSuccessful || it.code == 206 }) {
                    return@runCatching false
                }
            } else if (totalBytes == 0L && targetDurationMs >= 130_000L) {
                val p1m = Request.Builder().url(url).header("Range", "bytes=1048576-1049599").get()
                baseHeaders.forEach { (k, v) -> p1m.header(k, v) }
                if (!probeHttpClient.newCall(p1m.build()).execute().use { it.isSuccessful || it.code == 206 }) {
                    return@runCatching false
                }
            }
        }
        true
    }.getOrDefault(false)

    internal fun scoreCandidate(
        candTitle: String,
        candArtist: String,
        candDurationMs: Long,
        targetTitle: String,
        cleanTitle: String,
        cleanArtist: String,
        targetDurationMs: Long,
        preferUncensored: Boolean = true
    ): Int = Companion.scoreCandidate(
        candTitle = candTitle,
        candArtist = candArtist,
        candDurationMs = candDurationMs,
        targetTitle = targetTitle,
        cleanTitle = cleanTitle,
        cleanArtist = cleanArtist,
        targetDurationMs = targetDurationMs,
        preferUncensored = preferUncensored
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
            .replace("&#x27;", "'")
            .replace("&apos;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .trim()
    }

    internal data class ParsedHlsPlaylist(
        val segmentUrls: List<String>,
        val isMp4: Boolean
    )

    internal sealed interface ParsedHlsOutcome {
        data class Success(val playlist: ParsedHlsPlaylist) : ParsedHlsOutcome
        data object GeoBlocked : ParsedHlsOutcome
        data object Invalid : ParsedHlsOutcome
    }

    companion object {
        const val WEB_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/134.0.0.0 Mobile Safari/537.36"
        private const val DESKTOP_USER_AGENT =
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/135.0.0.0 Safari/537.36"

        private const val FALLBACK_SOUNDCLOUD_CLIENT_ID = "7TU25ksePHAUljYcNwlDpH2HcSuW6ILQ"
        private const val AUDIUS_HOST = "https://discoveryprovider.audius.co"
        private const val MIN_LONG_TRACK_BYTES = 650L * 1024L
        private const val MAX_CACHEABLE_TRACK_BYTES = 25L * 1024L * 1024L
        private const val HLS_CACHE_MAX_BYTES = 140L * 1024L * 1024L
        private const val HLS_CACHE_TRIM_TARGET_BYTES = 100L * 1024L * 1024L

        @Volatile
        private var configuredHlsCacheDir: File? = null

        fun setHlsCacheDir(dir: File) {
            runCatching { dir.mkdirs() }
            configuredHlsCacheDir = dir
        }

        private fun resolveHlsCacheDir(): File? {
            configuredHlsCacheDir?.let {
                runCatching { it.mkdirs() }
                if (it.exists() && it.canWrite()) return it
            }
            val tmp = System.getProperty("java.io.tmpdir")?.takeIf { it.isNotBlank() }?.let {
                File(it, "qwave_hls_cache")
            } ?: return null
            runCatching { tmp.mkdirs() }
            return tmp.takeIf { it.exists() && it.canWrite() }
        }

        private fun pruneHlsCacheDirIfNeeded(dir: File) {
            runCatching {
                val now = System.currentTimeMillis()
                val files = dir.listFiles { f -> f.isFile && f.name.startsWith("sc_hls_") }?.toList().orEmpty()
                files.filter { it.name.endsWith(".part") && now - it.lastModified() > 5L * 60_000L }
                    .forEach { runCatching { it.delete() } }
                val readyFiles = files.filter { !it.name.endsWith(".part") }
                var total = readyFiles.sumOf { it.length() }
                if (total <= HLS_CACHE_MAX_BYTES) return
                for (f in readyFiles.sortedBy { it.lastModified() }) {
                    if (total <= HLS_CACHE_TRIM_TARGET_BYTES) break
                    val len = f.length()
                    if (runCatching { f.delete() }.getOrDefault(false)) {
                        total -= len
                    }
                }
            }
        }

        private fun sha256Hex(input: String): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
            return digest.joinToString("") { "%02x".format(it) }
        }

        internal fun parseHlsPlaylist(
            client: OkHttpClient,
            m3u8Url: String,
            mimeHint: String = "",
            headers: Map<String, String> = emptyMap()
        ): ParsedHlsOutcome {
            val reqBuilder = Request.Builder()
                .url(m3u8Url)
                .header("User-Agent", WEB_USER_AGENT)
                .get()
            headers.forEach { (k, v) -> reqBuilder.header(k, v) }

            val bodyText = runCatching {
                client.newCall(reqBuilder.build()).execute().use { resp ->
                    if (resp.code == 451) return ParsedHlsOutcome.GeoBlocked
                    if (!resp.isSuccessful) return ParsedHlsOutcome.Invalid
                    resp.body?.string().orEmpty()
                }
            }.getOrNull() ?: return ParsedHlsOutcome.Invalid

            if (!bodyText.contains("#EXTM3U")) return ParsedHlsOutcome.Invalid
            if (HLS_ENCRYPTED_KEY_REGEX.containsMatchIn(bodyText)) return ParsedHlsOutcome.Invalid

            val baseHttp = m3u8Url.toHttpUrlOrNull() ?: return ParsedHlsOutcome.Invalid
            val urls = mutableListOf<String>()

            // Include #EXT-X-MAP initialization segment (required for SoundCloud fMP4 AAC .m4s streams!)
            HLS_MAP_URI_REGEX.find(bodyText)?.groupValues?.getOrNull(1)?.trim()?.takeIf { it.isNotBlank() }?.let { mapUri ->
                baseHttp.resolve(mapUri)?.toString()?.let { urls.add(it) }
            }

            for (rawLine in bodyText.lineSequence()) {
                val line = rawLine.trim()
                if (line.isEmpty() || line.startsWith("#")) continue
                baseHttp.resolve(line)?.toString()?.let { urls.add(it) }
            }

            if (urls.isEmpty()) return ParsedHlsOutcome.Invalid
            val isMp4 = mimeHint.contains("mp4", ignoreCase = true) ||
                HLS_MP4_EXT_REGEX.containsMatchIn(urls.first())
            return ParsedHlsOutcome.Success(ParsedHlsPlaylist(segmentUrls = urls, isMp4 = isMp4))
        }

        internal suspend fun downloadParsedHlsToFile(
            client: OkHttpClient,
            playlist: ParsedHlsPlaylist,
            partFile: File,
            targetFile: File,
            headers: Map<String, String> = emptyMap(),
            minBytes: Long = 16_384L,
            maxBytes: Long = MAX_CACHEABLE_TRACK_BYTES,
            onBytesWritten: ((Long) -> Unit)? = null
        ): Result<File> = withContext(Dispatchers.IO) {
            var completed = false
            try {
                partFile.parentFile?.mkdirs()
                var received = 0L
                FileOutputStream(partFile).use { output ->
                    val batchSize = 8
                    for (start in playlist.segmentUrls.indices step batchSize) {
                        val end = (start + batchSize).coerceAtMost(playlist.segmentUrls.size)
                        val batch = playlist.segmentUrls.subList(start, end)
                        val buffers = coroutineScope {
                            batch.map { segUrl ->
                                async(Dispatchers.IO) {
                                    val segReq = Request.Builder()
                                        .url(segUrl)
                                        .header("User-Agent", WEB_USER_AGENT)
                                        .get()
                                    headers.forEach { (k, v) -> segReq.header(k, v) }
                                    client.newCall(segReq.build()).execute().use { segResp ->
                                        if (!segResp.isSuccessful) {
                                            error("HLS segment HTTP ${segResp.code}")
                                        }
                                        segResp.body?.bytes() ?: error("Empty HLS segment")
                                    }
                                }
                            }.awaitAll()
                        }
                        for (buf in buffers) {
                            received += buf.size
                            if (received > maxBytes) {
                                error("HLS stream exceeded max cacheable size")
                            }
                            output.write(buf)
                            onBytesWritten?.invoke(received)
                        }
                    }
                    output.flush()
                }

                if (received < minBytes) {
                    error("Incomplete HLS download ($received bytes)")
                }

                val head = ByteArray(64)
                val headLen = partFile.inputStream().use { it.read(head) }.coerceAtLeast(0)
                val headStr = String(head, 0, headLen, Charsets.UTF_8).trimStart().lowercase()
                if (headStr.startsWith("<!doctype") || headStr.startsWith("<html") || headStr.startsWith("{\"error")) {
                    error("Non-audio HLS payload")
                }

                if (targetFile.exists()) runCatching { targetFile.delete() }
                if (!partFile.renameTo(targetFile)) {
                    partFile.copyTo(targetFile, overwrite = true)
                    runCatching { partFile.delete() }
                }
                completed = true
                Result.success(targetFile)
            } catch (t: Throwable) {
                if (t is CancellationException) throw t
                Result.failure(t)
            } finally {
                if (!completed) {
                    runCatching { partFile.delete() }
                }
            }
        }

        suspend fun downloadHlsToFileWithClient(
            client: OkHttpClient,
            m3u8Url: String,
            partFile: File,
            targetFile: File,
            headers: Map<String, String> = emptyMap(),
            minBytes: Long = 16_384L,
            maxBytes: Long = MAX_CACHEABLE_TRACK_BYTES,
            onBytesWritten: ((Long) -> Unit)? = null
        ): Result<ResolvedStream> = withContext(Dispatchers.IO) {
            val parsed = when (val plRes = parseHlsPlaylist(client, m3u8Url, "", headers)) {
                is ParsedHlsOutcome.Success -> plRes.playlist
                is ParsedHlsOutcome.GeoBlocked -> return@withContext Result.failure(IllegalStateException("HLS HTTP 451"))
                is ParsedHlsOutcome.Invalid -> return@withContext Result.failure(IllegalStateException("Invalid or encrypted HLS playlist"))
            }
            val fileRes = downloadParsedHlsToFile(
                client = client,
                playlist = parsed,
                partFile = partFile,
                targetFile = targetFile,
                headers = headers,
                minBytes = minBytes,
                maxBytes = maxBytes,
                onBytesWritten = onBytesWritten
            )
            fileRes.map { savedFile ->
                ResolvedStream(
                    audioUrl = savedFile.toURI().toString(),
                    source = StreamSource.SOUNDCLOUD,
                    mimeType = if (parsed.isMp4) "audio/mp4" else "audio/mpeg"
                )
            }
        }

        private val HITMO_HOSTS = listOf(
            "https://eu.hitmotop.com",
            "https://rus.hitmotop.com"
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

        private val SC_SCRIPT_REGEX = Regex("src=\"(https://a-v2\\.sndcdn\\.com/assets/[^\"]+\\.js)\"")
        private val SC_CLIENT_ID_REGEX = Regex("client_id\\s*:\\s*\"([a-zA-Z0-9_-]{20,40})\"")
        private val HLS_ENCRYPTED_KEY_REGEX =
            Regex("""#EXT-X-KEY:[^\n]*METHOD=(?!NONE)""", RegexOption.IGNORE_CASE)
        private val HLS_MAP_URI_REGEX =
            Regex("#EXT-X-MAP:[^\\n]*URI=\"([^\"]+)\"", RegexOption.IGNORE_CASE)
        private val HLS_MP4_EXT_REGEX =
            Regex("""\.(?:m4s|mp4)(?:\?|$)""", RegexOption.IGNORE_CASE)
        private val ALT_MIX_REGEX =
            Regex("""\b(?:remix|rework|slowed|reverb|sped\s*up|nightcore|cover|mashup|blend|instrumental|minus|karaoke|8d|bootleg)\b|ремикс|замедл|минус|караоке""", RegexOption.IGNORE_CASE)
        private val CENSORED_TAG_REGEX =
            Regex("""\b(?:clean|censored|radio\s*edit)\b|без\s+мата|цензур""", RegexOption.IGNORE_CASE)
        private val UNCENSORED_TAG_REGEX =
            Regex("""\b(?:explicit|uncensored)\b|без\s+цензуры|оригинал""", RegexOption.IGNORE_CASE)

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

        private fun stripPunct(text: String): String = text
            .lowercase()
            .replace('ё', 'е')
            .replace(Regex("""[^\p{L}\p{N}\s]+"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()

        private fun normFlex(text: String): String = text
            .lowercase()
            .replace('ё', 'е')
            .replace('э', 'е')
            .replace(Regex("""([а-яa-z])а([а-яa-z]*)$"""), "$1$2")

        fun scoreCandidate(
            candTitle: String,
            candArtist: String,
            candDurationMs: Long,
            targetTitle: String,
            cleanTitle: String,
            cleanArtist: String,
            targetDurationMs: Long,
            preferUncensored: Boolean = true
        ): Int {
            val originalLower = targetTitle.lowercase().replace('ё', 'е')
            val cTitle = candTitle.lowercase().replace('ё', 'е')
            val cArtist = candArtist.lowercase().replace('ё', 'е')
            val tTitle = cleanTitle.lowercase().replace('ё', 'е')
            val tArtist = cleanArtist.lowercase().replace('ё', 'е')

            val sTA = stripPunct(tArtist)
            val sCA = stripPunct(cArtist)
            val sCT = stripPunct(cTitle)

            val isKnownArtist = sTA.isNotBlank() &&
                !sTA.contains("неизвестный исполнитель") &&
                !sTA.contains("unknown")
            if (isKnownArtist) {
                val trTargetArtist = transliterateCyrillic(sTA)
                val trCandCombined = transliterateCyrillic("$sCA $sCT")
                val artistTokens = trTargetArtist.split(Regex("""\s+""")).filter { it.length >= 2 }
                val rawArtistTokens = sTA.split(Regex("""\s+""")).filter { it.length >= 2 }
                val matchedArtistTokens = artistTokens.count { trCandCombined.contains(it) } +
                    rawArtistTokens.count { "$sCA $sCT".contains(it) }
                val directMatch = (sCA.isNotBlank() && (sCA.contains(sTA) || sTA.contains(sCA))) ||
                    sCT.contains(sTA) ||
                    (trTargetArtist.length >= 2 && trCandCombined.contains(trTargetArtist))
                if (!directMatch && matchedArtistTokens == 0) {
                    return -500
                }
            }

            var score = 100
            if (sCT == stripPunct(tTitle)) score += 20
            val badKeywords = listOf("cover", "кавер", "karaoke", "караоке", "8d", "slowed", "nightcore", "sped up", "reverb", "минус", "minus", "ringtone", "рингтон")
            badKeywords.forEach { kw ->
                if (cTitle.contains(kw) && !originalLower.contains(kw)) score -= 50
            }
            if (ALT_MIX_REGEX.containsMatchIn(cTitle) && !ALT_MIX_REGEX.containsMatchIn(originalLower)) {
                score -= 45
            }
            if (preferUncensored) {
                if (CENSORED_TAG_REGEX.containsMatchIn(cTitle) && !CENSORED_TAG_REGEX.containsMatchIn(originalLower)) {
                    score -= 40
                }
                if (UNCENSORED_TAG_REGEX.containsMatchIn(cTitle)) {
                    score += 18
                }
            } else {
                if (CENSORED_TAG_REGEX.containsMatchIn(cTitle)) {
                    score += 12
                }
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

            val trCandTitle = transliterateCyrillic(sCT)
            val cTFlex = normFlex(cTitle)
            val titleTokens = transliterateCyrillic(tTitle).split(TOKEN_SPLIT_REGEX).filter { it.length >= 2 }
            val rawTitleTokens = tTitle.split(TOKEN_SPLIT_REGEX).filter { it.length >= 2 }
            if (titleTokens.isNotEmpty()) {
                val matched = titleTokens.indices.count { idx ->
                    val trTok = titleTokens[idx]
                    val rawTok = rawTitleTokens.getOrNull(idx) ?: trTok
                    trCandTitle.contains(trTok) ||
                        cTitle.contains(rawTok) ||
                        cTFlex.contains(normFlex(rawTok)) ||
                        (rawTok.length >= 6 && cTitle.contains(rawTok.take((rawTok.length - 3).coerceAtLeast(5))))
                }
                score += (matched * 35) / titleTokens.size
                if (matched == 0) score -= 45
            }
            val artistTokens = transliterateCyrillic(sTA).split(Regex("""\s+""")).filter { it.length >= 2 }
            if (artistTokens.isNotEmpty()) {
                val trCandCombined = transliterateCyrillic("$sCA $sCT")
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
