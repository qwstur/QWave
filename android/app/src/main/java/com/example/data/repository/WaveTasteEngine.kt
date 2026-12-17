package com.example.data.repository

import com.example.data.model.Track
import com.example.data.model.WaveActivity
import com.example.data.model.WaveCharacter
import com.example.data.model.WaveMood
import com.example.data.model.WaveTuning
import com.example.data.model.upgradeArtworkUrl
import com.example.data.network.InnerTubeClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.random.Random

enum class WaveLanguage(val label: String) {
    ALL("Любой язык"),
    RU("Русский"),
    INTL("Иностранный")
}

enum class WaveNovelty(val label: String) {
    FAMILIAR("Знакомое"),
    BALANCED("Баланс"),
    DISCOVERY("Открытия")
}

data class WaveTasteConfig(
    val tuning: WaveTuning = WaveTuning(),
    val language: WaveLanguage = WaveLanguage.ALL,
    val novelty: WaveNovelty? = null,
    val blockMadkid: Boolean = false,
    val blockPhonk: Boolean = false,
    val airfryerMode: Boolean = false
) {
    val effectiveNovelty: WaveNovelty
        get() = novelty ?: when (tuning.character) {
            WaveCharacter.FAVORITE -> WaveNovelty.FAMILIAR
            WaveCharacter.DISCOVER -> WaveNovelty.DISCOVERY
            else -> WaveNovelty.BALANCED
        }
}

data class WaveSeedProfile(
    val topArtists: List<String>,
    val topGenres: List<String>,
    val genreWeights: Map<String, Double>,
    val medianDurationMs: Long,
    val ruRatio: Double
)

/**
 * Pure taste-driven "Моя волна" engine (NO Yandex Rotor):
 * - Extracts normalized artist keys from BOTH `track.artist` and `"Artist - Title"` prefixes
 *   so uploader/bootleg reuploads cannot flood a wave batch.
 * - Uses YouTube Music `next` (`RDAMVM{videoId}`) taste radio as the primary recommendation stream.
 * - Never runs raw artist-name keyword searches (only genre/mood/activity queries when radio is short).
 * - Enforces global max 1 track per artist per batch + 4-track artist cooldown during interleaving.
 * - Filters spam (`type beat`, `ai cover`, `сниппет`, `минус`, `караоке`), short previews, long mixes,
 *   and respects `mood`, `novelty`, `language`, `excludeLiked`, `blockMadkid`, and `blockPhonk`.
 */
