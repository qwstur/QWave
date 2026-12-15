package com.example.data.network

import com.example.data.model.AudioQuality
import com.example.data.model.ResolvedStream
import com.example.data.model.StreamSource
import com.example.data.model.Track
import com.example.data.model.upgradeArtworkUrl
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
import kotlin.math.abs

class InnerTubeClient(httpClient: OkHttpClient) {

    // Fast-fail client so ISP-throttled/blocked YouTube endpoints never stall stream resolution
    private val fastHttpClient: OkHttpClient = httpClient.newBuilder()
        .connectTimeout(1700, java.util.concurrent.TimeUnit.MILLISECONDS)
        .readTimeout(2400, java.util.concurrent.TimeUnit.MILLISECONDS)
        .callTimeout(3000, java.util.concurrent.TimeUnit.MILLISECONDS)
        .retryOnConnectionFailure(false)
        .build()

    private val fastSearchHttpClient: OkHttpClient = httpClient.newBuilder()
        .connectTimeout(1400, java.util.concurrent.TimeUnit.MILLISECONDS)
        .readTimeout(1800, java.util.concurrent.TimeUnit.MILLISECONDS)
        .callTimeout(2200, java.util.concurrent.TimeUnit.MILLISECONDS)
        .retryOnConnectionFailure(false)
        .build()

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
     * Matches a track by artist + cleaned title + target duration (±5s preferred, ±12s fallback)
     * to avoid covers, extended music videos, and remixes.
     */
    suspend fun findBestVideoId(
        artist: String,
        title: String,
        targetDurationMs: Long
    ): String? = withContext(Dispatchers.IO) {
        val cleanedTitle = cleanTrackTitle(title)
        val cleanedArtist = cleanArtistName(artist)
        val query = "$cleanedArtist $cleanedTitle".trim()

        coroutineScope {
            val musicDef = async { searchYouTubeMusicSongs(query, 10, fastSearchHttpClient) }
            val generalDef = async { searchYouTubeGeneral("$query audio", 10, fastSearchHttpClient) }

            val bestMusic = pickBestCandidate(musicDef.await(), cleanedArtist, cleanedTitle, title, targetDurationMs)
            if (bestMusic != null) {
                generalDef.cancel()
                return@coroutineScope bestMusic
            }
            pickBestCandidate(generalDef.await(), cleanedArtist, cleanedTitle, title, targetDurationMs)
        }
    }

    private fun pickBestCandidate(
        candidates: List<Track>,
        cleanedArtist: String,
        cleanedTitle: String,
        rawTitle: String,
        targetDurationMs: Long
    ): String? {
        if (candidates.isEmpty()) return null
        val originalLower = rawTitle.lowercase()
        val artistLower = cleanedArtist.lowercase().replace('ё', 'е')
        val knownArtist = artistLower.isNotBlank() &&
            !artistLower.contains("неизвестный исполнитель") &&
            !artistLower.contains("unknown")
        val trArtist = transliterateCyrillic(artistLower)
        val artistTokens = trArtist.split(Regex("""[\s\-_,./()\[\]&+]+""")).filter { it.length >= 2 }

        val scored = candidates.mapNotNull { candidate ->
            val videoId = candidate.youtubeVideoId ?: return@mapNotNull null
            var score = 100
            val candTitle = candidate.title.lowercase().replace('ё', 'е')
            val candCombined = "${candidate.artist.lowercase().replace('ё', 'е')} $candTitle"
            val trCandCombined = transliterateCyrillic(candCombined)

            if (knownArtist && artistTokens.isNotEmpty()) {
                val hasArtistOverlap = candCombined.contains(artistLower) ||
                    trCandCombined.contains(trArtist) ||
                    artistTokens.any { trCandCombined.contains(it) }
                if (!hasArtistOverlap) return@mapNotNull null
            }

            val badKeywords = listOf("cover", "кавер", "karaoke", "караоке", "8d", "slowed", "nightcore", "live", "concert", "tutorial", "piano")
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

            if (candTitle.contains(cleanedTitle.lowercase().take(12))) score += 25
            if (candidate.artist.lowercase().contains(artistLower.take(8))) score += 20

            videoId to score
        }
        return scored.maxByOrNull { it.second }?.first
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
        includeVideoCanvas: Boolean
    ): ResolvedStream? = when (val res = resolvePlayableStreamDetailed(videoId, quality, includeVideoCanvas)) {
        is InnerTubeResolveOutcome.Success -> res.stream
        else -> null
    }

