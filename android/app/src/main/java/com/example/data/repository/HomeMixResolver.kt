package com.example.data.repository

import com.example.data.local.MusicDao
import com.example.data.local.SecureTokenStore
import com.example.data.local.SettingsStore
import com.example.data.local.toDomain
import com.example.data.model.AppSettings
import com.example.data.model.HomeMixCard
import com.example.data.model.Playlist
import com.example.data.model.Track
import com.example.data.model.WaveTuning
import com.example.data.network.InnerTubeClient
import com.example.data.network.MultiSourceAudioClient
import com.example.data.network.YandexEditorialPlaylist
import com.example.data.network.YandexGeoBlockedException
import com.example.data.network.YandexHomeLandingData
import com.example.data.network.YandexMusicClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.Calendar
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

data class ResolvedMixResult(
    val mix: HomeMixCard,
    val tracks: List<Track>,
    val sourceLabel: String,
    val isFallback: Boolean = false
)

data class HomeContentBundle(
    val mixes: List<HomeMixCard>,
    val chartTracks: List<Track>,
    val yandexPlaylists: List<YandexEditorialPlaylist> = emptyList(),
    val isGeoBlocked: Boolean = false
)

/**
 * Resolves Home screen personalized mixes, editorial playlists ("Плейлист дня",
 * "Плейлисты для вас", "Премьеры", "Чарт", "Поток по настроению") and charts with
 * automatic fallback to library seeds, Deezer public API, MultiSourceAudioClient,
 * and InnerTubeClient whenever Yandex Music returns HTTP 451 / empty / no-token.
 */