class WaveTasteEngine(
    httpClient: OkHttpClient,
    private val innerTubeClient: InnerTubeClient
) {
    private val fastRadioClient: OkHttpClient = httpClient.newBuilder()
        .connectTimeout(1700, TimeUnit.MILLISECONDS)
        .readTimeout(2800, TimeUnit.MILLISECONDS)
        .callTimeout(3400, TimeUnit.MILLISECONDS)
        .retryOnConnectionFailure(false)
        .build()

    /**
     * Fetches YouTube Music Up Next / Radio (`RDAMVM{videoId}`) recommendations directly
     * from `music.youtube.com/youtubei/v1/next`.
     */
    suspend fun fetchRadioTracks(videoId: String, limit: Int = 24): List<Track> = withContext(Dispatchers.IO) {
        val cleanVid = videoId.trim()
        if (cleanVid.isBlank()) return@withContext emptyList()

        runCatching {
            val payload = JSONObject().apply {
                put("videoId", cleanVid)
                put("playlistId", "RDAMVM$cleanVid")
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

            fastRadioClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching emptyList()
                val root = JSONObject(resp.body?.string().orEmpty())
                val out = mutableListOf<Track>()
                val seenVids = mutableSetOf<String>()
                collectRadioPanelTracks(root, out, seenVids, limit)
                out
            }
        }.getOrDefault(emptyList())
    }

    /**
     * Resolves up to 4 diverse seed tracks (distinct normalized artists, language-aware) to
     * YouTube Music `RDAMVM{videoId}` radio streams and round-robin interleaves them.
     */
    suspend fun fetchSmartRadioTracks(
        seedTracks: List<Track>,
        config: WaveTasteConfig = WaveTasteConfig(),
        limit: Int = 36
    ): List<Track> = withContext(Dispatchers.IO) {
        val safePool = seedTracks.filter {
            it.title.isNotBlank() &&
                !isSpamOrLongMix(it) &&
                (!config.blockMadkid || !isBlockedMadkidTrack(it)) &&
                (!config.blockPhonk || !isBlockedPhonkTrack(it))
        }
        if (safePool.isEmpty()) return@withContext emptyList()

        val langPool = filterByLanguage(safePool, config.language)
        val shuffled = langPool.shuffled()
        val ordered = shuffled.filter { !it.youtubeVideoId.isNullOrBlank() } +
            shuffled.filter { it.youtubeVideoId.isNullOrBlank() }

        val chosenSeeds = mutableListOf<Track>()
        val usedArtistKeys = mutableSetOf<String>()
        for (seed in ordered) {
            val keys = extractTrackArtistKeys(seed)
            if (keys.isNotEmpty() && keys.any { it in usedArtistKeys }) continue
            usedArtistKeys.addAll(keys)
            chosenSeeds.add(seed)
            if (chosenSeeds.size >= 4) break
        }
        if (chosenSeeds.isEmpty()) {
            chosenSeeds.addAll(ordered.take(3))
        }

        val resolvedVids = coroutineScope {
            chosenSeeds.map { seed ->
                async {
                    seed.youtubeVideoId?.takeIf { it.isNotBlank() }
                        ?: withTimeoutOrNull(2_600L) {
                            innerTubeClient.findBestVideoId(seed.artist, seed.title, seed.durationMs)
                        }
                }
            }.awaitAll()
                .filterNotNull()
                .distinct()
                .take(4)
        }
        if (resolvedVids.isEmpty()) return@withContext emptyList()

        val radioLists = coroutineScope {
            resolvedVids.map { vid ->
                async {
                    withTimeoutOrNull(3_400L) { fetchRadioTracks(vid, limit = 20) }.orEmpty()
                }
            }.awaitAll()
        }

        val interleaved = mutableListOf<Track>()
        val seenIds = mutableSetOf<String>()
        val maxLen = radioLists.maxOfOrNull { it.size } ?: 0
        for (i in 0 until maxLen) {
            if (interleaved.size >= limit * 2) break
            for (list in radioLists) {
                val item = list.getOrNull(i) ?: continue
                if (item.id.isBlank() || !seenIds.add(item.id)) continue
                interleaved.add(item)
            }
        }
        interleaved.take(limit)
    }

    /**
     * Progressive "Моя волна" generator without Yandex Rotor.
     * Emits an initial interleaved batch (`isInitial = true`) as soon as `RDAMVM` taste radio
     * provides >= 6 valid tracks (or after the 1,100ms grace window), and only triggers
     * genre/mood discovery searches if radio + anchors are short of [targetSize].
     */
    fun generateWaveProgressive(
        seedTracks: List<Track>,
        fallbackTracks: List<Track>,
        likedTracks: List<Track>,
        offlineTracks: List<Track> = emptyList(),
        recentArtists: List<String> = emptyList(),
        skipCooldowns: Map<String, Long> = emptyMap(),
        config: WaveTasteConfig = WaveTasteConfig(),
        excludeIds: Set<String> = emptySet(),
        offlineOnly: Boolean = false,
        targetSize: Int = 22,
        fetchOnlineFn: (suspend (String) -> List<Track>)? = null
    ): Flow<Result<WaveBatch>> = channelFlow {
        val nowMs = System.currentTimeMillis()
        val likedIdSet = likedTracks.mapTo(HashSet()) { it.id }
        val likedKeySet = likedTracks.mapTo(HashSet()) { normTrackKey(it) }

        fun isExcludedByLike(t: Track): Boolean =
            config.tuning.excludeLiked && (t.id in likedIdSet || normTrackKey(t) in likedKeySet || t.isLiked)

        fun isAllowedCandidate(t: Track): Boolean =
            t.id.isNotBlank() &&
                t.id !in excludeIds &&
                !isShortPreview(t) &&
                !isSpamOrLongMix(t) &&
                !isExcludedByLike(t) &&
                (!config.blockMadkid || !isBlockedMadkidTrack(t)) &&
                (!config.blockPhonk || !isBlockedPhonkTrack(t)) &&
                !isOnSkipCooldown(t, skipCooldowns, nowMs)

        if (offlineOnly) {
            val pool = filterByLanguage(
                (offlineTracks + seedTracks.filter { it.isDownloaded }).distinctBy { it.id },
                config.language
            )
            val eligible = pool.filter { isAllowedCandidate(it) }.ifEmpty {
                pool.filter {
                    (!config.blockMadkid || !isBlockedMadkidTrack(it)) &&
                        (!config.blockPhonk || !isBlockedPhonkTrack(it)) &&
                        !isSpamOrLongMix(it)
                }
            }.shuffled()
            if (eligible.isEmpty()) {
                send(Result.failure(IllegalStateException("В офлайн-режиме нет подходящих треков для «Моей волны»")))
                return@channelFlow
            }
            val capped = enforceGlobalArtistCap(eligible, maxPerArtist = 1, recentArtists = recentArtists)
                .ifEmpty { eligible }
                .take(targetSize)
            send(Result.success(WaveBatch(interleaveWithoutArtistClumping(capped), isInitial = true)))
            return@channelFlow
        }

        val baseSeed = (seedTracks.ifEmpty { fallbackTracks }).filter {
            (!config.blockMadkid || !isBlockedMadkidTrack(it)) &&
                (!config.blockPhonk || !isBlockedPhonkTrack(it)) &&
                !isSpamOrLongMix(it)
        }
        val safeFallback = fallbackTracks.filter {
            (!config.blockMadkid || !isBlockedMadkidTrack(it)) &&
                (!config.blockPhonk || !isBlockedPhonkTrack(it)) &&
                !isSpamOrLongMix(it)
        }
        val langSeed = filterByLanguage(baseSeed.ifEmpty { safeFallback }, config.language)
        val profile = analyzeSeedProfile(langSeed.ifEmpty { baseSeed })
        val novelty = config.effectiveNovelty

        // Pure favorite mode without mood/activity/excludeLiked can start instantaneously from liked tracks
        if (config.tuning.character == WaveCharacter.FAVORITE &&
            likedTracks.size >= 4 &&
            config.tuning.mood == null &&
            config.tuning.activity == null &&
            !config.tuning.excludeLiked &&
            excludeIds.isEmpty()
        ) {
            val safeLiked = filterByLanguage(likedTracks, config.language)
                .filter { isAllowedCandidate(it) }
                .shuffled()
            val capped = enforceGlobalArtistCap(safeLiked, maxPerArtist = 1, recentArtists = recentArtists)
                .ifEmpty { safeLiked }
                .take(targetSize)
            if (capped.isNotEmpty()) {
                send(Result.success(WaveBatch(interleaveWithoutArtistClumping(capped), isInitial = true)))
                return@channelFlow
            }
        }

        val seedKeys = baseSeed.mapTo(HashSet()) { normTrackKey(it) }
        val usedIds = HashSet<String>(excludeIds)
        val usedKeys = HashSet<String>()
        val globalArtistCounts = HashMap<String, Int>()
        for (rawArt in recentArtists) {
            for (part in splitArtists(rawArt)) {
                val k = normArtistKey(part)
                if (k.isNotBlank()) {
                    globalArtistCounts[k] = maxOf(1, globalArtistCounts[k] ?: 0)
                }
            }
        }

        fun canAcceptArtist(t: Track, maxPerArtist: Int = 1): Boolean {
            val keys = extractTrackArtistKeys(t)
            if (keys.isEmpty()) return true
            return keys.all { (globalArtistCounts[it] ?: 0) < maxPerArtist }
        }

        fun recordAccepted(t: Track) {
            usedIds.add(t.id)
            usedKeys.add(normTrackKey(t))
            for (k in extractTrackArtistKeys(t)) {
                globalArtistCounts[k] = (globalArtistCounts[k] ?: 0) + 1
            }
        }

        val anchorsCount = when {
            config.tuning.excludeLiked -> 0
            novelty == WaveNovelty.FAMILIAR -> ((targetSize * 0.45).toInt() + 1).coerceAtMost(targetSize / 2)
            novelty == WaveNovelty.DISCOVERY -> 0
            else -> ((targetSize * 0.14).toInt() + 1).coerceAtMost(4)
        }

        val chosenAnchors = mutableListOf<Track>()
        if (anchorsCount > 0) {
            val anchorPool = langSeed.filter { it.id !in usedIds && isAllowedCandidate(it) }.shuffled()
            for (t in anchorPool) {
                if (chosenAnchors.size >= anchorsCount) break
                val key = normTrackKey(t)
                if (t.id in usedIds || key in usedKeys) continue
                if (!canAcceptArtist(t, maxPerArtist = 1)) continue
                recordAccepted(t)
                chosenAnchors.add(t)
            }
        }

        val radioAccepted = mutableListOf<Track>()
        val discovered = mutableListOf<Track>()

        fun acceptDistinctList(list: List<Track>, out: MutableList<Track>, maxPerArtist: Int = 1) {
            for (item in filterByLanguage(list, config.language)) {
                if (!isAllowedCandidate(item)) continue
                if (novelty == WaveNovelty.DISCOVERY && normTrackKey(item) in seedKeys) continue
                val key = normTrackKey(item)
                if (item.id in usedIds || key in usedKeys) continue
                if (!canAcceptArtist(item, maxPerArtist)) continue
                recordAccepted(item)
                out.add(item)
            }
        }

        fun scoreAndAcceptOnline(rawList: List<Track>) {
            val langPool = filterByLanguage(rawList, config.language)
            val scored = mutableListOf<Pair<Track, Double>>()
            for (cand in langPool) {
                if (!isAllowedCandidate(cand)) continue
                val key = normTrackKey(cand)
                if (cand.id in usedIds || key in usedKeys) continue
                if (novelty == WaveNovelty.DISCOVERY && key in seedKeys) continue

                var score = Random.nextDouble(0.0, 4.5)
                for (g in extractGenreTags(cand)) {
                    score += (profile.genreWeights[g] ?: 0.0) * 1.1
                }
                score += moodBoostScore(cand, config.tuning.mood, config.tuning.activity, config.blockPhonk)
                if (config.airfryerMode) {
                    val hay = "${cand.title} ${cand.artist}"
                    if (!config.blockPhonk && AIRFRYER_PHONK_REGEX.containsMatchIn(hay)) {
                        score += 4.5
                    } else if (AIRFRYER_ALT_REGEX.containsMatchIn(hay)) {
                        score += 4.5
                    }
                }
                scored.add(cand to score)
            }
            scored.sortByDescending { it.second }
            for ((cand, _) in scored) {
                val key = normTrackKey(cand)
                if (cand.id in usedIds || key in usedKeys) continue
                if (!canAcceptArtist(cand, maxPerArtist = 1)) continue
                recordAccepted(cand)
                discovered.add(cand)
            }
        }

        val stateMutex = Mutex()
        val initialEmitted = AtomicBoolean(false)
        val emittedIds = HashSet<String>()

        suspend fun tryEmitInitial(force: Boolean = false) {
            stateMutex.lock()
            try {
                if (initialEmitted.get()) return
                val primaryPool = radioAccepted.filter { it.id !in emittedIds }
                val poolSoFar = if (primaryPool.size >= 4 || force) {
                    (primaryPool + chosenAnchors + if (force) discovered else emptyList())
                        .filter { it.id !in emittedIds }
                } else {
                    emptyList()
                }
                if (poolSoFar.size >= 6 || (force && poolSoFar.isNotEmpty())) {
                    initialEmitted.set(true)
                    val takeNow = poolSoFar.take(targetSize)
                    takeNow.forEach { emittedIds.add(it.id) }
                    val wave = interleaveWithoutArtistClumping(takeNow)
                    send(Result.success(WaveBatch(wave, isInitial = true)))
                }
            } finally {
                stateMutex.unlock()
            }
        }

        val radioSeeds = (langSeed.ifEmpty { baseSeed }).ifEmpty { safeFallback }
        val onlineSearchFn: suspend (String) -> List<Track> = fetchOnlineFn ?: { q ->
            innerTubeClient.searchMusicTracks(q, limit = 16).getOrDefault(emptyList())
        }

        coroutineScope {
            val radioRaw = withTimeoutOrNull(3_800L) {
                fetchSmartRadioTracks(radioSeeds, config, limit = 36)
            }.orEmpty()
            stateMutex.withLock {
                acceptDistinctList(radioRaw, radioAccepted, maxPerArtist = 1)
            }
            if (radioAccepted.size >= 6) {
                tryEmitInitial(force = false)
            }

            val currentTotal = stateMutex.withLock {
                radioAccepted.size + chosenAnchors.size
            }

            // Only run genre/mood search fallback if RDAMVM taste radio + anchors didn't fill targetSize
            if (currentTotal < targetSize) {
                val graceTimer = launch {
                    delay(1_150L)
                    if (!initialEmitted.get()) {
                        tryEmitInitial(force = true)
                    }
                }
                val queries = buildWaveQueries(profile, config)
                withTimeoutOrNull(2_800L) {
                    queries.map { q ->
                        async {
                            val list = runCatching { onlineSearchFn(q) }.getOrDefault(emptyList())
                            if (list.isNotEmpty()) {
                                stateMutex.withLock {
                                    scoreAndAcceptOnline(list)
                                }
                                if (!initialEmitted.get() && (radioAccepted.size + discovered.size >= 6)) {
                                    tryEmitInitial(force = true)
                                }
                            }
                        }
                    }.awaitAll()
                }
                graceTimer.cancel()
            }
        }

        val finalBatch: List<Track>
        val wasInitialAlreadyEmitted: Boolean
        stateMutex.lock()
        try {
            wasInitialAlreadyEmitted = initialEmitted.get()
            val remainingRadio = radioAccepted.filter { it.id !in emittedIds }
            val remainingAnchors = chosenAnchors.filter { it.id !in emittedIds }
            val remainingDiscovered = discovered.filter { it.id !in emittedIds }

            val targetRemaining = (targetSize - emittedIds.size).coerceAtLeast(0)
            val combined = mutableListOf<Track>()
            combined.addAll(remainingRadio)
            if (combined.size < targetRemaining) {
                combined.addAll(remainingAnchors.take(targetRemaining - combined.size))
            }
            if (combined.size < targetRemaining) {
                combined.addAll(remainingDiscovered.take(targetRemaining - combined.size))
            }

            // Last-resort fallback only if nothing has been emitted yet and pool is still short
            if (!wasInitialAlreadyEmitted && combined.size < targetSize) {
                val extraPool = filterByLanguage((baseSeed + safeFallback).distinctBy { it.id }, config.language)
                    .filter {
                        it.id !in usedIds &&
                            normTrackKey(it) !in usedKeys &&
                            isAllowedCandidate(it) &&
                            canAcceptArtist(it, maxPerArtist = 2)
                    }
                    .shuffled()
                for (extra in extraPool.take(targetSize - combined.size)) {
                    recordAccepted(extra)
                    combined.add(extra)
                }
            }

            finalBatch = if (combined.isNotEmpty()) {
                interleaveWithoutArtistClumping(combined.take(targetRemaining))
            } else {
                emptyList()
            }
        } finally {
            stateMutex.unlock()
        }

        if (!wasInitialAlreadyEmitted) {
            if (finalBatch.isNotEmpty()) {
                send(Result.success(WaveBatch(finalBatch, isInitial = true)))
            } else {
                send(Result.failure(IllegalStateException("Не удалось запустить «Мою волну». Проверьте подключение к сети.")))
            }
        } else if (finalBatch.isNotEmpty()) {
            send(Result.success(WaveBatch(finalBatch, isInitial = false)))
        }
    }

    /**
     * Builds a clean playlist-seeded wave queue using `RDAMVM{videoId}` taste radio
     * + genre/mood fallback (never raw artist-name keyword pollution).
     */
    suspend fun buildWaveFromPlaylist(
        playlistTracks: List<Track>,
        config: WaveTasteConfig = WaveTasteConfig(),
        excludeTrackIds: Set<String> = emptySet(),
        offlineOnly: Boolean = false,
        offlineFallbackTracks: List<Track> = emptyList(),
        targetSize: Int = 24,
        fetchOnlineFn: (suspend (String) -> List<Track>)? = null
    ): Result<List<Track>> = withContext(Dispatchers.IO) {
        if (playlistTracks.isEmpty()) {
            return@withContext Result.failure(IllegalStateException("В плейлисте пока нет треков для волны"))
        }
        val merged = mutableListOf<Track>()
        var lastErr: Throwable? = null
        generateWaveProgressive(
            seedTracks = playlistTracks,
            fallbackTracks = playlistTracks + offlineFallbackTracks,
            likedTracks = emptyList(),
            offlineTracks = (playlistTracks.filter { it.isDownloaded } + offlineFallbackTracks).distinctBy { it.id },
            config = config,
            excludeIds = excludeTrackIds,
            offlineOnly = offlineOnly,
            targetSize = targetSize,
            fetchOnlineFn = fetchOnlineFn
        ).collect { res ->
            res.onSuccess { merged.addAll(it.tracks) }
                .onFailure { lastErr = it }
        }
        val distinct = merged.distinctBy { it.id }
        if (distinct.isNotEmpty()) {
            Result.success(interleaveWithoutArtistClumping(distinct.take(targetSize)))
        } else {
            Result.failure(lastErr ?: IllegalStateException("Не удалось собрать волну по плейлисту"))
        }
    }

    private fun collectRadioPanelTracks(
        node: Any?,
        out: MutableList<Track>,
        seenVids: MutableSet<String>,
        limit: Int
    ) {
        if (node == null || out.size >= limit) return
        when (node) {
            is JSONObject -> {
                val p = node.optJSONObject("playlistPanelVideoRenderer")
                if (p != null) {
                    val vid = p.optString("videoId").trim()
                    val title = extractRunsText(p.optJSONObject("title"))
                    if (vid.isNotBlank() && title.isNotBlank() && seenVids.add(vid)) {
                        val runs = p.optJSONObject("longBylineText")?.optJSONArray("runs")
                            ?: p.optJSONObject("shortBylineText")?.optJSONArray("runs")
                        val parts = mutableListOf<String>()
                        if (runs != null) {
                            for (i in 0 until runs.length()) {
                                val t = runs.optJSONObject(i)?.optString("text")?.trim().orEmpty()
                                if (t.isNotEmpty() && t != "•" && t != "·") {
                                    parts.add(t)
                                }
                            }
                        }
                        val durFromRun = parts.lastOrNull { DURATION_REGEX.matches(it) }
                        val lengthText = extractRunsText(p.optJSONObject("lengthText")).ifBlank { durFromRun.orEmpty() }
                        val artist = parts.firstOrNull {
                            it != durFromRun &&
                                !YEAR_REGEX.matches(it) &&
                                !VIEWS_REGEX.containsMatchIn(it)
                        }?.ifBlank { "YouTube Music" } ?: "YouTube Music"

                        val thumbs = p.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
                        val rawThumb = if (thumbs != null && thumbs.length() > 0) {
                            thumbs.optJSONObject(thumbs.length() - 1)?.optString("url")
                        } else null
                        val coverUrl = upgradeArtworkUrl(rawThumb)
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
                    collectRadioPanelTracks(node.opt(keys.next()), out, seenVids, limit)
                }
            }
            is JSONArray -> {
                for (i in 0 until node.length()) {
                    if (out.size >= limit) break
                    collectRadioPanelTracks(node.opt(i), out, seenVids, limit)
                }
            }
        }
    }

    private fun extractRunsText(obj: JSONObject?): String {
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

    private fun parseDurationMs(text: String?): Long {
        if (text.isNullOrBlank()) return 0L
        val parts = text.trim().split(":").mapNotNull { it.toLongOrNull() }
        return when (parts.size) {
            2 -> (parts[0] * 60L + parts[1]) * 1000L
            3 -> (parts[0] * 3600L + parts[1] * 60L + parts[2]) * 1000L
            else -> 0L
        }
    }

    private fun moodBoostScore(
        track: Track,
        mood: WaveMood?,
        activity: WaveActivity?,
        blockPhonk: Boolean
    ): Double {
        if (mood == null && activity == null) return 0.0
        val hay = "${track.title} ${track.artist} ${track.album}".lowercase()
        var boost = 0.0
        when (mood) {
            WaveMood.ENERGETIC -> if (Regex("""\b(dance|electronic|edm|house|dnb|remix|bass|upbeat)\b""").containsMatchIn(hay)) boost += 2.5
            WaveMood.HAPPY -> if (Regex("""\b(pop|dance|happy|summer|disco|funk)\b""").containsMatchIn(hay)) boost += 2.5
            WaveMood.CALM -> if (Regex("""\b(chill|lo-fi|lofi|ambient|acoustic|calm|sleep)\b""").containsMatchIn(hay)) boost += 2.5
            WaveMood.SAD -> if (Regex("""\b(sad|slow|indie|post-punk|melanchol|пост-панк)\b""").containsMatchIn(hay)) boost += 2.5
            null -> Unit
        }
        when (activity) {
            WaveActivity.WORK -> if (Regex("""\b(instrumental|lo-fi|lofi|ambient|focus|study)\b""").containsMatchIn(hay)) boost += 2.5
            WaveActivity.DRIVE -> if (Regex("""\b(synthwave|retrowave|drive|night|rock|indie)\b""").containsMatchIn(hay)) boost += 2.5
            WaveActivity.WORKOUT -> {
                if (!blockPhonk && Regex("""\b(phonk|drift|bass|gym|workout)\b""").containsMatchIn(hay)) boost += 2.5
                else if (Regex("""\b(bass|workout|edm|dnb|rock|trap)\b""").containsMatchIn(hay)) boost += 2.5
            }
            null -> Unit
        }
        return boost
    }

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private const val WEB_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/134.0.0.0 Safari/537.36"

        private val CYRILLIC_REGEX = Regex("""[а-яё]""", RegexOption.IGNORE_CASE)
        private val DURATION_REGEX = Regex("""^(?:\d+:)?\d{1,2}:\d{2}$""")
        private val YEAR_REGEX = Regex("""^\d{4}$""")
        private val VIEWS_REGEX = Regex("""^(?:views|просмотр)""", RegexOption.IGNORE_CASE)
        private val ARTIST_SPLIT_REGEX = Regex("""(?:\s*(?:,|&|×|;)\s*|\s+(?:feat\.?|ft\.?|x)\s+)""", RegexOption.IGNORE_CASE)
        private val NON_ALNUM_REGEX = Regex("""[^\p{L}\p{Nd}]+""")
        private val MULTI_SPACE_REGEX = Regex("""\s+""")
        private val TITLE_DASH_ARTIST_REGEX = Regex("""^([^—–\-|]{2,40})\s*[—–\-]\s+.+""")
        private val BRACKETS_NOISE_REGEX = Regex("""\([^)]*\)|\[[^\]]*]""")
        private val FEAT_TOKEN_REGEX = Regex("""\b(?:feat\.?|ft\.?)\b""", RegexOption.IGNORE_CASE)

        private val GENERIC_ARTIST_KEYS = setOf(
            "youtube",
            "youtube music",
            "soundcloud",
            "hitmo",
            "audius",
            "saavn",
            "unknown",
            "неизвестный исполнитель"
        )

        private val MADKID_REGEX = Regex(
            """(?:^|[^a-zа-яё0-9])(mad\s*k[i1]d|m[a1]dk[i1]d|m1k[i1]d|моткид|мадкид|м[а1]дкид|м1кид|мэдкид)(?:$|[^a-zа-яё0-9])""",
            RegexOption.IGNORE_CASE
        )

        private val PHONK_REGEX = Regex(
            """(phonk|фонк|drift|дрифт|cowbell|memphis|lxst|kordhell|dvrst|hensonn|moondeity|ghostface\s*playa|kslv|mupp|raizhell|pharmacist|shadxwbxrn|interworld|dxrk|zwe1hvndxr|hxlxst|automotivo|montagem|brazilian\s*funk|funk\s+(?:ultra|super|slowed|do\s+bounce)|\bmtg\b)""",
            RegexOption.IGNORE_CASE
        )

        private val SPAM_OR_LONG_MIX_REGEX = Regex(
            """\b(?:dj\s*mix|megamix|continuous\s*mix|full\s*album|mix\s+by|live\s+set|podcast|type\s+beat|ai\s+cover)\b|сниппет|минус|караоке""",
            RegexOption.IGNORE_CASE
        )

        private val AIRFRYER_PHONK_REGEX = Regex("""\b(phonk|drift)\b""", RegexOption.IGNORE_CASE)
        private val AIRFRYER_ALT_REGEX = Regex("""\b(remix|bass|house|dnb|dance|electronic|аэрогриль)\b""", RegexOption.IGNORE_CASE)

        private data class GenreRule(
            val tag: String,
            val regex: Regex,
            val query: String
        )

        private val GENRE_RULES = listOf(
            GenreRule("phonk", Regex("""\b(phonk|drift|cowbell|memphis|lxst|kordhell|фонк|дрифт)\b""", RegexOption.IGNORE_CASE), "phonk drift bass"),
            GenreRule("rap", Regex("""\b(rap|hip[\s-]?hop|trap|drill|freestyle|рэп|трэп|хип-хоп|биты)\b""", RegexOption.IGNORE_CASE), "rap hip-hop trap"),
            GenreRule("rock", Regex("""\b(rock|metal|punk|grunge|metalcore|рок|метал|панк|гитар)\b""", RegexOption.IGNORE_CASE), "rock alternative metal"),
            GenreRule("indie", Regex("""\b(indie|alt|dream[\s-]?pop|shoegaze|инди)\b""", RegexOption.IGNORE_CASE), "indie rock dream pop"),
            GenreRule("electronic", Regex("""\b(house|techno|edm|dnb|drum|dubstep|electro|club|дип|хаус|техно|электро)\b""", RegexOption.IGNORE_CASE), "electronic house dnb"),
            GenreRule("synthwave", Regex("""\b(synthwave|retrowave|cyberpunk|outrun|синтвейв)\b""", RegexOption.IGNORE_CASE), "synthwave retrowave"),
            GenreRule("lofi", Regex("""\b(lofi|lo-fi|chill|ambient|study|sleep|лоуфай|чилл|спокойн)\b""", RegexOption.IGNORE_CASE), "lofi chill ambient"),
            GenreRule("remix", Regex("""\b(remix|slowed|reverb|nightcore|sped[\s-]?up|mashup|ремикс)\b""", RegexOption.IGNORE_CASE), "remix slowed reverb"),
            GenreRule("pop", Regex("""\b(pop|dance|поп|танц)\b""", RegexOption.IGNORE_CASE), "pop dance hits")
        )

        fun splitArtists(artistStr: String?): List<String> {
            val raw = artistStr?.trim().orEmpty()
            if (raw.isBlank()) return emptyList()
            return raw.split(ARTIST_SPLIT_REGEX)
                .map { it.trim() }
                .filter { it.length >= 2 && !it.equals("неизвестный исполнитель", ignoreCase = true) && !it.equals("unknown", ignoreCase = true) }
        }

        fun normArtistKey(name: String?): String {
            return name.orEmpty()
                .lowercase()
                .replace('ё', 'е')
                .replace(NON_ALNUM_REGEX, " ")
                .replace(MULTI_SPACE_REGEX, " ")
                .trim()
        }

        /**
         * Extracts normalized artist keys from BOTH `track.artist` and `"Artist - Title"` prefix
         * in `track.title` to catch uploader/bootleg reuploads (e.g. Locked23 uploading "Young Blessy - ...").
         */
        fun extractTrackArtistKeys(track: Track): Set<String> {
            val keys = LinkedHashSet<String>()
            for (part in splitArtists(track.artist)) {
                val k = normArtistKey(part)
                if (k.length >= 2 && k !in GENERIC_ARTIST_KEYS) {
                    keys.add(k)
                }
            }
            val dashMatch = TITLE_DASH_ARTIST_REGEX.find(track.title.trim())
            if (dashMatch != null) {
                val prefix = dashMatch.groupValues[1]
                for (part in splitArtists(prefix)) {
                    val k = normArtistKey(part)
                    if (k.length >= 2 && k !in GENERIC_ARTIST_KEYS) {
                        keys.add(k)
                    }
                }
            }
            return keys
        }

        fun normTrackKey(track: Track): String {
            val cleanA = cleanFeedbackPart(track.artist)
            val cleanT = cleanFeedbackPart(track.title)
            return "$cleanA|$cleanT"
        }

        private fun cleanFeedbackPart(value: String): String {
            return value.lowercase()
                .replace('ё', 'е')
                .replace(BRACKETS_NOISE_REGEX, " ")
                .replace(FEAT_TOKEN_REGEX, " ")
                .replace(NON_ALNUM_REGEX, " ")
                .replace(MULTI_SPACE_REGEX, " ")
                .trim()
        }

        fun isRussianTrack(track: Track): Boolean =
            CYRILLIC_REGEX.containsMatchIn("${track.title} ${track.artist}")

        fun isShortPreview(track: Track): Boolean =
            track.durationMs in 1L until 45_000L

        fun isSpamOrLongMix(track: Track): Boolean =
            track.durationMs > 600_000L || SPAM_OR_LONG_MIX_REGEX.containsMatchIn(track.title)

        fun isBlockedMadkidTrack(track: Track): Boolean =
            MADKID_REGEX.containsMatchIn("${track.artist} ${track.title}")

        fun isBlockedPhonkTrack(track: Track): Boolean =
            PHONK_REGEX.containsMatchIn("${track.title} ${track.artist} ${track.album}")

        fun isOnSkipCooldown(
            track: Track,
            skipCooldowns: Map<String, Long>,
            nowMs: Long = System.currentTimeMillis()
        ): Boolean {
            if (skipCooldowns.isEmpty()) return false
            val rawKey = "${track.artist.lowercase().trim()}|${track.title.lowercase().trim()}"
            val cleanKey = normTrackKey(track)
            val until = maxOf(skipCooldowns[rawKey] ?: 0L, skipCooldowns[cleanKey] ?: 0L)
            return until > nowMs
        }

        fun filterByLanguage(tracks: List<Track>, language: WaveLanguage): List<Track> {
            if (language == WaveLanguage.ALL) return tracks
            val filtered = tracks.filter { t ->
                if (language == WaveLanguage.RU) isRussianTrack(t) else !isRussianTrack(t)
            }
            return if (filtered.size >= 3) filtered else tracks
        }

        fun extractGenreTags(track: Track): List<String> {
            val hay = "${track.title} ${track.artist} ${track.album}"
            val tags = mutableListOf<String>()
            for (rule in GENRE_RULES) {
                if (rule.regex.containsMatchIn(hay)) tags.add(rule.tag)
            }
            if (tags.isEmpty() && isRussianTrack(track)) {
                tags.add("ru-pop")
            }
            return tags
        }

        fun analyzeSeedProfile(seedTracks: List<Track>): WaveSeedProfile {
            val artistWeights = LinkedHashMap<String, Double>()
            val genreWeights = LinkedHashMap<String, Double>()
            var ruCount = 0
            val durations = mutableListOf<Long>()

            seedTracks.forEachIndexed { idx, t ->
                val recencyWeight = 1.0 + maxOf(0, 20 - idx) * 0.05 + if (t.isLiked) 0.6 else 0.0
                for (art in splitArtists(t.artist)) {
                    artistWeights[art] = (artistWeights[art] ?: 0.0) + recencyWeight
                }
                for (g in extractGenreTags(t)) {
                    genreWeights[g] = (genreWeights[g] ?: 0.0) + recencyWeight
                }
                if (isRussianTrack(t)) ruCount++
                if (t.durationMs > 20_000L) durations.add(t.durationMs)
            }

            val topArtists = artistWeights.entries
                .sortedByDescending { it.value }
                .take(24)
                .map { it.key }
            val topGenres = genreWeights.entries
                .sortedByDescending { it.value }
                .take(5)
                .map { it.key }

            durations.sort()
            val medianDurationMs = if (durations.isNotEmpty()) durations[durations.size / 2] else 190_000L
            val ruRatio = if (seedTracks.isNotEmpty()) ruCount.toDouble() / seedTracks.size else 0.5

            return WaveSeedProfile(
                topArtists = topArtists,
                topGenres = topGenres,
                genreWeights = genreWeights,
                medianDurationMs = medianDurationMs,
                ruRatio = ruRatio
            )
        }

        /**
         * Builds up to 3 genre/mood/activity/language queries for discovery fallback.
         * Never emits raw artist-name searches that attract random uploader bootlegs.
         */
        fun buildWaveQueries(profile: WaveSeedProfile, config: WaveTasteConfig): List<String> {
            val langHint = when (config.language) {
                WaveLanguage.RU -> "русские треки"
                WaveLanguage.INTL -> "english indie electronic"
                WaveLanguage.ALL -> ""
            }

            val queries = mutableListOf<String>()
            val allowedGenres = profile.topGenres
                .filterNot { config.blockPhonk && it == "phonk" }
                .shuffled()

            val modifiers = listOf("", "2025", "hits", "vibe", "mix")
            for (gTag in allowedGenres.take(2)) {
                val rule = GENRE_RULES.firstOrNull { it.tag == gTag } ?: continue
                val mod = modifiers.random()
                val q = listOf(rule.query, langHint, mod).filter { it.isNotBlank() }.joinToString(" ").trim()
                if (q.isNotBlank()) queries.add(q)
            }

            if (config.airfryerMode) {
                queries.add(if (config.blockPhonk) "electronic dance remix bass" else "phonk drift remix bass")
            }

            val moodQuery = when {
                config.tuning.activity != null && config.tuning.mood != null ->
                    "${config.tuning.activity.searchHint} ${config.tuning.mood.searchHint.substringBefore(" ")}"
                config.tuning.activity != null -> config.tuning.activity.searchHint
                config.tuning.mood != null -> config.tuning.mood.searchHint
                config.tuning.character != null -> config.tuning.character.searchHint
                else -> "top hits electronic indie"
            }.let { base ->
                if (config.blockPhonk) {
                    base.replace(Regex("""\bphonk\b""", RegexOption.IGNORE_CASE), "electronic").trim()
                } else {
                    base
                }
            }

            val discovery = listOf(moodQuery, langHint).filter { it.isNotBlank() }.joinToString(" ").trim()
            if (discovery.isNotBlank()) queries.add(discovery)

            val cleaned = queries.map { it.trim() }.filter { it.isNotBlank() }.distinct()
            return if (cleaned.isNotEmpty()) {
                cleaned.take(3)
            } else {
                listOf("популярная музыка хиты 2025", "top hits indie electronic")
            }
        }

        fun enforceGlobalArtistCap(
            tracks: List<Track>,
            maxPerArtist: Int = 1,
            recentArtists: List<String> = emptyList()
        ): List<Track> {
            val counts = HashMap<String, Int>()
            for (raw in recentArtists) {
                for (part in splitArtists(raw)) {
                    val k = normArtistKey(part)
                    if (k.isNotBlank()) counts[k] = maxOf(1, counts[k] ?: 0)
                }
            }
            val out = mutableListOf<Track>()
            val seenIds = HashSet<String>()
            val seenKeys = HashSet<String>()
            for (t in tracks) {
                val tk = normTrackKey(t)
                if (!seenIds.add(t.id) || !seenKeys.add(tk)) continue
                val keys = extractTrackArtistKeys(t)
                if (keys.isNotEmpty() && keys.any { (counts[it] ?: 0) >= maxPerArtist }) continue
                for (k in keys) {
                    counts[k] = (counts[k] ?: 0) + 1
                }
                out.add(t)
            }
            return out
        }

        /**
         * Spreads tracks so any artist key (from `track.artist` or `"Artist - Title"` prefix)
         * respects a [cooldownWindow]-track cooldown (default 4) whenever possible.
         */
        fun interleaveWithoutArtistClumping(
            tracks: List<Track>,
            cooldownWindow: Int = 4
        ): List<Track> {
            if (tracks.size <= 1) return tracks
            val pool = tracks.toMutableList()
            val out = ArrayList<Track>(tracks.size)
            val recentTrackArtists = ArrayDeque<Set<String>>()

            while (pool.isNotEmpty()) {
                var pickIdx = pool.indexOfFirst { t ->
                    val keys = extractTrackArtistKeys(t)
                    keys.isEmpty() || recentTrackArtists.none { prev -> keys.any { it in prev } }
                }
                if (pickIdx < 0) {
                    val lastKeys = recentTrackArtists.lastOrNull().orEmpty()
                    pickIdx = pool.indexOfFirst { t ->
                        val keys = extractTrackArtistKeys(t)
                        keys.isEmpty() || keys.none { it in lastKeys }
                    }
                }
                if (pickIdx < 0) pickIdx = 0
                val picked = pool.removeAt(pickIdx)
                out.add(picked)
                val pickedKeys = extractTrackArtistKeys(picked)
                if (pickedKeys.isNotEmpty()) {
                    recentTrackArtists.addLast(pickedKeys)
                    while (recentTrackArtists.size > cooldownWindow) {
                        recentTrackArtists.removeFirst()
                    }
                }
            }
            return out
        }
    }
}