    suspend fun resolvePlayableStreamDetailed(
        videoId: String,
        quality: AudioQuality,
        includeVideoCanvas: Boolean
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
        // ANDROID_VR works without PoToken and avoids full-GET 403 blocks from mobile clients
        when (val vrOutcome = fetchPlayerWithProfile(videoId, vrProfile, quality, includeVideoCanvas)) {
            is InnerTubeResolveOutcome.Success -> return@withContext vrOutcome
            is InnerTubeResolveOutcome.GeoBlocked -> return@withContext vrOutcome
            InnerTubeResolveOutcome.Unavailable -> Unit
        }

        val fallbackProfiles = listOf(
            ClientProfile(
                name = "ANDROID",
                version = "20.10.38",
                userAgent = "com.google.android.youtube/20.10.38 (Linux; U; Android 14; ru_RU) gzip",
                clientId = "3",
                deviceMake = "Google",
                deviceModel = "Pixel 8",
                osName = "Android",
                osVersion = "14"
            ),
            ClientProfile(
                name = "IOS",
                version = "20.10.4",
                userAgent = "com.google.ios.youtube/20.10.4 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)",
                clientId = "5",
                deviceMake = "Apple",
                deviceModel = "iPhone16,2",
                osName = "iPhone",
                osVersion = "18.3.2.22D82"
            )
        )

        coroutineScope {
            val winner = CompletableDeferred<InnerTubeResolveOutcome.Success?>()
            var geoFallback: InnerTubeResolveOutcome.GeoBlocked? = null
            val jobs = fallbackProfiles.map { profile ->
                launch {
                    when (val outcome = fetchPlayerWithProfile(videoId, profile, quality, includeVideoCanvas)) {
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

    private fun isStreamReachable(url: String, userAgent: String): Boolean = runCatching {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", userAgent)
            .header("Range", "bytes=0-4095")
            .get()
            .build()
        fastHttpClient.newCall(req).execute().use { resp ->
            resp.code in 200..299 || resp.code == 206
        }
    }.getOrDefault(false)

    private fun fetchPlayerWithProfile(
        videoId: String,
        profile: ClientProfile,
        quality: AudioQuality,
        includeVideoCanvas: Boolean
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

            val streamingData = root.optJSONObject("streamingData")
                ?: return@runCatching InnerTubeResolveOutcome.Unavailable
            val adaptive = streamingData.optJSONArray("adaptiveFormats") ?: JSONArray()
            val muxed = streamingData.optJSONArray("formats") ?: JSONArray()

            val targetBps = quality.targetBitrateKbps * 1000
            var bestAudioUrl: String? = null
            var bestAudioMime: String? = null
            var bestAudioScore = Int.MIN_VALUE

            var bestVideoUrl: String? = null
            var bestVideoHeightDelta = Int.MAX_VALUE

            fun inspectFormat(obj: JSONObject, isMuxed: Boolean) {
                val url = obj.optString("url").takeIf { it.startsWith("https://") } ?: return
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
                    if (score > bestAudioScore) {
                        bestAudioScore = score
                        bestAudioUrl = url
                        bestAudioMime = mime.substringBefore(";")
                    }
                } else if (isMuxed && bestAudioUrl == null && mime.startsWith("video/mp4")) {
                    bestAudioUrl = url
                    bestAudioMime = "video/mp4"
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

            val finalAudio = bestAudioUrl ?: return@runCatching InnerTubeResolveOutcome.Unavailable
            if (!isStreamReachable(finalAudio, profile.userAgent)) {
                return@runCatching InnerTubeResolveOutcome.Unavailable
            }
            InnerTubeResolveOutcome.Success(
                ResolvedStream(
                    audioUrl = finalAudio,
                    videoCanvasUrl = bestVideoUrl,
                    videoCanvasUserAgent = if (bestVideoUrl != null) profile.userAgent else null,
                    audioUserAgent = profile.userAgent,
                    source = StreamSource.INNERTUBE,
                    youtubeVideoId = videoId,
                    mimeType = bestAudioMime
                )
            )
        }
    }.getOrDefault(InnerTubeResolveOutcome.Unavailable)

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
