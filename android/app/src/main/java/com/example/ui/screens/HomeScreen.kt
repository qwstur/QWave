package com.example.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.NightsStay
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.QwstursApp
import com.example.R
import com.example.data.model.ArtistSpotlight
import com.example.data.model.DownloadTaskState
import com.example.data.model.HomeMixCard
import com.example.data.model.Playlist
import com.example.data.model.Track
import com.example.data.model.TrackUnavailableInfo
import com.example.data.model.UserSession
import com.example.data.model.WaveActivity
import com.example.data.model.WaveCharacter
import com.example.data.model.WaveMood
import com.example.data.model.WaveTuning
import com.example.data.repository.HomeMixResolver
import com.example.data.repository.ResolvedMixResult
import com.example.playback.PlaybackUiState
import com.example.ui.components.OpticalPlayButton
import com.example.ui.components.PlayingBarsIndicator
import com.example.ui.components.PlaylistArtworkThumb
import com.example.ui.components.ShimmerTrackSkeleton
import com.example.ui.components.TrackCoverImage
import com.example.ui.components.TrackRowItem
import com.example.ui.components.UnavailableTrackBadge
import com.example.ui.components.formatDuration
import com.example.ui.theme.ErrorContainerDark
import com.example.ui.theme.ErrorRed
import com.example.ui.theme.GraphiteBg
import com.example.ui.theme.GraphiteSurface
import com.example.ui.theme.GraphiteSurfaceElevated
import com.example.ui.theme.GraphiteSurfaceHighest
import com.example.ui.theme.HairlineWhite
import com.example.ui.theme.LikedCoral
import com.example.ui.theme.LocalAppInForeground
import com.example.ui.theme.LocalArtworkPalette
import com.example.ui.theme.LocalEcoMode
import com.example.ui.theme.LocalReducedMotion
import com.example.ui.theme.MonoTimeStyle
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.viewmodel.HomeUiState
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private enum class WaveFilterGroup(val label: String) {
    CHARACTER("По характеру"),
    MOOD("По настроению"),
    ACTIVITY("По занятию")
}

