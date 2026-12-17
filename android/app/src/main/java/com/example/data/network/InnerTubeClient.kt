package com.example.data.network

import android.util.LruCache
import com.example.data.model.AudioQuality
import com.example.data.model.ResolvedStream
import com.example.data.model.StreamSource
import com.example.data.model.Track
import com.example.data.model.upgradeArtworkUrl
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.math.abs

class InnerTubeClient(httpClient: OkHttpClient) {

    // Fast-fail client so ISP-throttled/blocked YouTube endpoints never stall stream resolution
    private val fastHttpClient: OkHttpClient = httpClient.newBuilder()
        .connectTimeout(1700, TimeUnit.MILLISECONDS)
        .readTimeout(2400, TimeUnit.MILLISECONDS)
        .callTimeout(3000, TimeUnit.MILLISECONDS)
        .retryOnConnectionFailure(false)
        .build()

    private val fastSearchHttpClient: OkHttpClient = httpClient.newBuilder()
        .connectTimeout(1400, TimeUnit.MILLISECONDS)
        .readTimeout(1800, TimeUnit.MILLISECONDS)
        .callTimeout(2200, TimeUnit.MILLISECONDS)
        .retryOnConnectionFailure(false)
        .build()

    private val probeHttpClient: OkHttpClient = httpClient.newBuilder()
        .connectTimeout(2000, TimeUnit.MILLISECONDS)
        .readTimeout(4500, TimeUnit.MILLISECONDS)
        .callTimeout(5000, TimeUnit.MILLISECONDS)
        .retryOnConnectionFailure(false)
        .build()

    private val radioHttpClient: OkHttpClient = httpClient.newBuilder()
        .connectTimeout(1800, TimeUnit.MILLISECONDS)
        .readTimeout(3000, TimeUnit.MILLISECONDS)
        .callTimeout(3500, TimeUnit.MILLISECONDS)
        .retryOnConnectionFailure(false)
        .build()

    private val verifiedIdCache = LruCache<String, Pair<String, Long>>(400)
    private val inFlightVideoSearch = ConcurrentHashMap<String, CompletableDeferred<String?>>()

    private fun getCachedVideoId(key: String): String? {
        val hit = synchronized(verifiedIdCache) { verifiedIdCache.get(key) } ?: return null
        return if (System.currentTimeMillis() - hit.second < 6L * 3600_000L) hit.first else null
    }

    private fun setCachedVideoId(key: String, videoId: String) {
        if (key.isBlank() || videoId.isBlank()) return
        synchronized(verifiedIdCache) {
            verifiedIdCache.put(key, videoId to System.currentTimeMillis())
        }
    }

    suspend fun searchMusicTracks(query: String, limit: Int = 25): Result<List<Track>> =
        withContext(Dispatchers.IO) {
            runCatching {
                coroutineScope {
                    val musicDef = async { searchYouTubeMusicSongs(query, limit, fastSearchHttpClient) }
                    val generalDef = async { searchYouTubeGeneral(query, limit, fastSearchHttpClient) }
                    val musicResults = musicDef.await()
                    if (musicResults.isNotEmpty()) {
                        generalDef.cancel()
                        return@coroutineScope musicResults
                    }
                    generalDef.await()
                }
            }
        }

