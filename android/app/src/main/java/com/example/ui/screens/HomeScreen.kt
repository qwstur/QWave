package com.example.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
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
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.NightsStay
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import com.example.playback.PlaybackUiState
import com.example.ui.components.OpticalPlayButton
import com.example.ui.components.PlayingBarsIndicator
import com.example.ui.components.ShimmerTrackSkeleton
import com.example.ui.components.TrackCoverImage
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
    onOpenCloudSync: () -> Unit
) {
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

        // 3. "Для вас" — Personal Daily Mixes Carousel
        item(key = "for_you_section") {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SectionHeaderRow(
                    title = "Для вас",
                    subtitle = "Миксы дня и персональные подборки"
                )
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.testTag("home_mixes_row")
                ) {
                    items(homeState.mixes, key = { it.id }) { mix ->
                        MixEditorialCard(
                            mix = mix,
                            isLoading = homeState.loadingMixId == mix.id,
                            onClick = { onPlayMix(mix) }
                        )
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
    onClick: () -> Unit
) {
    val accent = Color(mix.accentHex)
    val icon: ImageVector = when (mix.id) {
        "mix_day" -> Icons.Rounded.WbSunny
        "mix_likes" -> Icons.Rounded.Favorite
        "mix_night" -> Icons.Rounded.NightsStay
        "mix_focus" -> Icons.Rounded.Headphones
        "mix_energy" -> Icons.Rounded.Bolt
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
                    if (isLoading) {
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
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(GraphiteBg.copy(alpha = 0.55f))
                        .border(1.dp, HairlineWhite, CircleShape)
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