@Composable
fun HomeScreen(
    session: UserSession,
    isOnline: Boolean,
    offlineModeOnly: Boolean,
    homeState: HomeUiState,
    playlists: List<Playlist> = emptyList(),
    recentTracks: List<Track>,
    artistSpotlights: List<ArtistSpotlight>,
    playback: PlaybackUiState,
    downloads: Map<String, DownloadTaskState>,
    bottomContentPadding: PaddingValues,
    onToggleWavePlay: () -> Unit,
    onSelectWaveCharacter: (WaveCharacter) -> Unit,
    onSelectWaveMood: (WaveMood) -> Unit,
    onSelectWaveActivity: (WaveActivity) -> Unit,
    onToggleWaveExcludeLiked: () -> Unit = {},
    onStartWaveFromPlaylist: (String) -> Unit = {},
    onResetWaveTuning: () -> Unit,
    onPlayMix: (HomeMixCard) -> Unit,
    onRefreshChart: () -> Unit,
    onPlayTracks: (List<Track>, Int) -> Unit,
    onPlayArtistRadio: (String) -> Unit,
    onOpenArtist: (String) -> Unit = onPlayArtistRadio,
    onToggleLike: (Track) -> Unit,
    onMoreTrack: (Track) -> Unit,
    onOpenCloudSync: () -> Unit,
    likedTracks: List<Track> = emptyList(),
    onResolveMixTracks: (suspend (HomeMixCard) -> Result<List<Track>>)? = null,
    onOpenPlaylist: ((Playlist) -> Unit)? = null,
    onPlayShuffled: (List<Track>) -> Unit = { tracks -> if (tracks.isNotEmpty()) onPlayTracks(tracks.shuffled(), 0) }
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val app = remember(context) { context.applicationContext as? QwstursApp }

    val resolvedMixCache = remember { mutableStateMapOf<String, ResolvedMixResult>() }
    var quickLoadingMixId by remember { mutableStateOf<String?>(null) }
    var activeSheetMix by remember { mutableStateOf<HomeMixCard?>(null) }
    var activeSheetTracks by remember { mutableStateOf<List<Track>>(emptyList()) }
    var activeSheetSourceLabel by remember { mutableStateOf<String?>(null) }
    var isSheetLoading by remember { mutableStateOf(false) }
    var sheetError by remember { mutableStateOf<String?>(null) }

    val displayMixes = remember(homeState.mixes, playlists, recentTracks, likedTracks) {
        HomeMixResolver.ensureEssentialMixes(
            existing = homeState.mixes,
            playlists = playlists,
            recentTracks = recentTracks,
            likedTracks = likedTracks
        )
    }

    val playlistsForYou = remember(playlists) {
        playlists.filterNot { it.isLikedCollection }
    }

    suspend fun resolveMixWithFallback(mix: HomeMixCard, forceRefresh: Boolean = false): Result<ResolvedMixResult> {
        if (!forceRefresh) {
            resolvedMixCache[mix.id]?.let { cached ->
                if (cached.tracks.isNotEmpty()) return Result.success(cached)
            }
        }

        val repo = app?.repository
        if (mix.id.startsWith("pl_") && repo != null) {
            val playlistId = mix.id.removePrefix("pl_")
            val localPlaylistTracks = runCatching { repo.getPlaylistTracksOnce(playlistId) }.getOrDefault(emptyList())
            if (localPlaylistTracks.isNotEmpty()) {
                val res = ResolvedMixResult(
                    mix = mix,
                    tracks = localPlaylistTracks,
                    sourceLabel = if (mix.queryHint.contains("YANDEX", ignoreCase = true)) "Яндекс Музыка" else "Плейлист",
                    isFallback = false
                )
                resolvedMixCache[mix.id] = res
                return Result.success(res)
            }
        }

        val primaryResult = when {
            onResolveMixTracks != null -> runCatching { onResolveMixTracks(mix) }.getOrNull()
            repo != null -> runCatching { repo.loadMixTracks(mix) }.getOrNull()
            else -> null
        }
        val primaryTracks = primaryResult?.getOrNull().orEmpty()
        if (primaryTracks.isNotEmpty()) {
            val res = ResolvedMixResult(
                mix = mix,
                tracks = primaryTracks,
                sourceLabel = if (session.isYandexConnected && !offlineModeOnly) "Яндекс · Подборка" else "Персональный микс",
                isFallback = false
            )
            resolvedMixCache[mix.id] = res
            return Result.success(res)
        }

        val okHttp = app?.okHttpClient
        if (okHttp != null) {
            val fallbackRes = HomeMixResolver.resolveQuickFallbackMixTracks(
                mix = mix,
                httpClient = okHttp,
                likedTracks = likedTracks,
                recentTracks = recentTracks,
                chartTracks = homeState.chartTracks,
                offlineModeOnly = offlineModeOnly,
                isOnline = isOnline
            )
            fallbackRes.onSuccess { resolved ->
                if (resolved.tracks.isNotEmpty()) {
                    resolvedMixCache[mix.id] = resolved
                }
            }
            return fallbackRes
        }

        val offlineFallback = (homeState.chartTracks + likedTracks + recentTracks)
            .distinctBy { "${it.artist.lowercase().trim()}|${it.title.lowercase().trim()}" }
        return if (offlineFallback.isNotEmpty()) {
            val res = ResolvedMixResult(
                mix = mix,
                tracks = offlineFallback.take(25),
                sourceLabel = "Из медиатеки",
                isFallback = true
            )
            resolvedMixCache[mix.id] = res
            Result.success(res)
        } else {
            Result.failure(
                primaryResult?.exceptionOrNull()
                    ?: IllegalStateException("Не удалось загрузить «${mix.title}». Проверьте подключение к сети.")
            )
        }
    }

    fun openMixSheet(mix: HomeMixCard, forceRefresh: Boolean = false) {
        activeSheetMix = mix
        sheetError = null
        val cached = if (!forceRefresh) resolvedMixCache[mix.id] else null
        if (cached != null && cached.tracks.isNotEmpty()) {
            activeSheetTracks = cached.tracks
            activeSheetSourceLabel = cached.sourceLabel
            isSheetLoading = false
            return
        }
        activeSheetTracks = emptyList()
        activeSheetSourceLabel = null
        isSheetLoading = true
        coroutineScope.launch {
            resolveMixWithFallback(mix, forceRefresh = forceRefresh)
                .onSuccess { resolved ->
                    if (activeSheetMix?.id == mix.id) {
                        activeSheetTracks = resolved.tracks
                        activeSheetSourceLabel = resolved.sourceLabel
                        isSheetLoading = false
                        sheetError = if (resolved.tracks.isEmpty()) "В подборке пока нет треков" else null
                    }
                }
                .onFailure { err ->
                    if (activeSheetMix?.id == mix.id) {
                        isSheetLoading = false
                        sheetError = err.message ?: "Не удалось загрузить подборку «${mix.title}»"
                    }
                }
        }
    }

    fun quickPlayMix(mix: HomeMixCard) {
        val cached = resolvedMixCache[mix.id]
        if (cached != null && cached.tracks.isNotEmpty()) {
            onPlayTracks(cached.tracks, 0)
            return
        }
        if (app == null && onResolveMixTracks == null) {
            onPlayMix(mix)
            return
        }
        quickLoadingMixId = mix.id
        coroutineScope.launch {
            resolveMixWithFallback(mix)
                .onSuccess { resolved ->
                    quickLoadingMixId = null
                    if (resolved.tracks.isNotEmpty()) {
                        onPlayTracks(resolved.tracks, 0)
                    } else {
                        openMixSheet(mix)
                    }
                }
                .onFailure {
                    quickLoadingMixId = null
                    openMixSheet(mix)
                }
        }
    }

    fun playlistToMixCard(pl: Playlist, index: Int): HomeMixCard {
        val palette = listOf(0xFFE5A037L, 0xFF6B8CE6L, 0xFF3DA5A8L, 0xFFE26D5AL, 0xFFA779E9L)
        return HomeMixCard(
            id = "pl_${pl.id}",
            title = pl.title,
            subtitle = pl.description.ifBlank {
                if (pl.trackCount > 0) "${pl.trackCount} треков" else "Персональный плейлист"
            },
            queryHint = "${pl.sourceService} ${pl.title}",
            accentHex = pl.customAccentHex ?: palette[index % palette.size],
            coverUrl = pl.coverUrl
        )
    }

    LazyColumn(
        contentPadding = PaddingValues(
            top = 10.dp,
            bottom = bottomContentPadding.calculateBottomPadding() + 28.dp
        ),
        verticalArrangement = Arrangement.spacedBy(24.dp),
        modifier = Modifier
            .fillMaxSize()
            .testTag("home_screen_list")
    ) {
        // 1. Minimal Brand Header
        item(key = "home_header") {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
            ) {
                Image(
                    painter = painterResource(id = R.drawable.ic_qwsturs_avatar_1797080033145),
                    contentDescription = stringResource(R.string.app_name),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(11.dp))
                        .border(1.dp, HairlineWhite, RoundedCornerShape(11.dp))
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.nav_home),
                        style = MaterialTheme.typography.headlineSmall,
                        color = TextPrimary
                    )
                    Text(
                        text = when {
                            offlineModeOnly -> "Офлайн-режим · локальная коллекция"
                            session.isYandexConnected -> session.displayName ?: "Яндекс Музыка подключена"
                            else -> "Автономный поток без подписок"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .clip(RoundedCornerShape(100.dp))
                        .background(GraphiteSurface)
                        .border(1.dp, HairlineWhite, RoundedCornerShape(100.dp))
                        .clickable(onClick = onOpenCloudSync)
                        .padding(horizontal = 11.dp, vertical = 7.dp)
                        .testTag("home_sync_badge")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CloudDone,
                        contentDescription = "Синхронизация",
                        tint = if (session.isYandexConnected) MaterialTheme.colorScheme.primary else TextSecondary,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = if (session.isYandexConnected) "Яндекс" else "Поток",
                        style = MaterialTheme.typography.labelMedium,
                        color = TextPrimary
                    )
                }
            }
        }

        // 2. Flagship "Моя волна" Hero Card
        item(key = "my_wave_hero") {
            MyWaveHeroCard(
                isYandexConnected = session.isYandexConnected,
                offlineModeOnly = offlineModeOnly,
                waveTuning = homeState.waveTuning,
                playlists = playlists,
                isWaveLoading = homeState.isWaveLoading,
                isWavePlaying = homeState.isWaveQueueActive && playback.isPlaying,
                isBuffering = homeState.isWaveQueueActive && (playback.isBuffering || playback.isResolvingStream),
                currentTrack = if (homeState.isWaveQueueActive) playback.currentTrack else null,
                onTogglePlay = onToggleWavePlay,
                onSelectCharacter = onSelectWaveCharacter,
                onSelectMood = onSelectWaveMood,
                onSelectActivity = onSelectWaveActivity,
                onToggleExcludeLiked = onToggleWaveExcludeLiked,
                onStartWaveFromPlaylist = onStartWaveFromPlaylist,
                onResetTuning = onResetWaveTuning,
                modifier = Modifier.padding(horizontal = 16.dp)
            )
        }

        // 3. "Для вас" — Personal Daily Mixes Carousel ("Плейлист дня", "Премьеры", "Чарт", "Поток по настроению")
        item(key = "for_you_section") {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SectionHeaderRow(
                    title = "Для вас",
                    subtitle = "Плейлист дня, премьеры и персональные подборки"
                )
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.testTag("home_mixes_row")
                ) {
                    items(displayMixes, key = { it.id }) { mix ->
                        MixEditorialCard(
                            mix = mix,
                            isLoading = homeState.loadingMixId == mix.id || quickLoadingMixId == mix.id,
                            onClick = { openMixSheet(mix) },
                            onPlayClick = { quickPlayMix(mix) }
                        )
                    }
                }
            }
        }

        // 3b. "Плейлисты для вас" — Synced/Local Playlists + Curated Fallback Shelves
        if (playlistsForYou.isNotEmpty()) {
            item(key = "playlists_for_you_section") {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    SectionHeaderRow(
                        title = "Плейлисты для вас",
                        subtitle = if (session.isYandexConnected) "Ваши плейлисты и синхронизированные подборки" else "Подборки из вашей коллекции"
                    )
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.testTag("home_playlists_for_you_row")
                    ) {
                        itemsIndexed(playlistsForYou.take(12), key = { _, pl -> "home_pl_${pl.id}" }) { index, pl ->
                            val asMix = playlistToMixCard(pl, index)
                            PlaylistForYouCard(
                                playlist = pl,
                                isLoading = quickLoadingMixId == asMix.id,
                                onClick = {
                                    if (onOpenPlaylist != null) onOpenPlaylist(pl)
                                    else openMixSheet(asMix)
                                },
                                onPlayClick = { quickPlayMix(asMix) }
                            )
                        }
                    }
                }
            }
        }

        // 4. "Тренды и чарт" — Live Numbered Chart Tracks
        item(key = "chart_header") {
            SectionHeaderRow(
                title = "Тренды и чарт",
                subtitle = if (offlineModeOnly) "Из вашей офлайн-коллекции" else "Актуальные треки — запуск в один тап",
                actionContent = {
                    IconButton(
                        onClick = onRefreshChart,
                        modifier = Modifier
                            .size(40.dp)
                            .testTag("home_refresh_chart")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Обновить чарт",
                            tint = TextSecondary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            )
        }

        when {
            homeState.isChartLoading && homeState.chartTracks.isEmpty() -> {
                item(key = "chart_loading") {
                    Box(modifier = Modifier.padding(horizontal = 4.dp)) {
                        ShimmerTrackSkeleton(count = 5)
                    }
                }
            }
            homeState.chartError != null && homeState.chartTracks.isEmpty() -> {
                item(key = "chart_error") {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(GraphiteSurface)
                            .border(1.dp, HairlineWhite, RoundedCornerShape(16.dp))
                            .padding(14.dp)
                    ) {
                        Text(
                            text = if (!isOnline) "Нет сети — чарт обновится при подключении" else homeState.chartError,
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Button(
                            onClick = onRefreshChart,
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.testTag("home_chart_retry")
                        ) {
                            Text("Обновить", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
            homeState.chartTracks.isEmpty() -> {
                item(key = "chart_empty") {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(GraphiteSurface)
                            .border(1.dp, HairlineWhite, RoundedCornerShape(16.dp))
                            .padding(14.dp)
                    ) {
                        Text(
                            text = "Чарт загружается или временно пуст",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Button(
                            onClick = onRefreshChart,
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.testTag("home_chart_retry")
                        ) {
                            Text("Обновить", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
            else -> {
                val visibleChart = homeState.chartTracks.take(8)
                itemsIndexed(visibleChart, key = { idx, t -> "chart_${idx}_${t.id}" }) { index, track ->
                    ChartTrackRow(
                        rank = index + 1,
                        track = track,
                        isCurrentTrack = playback.currentTrack?.id == track.id,
                        isPlaying = playback.isPlaying,
                        downloadState = downloads[track.id],
                        unavailableInfo = playback.unavailableTracks[track.id],
                        onClick = { onPlayTracks(homeState.chartTracks, index) },
                        onLikeClick = { onToggleLike(track) },
                        onMoreClick = { onMoreTrack(track) },
                        modifier = Modifier.padding(horizontal = 8.dp)
                    )
                }
            }
        }

        // 5. "Недавно слушали" — Horizontal Shelf
        if (recentTracks.isNotEmpty()) {
            item(key = "recent_shelf") {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    SectionHeaderRow(
                        title = "Недавно слушали",
                        subtitle = "Быстрый возврат к последним трекам"
                    )
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.testTag("home_recent_row")
                    ) {
                        itemsIndexed(recentTracks.take(12), key = { _, t -> "recent_card_${t.id}" }) { index, track ->
                            val isCurrent = playback.currentTrack?.id == track.id
                            Column(
                                modifier = Modifier
                                    .width(126.dp)
                                    .clip(RoundedCornerShape(16.dp))
                                    .clickable { onPlayTracks(recentTracks, index) }
                                    .padding(bottom = 4.dp)
                                    .testTag("home_recent_${track.id}")
                            ) {
                                Box(contentAlignment = Alignment.BottomEnd) {
                                    TrackCoverImage(
                                        coverUrl = track.coverUrl,
                                        contentDescription = track.title,
                                        cornerRadius = 14.dp,
                                        modifier = Modifier.size(126.dp)
                                    )
                                    if (isCurrent) {
                                        Box(
                                            contentAlignment = Alignment.Center,
                                            modifier = Modifier
                                                .padding(8.dp)
                                                .size(28.dp)
                                                .clip(CircleShape)
                                                .background(GraphiteBg.copy(alpha = 0.85f))
                                        ) {
                                            PlayingBarsIndicator(isAnimating = playback.isPlaying)
                                        }
                                    }
                                }
                                Spacer(modifier = Modifier.height(7.dp))
                                Text(
                                    text = track.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = if (isCurrent) MaterialTheme.colorScheme.primary else TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = track.artist,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }

        // 6. "В стиле ваших артистов" — Circular Artist Avatars
        item(key = "artist_spotlights") {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SectionHeaderRow(
                    title = "В стиле ваших артистов",
                    subtitle = "Бесконечный поток по звучанию исполнителя"
                )
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    modifier = Modifier.testTag("home_artists_row")
                ) {
                    items(artistSpotlights, key = { it.name }) { artist ->
                        ArtistCircleCard(
                            artist = artist,
                            isLoading = homeState.loadingArtistName == artist.name,
                            onClick = { onOpenArtist(artist.name) }
                        )
                    }
                }
            }
        }
    }

    activeSheetMix?.let { sheetMix ->
        MixPlaylistSheet(
            mix = sheetMix,
            tracks = activeSheetTracks,
            sourceLabel = activeSheetSourceLabel,
            isLoading = isSheetLoading,
            error = sheetError,
            playback = playback,
            downloads = downloads,
            onDismiss = { activeSheetMix = null },
            onRetry = { openMixSheet(sheetMix, forceRefresh = true) },
            onPlayAll = {
                if (activeSheetTracks.isNotEmpty()) {
                    onPlayTracks(activeSheetTracks, 0)
                }
            },
            onShuffle = {
                if (activeSheetTracks.isNotEmpty()) {
                    onPlayShuffled(activeSheetTracks)
                }
            },
            onTrackClick = { idx ->
                onPlayTracks(activeSheetTracks, idx)
            },
            onToggleLike = onToggleLike,
            onMoreTrack = onMoreTrack
        )
    }
}

@Composable
private fun MyWaveHeroCard(
    isYandexConnected: Boolean,
    offlineModeOnly: Boolean,
    waveTuning: WaveTuning,
    playlists: List<Playlist>,
    isWaveLoading: Boolean,
    isWavePlaying: Boolean,
    isBuffering: Boolean,
    currentTrack: Track?,
    onTogglePlay: () -> Unit,
    onSelectCharacter: (WaveCharacter) -> Unit,
    onSelectMood: (WaveMood) -> Unit,
    onSelectActivity: (WaveActivity) -> Unit,
    onToggleExcludeLiked: () -> Unit = {},
    onStartWaveFromPlaylist: (String) -> Unit,
    onResetTuning: () -> Unit,
    modifier: Modifier = Modifier
) {
    val reducedMotion = LocalReducedMotion.current
    val artworkPalette = LocalArtworkPalette.current
    var activeGroup by remember { mutableStateOf(WaveFilterGroup.CHARACTER) }

    // Smooth tasteful mood tint blended with dynamic artwork palette (no harsh acid neon)
    val moodTint = when (waveTuning.mood) {
        WaveMood.ENERGETIC -> Color(0xFFD9822B)
        WaveMood.HAPPY -> Color(0xFFE5A93B)
        WaveMood.CALM -> Color(0xFF3A8F91)
        WaveMood.SAD -> Color(0xFF4F6996)
        null -> when (waveTuning.activity) {
            WaveActivity.WORK -> Color(0xFF4A7D8C)
            WaveActivity.DRIVE -> Color(0xFFC46A46)
            WaveActivity.WORKOUT -> Color(0xFFD95F38)
            null -> artworkPalette.primaryGlow
        }
    }

    val primaryAura by animateColorAsState(
        targetValue = lerp(artworkPalette.primaryGlow, moodTint, 0.55f),
        animationSpec = tween(if (reducedMotion) 0 else 700),
        label = "wavePrimaryAura"
    )
    val secondaryAura by animateColorAsState(
        targetValue = lerp(artworkPalette.secondaryGlow, moodTint, 0.30f),
        animationSpec = tween(if (reducedMotion) 0 else 700),
        label = "waveSecondaryAura"
    )

    val cardShape = RoundedCornerShape(26.dp)
    val hasActiveTuning = waveTuning.character != null || waveTuning.mood != null || waveTuning.activity != null

    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(cardShape)
            .background(GraphiteSurface)
            .border(1.dp, HairlineWhite, cardShape)
            .testTag("my_wave_hero_card")
    ) {
        // Isolated GPU-draw Canvas leaf: reads infinite animation values only during Draw phase (0 recompositions)
        WaveAuraCanvas(
            surfaceTint = artworkPalette.surfaceTint,
            primaryAura = primaryAura,
            secondaryAura = secondaryAura,
            isWavePlaying = isWavePlaying,
            reducedMotion = reducedMotion,
            modifier = Modifier.matchParentSize()
        )

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 18.dp, bottom = 18.dp)
        ) {
            // Top source status pill
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .clip(RoundedCornerShape(100.dp))
                    .background(GraphiteBg.copy(alpha = 0.45f))
                    .border(1.dp, HairlineWhite, RoundedCornerShape(100.dp))
                    .padding(horizontal = 12.dp, vertical = 5.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.GraphicEq,
                    contentDescription = null,
                    tint = primaryAura,
                    modifier = Modifier.size(14.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = when {
                        offlineModeOnly -> "Офлайн-волна"
                        isYandexConnected -> "Умный поток · Яндекс и онлайн"
                        else -> "Умный поток по вашим вкусам"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Centered Play/Pause with isolated GPU-layer breathing radial ring
            Box(contentAlignment = Alignment.Center) {
                WaveBreathingHalo(
                    primaryAura = primaryAura,
                    isWavePlaying = isWavePlaying,
                    reducedMotion = reducedMotion
                )
                OpticalPlayButton(
                    isPlaying = isWavePlaying,
                    isLoading = isWaveLoading || isBuffering,
                    onClick = onTogglePlay,
                    buttonSize = 74.dp,
                    iconSize = 38.dp,
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.testTag("my_wave_play_button")
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            Text(
                text = "Моя волна",
                style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                color = TextPrimary
            )

            Spacer(modifier = Modifier.height(4.dp))

            Text(
                text = if (currentTrack != null) {
                    "Сейчас: ${currentTrack.title} — ${currentTrack.artist}"
                } else {
                    waveTuning.summaryLabel
                },
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 24.dp)
            )

            Spacer(modifier = Modifier.height(18.dp))

            // Category Switcher Row (Характер / Настроение / Занятие)
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
            ) {
                WaveFilterGroup.entries.forEach { group ->
                    val selected = activeGroup == group
                    val hasSelectionInGroup = when (group) {
                        WaveFilterGroup.CHARACTER -> waveTuning.character != null
                        WaveFilterGroup.MOOD -> waveTuning.mood != null
                        WaveFilterGroup.ACTIVITY -> waveTuning.activity != null
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(
                                if (selected) GraphiteSurfaceHighest.copy(alpha = 0.92f)
                                else GraphiteBg.copy(alpha = 0.36f)
                            )
                            .border(
                                width = 1.dp,
                                color = if (selected) primaryAura.copy(alpha = 0.55f) else HairlineWhite,
                                shape = RoundedCornerShape(12.dp)
                            )
                            .clickable { activeGroup = group }
                            .padding(vertical = 8.dp, horizontal = 4.dp)
                            .testTag("wave_group_${group.name}")
                    ) {
                        Text(
                            text = group.label.removePrefix("По ").replaceFirstChar { it.uppercase() },
                            style = MaterialTheme.typography.labelMedium,
                            color = if (selected) TextPrimary else TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (hasSelectionInGroup) {
                            Spacer(modifier = Modifier.width(5.dp))
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary)
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Horizontal Wave Parameter Pills for the active group
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("wave_tuning_pills_row")
            ) {
                when (activeGroup) {
                    WaveFilterGroup.CHARACTER -> {
                        items(WaveCharacter.entries, key = { it.name }) { item ->
                            WaveTuningPill(
                                label = item.label,
                                selected = waveTuning.character == item,
                                onClick = { onSelectCharacter(item) },
                                testTag = "wave_char_${item.name}"
                            )
                        }
                    }
                    WaveFilterGroup.MOOD -> {
                        items(WaveMood.entries, key = { it.name }) { item ->
                            WaveTuningPill(
                                label = item.label,
                                selected = waveTuning.mood == item,
                                onClick = { onSelectMood(item) },
                                testTag = "wave_mood_${item.name}"
                            )
                        }
                    }
                    WaveFilterGroup.ACTIVITY -> {
                        items(WaveActivity.entries, key = { it.name }) { item ->
                            WaveTuningPill(
                                label = item.label,
                                selected = waveTuning.activity == item,
                                onClick = { onSelectActivity(item) },
                                testTag = "wave_act_${item.name}"
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                WaveTuningPill(
                    label = "Не включать лайкнутые",
                    selected = waveTuning.excludeLiked,
                    onClick = onToggleExcludeLiked,
                    testTag = "wave_exclude_liked"
                )
            }

            // Active tuning indicator & quick reset
            if (hasActiveTuning) {
                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .clip(RoundedCornerShape(100.dp))
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f))
                        .border(
                            1.dp,
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.35f),
                            RoundedCornerShape(100.dp)
                        )
                        .clickable(onClick = onResetTuning)
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                        .testTag("wave_reset_tuning")
                ) {
                    Text(
                        text = waveTuning.summaryLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Сбросить настройки волны",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }

            // Quick "Моя волна по плейлисту" chips
            val waveSeedPlaylists = remember(playlists) {
                playlists.filter { it.trackCount > 0 }.take(6)
            }
            if (waveSeedPlaylists.isNotEmpty()) {
                Spacer(modifier = Modifier.height(12.dp))
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    items(waveSeedPlaylists, key = { "wave_pl_${it.id}" }) { pl ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .clip(RoundedCornerShape(100.dp))
                                .background(GraphiteBg.copy(alpha = 0.52f))
                                .border(1.dp, HairlineWhite, RoundedCornerShape(100.dp))
                                .clickable { onStartWaveFromPlaylist(pl.id) }
                                .padding(horizontal = 11.dp, vertical = 6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AutoAwesome,
                                contentDescription = null,
                                tint = primaryAura,
                                modifier = Modifier.size(13.dp)
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = "Волна: ${pl.title}",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WaveTuningPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    testTag: String
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .clip(RoundedCornerShape(100.dp))
            .background(
                if (selected) MaterialTheme.colorScheme.primary
                else GraphiteBg.copy(alpha = 0.56f)
            )
            .border(
                width = 1.dp,
                color = if (selected) MaterialTheme.colorScheme.primary else HairlineWhite,
                shape = RoundedCornerShape(100.dp)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .testTag(testTag)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = if (selected) MaterialTheme.colorScheme.onPrimary else TextPrimary
        )
    }
}

@Composable
private fun MixEditorialCard(
    mix: HomeMixCard,
    isLoading: Boolean,
    onClick: () -> Unit,
    onPlayClick: () -> Unit
) {
    val accent = Color(mix.accentHex)
    val icon: ImageVector = when (mix.id) {
        HomeMixResolver.MIX_DAY_ID -> Icons.Rounded.WbSunny
        HomeMixResolver.MIX_FOR_YOU_ID -> Icons.Rounded.QueueMusic
        HomeMixResolver.MIX_PREMIERES_ID -> Icons.Rounded.Star
        HomeMixResolver.MIX_CHART_ID -> Icons.Rounded.GraphicEq
        HomeMixResolver.MIX_MOOD_FLOW_ID -> Icons.Rounded.MusicNote
        HomeMixResolver.MIX_LIKES_ID -> Icons.Rounded.Favorite
        HomeMixResolver.MIX_NIGHT_ID -> Icons.Rounded.NightsStay
        HomeMixResolver.MIX_FOCUS_ID -> Icons.Rounded.Headphones
        HomeMixResolver.MIX_ENERGY_ID -> Icons.Rounded.Bolt
        else -> Icons.Rounded.AutoAwesome
    }
    val shape = RoundedCornerShape(20.dp)

    Box(
        modifier = Modifier
            .width(164.dp)
            .height(176.dp)
            .clip(shape)
            .background(GraphiteSurface)
            .border(1.dp, HairlineWhite, shape)
            .clickable(onClick = onClick)
            .testTag("home_mix_${mix.id}")
    ) {
        // Subtle top-left editorial radial glow
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.radialGradient(
                        colors = listOf(
                            accent.copy(alpha = 0.34f),
                            accent.copy(alpha = 0.08f),
                            Color.Transparent
                        ),
                        center = Offset(70f, 56f),
                        radius = 300f
                    )
                )
        )

        Column(
            verticalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier
                .fillMaxSize()
                .padding(14.dp)
        ) {
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(accent.copy(alpha = 0.22f))
                        .border(1.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                ) {
                    if (!mix.coverUrl.isNullOrBlank() && !isLoading) {
                        TrackCoverImage(
                            coverUrl = mix.coverUrl,
                            contentDescription = mix.title,
                            cornerRadius = 11.dp,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else if (isLoading) {
                        CircularProgressIndicator(
                            color = accent,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(18.dp)
                        )
                    } else {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = accent,
                            modifier = Modifier.size(21.dp)
                        )
                    }
                }

                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(GraphiteBg.copy(alpha = 0.62f))
                        .border(1.dp, HairlineWhite, CircleShape)
                        .clickable(onClick = onPlayClick)
                        .testTag("home_mix_play_${mix.id}")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = "Включить ${mix.title}",
                        tint = TextPrimary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            Column {
                Text(
                    text = mix.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = mix.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun PlaylistForYouCard(
    playlist: Playlist,
    isLoading: Boolean,
    onClick: () -> Unit,
    onPlayClick: () -> Unit
) {
    val shape = RoundedCornerShape(18.dp)
    Box(
        modifier = Modifier
            .width(154.dp)
            .clip(shape)
            .background(GraphiteSurface)
            .border(1.dp, HairlineWhite, shape)
            .clickable(onClick = onClick)
            .padding(11.dp)
            .testTag("home_playlist_${playlist.id}")
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Box(contentAlignment = Alignment.BottomEnd) {
                PlaylistArtworkThumb(
                    playlist = playlist,
                    cornerRadius = 12.dp,
                    iconSize = 32.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(126.dp)
                )
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .padding(7.dp)
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(GraphiteBg.copy(alpha = 0.86f))
                        .border(1.dp, HairlineWhite, CircleShape)
                        .clickable(onClick = onPlayClick)
                        .testTag("home_playlist_play_${playlist.id}")
                ) {
                    if (isLoading) {
                        CircularProgressIndicator(
                            color = MaterialTheme.colorScheme.primary,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(16.dp)
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = "Включить ${playlist.title}",
                            tint = TextPrimary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
            Column {
                Text(
                    text = playlist.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = when {
                        playlist.trackCount > 0 -> "${playlist.trackCount} треков"
                        playlist.isYandex -> "Яндекс Музыка"
                        else -> "Плейлист"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MixPlaylistSheet(
    mix: HomeMixCard,
    tracks: List<Track>,
    sourceLabel: String?,
    isLoading: Boolean,
    error: String?,
    playback: PlaybackUiState,
    downloads: Map<String, DownloadTaskState>,
    onDismiss: () -> Unit,
    onRetry: () -> Unit,
    onPlayAll: () -> Unit,
    onShuffle: () -> Unit,
    onTrackClick: (Int) -> Unit,
    onToggleLike: (Track) -> Unit,
    onMoreTrack: (Track) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val accent = Color(mix.accentHex)
    val resolvedCover = mix.coverUrl ?: tracks.firstOrNull { !it.coverUrl.isNullOrBlank() }?.coverUrl

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = GraphiteSurface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
                .padding(bottom = 20.dp)
                .testTag("home_mix_sheet_${mix.id}")
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(68.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(accent.copy(alpha = 0.22f))
                        .border(1.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(16.dp))
                ) {
                    if (!resolvedCover.isNullOrBlank()) {
                        TrackCoverImage(
                            coverUrl = resolvedCover,
                            contentDescription = mix.title,
                            cornerRadius = 15.dp,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.LibraryMusic,
                            contentDescription = null,
                            tint = accent,
                            modifier = Modifier.size(30.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = mix.title,
                        style = MaterialTheme.typography.titleLarge,
                        color = TextPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(3.dp))
                    Text(
                        text = buildString {
                            append(mix.subtitle)
                            if (tracks.isNotEmpty()) {
                                append(" · ")
                                append(tracks.size)
                                append(" тр.")
                            }
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (!sourceLabel.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = sourceLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
                IconButton(onClick = onRetry, enabled = !isLoading) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "Обновить подборку",
                        tint = TextSecondary
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Button(
                    onClick = onPlayAll,
                    enabled = tracks.isNotEmpty(),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp)
                        .testTag("home_mix_sheet_play_all")
                ) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Слушать", style = MaterialTheme.typography.labelLarge)
                }

                OutlinedButton(
                    onClick = onShuffle,
                    enabled = tracks.size > 1,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, HairlineWhite),
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp)
                        .testTag("home_mix_sheet_shuffle")
                ) {
                    Icon(Icons.Rounded.Shuffle, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Перемешать", style = MaterialTheme.typography.labelLarge, color = TextPrimary)
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            when {
                isLoading && tracks.isEmpty() -> {
                    ShimmerTrackSkeleton(count = 6)
                }
                error != null && tracks.isEmpty() -> {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(GraphiteSurfaceElevated)
                            .border(1.dp, HairlineWhite, RoundedCornerShape(16.dp))
                            .padding(18.dp)
                    ) {
                        Text(
                            text = error,
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                            textAlign = TextAlign.Center
                        )
                        Button(onClick = onRetry, shape = RoundedCornerShape(12.dp)) {
                            Text("Повторить")
                        }
                    }
                }
                tracks.isEmpty() -> {
                    Text(
                        text = "В этой подборке пока нет доступных треков",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 24.dp)
                    )
                }
                else -> {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 420.dp)
                    ) {
                        itemsIndexed(tracks, key = { idx, t -> "sheet_${mix.id}_${idx}_${t.id}" }) { idx, track ->
                            TrackRowItem(
                                track = track,
                                isCurrentTrack = playback.currentTrack?.id == track.id,
                                isPlaying = playback.isPlaying,
                                downloadState = downloads[track.id],
                                unavailableInfo = playback.unavailableTracks[track.id],
                                onClick = { onTrackClick(idx) },
                                onLikeClick = { onToggleLike(track) },
                                onMoreClick = { onMoreTrack(track) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ChartTrackRow(
    rank: Int,
    track: Track,
    isCurrentTrack: Boolean,
    isPlaying: Boolean,
    downloadState: DownloadTaskState?,
    unavailableInfo: TrackUnavailableInfo?,
    onClick: () -> Unit,
    onLikeClick: () -> Unit,
    onMoreClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isUnavailable = unavailableInfo != null
    val rowShape = RoundedCornerShape(14.dp)
    val rowBg = when {
        isUnavailable -> ErrorRed.copy(alpha = 0.11f)
        isCurrentTrack -> MaterialTheme.colorScheme.primary.copy(alpha = 0.11f)
        else -> Color.Transparent
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .clip(rowShape)
            .background(rowBg)
            .then(
                if (isUnavailable) Modifier.border(1.dp, ErrorRed.copy(alpha = 0.40f), rowShape)
                else Modifier
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp)
            .testTag("home_chart_track_${track.id}")
    ) {
        Text(
            text = "%02d".format(rank),
            style = MonoTimeStyle.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
            color = when {
                isUnavailable -> ErrorRed
                rank <= 3 -> MaterialTheme.colorScheme.primary
                else -> TextMuted
            },
            modifier = Modifier.width(26.dp)
        )

        Box(contentAlignment = Alignment.Center) {
            TrackCoverImage(
                coverUrl = track.coverUrl,
                contentDescription = track.title,
                cornerRadius = 10.dp,
                modifier = Modifier.size(46.dp)
            )
            if (isCurrentTrack && !isUnavailable) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(46.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color.Black.copy(alpha = 0.48f))
                ) {
                    PlayingBarsIndicator(isAnimating = isPlaying)
                }
            } else if (isUnavailable) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(46.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(ErrorContainerDark.copy(alpha = 0.72f))
                ) {
                    Icon(
                        imageVector = Icons.Rounded.WarningAmber,
                        contentDescription = unavailableInfo?.kind?.badgeLabel,
                        tint = ErrorRed,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = track.title,
                style = MaterialTheme.typography.titleMedium,
                color = when {
                    isUnavailable -> ErrorRed
                    isCurrentTrack -> MaterialTheme.colorScheme.primary
                    else -> TextPrimary
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (downloadState?.isDownloading == true) {
                    CircularProgressIndicator(
                        progress = { downloadState.progress },
                        modifier = Modifier.size(11.dp),
                        strokeWidth = 1.6.dp,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.width(5.dp))
                }
                Text(
                    text = track.artist,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (track.durationMs > 0L) {
                    Text(
                        text = " · ${formatDuration(track.durationMs)}",
                        style = MonoTimeStyle,
                        color = TextMuted
                    )
                }
            }
            if (unavailableInfo != null) {
                Spacer(modifier = Modifier.height(4.dp))
                UnavailableTrackBadge(info = unavailableInfo)
            }
        }

        IconButton(
            onClick = onLikeClick,
            modifier = Modifier.size(42.dp)
        ) {
            Icon(
                imageVector = if (track.isLiked) Icons.Rounded.Favorite else Icons.Outlined.FavoriteBorder,
                contentDescription = stringResource(R.string.cd_like),
                tint = if (track.isLiked) LikedCoral else TextMuted,
                modifier = Modifier.size(20.dp)
            )
        }

        IconButton(
            onClick = onMoreClick,
            modifier = Modifier.size(40.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.MoreVert,
                contentDescription = stringResource(R.string.cd_more),
                tint = TextSecondary,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
private fun ArtistCircleCard(
    artist: ArtistSpotlight,
    isLoading: Boolean,
    onClick: () -> Unit
) {
    val context = LocalContext.current
    val initials = remember(artist.name) {
        artist.name
            .split(" ")
            .filter { it.isNotBlank() }
            .take(2)
            .joinToString("") { it.first().uppercase() }
            .ifBlank { "♪" }
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .width(92.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp)
            .testTag("home_artist_${artist.name}")
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(82.dp)
                .clip(CircleShape)
                .background(GraphiteSurfaceElevated)
                .border(1.dp, HairlineWhite, CircleShape)
        ) {
            if (!artist.avatarUrl.isNullOrBlank()) {
                val resolvedAvatar = remember(artist.avatarUrl) {
                    com.example.data.model.upgradeArtworkUrl(artist.avatarUrl)
                }
                val request = remember(resolvedAvatar) {
                    ImageRequest.Builder(context)
                        .data(resolvedAvatar)
                        .crossfade(220)
                        .build()
                }
                AsyncImage(
                    model = request,
                    contentDescription = artist.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Text(
                    text = initials,
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            if (isLoading) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.55f))
                ) {
                    CircularProgressIndicator(
                        color = MaterialTheme.colorScheme.primary,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            text = artist.name,
            style = MaterialTheme.typography.labelLarge,
            color = TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
        Text(
            text = artist.genreHint,
            style = MaterialTheme.typography.labelSmall,
            color = TextMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun SectionHeaderRow(
    title: String,
    subtitle: String,
    actionContent: (@Composable () -> Unit)? = null
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                color = TextPrimary
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )
        }
        actionContent?.invoke()
    }
}

@Composable
private fun WaveAuraCanvas(
    surfaceTint: Color,
    primaryAura: Color,
    secondaryAura: Color,
    isWavePlaying: Boolean,
    reducedMotion: Boolean,
    modifier: Modifier = Modifier
) {
    val ecoMode = LocalEcoMode.current
    val appInForeground = LocalAppInForeground.current
    val shouldAnimate = !reducedMotion && !ecoMode && appInForeground

    val phase: Float
    val pulse: Float
    if (shouldAnimate) {
        val transition = rememberInfiniteTransition(label = "waveAuraCanvas")
        val phaseState = transition.animateFloat(
            initialValue = 0f,
            targetValue = (2.0 * PI).toFloat(),
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = if (isWavePlaying) 9000 else 16000, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "wavePhase"
        )
        val pulseState = transition.animateFloat(
            initialValue = 0.94f,
            targetValue = 1.07f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = if (isWavePlaying) 2400 else 4400, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "wavePulse"
        )
        phase = phaseState.value
        pulse = pulseState.value
    } else {
        phase = 0.4f
        pulse = 1f
    }

    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val effectivePhase = phase
        val effectivePulse = pulse

        drawRect(
            brush = Brush.verticalGradient(
                colors = listOf(
                    surfaceTint.copy(alpha = 0.55f),
                    GraphiteSurface.copy(alpha = 0.92f),
                    GraphiteBg
                )
            )
        )

        val orb1X = w * (0.50f + 0.14f * cos(effectivePhase.toDouble()).toFloat())
        val orb1Y = h * (0.31f + 0.06f * sin(effectivePhase.toDouble()).toFloat())
        val orb1Radius = (w * 0.62f * effectivePulse).coerceAtLeast(1f)
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    primaryAura.copy(alpha = if (isWavePlaying) 0.44f else 0.30f),
                    primaryAura.copy(alpha = 0.12f),
                    Color.Transparent
                ),
                center = Offset(orb1X, orb1Y),
                radius = orb1Radius
            ),
            center = Offset(orb1X, orb1Y),
            radius = orb1Radius
        )

        val orb2X = w * (0.28f - 0.10f * sin((effectivePhase * 0.8f).toDouble()).toFloat())
        val orb2Y = h * (0.52f + 0.07f * cos((effectivePhase * 0.8f).toDouble()).toFloat())
        val orb2Radius = (w * 0.56f).coerceAtLeast(1f)
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    secondaryAura.copy(alpha = 0.50f),
                    secondaryAura.copy(alpha = 0.12f),
                    Color.Transparent
                ),
                center = Offset(orb2X, orb2Y),
                radius = orb2Radius
            ),
            center = Offset(orb2X, orb2Y),
            radius = orb2Radius
        )

        val orb3X = w * (0.78f + 0.08f * sin((effectivePhase * 0.6f).toDouble()).toFloat())
        val orb3Y = h * 0.24f
        val orb3Radius = (w * 0.44f).coerceAtLeast(1f)
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    primaryAura.copy(alpha = 0.22f),
                    Color.Transparent
                ),
                center = Offset(orb3X, orb3Y),
                radius = orb3Radius
            ),
            center = Offset(orb3X, orb3Y),
            radius = orb3Radius
        )
    }
}

@Composable
private fun WaveBreathingHalo(
    primaryAura: Color,
    isWavePlaying: Boolean,
    reducedMotion: Boolean
) {
    val ecoMode = LocalEcoMode.current
    val appInForeground = LocalAppInForeground.current
    val shouldAnimate = isWavePlaying && !reducedMotion && !ecoMode && appInForeground
    val scale = if (shouldAnimate) {
        val transition = rememberInfiniteTransition(label = "waveHalo")
        transition.animateFloat(
            initialValue = 0.94f,
            targetValue = 1.08f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 2400, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "waveHaloPulse"
        ).value
    } else {
        1f
    }

    Box(
        modifier = Modifier
            .size(96.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(CircleShape)
            .background(primaryAura.copy(alpha = if (isWavePlaying) 0.22f else 0.12f))
            .border(1.dp, primaryAura.copy(alpha = 0.35f), CircleShape)
    )
}