class HomeMixResolver(
    private val dao: MusicDao,
    private val tokenStore: SecureTokenStore,
    private val settingsStore: SettingsStore,
    private val httpClient: OkHttpClient,
    private val yandexClient: YandexMusicClient,
    private val innerTubeClient: InnerTubeClient,
    private val multiSourceClient: MultiSourceAudioClient
) {

    private data class YandexPlaylistRef(
        val ownerUid: String,
        val kind: Long,
        val kindTag: String
    )

    private data class CachedMixEntry(
        val result: ResolvedMixResult,
        val cachedAtMs: Long
    )

    private val fastHttpClient: OkHttpClient by lazy {
        httpClient.newBuilder()
            .connectTimeout(2500, TimeUnit.MILLISECONDS)
            .readTimeout(3500, TimeUnit.MILLISECONDS)
            .callTimeout(4200, TimeUnit.MILLISECONDS)
            .retryOnConnectionFailure(false)
            .build()
    }

    private val mixTracksCache = ConcurrentHashMap<String, CachedMixEntry>()
    private val yandexMixRefs = ConcurrentHashMap<String, YandexPlaylistRef>()

    @Volatile
    private var cachedLanding: Pair<Long, YandexHomeLandingData>? = null

    @Volatile
    private var yandexGeoBlockedUntilMs: Long = 0L

    fun getCachedMixTracks(mixId: String): List<Track>? {
        val entry = mixTracksCache[mixId] ?: return null
        if (System.currentTimeMillis() - entry.cachedAtMs > MIX_CACHE_TTL_MS) return null
        return entry.result.tracks
    }

    suspend fun loadHomeContent(
        forceRefresh: Boolean = false,
        isNetworkAvailable: Boolean = true
    ): Result<HomeContentBundle> = withContext(Dispatchers.IO) {
        val settings = settingsStore.settingsFlow.first()
        val liked = filterAllowedTracks(dao.observeLikedTracks().first().map { it.toDomain() }, settings)
        val recent = filterAllowedTracks(dao.observeRecentTracks().first().map { it.toDomain() }, settings)

        if (settings.offlineModeOnly || !isNetworkAvailable) {
            val offlineTracks = filterAllowedTracks(
                dao.getDownloadedTracks().map { it.toDomain() } + liked + recent,
                settings
            ).distinctBy { it.id }
            val mixes = buildCuratedMixes(liked = liked, recent = recent)
            return@withContext Result.success(
                HomeContentBundle(
                    mixes = mixes,
                    chartTracks = offlineTracks.take(15),
                    yandexPlaylists = emptyList(),
                    isGeoBlocked = false
                )
            )
        }

        val token = tokenStore.getYandexToken()
        val likedIds = liked.mapNotNull { it.yandexId }.toSet()

        val landing = fetchLandingCached(token, likedIds, forceRefresh)
        val isGeoBlocked = landing?.isGeoBlocked == true || isYandexGeoBlocked()

        val yandexPlaylists = buildList {
            landing?.personalPlaylists?.let { addAll(it) }
            landing?.editorialPlaylists?.let { addAll(it) }
        }.distinctBy { "${it.ownerUid}_${it.kind}" }

        val yandexMixCards = yandexPlaylists.take(10).mapIndexed { index, pl ->
            val cardId = mapYandexTagToMixId(pl.kindTag, pl.title) ?: "ym_pl_${pl.ownerUid}_${pl.kind}"
            yandexMixRefs[cardId] = YandexPlaylistRef(pl.ownerUid, pl.kind, pl.kindTag)
            if (pl.tracks.isNotEmpty()) {
                val filtered = filterAllowedTracks(pl.tracks, settings)
                if (filtered.isNotEmpty()) {
                    mixTracksCache[cardId] = CachedMixEntry(
                        result = ResolvedMixResult(
                            mix = HomeMixCard(
                                id = cardId,
                                title = pl.title,
                                subtitle = pl.subtitle.ifBlank { "Яндекс Музыка" },
                                queryHint = pl.title,
                                accentHex = ACCENT_PALETTE[index % ACCENT_PALETTE.size],
                                coverUrl = pl.coverUrl
                            ),
                            tracks = filtered,
                            sourceLabel = "Яндекс Музыка",
                            isFallback = false
                        ),
                        cachedAtMs = System.currentTimeMillis()
                    )
                }
            }
            HomeMixCard(
                id = cardId,
                title = pl.title,
                subtitle = pl.subtitle.ifBlank { "Персональная подборка" },
                queryHint = pl.title,
                accentHex = ACCENT_PALETTE[index % ACCENT_PALETTE.size],
                coverUrl = pl.coverUrl
            )
        }

        val curated = buildCuratedMixes(liked = liked, recent = recent)
        val mergedMixes = mergeMixLists(yandexMixCards, curated)

        val chartTracks = resolveTrendingChart(
            forceRefresh = forceRefresh,
            preloadedLanding = landing,
            isNetworkAvailable = isNetworkAvailable
        ).getOrDefault(emptyList())

        Result.success(
            HomeContentBundle(
                mixes = mergedMixes,
                chartTracks = chartTracks,
                yandexPlaylists = yandexPlaylists,
                isGeoBlocked = isGeoBlocked
            )
        )
    }

    suspend fun resolveTrendingChart(
        forceRefresh: Boolean = false,
        preloadedLanding: YandexHomeLandingData? = null,
        isNetworkAvailable: Boolean = true
    ): Result<List<Track>> = withContext(Dispatchers.IO) {
        val settings = settingsStore.settingsFlow.first()
        if (settings.offlineModeOnly || !isNetworkAvailable) {
            val offline = filterAllowedTracks(dao.getDownloadedTracks().map { it.toDomain() }, settings)
            return@withContext if (offline.isNotEmpty()) {
                Result.success(offline.take(15))
            } else {
                Result.failure(IllegalStateException("Нет сети и скачанных треков для чарта"))
            }
        }

        val token = tokenStore.getYandexToken()
        val landingChart = preloadedLanding?.chartTracks.orEmpty()
        if (landingChart.isNotEmpty() && !forceRefresh) {
            return@withContext Result.success(filterAllowedTracks(landingChart, settings))
        }

        if (!isYandexGeoBlocked()) {
            val ymResult = yandexClient.fetchChartTracks(token)
            val err = ymResult.exceptionOrNull()
            if (err is YandexGeoBlockedException) {
                markYandexGeoBlocked()
            } else {
                val ymTracks = filterAllowedTracks(ymResult.getOrDefault(emptyList()), settings)
                if (ymTracks.isNotEmpty()) {
                    return@withContext Result.success(ymTracks)
                }
            }
        }

        val fallback = coroutineScope {
            val dzDef = async {
                withTimeoutOrNull(4_000L) { fetchDeezerChartTracks(fastHttpClient, limit = 25) }.orEmpty()
            }
            val multiDef = async {
                withTimeoutOrNull(4_000L) {
                    multiSourceClient.searchAcrossServices("top hits 2025", limitPerService = 10, includePiped = false)
                }.orEmpty()
            }
            val ytDef = async {
                withTimeoutOrNull(4_000L) {
                    innerTubeClient.searchMusicTracks("top hits chart 2025", limit = 15).getOrDefault(emptyList())
                }.orEmpty()
            }
            filterAllowedTracks(
                tracks = deduplicateTracks(dzDef.await() + multiDef.await() + ytDef.await()),
                settings = settings
            )
        }

        if (fallback.isNotEmpty()) {
            Result.success(fallback)
        } else {
            val localFallback = filterAllowedTracks(
                dao.observeRecentTracks().first().map { it.toDomain() } +
                    dao.observeLikedTracks().first().map { it.toDomain() },
                settings
            ).distinctBy { it.id }
            if (localFallback.isNotEmpty()) Result.success(localFallback.take(15))
            else Result.failure(IllegalStateException("Не удалось загрузить тренды"))
        }
    }

    suspend fun loadMixTracks(mix: HomeMixCard): Result<List<Track>> =
        resolveMixTracks(mix).map { it.tracks }

    suspend fun resolveMixTracks(
        mix: HomeMixCard,
        forceRefresh: Boolean = false,
        fallbackChartTracks: List<Track> = emptyList(),
        isNetworkAvailable: Boolean = true
    ): Result<ResolvedMixResult> = withContext(Dispatchers.IO) {
        if (!forceRefresh) {
            mixTracksCache[mix.id]?.let { cached ->
                if (System.currentTimeMillis() - cached.cachedAtMs <= MIX_CACHE_TTL_MS && cached.result.tracks.isNotEmpty()) {
                    return@withContext Result.success(cached.result)
                }
            }
        }

        val settings = settingsStore.settingsFlow.first()
        val liked = filterAllowedTracks(dao.observeLikedTracks().first().map { it.toDomain() }, settings)
        val recent = filterAllowedTracks(dao.observeRecentTracks().first().map { it.toDomain() }, settings)
        val downloaded = filterAllowedTracks(dao.getDownloadedTracks().map { it.toDomain() }, settings)

        if (mix.id == MIX_LIKES_ID && liked.size >= 6 && (settings.offlineModeOnly || !isNetworkAvailable)) {
            val result = ResolvedMixResult(
                mix = mix,
                tracks = interleaveTracks(liked.shuffled()),
                sourceLabel = "Ваши лайки",
                isFallback = false
            )
            cacheResult(result)
            return@withContext Result.success(result)
        }

        if (settings.offlineModeOnly || !isNetworkAvailable) {
            val localPool = buildOfflineMixPool(mix, downloaded, liked, recent)
            return@withContext if (localPool.isNotEmpty()) {
                val result = ResolvedMixResult(
                    mix = mix,
                    tracks = interleaveTracks(localPool),
                    sourceLabel = if (settings.offlineModeOnly) "Офлайн-коллекция" else "Локальный кэш",
                    isFallback = true
                )
                cacheResult(result)
                Result.success(result)
            } else {
                Result.failure(IllegalStateException("Нет сети и скачанных треков для «${mix.title}»"))
            }
        }

        val token = tokenStore.getYandexToken()
        val uid = tokenStore.session.value.yandexUid
        val likedIds = liked.mapNotNull { it.yandexId }.toSet()

        // 1. Try direct Yandex playlist / landing / Rotor when connected & not geo-blocked
        if (!isYandexGeoBlocked()) {
            val directRef = yandexMixRefs[mix.id] ?: parseEmbeddedYandexRef(mix)
            if (directRef != null) {
                val ymRes = if (!token.isNullOrBlank()) {
                    yandexClient.fetchPlaylistTracks(token, directRef.ownerUid, directRef.kind, likedIds)
                } else {
                    yandexClient.fetchPublicPlaylistByUserAndKind(directRef.ownerUid, directRef.kind, null)
                        .map { it.second }
                }
                if (ymRes.exceptionOrNull() is YandexGeoBlockedException) {
                    markYandexGeoBlocked()
                } else {
                    val tracks = filterAllowedTracks(ymRes.getOrDefault(emptyList()), settings)
                    if (tracks.isNotEmpty()) {
                        val result = ResolvedMixResult(
                            mix = mix,
                            tracks = tracks,
                            sourceLabel = "Яндекс Музыка",
                            isFallback = false
                        )
                        cacheResult(result)
                        return@withContext Result.success(result)
                    }
                }
            }

            if (mix.id == MIX_CHART_ID && !isYandexGeoBlocked()) {
                val chartRes = yandexClient.fetchChartTracks(token, likedIds)
                if (chartRes.exceptionOrNull() is YandexGeoBlockedException) {
                    markYandexGeoBlocked()
                } else {
                    val chart = filterAllowedTracks(chartRes.getOrDefault(emptyList()), settings)
                    if (chart.isNotEmpty()) {
                        val result = ResolvedMixResult(
                            mix = mix,
                            tracks = chart,
                            sourceLabel = "Чарт Яндекс Музыки",
                            isFallback = false
                        )
                        cacheResult(result)
                        return@withContext Result.success(result)
                    }
                }
            }

            if (!token.isNullOrBlank() && !isYandexGeoBlocked() &&
                (mix.id == MIX_DAY_ID || mix.id == MIX_FOR_YOU_ID || mix.id == MIX_PREMIERES_ID)
            ) {
                val landing = fetchLandingCached(token, likedIds, forceRefresh)
                val matchedPl = landing?.personalPlaylists?.firstOrNull { pl ->
                    mapYandexTagToMixId(pl.kindTag, pl.title) == mix.id
                }
                if (matchedPl != null) {
                    yandexMixRefs[mix.id] = YandexPlaylistRef(matchedPl.ownerUid, matchedPl.kind, matchedPl.kindTag)
                    val plTracks = if (matchedPl.tracks.isNotEmpty()) {
                        matchedPl.tracks
                    } else {
                        yandexClient.fetchPlaylistTracks(token, matchedPl.ownerUid, matchedPl.kind, likedIds)
                            .also { if (it.exceptionOrNull() is YandexGeoBlockedException) markYandexGeoBlocked() }
                            .getOrDefault(emptyList())
                    }
                    val filtered = filterAllowedTracks(plTracks, settings)
                    if (filtered.isNotEmpty()) {
                        val result = ResolvedMixResult(
                            mix = mix.copy(coverUrl = mix.coverUrl ?: matchedPl.coverUrl),
                            tracks = filtered,
                            sourceLabel = "Яндекс Музыка",
                            isFallback = false
                        )
                        cacheResult(result)
                        return@withContext Result.success(result)
                    }
                }
            }

            if (!token.isNullOrBlank() && !uid.isNullOrBlank() && !isYandexGeoBlocked() &&
                (mix.id == MIX_DAY_ID || mix.id == MIX_MOOD_FLOW_ID)
            ) {
                val rotorRes = yandexClient.createRotorSession(token, WaveTuning())
                if (rotorRes.exceptionOrNull() is YandexGeoBlockedException) {
                    markYandexGeoBlocked()
                } else {
                    val rotorTracks = filterAllowedTracks(rotorRes.getOrNull()?.tracks.orEmpty(), settings)
                    if (rotorTracks.size >= 6) {
                        val result = ResolvedMixResult(
                            mix = mix,
                            tracks = interleaveTracks(rotorTracks),
                            sourceLabel = "Поток Яндекса",
                            isFallback = false
                        )
                        cacheResult(result)
                        return@withContext Result.success(result)
                    }
                }
            }
        }

        // 2. Smart multi-source fallback (Deezer + Hitmo/Saavn/SoundCloud/Audius + InnerTube + user seeds)
        val seedArtists = extractSeedArtists(liked + recent)
        val queries = buildMixQueries(mix, seedArtists)
        val primaryQuery = queries.first()
        val secondaryQuery = queries.getOrNull(1) ?: primaryQuery

        val discovered = coroutineScope {
            val dzDef = async {
                withTimeoutOrNull(4_200L) {
                    if (mix.id == MIX_CHART_ID || mix.id == MIX_PREMIERES_ID) {
                        fetchDeezerChartTracks(fastHttpClient, limit = 25)
                    } else {
                        searchDeezerTracks(fastHttpClient, primaryQuery, limit = 18)
                    }
                }.orEmpty()
            }
            val multi1Def = async {
                withTimeoutOrNull(4_200L) {
                    multiSourceClient.searchAcrossServices(primaryQuery, limitPerService = 10, includePiped = false)
                }.orEmpty()
            }
            val multi2Def = async {
                if (secondaryQuery != primaryQuery) {
                    withTimeoutOrNull(4_200L) {
                        multiSourceClient.searchAcrossServices(secondaryQuery, limitPerService = 6, includePiped = false)
                    }.orEmpty()
                } else {
                    emptyList()
                }
            }
            val ytDef = async {
                withTimeoutOrNull(4_200L) {
                    innerTubeClient.searchMusicTracks(primaryQuery, limit = 16).getOrDefault(emptyList())
                }.orEmpty()
            }
            val ymSearchDef = async {
                if (!isYandexGeoBlocked()) {
                    withTimeoutOrNull(2_800L) {
                        yandexClient.searchTracks(token, primaryQuery).getOrDefault(emptyList())
                    }.orEmpty()
                } else {
                    emptyList()
                }
            }

            dzDef.await() + multi1Def.await() + multi2Def.await() + ytDef.await() + ymSearchDef.await()
        }

        val personalSparks = when (mix.id) {
            MIX_LIKES_ID -> liked.shuffled().take(18)
            MIX_DAY_ID, MIX_FOR_YOU_ID -> (liked.shuffled().take(4) + recent.shuffled().take(3))
            else -> emptyList()
        }

        val merged = filterAllowedTracks(
            tracks = deduplicateTracks(personalSparks + discovered),
            settings = settings
        )

        if (merged.isNotEmpty()) {
            val ordered = interleaveTracks(merged).take(30)
            val sourceDesc = when {
                isYandexGeoBlocked() -> "Умный подбор · все источники"
                token.isNullOrBlank() -> "Персональный микс"
                else -> "Мультиисточник"
            }
            val result = ResolvedMixResult(
                mix = mix.copy(coverUrl = mix.coverUrl ?: ordered.firstOrNull { !it.coverUrl.isNullOrBlank() }?.coverUrl),
                tracks = ordered,
                sourceLabel = sourceDesc,
                isFallback = isYandexGeoBlocked() || token.isNullOrBlank()
            )
            cacheResult(result)
            return@withContext Result.success(result)
        }

        // 3. Final safety net: never fail when local library / recent / chart tracks are present
        val emergencyPool = filterAllowedTracks(
            deduplicateTracks(fallbackChartTracks + liked + recent + downloaded),
            settings
        )
        if (emergencyPool.isNotEmpty()) {
            val result = ResolvedMixResult(
                mix = mix,
                tracks = interleaveTracks(emergencyPool.shuffled()).take(25),
                sourceLabel = "Из вашей медиатеки",
                isFallback = true
            )
            cacheResult(result)
            Result.success(result)
        } else {
            Result.failure(IllegalStateException("Не удалось загрузить подборку «${mix.title}». Проверьте сеть."))
        }
    }

    private suspend fun fetchLandingCached(
        token: String?,
        likedIds: Set<String>,
        forceRefresh: Boolean
    ): YandexHomeLandingData? {
        if (isYandexGeoBlocked()) return null
        if (!forceRefresh) {
            cachedLanding?.let { (ts, data) ->
                if (System.currentTimeMillis() - ts < LANDING_CACHE_TTL_MS) return data
            }
        }
        val res = yandexClient.fetchHomeLanding(token, likedIds)
        val err = res.exceptionOrNull()
        if (err is YandexGeoBlockedException) {
            markYandexGeoBlocked()
            return null
        }
        val data = res.getOrNull() ?: return null
        if (data.isGeoBlocked) {
            markYandexGeoBlocked()
        }
        cachedLanding = System.currentTimeMillis() to data
        return data
    }

    private fun isYandexGeoBlocked(): Boolean =
        System.currentTimeMillis() < yandexGeoBlockedUntilMs

    private fun markYandexGeoBlocked() {
        yandexGeoBlockedUntilMs = System.currentTimeMillis() + GEO_BLOCK_COOLDOWN_MS
    }

    private fun cacheResult(result: ResolvedMixResult) {
        mixTracksCache[result.mix.id] = CachedMixEntry(result, System.currentTimeMillis())
    }

    private fun parseEmbeddedYandexRef(mix: HomeMixCard): YandexPlaylistRef? {
        val match = Regex("""^ym_pl_([^_]+)_(\d+)$""").find(mix.id)
            ?: Regex("""^ym_([^_]+)_(\d+)$""").find(mix.id)
            ?: return null
        val owner = match.groupValues[1]
        val kind = match.groupValues[2].toLongOrNull() ?: return null
        return YandexPlaylistRef(owner, kind, "editorial")
    }

    companion object {
        const val MIX_DAY_ID = "mix_day"
        const val MIX_FOR_YOU_ID = "mix_for_you"
        const val MIX_PREMIERES_ID = "mix_premieres"
        const val MIX_CHART_ID = "mix_chart"
        const val MIX_MOOD_FLOW_ID = "mix_mood_flow"
        const val MIX_LIKES_ID = "mix_likes"
        const val MIX_NIGHT_ID = "mix_night"
        const val MIX_FOCUS_ID = "mix_focus"
        const val MIX_ENERGY_ID = "mix_energy"

        private const val MIX_CACHE_TTL_MS = 15L * 60_000L
        private const val LANDING_CACHE_TTL_MS = 10L * 60_000L
        private const val GEO_BLOCK_COOLDOWN_MS = 10L * 60_000L

        private val ACCENT_PALETTE = listOf(
            0xFFE5A037L,
            0xFF6B8CE6L,
            0xFF3DA5A8L,
            0xFFE26D5AL,
            0xFFD97932L,
            0xFFA779E9L
        )

        /**
         * Augments any existing mixes list (e.g. `MainViewModel.defaultHomeMixes()`) so core
         * Russian editorial & personal cards ("Плейлист дня", "Плейлисты для вас", "Премьеры",
         * "Чарт", "Поток по настроению") are always present and personalized.
         */
        fun ensureEssentialMixes(
            existing: List<HomeMixCard>,
            playlists: List<Playlist> = emptyList(),
            recentTracks: List<Track> = emptyList(),
            likedTracks: List<Track> = emptyList()
        ): List<HomeMixCard> {
            val curated = buildCuratedMixes(liked = likedTracks, recent = recentTracks)
            val existingById = existing.associateBy { it.id }
            val orderedIds = listOf(
                MIX_DAY_ID,
                MIX_FOR_YOU_ID,
                MIX_PREMIERES_ID,
                MIX_CHART_ID,
                MIX_MOOD_FLOW_ID,
                MIX_LIKES_ID,
                MIX_NIGHT_ID,
                MIX_FOCUS_ID,
                MIX_ENERGY_ID
            )
            val curatedById = curated.associateBy { it.id }
            val result = mutableListOf<HomeMixCard>()
            val used = HashSet<String>()

            for (id in orderedIds) {
                val item = existingById[id] ?: curatedById[id]
                if (item != null && used.add(item.id)) {
                    // Enrich default "mix_day" / "mix_likes" cover from user's tracks if missing
                    val enrichedCover = item.coverUrl ?: when (item.id) {
                        MIX_LIKES_ID -> likedTracks.firstOrNull { !it.coverUrl.isNullOrBlank() }?.coverUrl
                        MIX_DAY_ID -> (recentTracks + likedTracks).firstOrNull { !it.coverUrl.isNullOrBlank() }?.coverUrl
                        MIX_FOR_YOU_ID -> playlists.firstOrNull { !it.coverUrl.isNullOrBlank() }?.coverUrl
                        else -> null
                    }
                    result.add(if (enrichedCover != null && item.coverUrl == null) item.copy(coverUrl = enrichedCover) else item)
                }
            }
            for (extra in existing) {
                if (used.add(extra.id)) result.add(extra)
            }
            return result
        }

        fun buildCuratedMixes(
            liked: List<Track> = emptyList(),
            recent: List<Track> = emptyList()
        ): List<HomeMixCard> {
            val seeds = extractSeedArtists(liked + recent)
            val daySubtitle = if (seeds.size >= 2) {
                "В стиле ${seeds[0]}, ${seeds[1]} и свежее"
            } else if (seeds.size == 1) {
                "На основе ${seeds[0]} и новинок"
            } else {
                "Свежий баланс любимого и нового"
            }
            val forYouSubtitle = if (seeds.isNotEmpty()) {
                "Открытия рядом с ${seeds.first()}"
            } else {
                "Персональные подборки по вкусам"
            }
            val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
            val moodHint = when (hour) {
                in 5..10 -> "morning indie acoustic upbeat fresh"
                in 11..16 -> "daytime electronic pop indie groove"
                in 17..22 -> "evening chill deep house atmospheric"
                else -> "night ambient synthwave downtempo"
            }
            val moodSubtitle = when (hour) {
                in 5..10 -> "Утренний ритм и лёгкий старт"
                in 11..16 -> "Дневной грув и бодрый темп"
                in 17..22 -> "Вечерняя атмосфера и чилл"
                else -> "Ночной вайб и мягкое звучание"
            }

            return listOf(
                HomeMixCard(
                    id = MIX_DAY_ID,
                    title = "Плейлист дня",
                    subtitle = daySubtitle,
                    queryHint = "indie electronic pop fresh hits 2025",
                    accentHex = 0xFFE5A037L,
                    coverUrl = (recent + liked).firstOrNull { !it.coverUrl.isNullOrBlank() }?.coverUrl
                ),
                HomeMixCard(
                    id = MIX_FOR_YOU_ID,
                    title = "Плейлисты для вас",
                    subtitle = forYouSubtitle,
                    queryHint = "alternative indie electronic discovery mix",
                    accentHex = 0xFFA779E9L
                ),
                HomeMixCard(
                    id = MIX_PREMIERES_ID,
                    title = "Премьеры",
                    subtitle = "Главные новинки и свежие релизы",
                    queryHint = "new music releases hits 2025",
                    accentHex = 0xFF4CC9F0L
                ),
                HomeMixCard(
                    id = MIX_CHART_ID,
                    title = "Чарт",
                    subtitle = "Популярные треки прямо сейчас",
                    queryHint = "top chart hits 2025",
                    accentHex = 0xFFF72585L
                ),
                HomeMixCard(
                    id = MIX_MOOD_FLOW_ID,
                    title = "Поток по настроению",
                    subtitle = moodSubtitle,
                    queryHint = moodHint,
                    accentHex = 0xFF3DA5A8L
                ),
                HomeMixCard(
                    id = MIX_LIKES_ID,
                    title = "По вашим лайкам",
                    subtitle = "Любимые треки в одном потоке",
                    queryHint = "favorite melodic rock electronic",
                    accentHex = 0xFFE26D5AL,
                    coverUrl = liked.firstOrNull { !it.coverUrl.isNullOrBlank() }?.coverUrl
                ),
                HomeMixCard(
                    id = MIX_NIGHT_ID,
                    title = "Ночной драйв",
                    subtitle = "Синтвейв, дарк-поп и ночная дорога",
                    queryHint = "night drive synthwave dark pop retrowave",
                    accentHex = 0xFF3DA5A8L
                ),
                HomeMixCard(
                    id = MIX_FOCUS_ID,
                    title = "Глубокий фокус",
                    subtitle = "Lo-Fi, эмбиент и спокойный ритм",
                    queryHint = "deep focus ambient lo-fi instrumental",
                    accentHex = 0xFF6B8CE6L
                ),
                HomeMixCard(
                    id = MIX_ENERGY_ID,
                    title = "Заряд энергии",
                    subtitle = "Плотный бит для спорта и темпа",
                    queryHint = "energetic workout bass electronic dance",
                    accentHex = 0xFFD97932L
                )
            )
        }

        /**
         * Lightweight standalone fallback resolver used by UI surfaces (e.g. `HomeScreen` sheet)
         * when no repository-level `HomeMixResolver` instance was passed or when primary
         * resolution returned empty/451.
         */
        suspend fun resolveQuickFallbackMixTracks(
            mix: HomeMixCard,
            httpClient: OkHttpClient,
            likedTracks: List<Track>,
            recentTracks: List<Track>,
            chartTracks: List<Track>,
            offlineModeOnly: Boolean,
            isOnline: Boolean
        ): Result<ResolvedMixResult> = withContext(Dispatchers.IO) {
            if (mix.id == MIX_LIKES_ID && likedTracks.isNotEmpty()) {
                return@withContext Result.success(
                    ResolvedMixResult(
                        mix = mix,
                        tracks = interleaveTracks(likedTracks.shuffled()),
                        sourceLabel = "Ваши лайки",
                        isFallback = false
                    )
                )
            }

            if (offlineModeOnly || !isOnline) {
                val localPool = buildOfflineMixPool(
                    mix = mix,
                    downloaded = (likedTracks + recentTracks).filter { it.isDownloaded },
                    liked = likedTracks,
                    recent = recentTracks
                ).ifEmpty { chartTracks }
                return@withContext if (localPool.isNotEmpty()) {
                    Result.success(
                        ResolvedMixResult(
                            mix = mix,
                            tracks = interleaveTracks(localPool),
                            sourceLabel = if (offlineModeOnly) "Офлайн-коллекция" else "Из медиатеки",
                            isFallback = true
                        )
                    )
                } else {
                    Result.failure(IllegalStateException("Нет сети и локальных треков для «${mix.title}»"))
                }
            }

            val fastClient = httpClient.newBuilder()
                .connectTimeout(2500, TimeUnit.MILLISECONDS)
                .readTimeout(3500, TimeUnit.MILLISECONDS)
                .callTimeout(4200, TimeUnit.MILLISECONDS)
                .retryOnConnectionFailure(false)
                .build()
            val multi = MultiSourceAudioClient(httpClient)
            val yt = InnerTubeClient(httpClient)
            val seedArtists = extractSeedArtists(likedTracks + recentTracks)
            val queries = buildMixQueries(mix, seedArtists)
            val primaryQuery = queries.first()

            val discovered = coroutineScope {
                val dzDef = async {
                    withTimeoutOrNull(4_000L) {
                        if (mix.id == MIX_CHART_ID || mix.id == MIX_PREMIERES_ID) {
                            fetchDeezerChartTracks(fastClient, limit = 25)
                        } else {
                            searchDeezerTracks(fastClient, primaryQuery, limit = 18)
                        }
                    }.orEmpty()
                }
                val multiDef = async {
                    withTimeoutOrNull(4_000L) {
                        multi.searchAcrossServices(primaryQuery, limitPerService = 10, includePiped = false)
                    }.orEmpty()
                }
                val ytDef = async {
                    withTimeoutOrNull(4_000L) {
                        yt.searchMusicTracks(primaryQuery, limit = 14).getOrDefault(emptyList())
                    }.orEmpty()
                }
                dzDef.await() + multiDef.await() + ytDef.await()
            }

            val sparks = if (mix.id == MIX_DAY_ID || mix.id == MIX_FOR_YOU_ID) {
                (likedTracks.shuffled().take(4) + recentTracks.shuffled().take(3))
            } else {
                emptyList()
            }
            val merged = deduplicateTracks(sparks + discovered).filterNot {
                MusicRepository.isLongMixOrPodcast(it)
            }
            if (merged.isNotEmpty()) {
                Result.success(
                    ResolvedMixResult(
                        mix = mix,
                        tracks = interleaveTracks(merged).take(30),
                        sourceLabel = "Мультиисточник",
                        isFallback = true
                    )
                )
            } else {
                val localFallback = deduplicateTracks(chartTracks + likedTracks + recentTracks)
                if (localFallback.isNotEmpty()) {
                    Result.success(
                        ResolvedMixResult(
                            mix = mix,
                            tracks = interleaveTracks(localFallback.shuffled()).take(25),
                            sourceLabel = "Из вашей медиатеки",
                            isFallback = true
                        )
                    )
                } else {
                    Result.failure(IllegalStateException("Не удалось загрузить подборку «${mix.title}»"))
                }
            }
        }

        private fun mergeMixLists(
            primary: List<HomeMixCard>,
            curated: List<HomeMixCard>
        ): List<HomeMixCard> {
            val byId = LinkedHashMap<String, HomeMixCard>()
            primary.forEach { byId[it.id] = it }
            curated.forEach { item ->
                if (item.id !in byId) {
                    byId[item.id] = item
                }
            }
            return byId.values.toList()
        }

        private fun mapYandexTagToMixId(kindTag: String, title: String): String? {
            val tag = kindTag.lowercase()
            val t = title.lowercase()
            return when {
                tag.contains("playlistoftheday") || t.contains("плейлист дня") -> MIX_DAY_ID
                tag.contains("neverheard") || tag.contains("origin") || t.contains("премьер") -> MIX_PREMIERES_ID
                tag.contains("chart") || t == "чарт" -> MIX_CHART_ID
                tag.contains("missedlikes") || t.contains("тайник") || t.contains("дежавю") -> MIX_FOR_YOU_ID
                else -> null
            }
        }

        private fun extractSeedArtists(tracks: List<Track>): List<String> =
            tracks
                .asSequence()
                .map { InnerTubeClient.cleanArtistName(it.artist) }
                .filter {
                    it.length >= 2 &&
                        !it.equals("Неизвестный исполнитель", ignoreCase = true) &&
                        !it.equals("Unknown", ignoreCase = true)
                }
                .groupingBy { it }
                .eachCount()
                .entries
                .sortedByDescending { it.value }
                .take(5)
                .map { it.key }

        private fun buildMixQueries(mix: HomeMixCard, seedArtists: List<String>): List<String> {
            val s1 = seedArtists.firstOrNull()
            val s2 = seedArtists.getOrNull(1)
            return when (mix.id) {
                MIX_DAY_ID -> listOfNotNull(
                    s1?.let { "$it best hits" },
                    s2?.let { "$it mix" },
                    "top indie electronic pop hits 2025"
                )
                MIX_FOR_YOU_ID -> listOfNotNull(
                    s1?.let { "$it similar tracks" },
                    s2?.let { "$it best songs" },
                    "indie electronic alternative hits"
                )
                MIX_PREMIERES_ID -> listOf(
                    "new music releases 2025",
                    "новинки музыки 2025"
                )
                MIX_CHART_ID -> listOf(
                    "top chart hits 2025",
                    "russian pop hits 2025"
                )
                MIX_MOOD_FLOW_ID -> listOfNotNull(
                    mix.queryHint.takeIf { it.isNotBlank() },
                    s1?.let { "$it chill mix" }
                )
                MIX_LIKES_ID -> listOfNotNull(
                    s1?.let { "$it best songs" },
                    mix.queryHint.takeIf { it.isNotBlank() }
                )
                else -> listOfNotNull(
                    mix.queryHint.takeIf { it.isNotBlank() },
                    mix.title.takeIf { it.isNotBlank() },
                    "popular electronic indie pop"
                )
            }.distinct()
        }

        private fun buildOfflineMixPool(
            mix: HomeMixCard,
            downloaded: List<Track>,
            liked: List<Track>,
            recent: List<Track>
        ): List<Track> {
            val allLocal = deduplicateTracks(downloaded + liked + recent)
            if (allLocal.isEmpty()) return emptyList()
            if (mix.id == MIX_LIKES_ID && liked.isNotEmpty()) return liked.shuffled()
            val tokens = (mix.queryHint + " " + mix.title)
                .lowercase()
                .split(Regex("""[\s,]+"""))
                .filter { it.length >= 3 }
            val matched = allLocal.filter { t ->
                val hay = "${t.title} ${t.artist} ${t.album}".lowercase()
                tokens.any { hay.contains(it) }
            }
            return (matched.ifEmpty { allLocal }).shuffled()
        }

        private fun filterAllowedTracks(tracks: List<Track>, settings: AppSettings): List<Track> =
            tracks.filter { track ->
                !MusicRepository.isLongMixOrPodcast(track) &&
                    (!settings.blockMadkidEnabled || !MusicRepository.isBlockedMadkidTrack(track)) &&
                    (!settings.blockPhonkEnabled || !MusicRepository.isBlockedPhonkTrack(track))
            }

        private fun deduplicateTracks(tracks: List<Track>): List<Track> =
            tracks.distinctBy { "${it.artist.lowercase().trim()}|${it.title.lowercase().trim()}" }

        private fun interleaveTracks(input: List<Track>): List<Track> {
            if (input.size <= 2) return input
            val remaining = input.toMutableList()
            val output = ArrayList<Track>(input.size)
            var lastArtist = ""
            while (remaining.isNotEmpty()) {
                val pickIdx = remaining.indexOfFirst { t ->
                    val a = InnerTubeClient.cleanArtistName(t.artist).lowercase()
                    a.isBlank() || a != lastArtist
                }.let { if (it >= 0) it else 0 }
                val chosen = remaining.removeAt(pickIdx)
                output.add(chosen)
                lastArtist = InnerTubeClient.cleanArtistName(chosen.artist).lowercase()
            }
            return output
        }

        private fun fetchDeezerChartTracks(client: OkHttpClient, limit: Int): List<Track> = runCatching {
            val req = Request.Builder()
                .url("https://api.deezer.com/chart/0/tracks?limit=$limit")
                .header("Accept", "application/json")
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching emptyList()
                val body = resp.body?.string().orEmpty()
                val arr = JSONObject(body).optJSONArray("data") ?: return@runCatching emptyList()
                parseDeezerTrackArray(arr)
            }
        }.getOrDefault(emptyList())

        private fun searchDeezerTracks(client: OkHttpClient, query: String, limit: Int): List<Track> = runCatching {
            val encoded = URLEncoder.encode(query, "UTF-8")
            val req = Request.Builder()
                .url("https://api.deezer.com/search?q=$encoded&limit=$limit")
                .header("Accept", "application/json")
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching emptyList()
                val body = resp.body?.string().orEmpty()
                val arr = JSONObject(body).optJSONArray("data") ?: return@runCatching emptyList()
                parseDeezerTrackArray(arr)
            }
        }.getOrDefault(emptyList())

        private fun parseDeezerTrackArray(arr: JSONArray): List<Track> = buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optLong("id", -1L)
                if (id <= 0L) continue
                val title = obj.optString("title").trim().takeIf { it.isNotBlank() && it != "null" } ?: continue
                val artist = obj.optJSONObject("artist")?.optString("name")?.trim()
                    ?.takeIf { it.isNotBlank() && it != "null" }
                    ?: "Неизвестный исполнитель"
                val albumObj = obj.optJSONObject("album")
                val album = albumObj?.optString("title")?.trim()?.takeIf { it != "null" }.orEmpty()
                val cover = albumObj?.optString("cover_xl")?.takeIf { it.startsWith("http") }
                    ?: albumObj?.optString("cover_big")?.takeIf { it.startsWith("http") }
                    ?: albumObj?.optString("cover_medium")?.takeIf { it.startsWith("http") }
                val durSec = obj.optLong("duration", 0L)
                add(
                    Track(
                        id = "dz_$id",
                        title = title,
                        artist = artist,
                        album = album,
                        durationMs = durSec * 1000L,
                        coverUrl = cover,
                        source = "DEEZER"
                    )
                )
            }
        }
    }
}