    /**
     * Matches a track by collab-aware artist + cleaned title + target duration (±5s preferred, ±12s fallback)
     * to avoid covers, shorts, extended music videos, and remixes.
     */
    suspend fun findBestVideoId(
        artist: String,
        title: String,
        targetDurationMs: Long
    ): String? = withContext(Dispatchers.IO) {
        val cleanedTitle = cleanTrackTitle(title)
        val cleanedArtist = cleanArtistName(artist)
        val queryArtist = artist
            .replace(Regex("""[,&]+"""), " ")
            .replace(Regex("""\b(?:feat\.?|ft\.?|featuring)\b""", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
        val effArtist = queryArtist.ifBlank { cleanedArtist }
        val query = listOf(effArtist, cleanedTitle).filter { it.isNotBlank() }.joinToString(" ").trim()
        if (query.isBlank()) return@withContext null

        val cacheKey = "${effArtist.lowercase()}|${cleanedTitle.lowercase()}|${targetDurationMs / 5000L}"
        getCachedVideoId(cacheKey)?.let { return@withContext it }

        var isOwner = false
        val deferred = inFlightVideoSearch[cacheKey] ?: CompletableDeferred<String?>().let { fresh ->
            val existing = inFlightVideoSearch.putIfAbsent(cacheKey, fresh)
            if (existing != null) {
                existing
            } else {
                isOwner = true
                fresh
            }
        }
        if (!isOwner) {
            return@withContext runCatching { deferred.await() }.getOrElse { e ->
                if (e is CancellationException) throw e
                null
            }
        }

        try {
            val found = coroutineScope {
                val musicDef = async { searchYouTubeMusicSongs(query, 10, fastSearchHttpClient) }
                val generalDef = async { searchYouTubeGeneral("$query audio", 10, fastSearchHttpClient) }

                val musicList = musicDef.await()
                val bestMusic = pickBestCandidate(musicList, effArtist, cleanedTitle, title, targetDurationMs)
                if (bestMusic != null && bestMusic.second >= 115) {
                    generalDef.cancel()
                    return@coroutineScope bestMusic.first
                }
                val webList = generalDef.await()
                val bestCombined = pickBestCandidate(musicList + webList, effArtist, cleanedTitle, title, targetDurationMs)
                if (bestCombined != null && bestCombined.second >= 80) {
                    bestCombined.first
                } else {
                    bestMusic?.takeIf { it.second >= 65 }?.first
                }
            }
            if (!found.isNullOrBlank()) {
                setCachedVideoId(cacheKey, found)
            }
            deferred.complete(found)
            found
        } catch (t: Throwable) {
            deferred.complete(null)
            if (t is CancellationException) throw t
            null
        } finally {
            inFlightVideoSearch.remove(cacheKey, deferred)
        }
    }

    private fun stripPunct(text: String): String = text
        .lowercase()
        .replace('ё', 'е')
        .replace(Regex("""[^\p{L}\p{N}\s]+"""), " ")
        .replace(Regex("""\s+"""), " ")
        .trim()

    private fun pickBestCandidate(
        candidates: List<Track>,
        effArtist: String,
        cleanedTitle: String,
        rawTitle: String,
        targetDurationMs: Long
    ): Pair<String, Int>? {
        if (candidates.isEmpty()) return null
        val originalLower = rawTitle.lowercase()
        val sTA = stripPunct(effArtist)
        val knownArtist = sTA.isNotBlank() &&
            !sTA.contains("неизвестный исполнитель") &&
            !sTA.contains("unknown")
        val trArtist = transliterateCyrillic(sTA)
        val artistTokens = trArtist.split(Regex("""\s+""")).filter { it.length >= 2 }
        val rawArtistTokens = sTA.split(Regex("""\s+""")).filter { it.length >= 2 }

        val sTT = stripPunct(cleanedTitle)
        val titleTokens = sTT.split(Regex("""\s+""")).filter { it.length >= 2 }

        val scored = candidates.mapNotNull { candidate ->
            val videoId = candidate.youtubeVideoId ?: return@mapNotNull null
            if (candidate.durationMs in 1L..44_999L && (targetDurationMs == 0L || targetDurationMs >= 55_000L)) {
                return@mapNotNull null
            }

            var score = 100
            val candTitle = candidate.title.lowercase().replace('ё', 'е')
            val sCandTitle = stripPunct(candidate.title)
            val sCandArtist = stripPunct(candidate.artist)
            val sCandCombined = "$sCandArtist $sCandTitle".trim()
            val trCandCombined = transliterateCyrillic(sCandCombined)

            if (knownArtist && artistTokens.isNotEmpty()) {
                val hasArtistOverlap = sCandCombined.contains(sTA) ||
                    (sCandArtist.isNotBlank() && sTA.contains(sCandArtist)) ||
                    trCandCombined.contains(trArtist) ||
                    artistTokens.any { trCandCombined.contains(it) } ||
                    rawArtistTokens.any { sCandCombined.contains(it) }
                if (!hasArtistOverlap) return@mapNotNull null
            }

            val badKeywords = listOf(
                "cover", "кавер", "karaoke", "караоке", "8d", "slowed", "nightcore",
                "sped up", "reverb", "remix", "rework", "mashup", "bootleg",
                "instrumental", "minus", "минус", "live", "concert", "tutorial", "piano",
                "ремикс", "замедл"
            )
            badKeywords.forEach { kw ->
                if (candTitle.contains(kw) && !originalLower.contains(kw)) {
                    score -= 45
                }
            }

            if (targetDurationMs > 0L && candidate.durationMs > 0L) {
                val diffMs = abs(candidate.durationMs - targetDurationMs)
                score += when {
                    diffMs <= 5_000L -> 60
                    diffMs <= 12_000L -> 20
                    diffMs <= 25_000L -> -20
                    else -> -80
                }
            }

            if (sTT.isNotBlank() && (sCandTitle == sTT || sCandTitle.contains(sTT))) {
                score += 30
            } else if (titleTokens.isNotEmpty()) {
                val matchedTitle = titleTokens.count { tok ->
                    sCandTitle.contains(tok) || (tok.length >= 6 && sCandTitle.contains(tok.take((tok.length - 3).coerceAtLeast(5))))
                }
                score += (matchedTitle * 25) / titleTokens.size
                if (matchedTitle == 0) score -= 45
            }
            if (rawArtistTokens.any { sCandArtist.contains(it) }) score += 20

            videoId to score
        }
        return scored.maxByOrNull { it.second }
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

    sealed interface InnerTubeResolveOutcome {
        data class Success(val stream: ResolvedStream) : InnerTubeResolveOutcome
        data class GeoBlocked(val httpCode: Int = 451, val reason: String) : InnerTubeResolveOutcome
        data object Unavailable : InnerTubeResolveOutcome
    }

    /**
     * Resolves direct adaptive audio stream URL (and optional muted video canvas URL)
     * across multiple mobile InnerTube client profiles for resilience.
     */
    suspend fun resolvePlayableStream(
        videoId: String,
        quality: AudioQuality,
        includeVideoCanvas: Boolean,
        targetDurationMs: Long = 0L
    ): ResolvedStream? = when (val res = resolvePlayableStreamDetailed(videoId, quality, includeVideoCanvas, targetDurationMs)) {
        is InnerTubeResolveOutcome.Success -> res.stream
        else -> null
    }

    suspend fun resolvePlayableStreamDetailed(
        videoId: String,
        quality: AudioQuality,
        includeVideoCanvas: Boolean,
        targetDurationMs: Long = 0L
    ): InnerTubeResolveOutcome = withContext(Dispatchers.IO) {
        val vrProfile = ClientProfile(
            name = "ANDROID_VR",
            version = "1.61.48",
            userAgent = "com.google.android.apps.youtube.vr.oculus/1.61.48 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip",
            clientId = "28",
            deviceMake = "Oculus",
            deviceModel = "Quest 3",
            osName = "Android",
            osVersion = "12L"
        )
        // ANDROID_VR works without PoToken and avoids 1MB/60s 403 cutoffs from mobile clients
        when (val vrOutcome = fetchPlayerWithProfile(videoId, vrProfile, quality, includeVideoCanvas, targetDurationMs)) {
            is InnerTubeResolveOutcome.Success -> return@withContext vrOutcome
            is InnerTubeResolveOutcome.GeoBlocked -> return@withContext vrOutcome
            InnerTubeResolveOutcome.Unavailable -> Unit
        }

        val fallbackProfiles = listOf(
            ClientProfile(
                name = "IOS",
                version = "20.10.4",
                userAgent = "com.google.ios.youtube/20.10.4 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)",
                clientId = "5",
                deviceMake = "Apple",
                deviceModel = "iPhone16,2",
                osName = "iPhone",
                osVersion = "18.3.2.22D82"
            ),
            ClientProfile(
                name = "ANDROID",
                version = "20.10.38",
                userAgent = "com.google.android.youtube/20.10.38 (Linux; U; Android 14; ru_RU) gzip",
                clientId = "3",
                deviceMake = "Google",
                deviceModel = "Pixel 8",
                osName = "Android",
                osVersion = "14"
            )
        )

        coroutineScope {
            val winner = CompletableDeferred<InnerTubeResolveOutcome.Success?>()
            var geoFallback: InnerTubeResolveOutcome.GeoBlocked? = null
            val jobs = fallbackProfiles.map { profile ->
                launch {
                    when (val outcome = fetchPlayerWithProfile(videoId, profile, quality, includeVideoCanvas, targetDurationMs)) {
                        is InnerTubeResolveOutcome.Success -> winner.complete(outcome)
                        is InnerTubeResolveOutcome.GeoBlocked -> geoFallback = outcome
                        InnerTubeResolveOutcome.Unavailable -> Unit
                    }
                }
            }
            launch {
                jobs.forEach { it.join() }
                if (!winner.isCompleted) winner.complete(null)
            }
            val found = winner.await()
            coroutineContext.cancelChildren()
            found ?: geoFallback ?: InnerTubeResolveOutcome.Unavailable
        }
    }

    /**
     * Verifies stream reachability AND probes past YouTube's 1MB PoToken cutoff + tail range
     * so PoToken-truncated IOS/ANDROID streams don't win and cut off at ~1:00.
     */
    private fun verifyStreamPlayable(url: String, userAgent: String, targetDurationMs: Long): Boolean = runCatching {
        if (!url.startsWith("https://", ignoreCase = true) || url.contains(".m3u8", ignoreCase = true)) {
            return@runCatching false
        }
        val headReq = Request.Builder()
            .url(url)
            .header("User-Agent", userAgent)
            .header("Accept", "*/*")
            .header("Range", "bytes=0-1023")
            .get()
            .build()
        val totalBytes = probeHttpClient.newCall(headReq).execute().use { resp ->
            if (!resp.isSuccessful && resp.code != 206) return@runCatching false
            val ctype = resp.header("Content-Type")?.lowercase().orEmpty()
            if (ctype.contains("text/html") || ctype.contains("application/json")) return@runCatching false
            val cr = resp.header("Content-Range").orEmpty()
            val totalFromCr = if (cr.contains("/")) cr.substringAfterLast("/").trim().toLongOrNull() ?: 0L else 0L
            val cl = resp.header("Content-Length")?.trim()?.toLongOrNull() ?: 0L
            if (totalFromCr > 0L) totalFromCr else if (resp.code == 200) cl else 0L
        }

        if (totalBytes in 1L..19_999L) return@runCatching false
        if (targetDurationMs >= 130_000L && totalBytes in 1L..849_999L) return@runCatching false
        if (targetDurationMs >= 65_000L && totalBytes in 1L..249_999L) return@runCatching false

        if (url.contains("googlevideo.com", ignoreCase = true)) {
            // Probe past 1MB when totalBytes > 1.1MB, and also probe tail safely (protecting short 65s-130s tracks so probeStart <= probeEnd)
            if (totalBytes > 1_100_000L) {
                val probe1mReq = Request.Builder()
                    .url(url)
                    .header("User-Agent", userAgent)
                    .header("Accept", "*/*")
                    .header("Range", "bytes=1048576-1049599")
                    .get()
                    .build()
                val ok1m = probeHttpClient.newCall(probe1mReq).execute().use { it.isSuccessful || it.code == 206 }
                if (!ok1m) return@runCatching false

                val probeEnd = totalBytes - 1L
                val probeStart = (totalBytes - 1024L).coerceIn(0L, probeEnd)
                val tailReq = Request.Builder()
                    .url(url)
                    .header("User-Agent", userAgent)
                    .header("Accept", "*/*")
                    .header("Range", "bytes=$probeStart-$probeEnd")
                    .get()
                    .build()
                val okTail = probeHttpClient.newCall(tailReq).execute().use { it.isSuccessful || it.code == 206 }
                if (!okTail) return@runCatching false
            } else if (totalBytes > 1024L) {
                val probeEnd = totalBytes - 1L
                val probeStart = (totalBytes - 1024L).coerceIn(0L, probeEnd)
                val tailReq = Request.Builder()
                    .url(url)
                    .header("User-Agent", userAgent)
                    .header("Accept", "*/*")
                    .header("Range", "bytes=$probeStart-$probeEnd")
                    .get()
                    .build()
                val okTail = probeHttpClient.newCall(tailReq).execute().use { it.isSuccessful || it.code == 206 }
                if (!okTail) return@runCatching false
            } else if (totalBytes == 0L && targetDurationMs >= 130_000L) {
                val probe1mReq = Request.Builder()
                    .url(url)
                    .header("User-Agent", userAgent)
                    .header("Accept", "*/*")
                    .header("Range", "bytes=1048576-1049599")
                    .get()
                    .build()
                val ok1m = probeHttpClient.newCall(probe1mReq).execute().use { it.isSuccessful || it.code == 206 }
                if (!ok1m) return@runCatching false
            }
        }
        true
    }.getOrDefault(false)

    private fun fetchPlayerWithProfile(
        videoId: String,
        profile: ClientProfile,
        quality: AudioQuality,
        includeVideoCanvas: Boolean,
        targetDurationMs: Long = 0L
    ): InnerTubeResolveOutcome = runCatching {
        val payload = JSONObject().apply {
            put("videoId", videoId)
            put("contentCheckOk", true)
            put("racyCheckOk", true)
            put(
                "context",
                JSONObject().put(
                    "client",
                    JSONObject().apply {
                        put("clientName", profile.name)
                        put("clientVersion", profile.version)
                        put("deviceMake", profile.deviceMake)
                        put("deviceModel", profile.deviceModel)
                        put("osName", profile.osName)
                        put("osVersion", profile.osVersion)
                        put("hl", "ru")
                        put("gl", "RU")
                    }
                )
            )
        }

        val req = Request.Builder()
            .url("https://www.youtube.com/youtubei/v1/player?prettyPrint=false")
            .header("User-Agent", profile.userAgent)
            .header("X-YouTube-Client-Name", profile.clientId)
            .header("X-YouTube-Client-Version", profile.version)
            .header("Content-Type", "application/json")
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()

        fastHttpClient.newCall(req).execute().use { response ->
            if (response.code == 451) {
                return@runCatching InnerTubeResolveOutcome.GeoBlocked(451, "YouTube Music вернул HTTP 451 (ограничение региона)")
            }
            if (!response.isSuccessful) return@runCatching InnerTubeResolveOutcome.Unavailable
            val root = JSONObject(response.body?.string().orEmpty())
            val playability = root.optJSONObject("playabilityStatus")
            val status = playability?.optString("status")
            if (status != "OK") {
                val reason = playability?.optString("reason").orEmpty()
                if (MultiSourceAudioClient.isGeoBlockText(reason)) {
                    return@runCatching InnerTubeResolveOutcome.GeoBlocked(
                        httpCode = 451,
                        reason = reason.ifBlank { "Трек недоступен в вашем регионе на YouTube Music" }
                    )
                }
                return@runCatching InnerTubeResolveOutcome.Unavailable
            }

            val durSec = root.optJSONObject("videoDetails")?.optString("lengthSeconds")?.toLongOrNull() ?: 0L
            if (durSec in 1L..44L && (targetDurationMs == 0L || targetDurationMs >= 55_000L)) {
                return@runCatching InnerTubeResolveOutcome.Unavailable
            }

            val streamingData = root.optJSONObject("streamingData")
                ?: return@runCatching InnerTubeResolveOutcome.Unavailable
            val adaptive = streamingData.optJSONArray("adaptiveFormats") ?: JSONArray()
            val muxed = streamingData.optJSONArray("formats") ?: JSONArray()

            val targetBps = quality.targetBitrateKbps * 1000
            val audioCandidates = mutableListOf<Triple<String, String, Int>>()
            var muxedFallback: Pair<String, String>? = null

            var bestVideoUrl: String? = null
            var bestVideoHeightDelta = Int.MAX_VALUE

            fun inspectFormat(obj: JSONObject, isMuxed: Boolean) {
                val url = obj.optString("url").takeIf { it.startsWith("https://") } ?: return
                if (url.contains(".m3u8", ignoreCase = true)) return
                val mime = obj.optString("mimeType")
                val bitrate = obj.optInt("bitrate", 128_000)

                if (mime.startsWith("audio/")) {
                    // Prefer mp4a/m4a or opus audio-only streams closest to target bitrate
                    val codecBonus = when {
                        mime.contains("mp4a") -> 25
                        mime.contains("opus") -> 20
                        else -> 5
                    }
                    val bitratePenalty = abs(bitrate - targetBps) / 10_000
                    val score = 100 + codecBonus - bitratePenalty
                    audioCandidates.add(Triple(url, mime.substringBefore(";"), score))
                } else if (isMuxed && muxedFallback == null && mime.startsWith("video/mp4")) {
                    muxedFallback = url to "video/mp4"
                }

                if (includeVideoCanvas && mime.startsWith("video/mp4") && !mime.contains("av01")) {
                    val height = obj.optInt("height", 0)
                    if (height in 240..720) {
                        val delta = abs(height - 480)
                        if (delta < bestVideoHeightDelta) {
                            bestVideoHeightDelta = delta
                            bestVideoUrl = url
                        }
                    }
                }
            }

            for (i in 0 until adaptive.length()) {
                adaptive.optJSONObject(i)?.let { inspectFormat(it, isMuxed = false) }
            }
            for (i in 0 until muxed.length()) {
                muxed.optJSONObject(i)?.let { inspectFormat(it, isMuxed = true) }
            }

            val orderedCandidates = audioCandidates
                .sortedByDescending { it.third }
                .map { it.first to it.second }
                .ifEmpty { listOfNotNull(muxedFallback) }

            if (orderedCandidates.isEmpty()) return@runCatching InnerTubeResolveOutcome.Unavailable

            val effectiveDurationMs = if (targetDurationMs > 0L) targetDurationMs else durSec * 1000L
            for ((candUrl, candMime) in orderedCandidates.take(3)) {
                if (verifyStreamPlayable(candUrl, profile.userAgent, effectiveDurationMs)) {
                    return@runCatching InnerTubeResolveOutcome.Success(
                        ResolvedStream(
                            audioUrl = candUrl,
                            videoCanvasUrl = bestVideoUrl,
                            videoCanvasUserAgent = if (bestVideoUrl != null) profile.userAgent else null,
                            audioUserAgent = profile.userAgent,
                            source = StreamSource.INNERTUBE,
                            youtubeVideoId = videoId,
                            mimeType = candMime
                        )
                    )
                }
            }
            InnerTubeResolveOutcome.Unavailable
        }
    }.getOrDefault(InnerTubeResolveOutcome.Unavailable)

    suspend fun getRadioTracks(videoId: String, limit: Int = 24): List<Track> = withContext(Dispatchers.IO) {
        if (videoId.isBlank() || limit <= 0) return@withContext emptyList()
        runCatching {
            val payload = JSONObject().apply {
                put("videoId", videoId)
                put("playlistId", "RDAMVM$videoId")
                put("isAudioOnly", true)
                put(
                    "context",
                    JSONObject().put(
                        "client",
                        JSONObject().apply {
                            put("clientName", "WEB_REMIX")
                            put("clientVersion", "1.20250310.01.00")
                            put("hl", "ru")
                            put("gl", "RU")
                        }
                    )
                )
            }
            val req = Request.Builder()
                .url("https://music.youtube.com/youtubei/v1/next?prettyPrint=false")
                .header("User-Agent", WEB_USER_AGENT)
                .header("Origin", "https://music.youtube.com")
                .header("Referer", "https://music.youtube.com/")
                .header("Content-Type", "application/json")
                .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
                .build()

            radioHttpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching emptyList()
                val root = JSONObject(resp.body?.string().orEmpty())
                val out = mutableListOf<Track>()
                val seen = HashSet<String>()
                collectRadioPanelItems(root, out, seen, limit)
                out
            }
        }.getOrElse { e ->
            if (e is CancellationException) throw e
            emptyList()
        }
    }

    private fun collectRadioPanelItems(
        node: Any?,
        out: MutableList<Track>,
        seen: MutableSet<String>,
        limit: Int
    ) {
        if (node == null || out.size >= limit) return
        when (node) {
            is JSONObject -> {
                if (node.has("playlistPanelVideoRenderer")) {
                    val p = node.optJSONObject("playlistPanelVideoRenderer")
                    val vid = p?.optString("videoId")?.takeIf { it.isNotBlank() }
                    val title = extractRunsText(p?.optJSONObject("title")).takeIf { it.isNotBlank() }
                    if (p != null && vid != null && title != null && seen.add(vid)) {
                        val runs = p.optJSONObject("longBylineText")?.optJSONArray("runs")
                            ?: p.optJSONObject("shortBylineText")?.optJSONArray("runs")
                        val parts = mutableListOf<String>()
                        if (runs != null) {
                            for (i in 0 until runs.length()) {
                                val text = runs.optJSONObject(i)?.optString("text")?.trim().orEmpty()
                                if (text.isNotEmpty() && text != "•" && text != "·") {
                                    parts.add(text)
                                }
                            }
                        }
                        val durFromRun = parts.lastOrNull { DURATION_REGEX.matches(it) }
                        val lengthText = extractRunsText(p.optJSONObject("lengthText")).ifBlank { durFromRun.orEmpty() }
                        val artist = parts.firstOrNull {
                            it != durFromRun &&
                                !YEAR_REGEX.matches(it) &&
                                !VIEWS_REGEX.containsMatchIn(it)
                        } ?: "YouTube Music"

                        val thumbs = p.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
                        val rawCover = thumbs?.optJSONObject(thumbs.length() - 1)?.optString("url")
                        val coverUrl = upgradeArtworkUrl(rawCover)
                            ?: "https://i.ytimg.com/vi/$vid/hqdefault.jpg"

                        out.add(
                            Track(
                                id = "yt_$vid",
                                youtubeVideoId = vid,
                                title = title,
                                artist = artist,
                                album = "Моя волна",
                                durationMs = parseDurationMs(lengthText),
                                coverUrl = coverUrl,
                                source = "INNERTUBE"
                            )
                        )
                    }
                    return
                }
                val keys = node.keys()
                while (keys.hasNext() && out.size < limit) {
                    collectRadioPanelItems(node.opt(keys.next()), out, seen, limit)
                }
            }
            is JSONArray -> {
                for (i in 0 until node.length()) {
                    if (out.size >= limit) break
                    collectRadioPanelItems(node.opt(i), out, seen, limit)
                }
            }
        }
    }

    suspend fun findBestVideoClipId(artist: String, title: String): String? = withContext(Dispatchers.IO) {
        val cleanArtist = cleanArtistName(artist)
        val cleanTitle = cleanTrackTitle(title)
        if (cleanTitle.isBlank()) return@withContext null
        val query = listOf(cleanArtist, cleanTitle, "official video")
            .filter { it.isNotBlank() && !it.equals("неизвестный исполнитель", ignoreCase = true) }
            .joinToString(" ")
        val candidates = searchYouTubeGeneral(query, limit = 6)
            .ifEmpty { searchYouTubeGeneral("$cleanArtist $cleanTitle".trim(), limit = 6) }
        val artistLower = cleanArtist.lowercase()
        val matched = candidates.firstOrNull { cand ->
            val combined = "${cand.artist} ${cand.title}".lowercase()
            artistLower.isBlank() ||
                combined.contains(artistLower.take(6)) ||
                transliterateCyrillic(combined).contains(transliterateCyrillic(artistLower).take(6))
        } ?: candidates.firstOrNull()
        matched?.youtubeVideoId
    }

    private fun searchYouTubeMusicSongs(
        query: String,
        limit: Int,
        client: OkHttpClient = fastHttpClient
    ): List<Track> = runCatching {
        val payload = JSONObject().apply {
            put("query", query)
            put("params", "EgWKAQIIAWoKEAkQBRAKEAMQBA%3D%3D") // Songs filter
            put(
                "context",
                JSONObject().put(
                    "client",
                    JSONObject().apply {
                        put("clientName", "WEB_REMIX")
                        put("clientVersion", "1.20250310.01.00")
                        put("hl", "ru")
                        put("gl", "RU")
                    }
                )
            )
        }

        val req = Request.Builder()
            .url("https://music.youtube.com/youtubei/v1/search?prettyPrint=false")
            .header("User-Agent", WEB_USER_AGENT)
            .header("Origin", "https://music.youtube.com")
            .header("Referer", "https://music.youtube.com/")
            .header("Content-Type", "application/json")
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()

        client.newCall(req).execute().use { response ->
            if (!response.isSuccessful) return@runCatching emptyList()
            val root = JSONObject(response.body?.string().orEmpty())
            val found = mutableListOf<Track>()
            collectMusicResponsiveItems(root, found, limit)
            found.distinctBy { it.youtubeVideoId }
        }
    }.getOrDefault(emptyList())

    private fun searchYouTubeGeneral(
        query: String,
        limit: Int,
        client: OkHttpClient = fastHttpClient
    ): List<Track> = runCatching {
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
        }
        val req = Request.Builder()
            .url("https://www.youtube.com/youtubei/v1/search?prettyPrint=false")
            .header("User-Agent", WEB_USER_AGENT)
            .header("Content-Type", "application/json")
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()

        client.newCall(req).execute().use { response ->
            if (!response.isSuccessful) return@runCatching emptyList()
            val root = JSONObject(response.body?.string().orEmpty())
            val found = mutableListOf<Track>()
            collectVideoRenderers(root, found, limit)
            found.distinctBy { it.youtubeVideoId }
        }
    }.getOrDefault(emptyList())

    private fun collectMusicResponsiveItems(node: Any?, out: MutableList<Track>, limit: Int) {
        if (out.size >= limit || node == null) return
        when (node) {
            is JSONObject -> {
                if (node.has("musicResponsiveListItemRenderer")) {
                    parseMusicItem(node.optJSONObject("musicResponsiveListItemRenderer"))?.let {
                        out.add(it)
                    }
                    if (out.size >= limit) return
                }
                val keys = node.keys()
                while (keys.hasNext() && out.size < limit) {
                    collectMusicResponsiveItems(node.opt(keys.next()), out, limit)
                }
            }
            is JSONArray -> {
                for (i in 0 until node.length()) {
                    if (out.size >= limit) break
                    collectMusicResponsiveItems(node.opt(i), out, limit)
                }
            }
        }
    }

    private fun parseMusicItem(renderer: JSONObject?): Track? {
        if (renderer == null) return null
        val videoId = renderer.optJSONObject("playlistItemData")?.optString("videoId")
            ?.takeIf { it.isNotBlank() }
            ?: renderer.optJSONObject("overlay")
                ?.optJSONObject("musicItemThumbnailOverlayRenderer")
                ?.optJSONObject("content")
                ?.optJSONObject("musicPlayButtonRenderer")
                ?.optJSONObject("playNavigationEndpoint")
                ?.optJSONObject("watchEndpoint")
                ?.optString("videoId")
                ?.takeIf { it.isNotBlank() }
            ?: return null

        val flexColumns = renderer.optJSONArray("flexColumns") ?: return null
        val title = extractRunsText(
            flexColumns.optJSONObject(0)
                ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
                ?.optJSONObject("text")
        ).takeIf { it.isNotBlank() } ?: return null

        val subtitleRuns = flexColumns.optJSONObject(1)
            ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
            ?.optJSONObject("text")
            ?.optJSONArray("runs")

        val parts = mutableListOf<String>()
        if (subtitleRuns != null) {
            for (i in 0 until subtitleRuns.length()) {
                val text = subtitleRuns.optJSONObject(i)?.optString("text")?.trim().orEmpty()
                if (text.isNotEmpty() && text != "•" && text != "·" && text != "Трек" && text != "Song" && text != "Видео" && text != "Video") {
                    parts.add(text)
                }
            }
        }

        val durationPart = parts.lastOrNull { DURATION_REGEX.matches(it) }
        val durationMs = parseDurationMs(durationPart)
        val nonDurationParts = parts.filterNot { it == durationPart }
        val artist = nonDurationParts.firstOrNull()?.ifBlank { "YouTube Music" } ?: "YouTube Music"
        val album = nonDurationParts.getOrNull(1).orEmpty()

        val thumbs = renderer.optJSONObject("thumbnail")
            ?.optJSONObject("musicThumbnailRenderer")
            ?.optJSONObject("thumbnail")
            ?.optJSONArray("thumbnails")
        val rawCover = thumbs?.optJSONObject(thumbs.length() - 1)?.optString("url")
        val highResCover = upgradeArtworkUrl(rawCover)
            ?: "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"

        return Track(
            id = "yt_$videoId",
            youtubeVideoId = videoId,
            title = title,
            artist = artist,
            album = album,
            durationMs = durationMs,
            coverUrl = highResCover,
            source = "INNERTUBE"
        )
    }

    private fun collectVideoRenderers(node: Any?, out: MutableList<Track>, limit: Int) {
        if (out.size >= limit || node == null) return
        when (node) {
            is JSONObject -> {
                if (node.has("videoRenderer")) {
                    val vr = node.optJSONObject("videoRenderer")
                    val videoId = vr?.optString("videoId")?.takeIf { it.isNotBlank() }
                    val title = extractRunsText(vr?.optJSONObject("title")).takeIf { it.isNotBlank() }
                    if (videoId != null && title != null) {
                        val artist = extractRunsText(vr.optJSONObject("ownerText")).ifBlank { "YouTube" }
                        val durationText = vr.optJSONObject("lengthText")?.optString("simpleText")
                        val durationMs = parseDurationMs(durationText)
                        val cover = "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"
                        out.add(
                            Track(
                                id = "yt_$videoId",
                                youtubeVideoId = videoId,
                                title = title,
                                artist = artist,
                                durationMs = durationMs,
                                coverUrl = cover,
                                source = "INNERTUBE"
                            )
                        )
                    }
                    if (out.size >= limit) return
                }
                val keys = node.keys()
                while (keys.hasNext() && out.size < limit) {
                    collectVideoRenderers(node.opt(keys.next()), out, limit)
                }
            }
            is JSONArray -> {
                for (i in 0 until node.length()) {
                    if (out.size >= limit) break
                    collectVideoRenderers(node.opt(i), out, limit)
                }
            }
        }
    }

    private fun extractRunsText(obj: JSONObject?): String {
        if (obj == null) return ""
        val simple = obj.optString("simpleText")
        if (simple.isNotBlank()) return simple
        val runs = obj.optJSONArray("runs") ?: return ""
        return buildString {
            for (i in 0 until runs.length()) {
                append(runs.optJSONObject(i)?.optString("text").orEmpty())
            }
        }.trim()
    }

    private fun parseDurationMs(text: String?): Long {
        if (text.isNullOrBlank()) return 0L
        val parts = text.trim().split(":").mapNotNull { it.toLongOrNull() }
        return when (parts.size) {
            2 -> (parts[0] * 60 + parts[1]) * 1000L
            3 -> (parts[0] * 3600 + parts[1] * 60 + parts[2]) * 1000L
            else -> 0L
        }
    }

    private data class ClientProfile(
        val name: String,
        val version: String,
        val userAgent: String,
        val clientId: String,
        val deviceMake: String,
        val deviceModel: String,
        val osName: String,
        val osVersion: String
    )

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private const val WEB_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/133.0.0.0 Safari/537.36"
        private val DURATION_REGEX = Regex("""^\d{1,2}:\d{2}(:\d{2})?$""")
        private val YEAR_REGEX = Regex("""^\d{4}$""")
        private val VIEWS_REGEX = Regex("""^(?:views|просмотр)""", RegexOption.IGNORE_CASE)
        private val BRACKET_NOISE_REGEX =
            Regex("""[\(\[](feat\.?|ft\.?|featuring|remix|remaster(ed)?|official.*|audio|video|deluxe|bonus|explicit|clean|version|edit)[^\)\]]*[\)\]]""", RegexOption.IGNORE_CASE)

        fun cleanTrackTitle(title: String): String {
            return title
                .replace(BRACKET_NOISE_REGEX, " ")
                .replace(Regex("""\s+"""), " ")
                .trim()
                .ifBlank { title }
        }

        fun cleanArtistName(artist: String): String {
            return artist
                .substringBefore(",")
                .substringBefore(" feat.")
                .substringBefore(" ft.")
                .trim()
                .ifBlank { artist }
        }
    }
}
