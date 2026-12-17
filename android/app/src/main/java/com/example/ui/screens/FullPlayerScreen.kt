package com.example.ui.screens

import android.content.res.Configuration
import android.os.Build
import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FormatQuote
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.QwstursApp
import com.example.R
import com.example.data.model.DownloadTaskState
import com.example.data.model.LrcLine
import com.example.data.model.LyricsData
import com.example.data.model.PlayerCustomItem
import com.example.data.model.PlayerStyle
import com.example.data.model.RepeatModeState
import com.example.data.model.ThemePreset
import com.example.data.model.Track
import com.example.data.model.VideoCanvasMode
import com.example.data.model.upgradeArtworkUrl
import com.example.data.network.MultiSourceAudioClient
import com.example.data.repository.TrackExportHelper
import com.example.playback.PlaybackUiState
import com.example.ui.components.OpticalPlayButton
import com.example.ui.components.TrackCoverImage
import com.example.ui.components.UnavailableTrackBadge
import com.example.ui.components.WaveformSeekBar
import com.example.ui.components.formatDuration
import com.example.ui.theme.ErrorContainerDark
import com.example.ui.theme.ErrorRed
import com.example.ui.theme.GlassTopHighlight
import com.example.ui.theme.GraphiteBg
import com.example.ui.theme.GraphiteSurface
import com.example.ui.theme.GraphiteSurfaceElevated
import com.example.ui.theme.HairlineWhite
import com.example.ui.theme.LikedCoral
import com.example.ui.theme.LocalAmbientColor
import com.example.ui.theme.LocalAppInForeground
import com.example.ui.theme.LocalArtworkPalette
import com.example.ui.theme.LocalEcoMode
import com.example.ui.theme.LocalReducedMotion
import com.example.ui.theme.LocalUseCoverColorEverywhere
import com.example.ui.theme.MonoTimeStyle
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.qwstursGlassSurface
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToInt

@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FullPlayerScreen(
    playback: PlaybackUiState,
    positionMsFlow: StateFlow<Long>,
    themePreset: ThemePreset,
    playerStyle: PlayerStyle,
    videoCanvasMode: VideoCanvasMode,
    isEqualizerEnabled: Boolean,
    hiddenPlayerElements: Set<String> = emptySet(),
    onUpdateHiddenPlayerElements: (Set<String>) -> Unit = {},
    downloadState: DownloadTaskState?,
    onCollapse: () -> Unit,
    onOpenEqualizer: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onCyclePlaybackSpeed: () -> Unit,
    onToggleLike: () -> Unit,
    onDownloadTrack: (Track) -> Unit,
    onRetryPlayback: () -> Unit,
    onRefreshLyrics: () -> Unit,
    onJumpToQueueIndex: (Int) -> Unit,
    onRemoveFromQueue: (Int) -> Unit,
    onOpenArtist: (String) -> Unit = {},
    onExportTrack: ((Track) -> Unit)? = null
) {
    val track = playback.currentTrack ?: return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var showLyrics by rememberSaveable { mutableStateOf(false) }
    var isKaraokeMode by rememberSaveable { mutableStateOf(false) }
    var showQueueSheet by remember { mutableStateOf(false) }
    var isCustomizing by remember { mutableStateOf(false) }
    var isExportingTrack by remember(track.id) { mutableStateOf(false) }

    val triggerExportTrack: (Track) -> Unit = { target ->
        if (onExportTrack != null) {
            onExportTrack(target)
        } else if (!isExportingTrack) {
            isExportingTrack = true
            Toast.makeText(context, "Сохраняем MP3 и обложку «${target.title}»…", Toast.LENGTH_SHORT).show()
            scope.launch {
                val res = TrackExportHelper.exportTrack(context, target)
                isExportingTrack = false
                res.onSuccess { exported ->
                    val extra = if (exported.coverFileName != null) " + обложка" else ""
                    Toast.makeText(
                        context,
                        "Сохранено: ${exported.audioFileName}$extra (${exported.folderLabel})",
                        Toast.LENGTH_LONG
                    ).show()
                }.onFailure { err ->
                    Toast.makeText(
                        context,
                        err.message ?: "Не удалось экспортировать трек",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }
    }

    LaunchedEffect(hiddenPlayerElements) {
        if (hiddenPlayerElements.contains("lyrics-toggle")) {
            showLyrics = false
        }
    }

    BackHandler {
        when {
            isCustomizing -> isCustomizing = false
            showLyrics -> showLyrics = false
            else -> onCollapse()
        }
    }

    val ecoMode = LocalEcoMode.current
    val reducedMotion = LocalReducedMotion.current
    var showAutoClip by remember(track.id) { mutableStateOf(false) }
    LaunchedEffect(track.id, playback.videoCanvasUrl, playback.isPlaying, showLyrics, videoCanvasMode, ecoMode) {
        showAutoClip = false
        if (!ecoMode &&
            videoCanvasMode != VideoCanvasMode.OFF &&
            !playback.videoCanvasUrl.isNullOrBlank() &&
            !showLyrics &&
            playback.isPlaying
        ) {
            delay(5_000L)
            showAutoClip = true
        }
    }

    val showVideoCanvas = !ecoMode &&
        videoCanvasMode != VideoCanvasMode.OFF &&
        !playback.videoCanvasUrl.isNullOrBlank() &&
        (showLyrics || showAutoClip)
    val cfg = LocalConfiguration.current
    val isLandscape = cfg.orientation == Configuration.ORIENTATION_LANDSCAPE ||
        (cfg.screenWidthDp > cfg.screenHeightDp && cfg.screenWidthDp >= 520)

    Box(modifier = Modifier.fillMaxSize()) {
        if (isLandscape) {
            LandscapeFullPlayerLayout(
                track = track,
                playback = playback,
                positionMsFlow = positionMsFlow,
                playerStyle = playerStyle,
                showLyrics = showLyrics,
                isKaraokeMode = isKaraokeMode,
                showVideoCanvas = showVideoCanvas,
                showAutoClipHint = showAutoClip && !showLyrics,
                isEqualizerEnabled = isEqualizerEnabled,
                hiddenPlayerElements = hiddenPlayerElements,
                downloadState = downloadState,
                isExporting = isExportingTrack,
                onSetShowLyrics = { showLyrics = it },
                onToggleKaraoke = { isKaraokeMode = it },
                onOpenQueue = { showQueueSheet = true },
                onCollapse = onCollapse,
                onOpenEqualizer = onOpenEqualizer,
                onTogglePlayPause = onTogglePlayPause,
                onSkipNext = onSkipNext,
                onSkipPrevious = onSkipPrevious,
                onSeekTo = onSeekTo,
                onToggleShuffle = onToggleShuffle,
                onCycleRepeat = onCycleRepeat,
                onCyclePlaybackSpeed = onCyclePlaybackSpeed,
                onToggleLike = onToggleLike,
                onDownloadTrack = onDownloadTrack,
                onExportTrack = triggerExportTrack,
                onRetryPlayback = onRetryPlayback,
                onRefreshLyrics = onRefreshLyrics,
                onOpenArtist = onOpenArtist
            )
        } else {
            AnimatedContent(
                targetState = playerStyle,
                transitionSpec = {
                    if (reducedMotion) {
                        fadeIn(tween(140)) togetherWith fadeOut(tween(110))
                    } else {
                        (fadeIn(tween(240)) + scaleIn(initialScale = 0.985f, animationSpec = tween(240))) togetherWith
                            fadeOut(tween(180))
                    }
                },
                label = "playerStyleTransition"
            ) { activeStyle ->
                when (activeStyle) {
                    PlayerStyle.IMMERSIVE_WAVEFORM -> {
                        ImmersiveWaveformPlayerLayout(
                            track = track,
                            playback = playback,
                            positionMsFlow = positionMsFlow,
                            showLyrics = showLyrics,
                            isKaraokeMode = isKaraokeMode,
                            showVideoCanvas = showVideoCanvas,
                            showAutoClipHint = showAutoClip && !showLyrics,
                            isEqualizerEnabled = isEqualizerEnabled,
                            hiddenPlayerElements = hiddenPlayerElements,
                            downloadState = downloadState,
                            isExporting = isExportingTrack,
                            onToggleLyrics = { showLyrics = !showLyrics },
                            onSetShowLyrics = { showLyrics = it },
                            onToggleKaraoke = { isKaraokeMode = it },
                            onOpenQueue = { showQueueSheet = true },
                            onCollapse = onCollapse,
                            onOpenEqualizer = onOpenEqualizer,
                            onTogglePlayPause = onTogglePlayPause,
                            onSkipNext = onSkipNext,
                            onSkipPrevious = onSkipPrevious,
                            onSeekTo = onSeekTo,
                            onToggleShuffle = onToggleShuffle,
                            onCycleRepeat = onCycleRepeat,
                            onCyclePlaybackSpeed = onCyclePlaybackSpeed,
                            onToggleLike = onToggleLike,
                            onDownloadTrack = onDownloadTrack,
                            onExportTrack = triggerExportTrack,
                            onRetryPlayback = onRetryPlayback,
                            onRefreshLyrics = onRefreshLyrics,
                            onOpenArtist = onOpenArtist
                        )
                    }

                    PlayerStyle.VINYL_DISC,
                    PlayerStyle.LIQUID_GLASS,
                    PlayerStyle.CLASSIC -> {
                        ClassicOrGlassPlayerLayout(
                            track = track,
                            playback = playback,
                            positionMsFlow = positionMsFlow,
                            themePreset = themePreset,
                            isLiquidGlassStyle = activeStyle == PlayerStyle.LIQUID_GLASS,
                            isVinylStyle = activeStyle == PlayerStyle.VINYL_DISC,
                            showLyrics = showLyrics,
                            isKaraokeMode = isKaraokeMode,
                            showVideoCanvas = showVideoCanvas,
                            showAutoClipHint = showAutoClip && !showLyrics,
                            isEqualizerEnabled = isEqualizerEnabled,
                            hiddenPlayerElements = hiddenPlayerElements,
                            downloadState = downloadState,
                            isExporting = isExportingTrack,
                            onSetShowLyrics = { showLyrics = it },
                            onToggleKaraoke = { isKaraokeMode = it },
                            onOpenQueue = { showQueueSheet = true },
                            onCollapse = onCollapse,
                            onOpenEqualizer = onOpenEqualizer,
                            onTogglePlayPause = onTogglePlayPause,
                            onSkipNext = onSkipNext,
                            onSkipPrevious = onSkipPrevious,
                            onSeekTo = onSeekTo,
                            onToggleShuffle = onToggleShuffle,
                            onCycleRepeat = onCycleRepeat,
                            onCyclePlaybackSpeed = onCyclePlaybackSpeed,
                            onToggleLike = onToggleLike,
                            onDownloadTrack = onDownloadTrack,
                            onExportTrack = triggerExportTrack,
                            onRetryPlayback = onRetryPlayback,
                            onRefreshLyrics = onRefreshLyrics,
                            onOpenArtist = onOpenArtist
                        )
                    }
                }
            }
        }

        // Bottom-left corner Customization button
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .navigationBarsPadding()
                .padding(start = 10.dp, bottom = 4.dp)
                .clip(RoundedCornerShape(100.dp))
                .background(Color(0xFF151822).copy(alpha = 0.72f))
                .border(0.8.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(100.dp))
                .clickable { isCustomizing = !isCustomizing }
                .padding(horizontal = 10.dp, vertical = 6.dp)
                .testTag("full_player_customize_btn")
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Edit,
                    contentDescription = "Кастомизация",
                    tint = Color.White.copy(alpha = 0.85f),
                    modifier = Modifier.size(13.dp)
                )
                Text(
                    text = "Кастомизация",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.85f)
                )
            }
        }

        AnimatedVisibility(
            visible = isCustomizing,
            enter = fadeIn(tween(180)),
            exit = fadeOut(tween(140))
        ) {
            PlayerCustomizationOverlay(
                hiddenElements = hiddenPlayerElements,
                onUpdate = onUpdateHiddenPlayerElements,
                onDismiss = { isCustomizing = false }
            )
        }
    }

    if (showQueueSheet) {
        QueueBottomSheet(
            playback = playback,
            onDismiss = { showQueueSheet = false },
            onJumpToQueueIndex = onJumpToQueueIndex,
            onRemoveFromQueue = onRemoveFromQueue
        )
    }
}

/**
 * Default flagship fullscreen player matching the user's reference design:
 * Edge-to-edge full-bleed top artwork fading cleanly into pure black, floating frosted collapse pill,
 * bold title + muted artist + dark glass rounded-square heart, interactive waveform seekbar,
 * bold centered transport controls, and 4-icon bottom utility row (1x Speed, Queue, Equalizer, Lyrics 66).
 */
@Composable
private fun ImmersiveWaveformPlayerLayout(
    track: Track,
    playback: PlaybackUiState,
    positionMsFlow: StateFlow<Long>,
    showLyrics: Boolean,
    showVideoCanvas: Boolean,
    isKaraokeMode: Boolean,
    showAutoClipHint: Boolean,
    isEqualizerEnabled: Boolean,
    hiddenPlayerElements: Set<String> = emptySet(),
    downloadState: DownloadTaskState?,
    isExporting: Boolean = false,
    onToggleLyrics: () -> Unit,
    onSetShowLyrics: (Boolean) -> Unit,
    onToggleKaraoke: (Boolean) -> Unit,
    onOpenQueue: () -> Unit,
    onCollapse: () -> Unit,
    onOpenEqualizer: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onCyclePlaybackSpeed: () -> Unit,
    onToggleLike: () -> Unit,
    onDownloadTrack: (Track) -> Unit,
    onExportTrack: (Track) -> Unit,
    onRetryPlayback: () -> Unit,
    onRefreshLyrics: () -> Unit,
    onOpenArtist: (String) -> Unit
) {
    val context = LocalContext.current
    val reducedMotion = LocalReducedMotion.current
    val ecoMode = LocalEcoMode.current
    val useCoverColor = LocalUseCoverColorEverywhere.current
    val ambientColor = LocalAmbientColor.current
    val artworkPalette = LocalArtworkPalette.current
    val baseObsidian = Color(0xFF090A0E)
    val coverTintTop = artworkPalette.surfaceTint
    val coverGlowMid = artworkPalette.secondaryGlow
    val gradientStrength = if (useCoverColor) 0.92f else 0.62f
    val m3Decel = remember { CubicBezierEasing(0.05f, 0.7f, 0.1f, 1.0f) }
    val m3Accel = remember { CubicBezierEasing(0.3f, 0.0f, 0.8f, 0.15f) }
    val screenHeightDp = LocalConfiguration.current.screenHeightDp.dp

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(baseObsidian)
    ) {
        if (!ecoMode) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .drawWithCache {
                        val w = size.width
                        val h = size.height
                        val vBrush = Brush.verticalGradient(
                            colorStops = arrayOf(
                                0.0f to coverTintTop.copy(alpha = 0.75f * gradientStrength),
                                0.45f to coverGlowMid.copy(alpha = 0.44f * gradientStrength),
                                0.85f to baseObsidian,
                                1.0f to baseObsidian
                            )
                        )
                        val rRadius = (w.coerceAtLeast(h) * 0.72f).coerceAtLeast(1f)
                        val rCenter = Offset(w * 0.5f, h * 0.36f)
                        val rBrush = Brush.radialGradient(
                            colors = listOf(
                                ambientColor.copy(alpha = 0.34f * gradientStrength),
                                coverGlowMid.copy(alpha = 0.14f * gradientStrength),
                                Color.Transparent
                            ),
                            center = rCenter,
                            radius = rRadius
                        )
                        onDrawBehind {
                            drawRect(brush = vBrush)
                            drawCircle(brush = rBrush, center = rCenter, radius = rRadius)
                        }
                    }
            )
        }
        val artworkHeight = (screenHeightDp * 0.59f).coerceIn(260.dp, 540.dp)
        val artworkAlpha by animateFloatAsState(
            targetValue = if (showLyrics) 0.30f else 1f,
            animationSpec = tween(durationMillis = if (reducedMotion) 120 else 280),
            label = "immersiveArtworkAlpha"
        )

        // 1. Edge-to-edge full-bleed artwork (or muted Video Canvas) fading smoothly into the cover gradient
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(artworkHeight)
                .align(Alignment.TopCenter)
                .graphicsLayer { alpha = artworkAlpha }
        ) {
            if (showVideoCanvas) {
                VideoCanvasBackground(
                    videoUrl = playback.videoCanvasUrl!!,
                    userAgent = playback.videoCanvasUserAgent,
                    isAudioPlaying = playback.isPlaying,
                    initialPositionMs = positionMsFlow.value
                )
            } else {
                val hdCover = remember(track.coverUrl) { upgradeArtworkUrl(track.coverUrl) }
                val request = remember(hdCover) {
                    ImageRequest.Builder(context)
                        .data(hdCover)
                        .crossfade(if (reducedMotion) 0 else 280)
                        .build()
                }
                AsyncImage(
                    model = request,
                    contentDescription = stringResource(R.string.cd_cover),
                    placeholder = painterResource(id = R.drawable.img_album_placeholder_1797079171921),
                    error = painterResource(id = R.drawable.img_album_placeholder_1797079171921),
                    fallback = painterResource(id = R.drawable.img_album_placeholder_1797079171921),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }

            // Smooth vertical vignette melting artwork into the ambient backdrop gradient
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colorStops = arrayOf(
                                0.0f to baseObsidian.copy(alpha = 0.22f),
                                0.24f to Color.Transparent,
                                0.62f to baseObsidian.copy(alpha = if (showLyrics) 0.38f else 0.20f),
                                0.88f to baseObsidian.copy(alpha = 0.72f),
                                1.0f to Color.Transparent
                            )
                        )
                    )
            )
        }

        // Tinted atmospheric readability veil when Lyrics mode is open (preserves cover gradient!)
        AnimatedVisibility(
            visible = showLyrics,
            enter = fadeIn(tween(240)),
            exit = fadeOut(tween(180))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colorStops = arrayOf(
                                0.0f to coverTintTop.copy(alpha = 0.42f),
                                0.48f to coverGlowMid.copy(alpha = 0.30f),
                                1.0f to baseObsidian.copy(alpha = 0.72f)
                            )
                        )
                    )
            )
        }

        // 2. Main vertical foreground layout
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 22.dp)
        ) {
            // Top bar: floating circular frosted chevron down on left + discreet download icon on right
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp)
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF1C1E22).copy(alpha = 0.72f))
                        .border(0.8.dp, Color.White.copy(alpha = 0.14f), CircleShape)
                        .clickable(onClick = {
                            if (showLyrics) onSetShowLyrics(false) else onCollapse()
                        })
                        .testTag("full_player_collapse")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.KeyboardArrowDown,
                        contentDescription = "Свернуть плеер",
                        tint = Color.White,
                        modifier = Modifier.size(26.dp)
                    )
                }

                Spacer(modifier = Modifier.weight(1f))

                if (playback.isResolvingStream) {
                    Text(
                        text = "Подбираем поток…",
                        style = MonoTimeStyle,
                        color = Color.White.copy(alpha = 0.85f),
                        modifier = Modifier
                            .clip(RoundedCornerShape(100.dp))
                            .background(Color.Black.copy(alpha = 0.56f))
                            .border(0.8.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(100.dp))
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }

                Spacer(modifier = Modifier.weight(1f))

                // Discreet circular frosted download button (matches collapse button geometry)
                if (!hiddenPlayerElements.contains("download")) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(Color(0xFF1C1E22).copy(alpha = 0.62f))
                            .border(0.8.dp, Color.White.copy(alpha = 0.12f), CircleShape)
                            .clickable(enabled = !track.isDownloaded && downloadState?.isDownloading != true) {
                                onDownloadTrack(track)
                            }
                            .testTag("full_player_download")
                    ) {
                        when {
                            downloadState?.isDownloading == true -> {
                                CircularProgressIndicator(
                                    progress = { downloadState.progress },
                                    modifier = Modifier.size(20.dp),
                                    strokeWidth = 2.dp,
                                    color = Color.White
                                )
                            }
                            track.isDownloaded -> {
                                Icon(
                                    imageVector = Icons.Rounded.CheckCircle,
                                    contentDescription = "В офлайн-кэше",
                                    tint = SuccessGreen,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            else -> {
                                Icon(
                                    imageVector = Icons.Rounded.Download,
                                    contentDescription = stringResource(R.string.cd_download),
                                    tint = Color.White.copy(alpha = 0.85f),
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }
            }

            // Middle space: either lets the full-bleed artwork shine OR shows synced lyrics with M3 glide
            AnimatedContent(
                targetState = showLyrics,
                transitionSpec = {
                    if (reducedMotion) {
                        fadeIn(tween(160)) togetherWith fadeOut(tween(120))
                    } else if (targetState) {
                        (slideInHorizontally(
                            initialOffsetX = { -(it * 0.14f).toInt() },
                            animationSpec = tween(300, easing = m3Decel)
                        ) + fadeIn(tween(240, easing = m3Decel))) togetherWith
                            (slideOutHorizontally(
                                targetOffsetX = { (it * 0.10f).toInt() },
                                animationSpec = tween(200, easing = m3Accel)
                            ) + fadeOut(tween(170, easing = m3Accel)))
                    } else {
                        (slideInHorizontally(
                            initialOffsetX = { (it * 0.14f).toInt() },
                            animationSpec = tween(300, easing = m3Decel)
                        ) + fadeIn(tween(240, easing = m3Decel))) togetherWith
                            (slideOutHorizontally(
                                targetOffsetX = { -(it * 0.10f).toInt() },
                                animationSpec = tween(200, easing = m3Accel)
                            ) + fadeOut(tween(170, easing = m3Accel)))
                    }
                },
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .horizontalLyricsSwipe(showLyrics, onSetShowLyrics),
                label = "immersiveLyricsOrArtwork"
            ) { lyricsVisible ->
                if (lyricsVisible) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(top = 12.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(Color.White.copy(alpha = 0.08f))
                                .border(0.8.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(16.dp))
                                .clickable { onSetShowLyrics(false) }
                                .padding(horizontal = 10.dp, vertical = 8.dp)
                        ) {
                            TrackCoverImage(
                                coverUrl = track.coverUrl,
                                contentDescription = track.title,
                                cornerRadius = 10.dp,
                                modifier = Modifier.size(42.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = track.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = track.artist,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.9f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.clickable { onOpenArtist(track.artist) }
                                )
                            }
                            Text(
                                text = if (playback.lyrics?.hasSynced == true) "SYNC" else "TEXT",
                                style = MonoTimeStyle,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f))
                                    .padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        SyncedLyricsView(
                            lyrics = playback.lyrics,
                            durationMs = playback.durationMs,
                            isLoading = playback.isLyricsLoading,
                            error = playback.lyricsError,
                            positionMsFlow = positionMsFlow,
                            isKaraokeMode = isKaraokeMode,
                            showKaraokeToggle = !hiddenPlayerElements.contains("karaoke"),
                            onToggleKaraoke = onToggleKaraoke,
                            onSeekTo = { targetMs ->
                                onSeekTo(targetMs)
                                if (!playback.isPlaying && !playback.isResolvingStream) {
                                    onTogglePlayPause()
                                }
                            },
                            onRefresh = onRefreshLyrics
                        )
                    }
                } else {
                    // Open transparent area letting the full-bleed artwork or auto-clip + live lyric pill shine
                    Box(modifier = Modifier.fillMaxSize()) {
                        if (showAutoClipHint) {
                            AutoClipFloatingLyricOverlay(
                                lyrics = playback.lyrics,
                                durationMs = playback.durationMs,
                                positionMsFlow = positionMsFlow,
                                onOpenLyrics = { onSetShowLyrics(true) },
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .padding(bottom = 14.dp)
                            )
                        }
                    }
                }
            }

            // Playback error recovery banner if needed
            if (playback.playbackError != null) {
                ErrorBanner(
                    errorText = playback.playbackError,
                    onRetry = onRetryPlayback
                )
                Spacer(modifier = Modifier.height(10.dp))
            }

            // 3. Title + Artist (left) and rounded-square dark frosted Heart button (right)
            AnimatedVisibility(
                visible = !showLyrics,
                enter = fadeIn(tween(220)) + expandVertically(),
                exit = fadeOut(tween(150)) + shrinkVertically()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 18.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = track.title,
                            style = MaterialTheme.typography.headlineMedium.copy(
                                fontSize = 26.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = (-0.4).sp
                            ),
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "${track.artist} ›",
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Normal
                            ),
                            color = Color.White.copy(alpha = 0.68f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { onOpenArtist(track.artist) }
                                .padding(vertical = 2.dp)
                        )
                    }
                    if (!hiddenPlayerElements.contains("like")) {
                        Spacer(modifier = Modifier.width(12.dp))
                        // Rounded-square dark frosted glass Heart button (matching user screenshot)
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(54.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(Color(0xFF1A1C20).copy(alpha = 0.88f))
                                .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(16.dp))
                                .clickable(onClick = onToggleLike)
                                .testTag("full_player_like")
                        ) {
                            Icon(
                                imageVector = if (track.isLiked) Icons.Rounded.Favorite else Icons.Outlined.FavoriteBorder,
                                contentDescription = stringResource(R.string.cd_like),
                                tint = if (track.isLiked) LikedCoral else Color.White,
                                modifier = Modifier.size(25.dp)
                            )
                        }
                    }
                }
            }

            // 4. Interactive Waveform Seekbar + Monospace timestamps
            WaveformSeekBar(
                trackId = track.id,
                positionMsFlow = positionMsFlow,
                durationMs = playback.durationMs,
                onSeekTo = onSeekTo,
                playedColor = if (useCoverColor) MaterialTheme.colorScheme.primary else Color.White,
                unplayedColor = Color.White.copy(alpha = 0.25f),
                barCount = 56,
                waveformHeight = 46.dp
            )

            Spacer(modifier = Modifier.height(22.dp))

            // 5. Bold centered Transport Row (Shuffle · FastRewind · Bold Play/Pause · FastForward · Repeat)
            Row(
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp)
            ) {
                if (!hiddenPlayerElements.contains("shuffle")) {
                    IconButton(
                        onClick = onToggleShuffle,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("full_player_shuffle")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Shuffle,
                            contentDescription = stringResource(R.string.cd_shuffle),
                            tint = if (playback.isShuffleEnabled) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.82f),
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }

                IconButton(
                    onClick = onSkipPrevious,
                    modifier = Modifier
                        .size(54.dp)
                        .testTag("full_player_prev")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.FastRewind,
                        contentDescription = stringResource(R.string.cd_previous),
                        tint = Color.White,
                        modifier = Modifier.size(38.dp)
                    )
                }

                // Pure white bold Play / Pause icon (no heavy background disc — clean editorial silhouette)
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(64.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onTogglePlayPause)
                        .testTag("full_player_play_pause")
                ) {
                    when {
                        playback.isResolvingStream || playback.isBuffering -> {
                            CircularProgressIndicator(
                                color = Color.White,
                                strokeWidth = 3.dp,
                                modifier = Modifier.size(34.dp)
                            )
                        }
                        playback.isPlaying -> {
                            Icon(
                                imageVector = Icons.Rounded.Pause,
                                contentDescription = stringResource(R.string.cd_pause),
                                tint = Color.White,
                                modifier = Modifier.size(46.dp)
                            )
                        }
                        else -> {
                            Icon(
                                imageVector = Icons.Rounded.PlayArrow,
                                contentDescription = stringResource(R.string.cd_play),
                                tint = Color.White,
                                modifier = Modifier.size(50.dp)
                            )
                        }
                    }
                }

                IconButton(
                    onClick = onSkipNext,
                    modifier = Modifier
                        .size(54.dp)
                        .testTag("full_player_next")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.FastForward,
                        contentDescription = stringResource(R.string.cd_next),
                        tint = Color.White,
                        modifier = Modifier.size(38.dp)
                    )
                }

                if (!hiddenPlayerElements.contains("repeat")) {
                    IconButton(
                        onClick = onCycleRepeat,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("full_player_repeat")
                    ) {
                        val repeatIcon = if (playback.repeatMode == RepeatModeState.ONE) {
                            Icons.Rounded.RepeatOne
                        } else {
                            Icons.Rounded.Repeat
                        }
                        Icon(
                            imageVector = repeatIcon,
                            contentDescription = stringResource(R.string.cd_repeat),
                            tint = if (playback.repeatMode != RepeatModeState.OFF) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.82f),
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(22.dp))

            // 6. Bottom 4-action utility bar: Speed (1x) · Queue · Equalizer · Lyrics (66)
            Row(
                horizontalArrangement = Arrangement.SpaceAround,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 44.dp)
            ) {
                if (!hiddenPlayerElements.contains("speed")) {
                    val speedText = formatSpeedLabel(playback.playbackSpeed)
                    val isSpeedCustom = abs(playback.playbackSpeed - 1.0f) > 0.05f
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(48.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable(onClick = onCyclePlaybackSpeed)
                            .testTag("full_player_speed")
                    ) {
                        Text(
                            text = speedText,
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 16.sp
                            ),
                            color = if (isSpeedCustom) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.85f)
                        )
                    }
                }

                if (!hiddenPlayerElements.contains("queue")) {
                    IconButton(
                        onClick = onOpenQueue,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("full_player_queue_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.QueueMusic,
                            contentDescription = stringResource(R.string.cd_queue),
                            tint = Color.White.copy(alpha = 0.85f),
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }

                if (!hiddenPlayerElements.contains("equalizer")) {
                    IconButton(
                        onClick = onOpenEqualizer,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("full_player_equalizer")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Tune,
                            contentDescription = "Эквалайзер",
                            tint = if (isEqualizerEnabled) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.85f),
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }

                if (!hiddenPlayerElements.contains("export-mp3")) {
                    IconButton(
                        onClick = { onExportTrack(track) },
                        enabled = !isExporting,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("full_player_export")
                    ) {
                        if (isExporting) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.primary
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.SaveAlt,
                                contentDescription = "Скачать MP3 и обложку в папку",
                                tint = Color.White.copy(alpha = 0.85f),
                                modifier = Modifier.size(23.dp)
                            )
                        }
                    }
                }

                if (!hiddenPlayerElements.contains("lyrics-toggle")) {
                    IconButton(
                        onClick = onToggleLyrics,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("player_tab_lyrics")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.FormatQuote,
                            contentDescription = stringResource(R.string.lyrics_tab),
                            tint = if (showLyrics) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.85f),
                            modifier = Modifier.size(26.dp)
                        )
                    }
                }
            }
        }
    }
}

/**
 * Alternative Liquid Glass & Classic styles selectable in Settings.
 */
@Composable
private fun ClassicOrGlassPlayerLayout(
    track: Track,
    playback: PlaybackUiState,
    positionMsFlow: StateFlow<Long>,
    themePreset: ThemePreset,
    isLiquidGlassStyle: Boolean,
    isVinylStyle: Boolean = false,
    showLyrics: Boolean,
    showVideoCanvas: Boolean,
    isKaraokeMode: Boolean,
    showAutoClipHint: Boolean,
    isEqualizerEnabled: Boolean,
    hiddenPlayerElements: Set<String> = emptySet(),
    downloadState: DownloadTaskState?,
    isExporting: Boolean = false,
    onSetShowLyrics: (Boolean) -> Unit,
    onToggleKaraoke: (Boolean) -> Unit,
    onOpenQueue: () -> Unit,
    onCollapse: () -> Unit,
    onOpenEqualizer: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onCyclePlaybackSpeed: () -> Unit,
    onToggleLike: () -> Unit,
    onDownloadTrack: (Track) -> Unit,
    onExportTrack: (Track) -> Unit,
    onRetryPlayback: () -> Unit,
    onRefreshLyrics: () -> Unit,
    onOpenArtist: (String) -> Unit
) {
    val ambientColor = LocalAmbientColor.current
    val artworkPalette = LocalArtworkPalette.current
    val reducedMotion = LocalReducedMotion.current
    val ecoMode = LocalEcoMode.current
    val useCoverColor = LocalUseCoverColorEverywhere.current
    val bgBase = MaterialTheme.colorScheme.background

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(bgBase)
    ) {
        if (!ecoMode) {
            val strongAmbient = useCoverColor || themePreset == ThemePreset.DYNAMIC_AMBER || isLiquidGlassStyle || isVinylStyle
            val gradScale = if (strongAmbient) 1.0f else 0.72f
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                drawRect(
                    brush = Brush.verticalGradient(
                        colorStops = arrayOf(
                            0.0f to artworkPalette.surfaceTint.copy(alpha = (if (isLiquidGlassStyle) 0.82f else 0.72f) * gradScale),
                            0.45f to artworkPalette.secondaryGlow.copy(alpha = 0.42f * gradScale),
                            0.84f to bgBase.copy(alpha = 0.94f),
                            1.0f to bgBase
                        )
                    )
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            ambientColor.copy(alpha = (if (isLiquidGlassStyle) 0.48f else 0.38f) * gradScale),
                            ambientColor.copy(alpha = 0.14f * gradScale),
                            Color.Transparent
                        ),
                        center = Offset(w * 0.52f, h * 0.30f),
                        radius = (w.coerceAtLeast(h) * 0.68f).coerceAtLeast(1f)
                    ),
                    center = Offset(w * 0.52f, h * 0.30f),
                    radius = (w.coerceAtLeast(h) * 0.68f).coerceAtLeast(1f)
                )
            }
        }

        if (showVideoCanvas) {
            var isVideoCanvasReady by remember(playback.videoCanvasUrl) { mutableStateOf(false) }
            VideoCanvasBackground(
                videoUrl = playback.videoCanvasUrl!!,
                userAgent = playback.videoCanvasUserAgent,
                isAudioPlaying = playback.isPlaying,
                initialPositionMs = positionMsFlow.value,
                onFrameReadyChanged = { isVideoCanvasReady = it }
            )
            if (isVideoCanvasReady) {
                val veilTop = artworkPalette.surfaceTint.copy(alpha = if (showLyrics) 0.42f else 0.30f)
                val veilMid = bgBase.copy(alpha = if (showLyrics) 0.46f else 0.34f)
                val veilBottom = bgBase.copy(alpha = if (showLyrics) 0.76f else 0.72f)
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(veilTop, veilMid, veilBottom)
                            )
                        )
                )
            }
        }

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
        ) {
            // Top bar
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp)
            ) {
                IconButton(
                    onClick = onCollapse,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("full_player_collapse")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.KeyboardArrowDown,
                        contentDescription = "Свернуть плеер",
                        tint = TextPrimary,
                        modifier = Modifier.size(28.dp)
                    )
                }

                Spacer(modifier = Modifier.weight(1f))

                if (!hiddenPlayerElements.contains("lyrics-toggle")) {
                    Row(
                        modifier = Modifier
                            .qwstursGlassSurface(RoundedCornerShape(100.dp), elevated = true)
                            .padding(3.dp)
                    ) {
                        SegmentTabButton(
                            label = "Плеер",
                            selected = !showLyrics,
                            onClick = { onSetShowLyrics(false) },
                            testTag = "player_tab_cover"
                        )
                        SegmentTabButton(
                            label = stringResource(R.string.lyrics_tab),
                            selected = showLyrics,
                            onClick = { onSetShowLyrics(true) },
                            testTag = "player_tab_lyrics"
                        )
                    }
                }

                Spacer(modifier = Modifier.weight(1f))

                if (!hiddenPlayerElements.contains("queue")) {
                    IconButton(
                        onClick = onOpenQueue,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("full_player_queue_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.QueueMusic,
                            contentDescription = stringResource(R.string.cd_queue),
                            tint = TextPrimary,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
            }

            // Stream source subtle pill + speed pill
            if (!hiddenPlayerElements.contains("source-badge") || !hiddenPlayerElements.contains("speed")) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (!hiddenPlayerElements.contains("source-badge")) {
                        Text(
                            text = if (playback.isResolvingStream) {
                                "Подбираем лучший аудиопоток…"
                            } else {
                                playback.streamSource.label + if (showVideoCanvas) " · Video Canvas" else ""
                            },
                            style = MonoTimeStyle,
                            color = TextSecondary,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(Color.White.copy(alpha = 0.07f))
                                .padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                    if (!hiddenPlayerElements.contains("speed")) {
                        Text(
                            text = formatSpeedLabel(playback.playbackSpeed),
                            style = MonoTimeStyle,
                            color = if (abs(playback.playbackSpeed - 1f) > 0.05f) MaterialTheme.colorScheme.primary else TextSecondary,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(Color.White.copy(alpha = 0.07f))
                                .clickable(onClick = onCyclePlaybackSpeed)
                                .padding(horizontal = 10.dp, vertical = 4.dp)
                                .testTag("full_player_speed")
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            val m3Decel = remember { CubicBezierEasing(0.05f, 0.7f, 0.1f, 1.0f) }
            val m3Accel = remember { CubicBezierEasing(0.3f, 0.0f, 0.8f, 0.15f) }

            AnimatedContent(
                targetState = showLyrics,
                transitionSpec = {
                    if (reducedMotion) {
                        fadeIn(tween(180)) togetherWith fadeOut(tween(140))
                    } else if (targetState) {
                        (slideInHorizontally(initialOffsetX = { -(it * 0.14f).toInt() }, animationSpec = tween(300, easing = m3Decel)) +
                            fadeIn(tween(240, easing = m3Decel))) togetherWith
                            (slideOutHorizontally(targetOffsetX = { (it * 0.10f).toInt() }, animationSpec = tween(200, easing = m3Accel)) +
                                fadeOut(tween(170, easing = m3Accel)))
                    } else {
                        (slideInHorizontally(initialOffsetX = { (it * 0.14f).toInt() }, animationSpec = tween(300, easing = m3Decel)) +
                            fadeIn(tween(240, easing = m3Decel))) togetherWith
                            (slideOutHorizontally(targetOffsetX = { -(it * 0.10f).toInt() }, animationSpec = tween(200, easing = m3Accel)) +
                                fadeOut(tween(170, easing = m3Accel)))
                    }
                },
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .widthIn(max = 520.dp)
                    .horizontalLyricsSwipe(showLyrics, onSetShowLyrics),
                label = "classicPlayerOrLyrics"
            ) { lyricsVisible ->
                if (lyricsVisible) {
                    SyncedLyricsView(
                        lyrics = playback.lyrics,
                        durationMs = playback.durationMs,
                        isLoading = playback.isLyricsLoading,
                        error = playback.lyricsError,
                        positionMsFlow = positionMsFlow,
                        isKaraokeMode = isKaraokeMode,
                        showKaraokeToggle = !hiddenPlayerElements.contains("karaoke"),
                        onToggleKaraoke = onToggleKaraoke,
                        onSeekTo = { targetMs ->
                            onSeekTo(targetMs)
                            if (!playback.isPlaying && !playback.isResolvingStream) {
                                onTogglePlayPause()
                            }
                        },
                        onRefresh = onRefreshLyrics
                    )
                } else {
                    Box(modifier = Modifier.fillMaxSize()) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                        modifier = Modifier.fillMaxSize()
                    ) {
                        val coverScale by animateFloatAsState(
                            targetValue = if (playback.isPlaying || reducedMotion) 1f else 0.93f,
                            animationSpec = spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMediumLow),
                            label = "coverScale"
                        )
                        if (isVinylStyle) {
                            val appInForeground = LocalAppInForeground.current
                            val shouldSpin = playback.isPlaying && !reducedMotion && !ecoMode && appInForeground
                            val discAngle = if (shouldSpin) {
                                val infiniteTransition = rememberInfiniteTransition(label = "vinylSpin")
                                val angle by infiniteTransition.animateFloat(
                                    initialValue = 0f,
                                    targetValue = 360f,
                                    animationSpec = infiniteRepeatable(
                                        animation = tween(durationMillis = 12000, easing = LinearEasing),
                                        repeatMode = RepeatMode.Restart
                                    ),
                                    label = "vinylAngle"
                                )
                                angle
                            } else {
                                0f
                            }
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .fillMaxWidth(0.84f)
                                    .aspectRatio(1f)
                                    .graphicsLayer {
                                        scaleX = coverScale
                                        scaleY = coverScale
                                        rotationZ = discAngle
                                    }
                                    .testTag("full_player_vinyl_disc")
                            ) {
                                Canvas(modifier = Modifier.fillMaxSize()) {
                                    val radius = size.minDimension / 2f
                                    drawCircle(
                                        brush = Brush.radialGradient(
                                            colors = listOf(
                                                Color(0xFF1E2026),
                                                Color(0xFF0E0F12),
                                                Color(0xFF070709)
                                            )
                                        ),
                                        radius = radius
                                    )
                                    listOf(0.94f, 0.87f, 0.80f, 0.73f, 0.66f, 0.59f).forEachIndexed { idx, factor ->
                                        drawCircle(
                                            color = Color.White.copy(alpha = if (idx % 2 == 0) 0.08f else 0.04f),
                                            radius = radius * factor,
                                            style = Stroke(width = 1.2.dp.toPx())
                                        )
                                    }
                                    drawCircle(
                                        color = ambientColor.copy(alpha = 0.25f),
                                        radius = radius * 0.99f,
                                        style = Stroke(width = 2.dp.toPx())
                                    )
                                }
                                TrackCoverImage(
                                    coverUrl = track.coverUrl,
                                    contentDescription = stringResource(R.string.cd_cover),
                                    cornerRadius = 999.dp,
                                    modifier = Modifier
                                        .fillMaxSize(0.56f)
                                        .clip(CircleShape)
                                        .border(2.dp, Color.White.copy(alpha = 0.16f), CircleShape)
                                )
                                Box(
                                    modifier = Modifier
                                        .size(20.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.background)
                                        .border(1.5.dp, Color.White.copy(alpha = 0.28f), CircleShape)
                                )
                            }
                        } else {
                            val coverFrameMod = if (isLiquidGlassStyle) {
                                Modifier
                                    .qwstursGlassSurface(RoundedCornerShape(28.dp), elevated = true, accentTint = ambientColor)
                                    .padding(10.dp)
                            } else {
                                Modifier
                            }
                            Box(modifier = coverFrameMod) {
                                TrackCoverImage(
                                    coverUrl = track.coverUrl,
                                    contentDescription = stringResource(R.string.cd_cover),
                                    cornerRadius = 22.dp,
                                    modifier = Modifier
                                        .fillMaxWidth(0.84f)
                                        .aspectRatio(1f)
                                        .graphicsLayer {
                                            scaleX = coverScale
                                            scaleY = coverScale
                                        }
                                )
                            }
                        }
                    }
                    if (showAutoClipHint) {
                        AutoClipFloatingLyricOverlay(
                            lyrics = playback.lyrics,
                            durationMs = playback.durationMs,
                            positionMsFlow = positionMsFlow,
                            onOpenLyrics = { onSetShowLyrics(true) },
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = 10.dp)
                        )
                    }
                    }
                }
            }

            if (playback.playbackError != null) {
                ErrorBanner(errorText = playback.playbackError, onRetry = onRetryPlayback)
                Spacer(modifier = Modifier.height(8.dp))
            }

            val controlsContainerMod = if (isLiquidGlassStyle) {
                Modifier
                    .fillMaxWidth()
                    .widthIn(max = 520.dp)
                    .qwstursGlassSurface(RoundedCornerShape(26.dp), elevated = true, accentTint = ambientColor)
                    .padding(horizontal = 16.dp, vertical = 14.dp)
            } else {
                Modifier
                    .fillMaxWidth()
                    .widthIn(max = 520.dp)
            }

            Column(modifier = controlsContainerMod) {
                AnimatedVisibility(visible = !showLyrics) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 10.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = track.title,
                                style = MaterialTheme.typography.headlineSmall,
                                color = TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = "${track.artist} ›",
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.9f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable { onOpenArtist(track.artist) }
                            )
                        }
                        if (!hiddenPlayerElements.contains("equalizer")) {
                            IconButton(
                                onClick = onOpenEqualizer,
                                modifier = Modifier
                                    .size(44.dp)
                                    .testTag("full_player_equalizer")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Tune,
                                    contentDescription = "Эквалайзер",
                                    tint = if (isEqualizerEnabled) MaterialTheme.colorScheme.primary else TextSecondary,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        }
                        if (!hiddenPlayerElements.contains("download")) {
                            IconButton(
                                onClick = { onDownloadTrack(track) },
                                enabled = !track.isDownloaded && downloadState?.isDownloading != true,
                                modifier = Modifier
                                    .size(44.dp)
                                    .testTag("full_player_download")
                            ) {
                                when {
                                    downloadState?.isDownloading == true -> CircularProgressIndicator(
                                        progress = { downloadState.progress },
                                        modifier = Modifier.size(22.dp),
                                        strokeWidth = 2.dp,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    track.isDownloaded -> Icon(
                                        imageVector = Icons.Rounded.CheckCircle,
                                        contentDescription = "В офлайн-кэше",
                                        tint = SuccessGreen,
                                        modifier = Modifier.size(22.dp)
                                    )
                                    else -> Icon(
                                        imageVector = Icons.Rounded.Download,
                                        contentDescription = stringResource(R.string.cd_download),
                                        tint = TextSecondary,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                            }
                        }
                        if (!hiddenPlayerElements.contains("export-mp3")) {
                            IconButton(
                                onClick = { onExportTrack(track) },
                                enabled = !isExporting,
                                modifier = Modifier
                                    .size(44.dp)
                                    .testTag("full_player_export")
                            ) {
                                if (isExporting) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(20.dp),
                                        strokeWidth = 2.dp,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Rounded.SaveAlt,
                                        contentDescription = "Скачать MP3 и обложку в папку",
                                        tint = TextSecondary,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                            }
                        }
                        if (!hiddenPlayerElements.contains("like")) {
                            IconButton(
                                onClick = onToggleLike,
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("full_player_like")
                            ) {
                                Icon(
                                    imageVector = if (track.isLiked) Icons.Rounded.Favorite else Icons.Outlined.FavoriteBorder,
                                    contentDescription = stringResource(R.string.cd_like),
                                    tint = if (track.isLiked) LikedCoral else TextPrimary,
                                    modifier = Modifier.size(26.dp)
                                )
                            }
                        }
                    }
                }

                if (isLiquidGlassStyle) {
                    WaveformSeekBar(
                        trackId = track.id,
                        positionMsFlow = positionMsFlow,
                        durationMs = playback.durationMs,
                        onSeekTo = onSeekTo,
                        playedColor = MaterialTheme.colorScheme.primary,
                        unplayedColor = Color.White.copy(alpha = 0.20f),
                        barCount = 48,
                        waveformHeight = 38.dp
                    )
                } else {
                    PlaybackTimelineSection(
                        trackId = track.id,
                        positionMsFlow = positionMsFlow,
                        durationMs = playback.durationMs,
                        onSeekTo = onSeekTo
                    )
                }

                Spacer(modifier = Modifier.height(14.dp))

                Row(
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = if (isLiquidGlassStyle) 34.dp else 44.dp)
                ) {
                    if (!hiddenPlayerElements.contains("shuffle")) {
                        IconButton(
                            onClick = onToggleShuffle,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("full_player_shuffle")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Shuffle,
                                contentDescription = stringResource(R.string.cd_shuffle),
                                tint = if (playback.isShuffleEnabled) MaterialTheme.colorScheme.primary else TextSecondary,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                    IconButton(
                        onClick = onSkipPrevious,
                        modifier = Modifier
                            .size(54.dp)
                            .testTag("full_player_prev")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SkipPrevious,
                            contentDescription = stringResource(R.string.cd_previous),
                            tint = TextPrimary,
                            modifier = Modifier.size(34.dp)
                        )
                    }
                    OpticalPlayButton(
                        isPlaying = playback.isPlaying,
                        isLoading = playback.isResolvingStream || playback.isBuffering,
                        onClick = onTogglePlayPause,
                        buttonSize = 68.dp,
                        iconSize = 36.dp,
                        modifier = Modifier.testTag("full_player_play_pause")
                    )
                    IconButton(
                        onClick = onSkipNext,
                        modifier = Modifier
                            .size(54.dp)
                            .testTag("full_player_next")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SkipNext,
                            contentDescription = stringResource(R.string.cd_next),
                            tint = TextPrimary,
                            modifier = Modifier.size(34.dp)
                        )
                    }
                    if (!hiddenPlayerElements.contains("repeat")) {
                        IconButton(
                            onClick = onCycleRepeat,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("full_player_repeat")
                        ) {
                            val repeatIcon = if (playback.repeatMode == RepeatModeState.ONE) {
                                Icons.Rounded.RepeatOne
                            } else {
                                Icons.Rounded.Repeat
                            }
                            Icon(
                                imageVector = repeatIcon,
                                contentDescription = stringResource(R.string.cd_repeat),
                                tint = if (playback.repeatMode != RepeatModeState.OFF) MaterialTheme.colorScheme.primary else TextSecondary,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                }
            }
            if (isLiquidGlassStyle) {
                Spacer(modifier = Modifier.height(10.dp))
            }
        }
    }
}

@Composable
private fun ErrorBanner(errorText: String, onRetry: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = 520.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(ErrorContainerDark)
            .border(1.dp, ErrorRed.copy(alpha = 0.4f), RoundedCornerShape(14.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        Text(
            text = errorText,
            style = MaterialTheme.typography.bodySmall,
            color = ErrorRed,
            modifier = Modifier.weight(1f)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Button(
            onClick = onRetry,
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            modifier = Modifier.testTag("full_player_retry")
        ) {
            Text(stringResource(R.string.retry), style = MaterialTheme.typography.labelMedium)
        }
    }
}

@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun QueueBottomSheet(
    playback: PlaybackUiState,
    onDismiss: () -> Unit,
    onJumpToQueueIndex: (Int) -> Unit,
    onRemoveFromQueue: (Int) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 12.dp)
            ) {
                Text(
                    text = "${stringResource(R.string.queue_title)} (${playback.queue.size})",
                    style = MaterialTheme.typography.titleLarge,
                    color = TextPrimary,
                    modifier = Modifier.weight(1f)
                )
            }

            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(6.dp),
                contentPadding = PaddingValues(bottom = 24.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(380.dp)
            ) {
                itemsIndexed(playback.queue, key = { idx, t -> "q_${idx}_${t.id}" }) { index, item ->
                    val isActive = index == playback.currentIndex
                    val unavailableInfo = playback.unavailableTracks[item.id]
                    val isUnavailable = unavailableInfo != null
                    val rowShape = RoundedCornerShape(12.dp)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(rowShape)
                            .background(
                                when {
                                    isUnavailable -> ErrorRed.copy(alpha = 0.11f)
                                    isActive -> MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                                    else -> Color.Transparent
                                }
                            )
                            .then(
                                if (isUnavailable) Modifier.border(1.dp, ErrorRed.copy(alpha = 0.40f), rowShape)
                                else Modifier
                            )
                            .clickable { onJumpToQueueIndex(index) }
                            .padding(horizontal = 10.dp, vertical = 8.dp)
                    ) {
                        TrackCoverImage(
                            coverUrl = item.coverUrl,
                            contentDescription = item.title,
                            modifier = Modifier.size(42.dp),
                            cornerRadius = 8.dp
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = item.title,
                                style = MaterialTheme.typography.titleSmall,
                                color = when {
                                    isUnavailable -> ErrorRed
                                    isActive -> MaterialTheme.colorScheme.primary
                                    else -> TextPrimary
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = item.artist,
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (unavailableInfo != null) {
                                Spacer(modifier = Modifier.height(3.dp))
                                UnavailableTrackBadge(info = unavailableInfo)
                            }
                        }
                        IconButton(
                            onClick = { onRemoveFromQueue(index) },
                            modifier = Modifier.size(40.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Убрать из очереди",
                                tint = TextMuted,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun formatSpeedLabel(speed: Float): String {
    return when {
        abs(speed - 1.0f) < 0.04f -> "1x"
        abs(speed - 1.5f) < 0.04f -> "1.5x"
        abs(speed - 2.0f) < 0.04f -> "2x"
        else -> String.format(java.util.Locale.US, "%.2gx", speed)
    }
}

@Composable
private fun SegmentTabButton(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    testTag: String
) {
    val bgColor by animateColorAsState(
        targetValue = if (selected) GraphiteSurfaceElevated else Color.Transparent,
        animationSpec = tween(durationMillis = 220),
        label = "segmentBg"
    )
    val textColor by animateColorAsState(
        targetValue = if (selected) TextPrimary else TextSecondary,
        animationSpec = tween(durationMillis = 220),
        label = "segmentText"
    )
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .clip(RoundedCornerShape(100.dp))
            .background(bgColor)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 7.dp)
            .testTag(testTag)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = textColor
        )
    }
}

@Composable
private fun PlaybackTimelineSection(
    trackId: String,
    positionMsFlow: StateFlow<Long>,
    durationMs: Long,
    onSeekTo: (Long) -> Unit
) {
    val positionMs by positionMsFlow.collectAsStateWithLifecycle()
    val duration = durationMs.coerceAtLeast(1L)
    var isDraggingSlider by remember { mutableStateOf(false) }
    var sliderPosition by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(trackId) {
        isDraggingSlider = false
        sliderPosition = 0f
    }

    val displayedFraction = if (isDraggingSlider) {
        sliderPosition
    } else {
        (positionMs.toFloat() / duration.toFloat()).coerceIn(0f, 1f)
    }

    Slider(
        value = displayedFraction,
        onValueChange = {
            isDraggingSlider = true
            sliderPosition = it
        },
        onValueChangeFinished = {
            isDraggingSlider = false
            onSeekTo((sliderPosition * duration).toLong())
        },
        colors = SliderDefaults.colors(
            thumbColor = TextPrimary,
            activeTrackColor = MaterialTheme.colorScheme.primary,
            inactiveTrackColor = Color.White.copy(alpha = 0.16f)
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("full_player_slider")
    )

    Row(
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier.fillMaxWidth()
    ) {
        val displayedPosMs = if (isDraggingSlider) {
            (sliderPosition * duration).toLong()
        } else {
            positionMs
        }
        Text(
            text = formatDuration(displayedPosMs),
            style = MonoTimeStyle,
            color = TextSecondary
        )
        Text(
            text = formatDuration(durationMs),
            style = MonoTimeStyle,
            color = TextSecondary
        )
    }
}

@Composable
private fun SyncedLyricsView(
    lyrics: LyricsData?,
    durationMs: Long,
    isLoading: Boolean,
    error: String?,
    positionMsFlow: StateFlow<Long>,
    isKaraokeMode: Boolean = false,
    showKaraokeToggle: Boolean = true,
    onToggleKaraoke: (Boolean) -> Unit = {},
    onSeekTo: (Long) -> Unit,
    onRefresh: () -> Unit
) {
    when {
        isLoading -> {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(
                        color = MaterialTheme.colorScheme.primary,
                        strokeWidth = 2.5.dp,
                        modifier = Modifier.size(32.dp)
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = "Ищем текст песни…",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary
                    )
                }
            }
        }
        lyrics == null || !lyrics.hasAnyLyrics -> {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(24.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Lyrics,
                        contentDescription = null,
                        tint = TextMuted,
                        modifier = Modifier.size(38.dp)
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = error ?: "Текст для этого трека не найден",
                        style = MaterialTheme.typography.bodyLarge,
                        color = TextSecondary,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                    Button(
                        onClick = onRefresh,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.testTag("lyrics_retry_button")
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Попробовать снова")
                    }
                }
            }
        }
        lyrics.isInstrumental -> {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        imageVector = Icons.Rounded.MusicNote,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(44.dp)
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = "Инструментальная композиция",
                        style = MaterialTheme.typography.titleLarge,
                        color = TextPrimary
                    )
                }
            }
        }
        lyrics.hasSynced -> {
            val lines = lyrics.syncedLines
            var activeIndex by remember(lyrics.trackId, lines) { mutableIntStateOf(-1) }
            var karaokePosMs by remember(lyrics.trackId, lines) { mutableLongStateOf(0L) }
            val listState = rememberLazyListState()
            val reducedMotion = LocalReducedMotion.current

            LaunchedEffect(positionMsFlow, lyrics.trackId, lines, isKaraokeMode) {
                var lastKaraokeEmit = 0L
                positionMsFlow.collect { pos ->
                    val next = lines.indexOfLast { it.timeMs <= pos + 400L }
                    if (next != activeIndex) {
                        activeIndex = next
                    }
                    if (isKaraokeMode && abs(pos - lastKaraokeEmit) >= 65L) {
                        lastKaraokeEmit = pos
                        karaokePosMs = pos
                    }
                }
            }

            LaunchedEffect(activeIndex, lyrics.trackId) {
                if (activeIndex >= 0 && !listState.isScrollInProgress) {
                    if (listState.layoutInfo.viewportSize.height == 0) kotlinx.coroutines.delay(36L)
                    val info = listState.layoutInfo
                    val itemSize = info.visibleItemsInfo
                        .firstOrNull { it.index == activeIndex }?.size
                        ?: 132
                    val centerOffset = if (info.viewportSize.height > 0) {
                        (-((info.viewportStartOffset + info.viewportEndOffset - itemSize) / 2)).coerceAtLeast(0)
                    } else 0
                    if (reducedMotion) {
                        listState.scrollToItem(activeIndex, centerOffset)
                    } else {
                        listState.animateScrollToItem(activeIndex, centerOffset)
                    }
                    if (info.viewportSize.height > 0) {
                        kotlinx.coroutines.delay(48L)
                        val settled = listState.layoutInfo
                        val activeInfo = settled.visibleItemsInfo
                            .firstOrNull { it.index == activeIndex }
                        if (activeInfo != null) {
                            val desiredOffset = ((settled.viewportStartOffset + settled.viewportEndOffset) - activeInfo.size) / 2
                            if (abs(activeInfo.offset - desiredOffset) > 14) {
                                listState.animateScrollToItem(activeIndex, (-desiredOffset).coerceAtLeast(0))
                            }
                        }
                    }
                } else if (activeIndex < 0 && !listState.isScrollInProgress) {
                    listState.scrollToItem(0)
                }
            }

            Column(modifier = Modifier.fillMaxSize()) {
                BoxWithConstraints(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                ) {
                    val centerPad = (maxHeight * 0.50f).coerceAtLeast(36.dp)
                    LazyColumn(
                        state = listState,
                        contentPadding = PaddingValues(vertical = centerPad),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("synced_lyrics_list")
                    ) {
                        itemsIndexed(
                            items = lines,
                            key = { idx, line -> "${idx}_${line.timeMs}" },
                            contentType = { _, _ -> "lyric_row" }
                        ) { index, line ->
                            val isActive = index == activeIndex
                            val nextTimeMs = lines.getOrNull(index + 1)?.timeMs
                                ?: durationMs.takeIf { it > line.timeMs }
                                ?: (line.timeMs + 3500L)
                            LyricsTimecodedLineRow(
                                text = line.text,
                                words = line.words,
                                lineStartMs = line.timeMs,
                                lineEndMs = nextTimeMs,
                                karaokePosMs = if (isKaraokeMode && isActive) karaokePosMs else -1L,
                                isKaraokeMode = isKaraokeMode,
                                timeLabel = formatDuration(line.timeMs),
                                isActive = isActive,
                                isNear = activeIndex >= 0 && abs(index - activeIndex) == 1,
                                isPast = activeIndex >= 0 && index < activeIndex,
                                onClick = { onSeekTo(line.timeMs) }
                            )
                        }
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp, bottom = 4.dp)
                ) {
                    Text(
                        text = if (isKaraokeMode) "Караоке · Нажмите на строку" else "Таймкоды · Нажмите на строку для перемотки",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary.copy(alpha = 0.78f),
                        modifier = Modifier.weight(1f)
                    )
                    if (showKaraokeToggle) {
                        KaraokeToggleChip(
                            isEnabled = isKaraokeMode,
                            onToggle = { onToggleKaraoke(!isKaraokeMode) }
                        )
                    }
                }
            }
        }
        else -> {
            val plainTimedLines = remember(lyrics.plainLyrics, durationMs) {
                estimatePlainLineTimings(lyrics.plainLyrics.orEmpty(), durationMs)
            }
            var activeIndex by remember(plainTimedLines) { mutableIntStateOf(-1) }
            val listState = rememberLazyListState()
            val reducedMotion = LocalReducedMotion.current

            LaunchedEffect(positionMsFlow, plainTimedLines) {
                positionMsFlow.collect { pos ->
                    val next = plainTimedLines.indexOfLast { item ->
                        item.estimatedTimeMs != null && item.estimatedTimeMs <= pos + 400L
                    }
                    if (next != activeIndex) {
                        activeIndex = next
                    }
                }
            }

            LaunchedEffect(activeIndex) {
                if (activeIndex >= 0 && !listState.isScrollInProgress) {
                    if (listState.layoutInfo.viewportSize.height == 0) kotlinx.coroutines.delay(36L)
                    val info = listState.layoutInfo
                    val itemSize = info.visibleItemsInfo
                        .firstOrNull { it.index == activeIndex }?.size
                        ?: 120
                    val centerOffset = if (info.viewportSize.height > 0) {
                        (-((info.viewportStartOffset + info.viewportEndOffset - itemSize) / 2)).coerceAtLeast(0)
                    } else 0
                    if (reducedMotion) {
                        listState.scrollToItem(activeIndex, centerOffset)
                    } else {
                        listState.animateScrollToItem(activeIndex, centerOffset)
                    }
                    if (info.viewportSize.height > 0) {
                        kotlinx.coroutines.delay(48L)
                        val settled = listState.layoutInfo
                        val activeInfo = settled.visibleItemsInfo
                            .firstOrNull { it.index == activeIndex }
                        if (activeInfo != null) {
                            val desiredOffset = ((settled.viewportStartOffset + settled.viewportEndOffset) - activeInfo.size) / 2
                            if (abs(activeInfo.offset - desiredOffset) > 14) {
                                listState.animateScrollToItem(activeIndex, (-desiredOffset).coerceAtLeast(0))
                            }
                        }
                    }
                }
            }

            Column(modifier = Modifier.fillMaxSize()) {
                BoxWithConstraints(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                ) {
                    val centerPad = (maxHeight * 0.50f).coerceAtLeast(32.dp)
                    LazyColumn(
                        state = listState,
                        contentPadding = PaddingValues(vertical = centerPad),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("plain_lyrics_list")
                    ) {
                        itemsIndexed(
                            items = plainTimedLines,
                            key = { idx, _ -> "plain_$idx" },
                            contentType = { _, item ->
                                when {
                                    item.text.isBlank() -> "spacer"
                                    item.estimatedTimeMs == null -> "header"
                                    else -> "lyric_row"
                                }
                            }
                        ) { index, item ->
                            if (item.text.isBlank()) {
                                Spacer(modifier = Modifier.height(10.dp))
                            } else if (item.estimatedTimeMs == null) {
                                Text(
                                    text = item.text,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.85f),
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            } else {
                                LyricsTimecodedLineRow(
                                    text = item.text,
                                    timeLabel = null,
                                    isActive = index == activeIndex,
                                    isNear = activeIndex >= 0 && abs(index - activeIndex) == 1,
                                    isPast = activeIndex >= 0 && index < activeIndex,
                                    onClick = { onSeekTo(item.estimatedTimeMs) }
                                )
                            }
                        }
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp, bottom = 2.dp)
                ) {
                    Text(
                        text = if (durationMs > 0L) "Нажмите на строку для перехода" else "Без таймкодов",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary.copy(alpha = 0.8f),
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(
                        onClick = onRefresh,
                        modifier = Modifier.testTag("lyrics_retry_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Точные таймкоды")
                    }
                }
            }
        }
    }
}

@Composable
private fun KaraokeToggleChip(
    isEnabled: Boolean,
    onToggle: () -> Unit
) {
    val primary = MaterialTheme.colorScheme.primary
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        modifier = Modifier
            .clip(RoundedCornerShape(100.dp))
            .background(if (isEnabled) primary.copy(alpha = 0.24f) else Color.White.copy(alpha = 0.08f))
            .border(
                width = 0.8.dp,
                color = if (isEnabled) primary.copy(alpha = 0.7f) else Color.White.copy(alpha = 0.14f),
                shape = RoundedCornerShape(100.dp)
            )
            .clickable(onClick = onToggle)
            .padding(horizontal = 10.dp, vertical = 5.dp)
            .testTag("lyrics_karaoke_toggle")
    ) {
        Icon(
            imageVector = Icons.Rounded.Mic,
            contentDescription = "Караоке",
            tint = if (isEnabled) primary else TextSecondary,
            modifier = Modifier.size(14.dp)
        )
        Text(
            text = "Караоке",
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
            color = if (isEnabled) Color.White else TextSecondary
        )
    }
}

@Composable
private fun LyricsTimecodedLineRow(
    text: String,
    words: List<com.example.data.model.LrcWord> = emptyList(),
    lineStartMs: Long = 0L,
    lineEndMs: Long = 0L,
    karaokePosMs: Long = -1L,
    isKaraokeMode: Boolean = false,
    timeLabel: String?,
    isActive: Boolean,
    isNear: Boolean,
    isPast: Boolean,
    onClick: () -> Unit
) {
    // Zero per-row Animatables -> locked 120fps scrolling with zero frame drops
    val lineAlpha = when {
        isActive -> 1f
        isNear -> 0.80f
        isPast -> 0.46f
        else -> 0.62f
    }
    val lineColor = when {
        isActive -> Color.White
        isNear -> Color.White.copy(alpha = 0.90f)
        else -> TextSecondary
    }
    val primary = MaterialTheme.colorScheme.primary

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer { alpha = lineAlpha }
            .clip(RoundedCornerShape(12.dp))
            .background(if (isActive) primary.copy(alpha = 0.22f) else Color.Transparent)
            .then(
                if (isActive) {
                    Modifier.border(0.8.dp, primary.copy(alpha = 0.50f), RoundedCornerShape(12.dp))
                } else {
                    Modifier
                }
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp)
    ) {
        if (!timeLabel.isNullOrBlank()) {
            Text(
                text = timeLabel,
                style = MonoTimeStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
                color = if (isActive) Color.White else TextSecondary.copy(alpha = 0.78f),
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(
                        if (isActive) primary.copy(alpha = 0.85f)
                        else Color.White.copy(alpha = 0.08f)
                    )
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            )
            Spacer(modifier = Modifier.width(10.dp))
        }
        if (isKaraokeMode && isActive && karaokePosMs >= 0L) {
            val annotated = buildKaraokeAnnotatedString(
                text = text,
                words = words,
                lineStartMs = lineStartMs,
                lineEndMs = lineEndMs,
                positionMs = karaokePosMs,
                highlightColor = Color.White,
                accentColor = primary,
                dimColor = Color.White.copy(alpha = 0.42f)
            )
            Text(
                text = annotated,
                style = MaterialTheme.typography.headlineSmall.copy(
                    fontSize = 20.sp,
                    lineHeight = 28.sp,
                    fontWeight = FontWeight.Bold
                ),
                modifier = Modifier.weight(1f)
            )
        } else {
            Text(
                text = text,
                style = MaterialTheme.typography.headlineSmall.copy(
                    fontSize = 19.sp,
                    lineHeight = 27.sp,
                    fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium
                ),
                color = lineColor,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

internal fun buildKaraokeAnnotatedString(
    text: String,
    words: List<com.example.data.model.LrcWord>,
    lineStartMs: Long,
    lineEndMs: Long,
    positionMs: Long,
    highlightColor: Color,
    accentColor: Color,
    dimColor: Color
): AnnotatedString {
    if (text.isBlank()) return AnnotatedString(text)
    if (words.isNotEmpty()) {
        val currentIdx = words.indexOfLast { it.timeMs <= positionMs }
        return buildAnnotatedString {
            words.forEachIndexed { idx, word ->
                if (idx > 0) append(" ")
                val style = when {
                    idx < currentIdx -> SpanStyle(color = highlightColor, fontWeight = FontWeight.Bold)
                    idx == currentIdx -> SpanStyle(color = accentColor, fontWeight = FontWeight.Bold)
                    else -> SpanStyle(color = dimColor, fontWeight = FontWeight.Bold)
                }
                withStyle(style) { append(word.text) }
            }
        }
    }
    val tokens = text.split(Regex("\\s+")).filter { it.isNotEmpty() }
    if (tokens.isEmpty()) return AnnotatedString(text)
    val span = (lineEndMs - lineStartMs).coerceAtLeast(600L).toFloat()
    val progress = ((positionMs - lineStartMs).toFloat() / span).coerceIn(0f, 1f)
    val activeIdx = (progress * tokens.size).toInt().coerceIn(0, tokens.lastIndex)
    return buildAnnotatedString {
        tokens.forEachIndexed { idx, token ->
            if (idx > 0) append(" ")
            val style = when {
                idx < activeIdx -> SpanStyle(color = highlightColor, fontWeight = FontWeight.Bold)
                idx == activeIdx -> SpanStyle(color = accentColor, fontWeight = FontWeight.Bold)
                else -> SpanStyle(color = dimColor, fontWeight = FontWeight.Bold)
            }
            withStyle(style) { append(token) }
        }
    }
}

@Composable
private fun AutoClipFloatingLyricOverlay(
    lyrics: LyricsData?,
    durationMs: Long,
    positionMsFlow: StateFlow<Long>,
    onOpenLyrics: () -> Unit,
    modifier: Modifier = Modifier
) {
    val lines = lyrics?.syncedLines.orEmpty()
    var activeLine by remember(lines) { mutableStateOf("") }
    if (lines.isNotEmpty()) {
        LaunchedEffect(positionMsFlow, lines) {
            positionMsFlow.collect { pos ->
                val idx = lines.indexOfLast { it.timeMs <= pos + 400L }
                val text = if (idx >= 0) lines[idx].text else ""
                if (text != activeLine) activeLine = text
            }
        }
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier
            .padding(horizontal = 16.dp)
            .clip(RoundedCornerShape(100.dp))
            .background(Color.Black.copy(alpha = 0.66f))
            .border(0.8.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(100.dp))
            .clickable(onClick = onOpenLyrics)
            .padding(horizontal = 14.dp, vertical = 8.dp)
    ) {
        Icon(
            imageVector = Icons.Rounded.Mic,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(16.dp)
        )
        Text(
            text = activeLine.ifBlank { "Клип · нажмите для текста" },
            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
            color = Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

internal data class TimedPlainLine(
    val text: String,
    val estimatedTimeMs: Long?
)

internal fun estimatePlainLineTimings(
    plainLyrics: String,
    durationMs: Long
): List<TimedPlainLine> {
    val rawLines = plainLyrics.lines().map { it.trimEnd() }
    val singableIndices = rawLines.indices.filter { idx ->
        val t = rawLines[idx].trim()
        t.isNotBlank() && !(t.startsWith("[") && t.endsWith("]"))
    }
    if (durationMs <= 0L || singableIndices.isEmpty()) {
        return rawLines.map { TimedPlainLine(it, null) }
    }
    val startMs = (durationMs * 0.06).toLong()
    val spanMs = (durationMs * 0.86).toLong().coerceAtLeast(1_000L)
    val count = singableIndices.size.coerceAtLeast(1)
    val timeMap = HashMap<Int, Long>(singableIndices.size)
    singableIndices.forEachIndexed { order, rawIdx ->
        val frac = if (count == 1) 0f else order.toFloat() / (count - 1).toFloat()
        timeMap[rawIdx] = startMs + (spanMs * frac).toLong()
    }
    return rawLines.mapIndexed { idx, line ->
        TimedPlainLine(text = line, estimatedTimeMs = timeMap[idx])
    }
}

/**
 * Dedicated muted ExoPlayer for fullscreen Video Canvas background.
 * Strictly stops and releases video decoding whenever app backgrounds or screen locks.
 */
@OptIn(UnstableApi::class)
@Composable
private fun VideoCanvasBackground(
    videoUrl: String,
    userAgent: String? = null,
    isAudioPlaying: Boolean,
    initialPositionMs: Long = 0L,
    onFrameReadyChanged: (Boolean) -> Unit = {}
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var hasVideoError by remember(videoUrl) { mutableStateOf(false) }
    var isFirstFrameRendered by remember(videoUrl) { mutableStateOf(false) }
    var hasValidVideoSize by remember(videoUrl) { mutableStateOf(false) }
    val latestOnFrameReady by rememberUpdatedState(onFrameReadyChanged)

    LaunchedEffect(isFirstFrameRendered, hasValidVideoSize, hasVideoError) {
        latestOnFrameReady(!hasVideoError && isFirstFrameRendered && hasValidVideoSize)
    }

    val canvasPlayer = remember(videoUrl, userAgent) {
        val okHttp = (context.applicationContext as QwstursApp).mediaOkHttpClient
        val httpFactory = OkHttpDataSource.Factory(okHttp)
            .setUserAgent(userAgent ?: MultiSourceAudioClient.WEB_USER_AGENT)
        ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(httpFactory))
            .build()
            .apply {
                volume = 0f
                repeatMode = Player.REPEAT_MODE_ONE
                setMediaItem(MediaItem.fromUri(videoUrl))
                prepare()
                if (initialPositionMs > 0L) {
                    seekTo(initialPositionMs)
                }
                playWhenReady = isAudioPlaying
            }
    }

    LaunchedEffect(isAudioPlaying, canvasPlayer) {
        if (isAudioPlaying) canvasPlayer.play() else canvasPlayer.pause()
    }

    DisposableEffect(lifecycleOwner, canvasPlayer) {
        val playerListener = object : Player.Listener {
            override fun onRenderedFirstFrame() {
                isFirstFrameRendered = true
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.width > 0 && videoSize.height > 0) {
                    hasValidVideoSize = true
                }
            }

            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                hasVideoError = true
                latestOnFrameReady(false)
            }
        }
        canvasPlayer.addListener(playerListener)
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    if (isAudioPlaying) canvasPlayer.play()
                }
                Lifecycle.Event.ON_PAUSE,
                Lifecycle.Event.ON_STOP -> {
                    canvasPlayer.pause()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            latestOnFrameReady(false)
            canvasPlayer.removeListener(playerListener)
            lifecycleOwner.lifecycle.removeObserver(observer)
            canvasPlayer.release()
        }
    }

    if (!hasVideoError) {
        val readyAlpha by animateFloatAsState(
            targetValue = if (isFirstFrameRendered && hasValidVideoSize) 1f else 0f,
            animationSpec = tween(durationMillis = 260),
            label = "videoCanvasReadyAlpha"
        )
        AndroidView(
            factory = { ctx ->
                (LayoutInflater.from(ctx).inflate(R.layout.video_canvas_player_view, null) as PlayerView).apply {
                    useController = false
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                    setShutterBackgroundColor(android.graphics.Color.TRANSPARENT)
                    player = canvasPlayer
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                }
            },
            update = { view ->
                if (view.player != canvasPlayer) {
                    view.player = canvasPlayer
                }
            },
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = readyAlpha }
        )
    }
}

private fun Modifier.horizontalLyricsSwipe(
    showLyrics: Boolean,
    onSetShowLyrics: (Boolean) -> Unit
): Modifier = composed {
    val currentShowLyrics by rememberUpdatedState(showLyrics)
    var dragDelta by remember { mutableFloatStateOf(0f) }
    draggable(
        orientation = Orientation.Horizontal,
        state = rememberDraggableState { delta -> dragDelta += delta },
        onDragStarted = { dragDelta = 0f },
        onDragStopped = { velocity ->
            val effective = dragDelta + velocity * 0.04f
            when {
                !currentShowLyrics && effective > 60f -> onSetShowLyrics(true)
                currentShowLyrics && effective < -60f -> onSetShowLyrics(false)
            }
            dragDelta = 0f
        }
    )
}

@Composable
private fun LandscapeFullPlayerLayout(
    track: Track,
    playback: PlaybackUiState,
    positionMsFlow: StateFlow<Long>,
    playerStyle: PlayerStyle,
    showLyrics: Boolean,
    showVideoCanvas: Boolean,
    isKaraokeMode: Boolean,
    showAutoClipHint: Boolean,
    isEqualizerEnabled: Boolean,
    hiddenPlayerElements: Set<String> = emptySet(),
    downloadState: DownloadTaskState?,
    isExporting: Boolean = false,
    onSetShowLyrics: (Boolean) -> Unit,
    onToggleKaraoke: (Boolean) -> Unit,
    onOpenQueue: () -> Unit,
    onCollapse: () -> Unit,
    onOpenEqualizer: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onCyclePlaybackSpeed: () -> Unit,
    onToggleLike: () -> Unit,
    onDownloadTrack: (Track) -> Unit,
    onExportTrack: (Track) -> Unit,
    onRetryPlayback: () -> Unit,
    onRefreshLyrics: () -> Unit,
    onOpenArtist: (String) -> Unit
) {
    val ambientColor = LocalAmbientColor.current
    val artworkPalette = LocalArtworkPalette.current
    val reducedMotion = LocalReducedMotion.current
    val ecoMode = LocalEcoMode.current
    val useCoverColor = LocalUseCoverColorEverywhere.current
    val baseObsidian = Color(0xFF090A0E)
    val gradStrength = if (useCoverColor || playerStyle != PlayerStyle.CLASSIC) 0.92f else 0.72f
    val m3Decel = remember { CubicBezierEasing(0.05f, 0.7f, 0.1f, 1.0f) }
    val m3Accel = remember { CubicBezierEasing(0.3f, 0.0f, 0.8f, 0.15f) }
    val nextTrack = remember(playback.queue, playback.currentIndex) {
        playback.queue.getOrNull(playback.currentIndex + 1)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(baseObsidian)
    ) {
        if (!ecoMode) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                drawRect(
                    brush = Brush.verticalGradient(
                        colorStops = arrayOf(
                            0.0f to artworkPalette.surfaceTint.copy(alpha = 0.78f * gradStrength),
                            0.55f to artworkPalette.secondaryGlow.copy(alpha = 0.42f * gradStrength),
                            1.0f to baseObsidian
                        )
                    )
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            ambientColor.copy(alpha = 0.36f * gradStrength),
                            artworkPalette.secondaryGlow.copy(alpha = 0.14f * gradStrength),
                            Color.Transparent
                        ),
                        center = Offset(w * 0.28f, h * 0.50f),
                        radius = (w.coerceAtLeast(h) * 0.62f).coerceAtLeast(1f)
                    ),
                    center = Offset(w * 0.28f, h * 0.50f),
                    radius = (w.coerceAtLeast(h) * 0.62f).coerceAtLeast(1f)
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            artworkPalette.secondaryGlow.copy(alpha = 0.26f * gradStrength),
                            ambientColor.copy(alpha = 0.10f * gradStrength),
                            Color.Transparent
                        ),
                        center = Offset(w * 0.78f, h * 0.42f),
                        radius = (w.coerceAtLeast(h) * 0.58f).coerceAtLeast(1f)
                    ),
                    center = Offset(w * 0.78f, h * 0.42f),
                    radius = (w.coerceAtLeast(h) * 0.58f).coerceAtLeast(1f)
                )
            }
        }

        if (showVideoCanvas) {
            var isVideoCanvasReady by remember(playback.videoCanvasUrl) { mutableStateOf(false) }
            VideoCanvasBackground(
                videoUrl = playback.videoCanvasUrl!!,
                userAgent = playback.videoCanvasUserAgent,
                isAudioPlaying = playback.isPlaying,
                initialPositionMs = positionMsFlow.value,
                onFrameReadyChanged = { isVideoCanvasReady = it }
            )
            if (isVideoCanvasReady) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    artworkPalette.surfaceTint.copy(alpha = 0.30f),
                                    baseObsidian.copy(alpha = 0.50f)
                                )
                            )
                        )
                )
            }
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(24.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxSize()
                .displayCutoutPadding()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 12.dp)
        ) {
            // LEFT PANE: Cover artwork (or Lyrics replacing the cover when toggled / swiped right)
            AnimatedContent(
                targetState = showLyrics,
                transitionSpec = {
                    if (reducedMotion) {
                        fadeIn(tween(160)) togetherWith fadeOut(tween(120))
                    } else if (targetState) {
                        (slideInHorizontally(initialOffsetX = { -(it * 0.14f).toInt() }, animationSpec = tween(280, easing = m3Decel)) +
                            fadeIn(tween(240, easing = m3Decel))) togetherWith
                            (slideOutHorizontally(targetOffsetX = { (it * 0.10f).toInt() }, animationSpec = tween(190, easing = m3Accel)) +
                                fadeOut(tween(160, easing = m3Accel)))
                    } else {
                        (slideInHorizontally(initialOffsetX = { (it * 0.14f).toInt() }, animationSpec = tween(280, easing = m3Decel)) +
                            fadeIn(tween(240, easing = m3Decel))) togetherWith
                            (slideOutHorizontally(targetOffsetX = { -(it * 0.10f).toInt() }, animationSpec = tween(190, easing = m3Accel)) +
                                fadeOut(tween(160, easing = m3Accel)))
                    }
                },
                modifier = Modifier
                    .weight(0.45f)
                    .fillMaxHeight()
                    .horizontalLyricsSwipe(showLyrics, onSetShowLyrics),
                label = "landscapeCoverOrLyrics"
            ) { lyricsVisible ->
                if (lyricsVisible) {
                    val lyricsCardShape = RoundedCornerShape(24.dp)
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(lyricsCardShape)
                            .background(
                                brush = Brush.verticalGradient(
                                    colors = listOf(
                                        artworkPalette.surfaceTint.copy(alpha = if (useCoverColor) 0.34f else 0.22f),
                                        baseObsidian.copy(alpha = 0.56f)
                                    )
                                ),
                                shape = lyricsCardShape
                            )
                            .border(
                                width = 1.dp,
                                color = ambientColor.copy(alpha = 0.24f),
                                shape = lyricsCardShape
                            )
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                    ) {
                        SyncedLyricsView(
                            lyrics = playback.lyrics,
                            durationMs = playback.durationMs,
                            isLoading = playback.isLyricsLoading,
                            error = playback.lyricsError,
                            positionMsFlow = positionMsFlow,
                            isKaraokeMode = isKaraokeMode,
                            showKaraokeToggle = !hiddenPlayerElements.contains("karaoke"),
                            onToggleKaraoke = onToggleKaraoke,
                            onSeekTo = { targetMs ->
                                onSeekTo(targetMs)
                                if (!playback.isPlaying && !playback.isResolvingStream) {
                                    onTogglePlayPause()
                                }
                            },
                            onRefresh = onRefreshLyrics
                        )
                    }
                } else {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.fillMaxSize()
                    ) {
                        val coverScale by animateFloatAsState(
                            targetValue = if (playback.isPlaying || reducedMotion) 1f else 0.94f,
                            animationSpec = spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMediumLow),
                            label = "landscapeCoverScale"
                        )
                        val isVinyl = playerStyle == PlayerStyle.VINYL_DISC
                        if (isVinyl) {
                            val appInForeground = LocalAppInForeground.current
                            val shouldSpin = playback.isPlaying && !reducedMotion && !ecoMode && appInForeground
                            val discAngle = if (shouldSpin) {
                                val infiniteTransition = rememberInfiniteTransition(label = "landscapeVinylSpin")
                                val angle by infiniteTransition.animateFloat(
                                    initialValue = 0f,
                                    targetValue = 360f,
                                    animationSpec = infiniteRepeatable(
                                        animation = tween(durationMillis = 12000, easing = LinearEasing),
                                        repeatMode = RepeatMode.Restart
                                    ),
                                    label = "landscapeVinylAngle"
                                )
                                angle
                            } else {
                                0f
                            }
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .fillMaxHeight(0.90f)
                                    .aspectRatio(1f, matchHeightConstraintsFirst = true)
                                    .graphicsLayer {
                                        scaleX = coverScale
                                        scaleY = coverScale
                                        rotationZ = discAngle
                                    }
                            ) {
                                Canvas(modifier = Modifier.fillMaxSize()) {
                                    val radius = size.minDimension / 2f
                                    drawCircle(
                                        brush = Brush.radialGradient(
                                            colors = listOf(Color(0xFF1E2026), Color(0xFF0E0F12), Color(0xFF070709))
                                        ),
                                        radius = radius
                                    )
                                    listOf(0.94f, 0.85f, 0.76f, 0.67f).forEachIndexed { idx, factor ->
                                        drawCircle(
                                            color = Color.White.copy(alpha = if (idx % 2 == 0) 0.08f else 0.04f),
                                            radius = radius * factor,
                                            style = Stroke(width = 1.2.dp.toPx())
                                        )
                                    }
                                    drawCircle(
                                        color = ambientColor.copy(alpha = 0.28f),
                                        radius = radius * 0.99f,
                                        style = Stroke(width = 2.dp.toPx())
                                    )
                                }
                                TrackCoverImage(
                                    coverUrl = track.coverUrl,
                                    contentDescription = stringResource(R.string.cd_cover),
                                    cornerRadius = 999.dp,
                                    modifier = Modifier
                                        .fillMaxSize(0.56f)
                                        .clip(CircleShape)
                                        .border(2.dp, Color.White.copy(alpha = 0.16f), CircleShape)
                                )
                            }
                        } else {
                            val coverFrameMod = if (playerStyle == PlayerStyle.LIQUID_GLASS) {
                                Modifier
                                    .qwstursGlassSurface(RoundedCornerShape(28.dp), elevated = true, accentTint = ambientColor)
                                    .padding(8.dp)
                            } else {
                                Modifier
                            }
                            Box(modifier = coverFrameMod) {
                                TrackCoverImage(
                                    coverUrl = track.coverUrl,
                                    contentDescription = stringResource(R.string.cd_cover),
                                    cornerRadius = 22.dp,
                                    modifier = Modifier
                                        .fillMaxHeight(0.92f)
                                        .aspectRatio(1f, matchHeightConstraintsFirst = true)
                                        .graphicsLayer {
                                            scaleX = coverScale
                                            scaleY = coverScale
                                        }
                                )
                            }
                        }
                        if (showAutoClipHint) {
                            AutoClipFloatingLyricOverlay(
                                lyrics = playback.lyrics,
                                durationMs = playback.durationMs,
                                positionMsFlow = positionMsFlow,
                                onOpenLyrics = { onSetShowLyrics(true) },
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .padding(bottom = 10.dp)
                            )
                        }
                    }
                }
            }

            // RIGHT PANE: Top utility bar + Title/Artist/Like + Seekbar + Transport (Play/Pause/Stop/Next)
            Column(
                verticalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .weight(0.55f)
                    .fillMaxHeight()
                    .padding(vertical = 4.dp)
            ) {
                // Top row: Collapse + [Обложка | Текст] switch + Utility pills
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.08f))
                            .border(0.8.dp, Color.White.copy(alpha = 0.14f), CircleShape)
                            .clickable(onClick = onCollapse)
                            .testTag("full_player_collapse")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.KeyboardArrowDown,
                            contentDescription = "Свернуть плеер",
                            tint = Color.White,
                            modifier = Modifier.size(24.dp)
                        )
                    }

                    if (!hiddenPlayerElements.contains("lyrics-toggle")) {
                        Row(
                            modifier = Modifier
                                .qwstursGlassSurface(RoundedCornerShape(100.dp), elevated = true)
                                .padding(3.dp)
                        ) {
                            SegmentTabButton(
                                label = "Обложка",
                                selected = !showLyrics,
                                onClick = { onSetShowLyrics(false) },
                                testTag = "player_tab_cover"
                            )
                            SegmentTabButton(
                                label = stringResource(R.string.lyrics_tab),
                                selected = showLyrics,
                                onClick = { onSetShowLyrics(true) },
                                testTag = "player_tab_lyrics"
                            )
                        }
                    }

                    Spacer(modifier = Modifier.weight(1f))

                    if (!hiddenPlayerElements.contains("speed")) {
                        Text(
                            text = formatSpeedLabel(playback.playbackSpeed),
                            style = MonoTimeStyle,
                            color = if (abs(playback.playbackSpeed - 1f) > 0.05f) MaterialTheme.colorScheme.primary else TextSecondary,
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color.White.copy(alpha = 0.08f))
                                .clickable(onClick = onCyclePlaybackSpeed)
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                                .testTag("full_player_speed")
                        )
                    }

                    if (!hiddenPlayerElements.contains("equalizer")) {
                        IconButton(
                            onClick = onOpenEqualizer,
                            modifier = Modifier
                                .size(38.dp)
                                .testTag("full_player_equalizer")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Tune,
                                contentDescription = "Эквалайзер",
                                tint = if (isEqualizerEnabled) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.85f),
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }

                    if (!hiddenPlayerElements.contains("queue")) {
                        IconButton(
                            onClick = onOpenQueue,
                            modifier = Modifier
                                .size(38.dp)
                                .testTag("full_player_queue_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.QueueMusic,
                                contentDescription = stringResource(R.string.cd_queue),
                                tint = Color.White.copy(alpha = 0.85f),
                                modifier = Modifier.size(21.dp)
                            )
                        }
                    }

                    if (!hiddenPlayerElements.contains("export-mp3")) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.08f))
                                .clickable(enabled = !isExporting) { onExportTrack(track) }
                                .testTag("full_player_export")
                        ) {
                            if (isExporting) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.SaveAlt,
                                    contentDescription = "Скачать MP3 и обложку в папку",
                                    tint = Color.White.copy(alpha = 0.85f),
                                    modifier = Modifier.size(19.dp)
                                )
                            }
                        }
                    }

                    if (!hiddenPlayerElements.contains("download")) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.08f))
                                .clickable(enabled = !track.isDownloaded && downloadState?.isDownloading != true) {
                                    onDownloadTrack(track)
                                }
                                .testTag("full_player_download")
                        ) {
                            when {
                                downloadState?.isDownloading == true -> CircularProgressIndicator(
                                    progress = { downloadState.progress },
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = Color.White
                                )
                                track.isDownloaded -> Icon(
                                    imageVector = Icons.Rounded.CheckCircle,
                                    contentDescription = "В офлайн-кэше",
                                    tint = SuccessGreen,
                                    modifier = Modifier.size(19.dp)
                                )
                                else -> Icon(
                                    imageVector = Icons.Rounded.Download,
                                    contentDescription = stringResource(R.string.cd_download),
                                    tint = Color.White.copy(alpha = 0.85f),
                                    modifier = Modifier.size(19.dp)
                                )
                            }
                        }
                    }
                }

                // Track Title + Artist + Status + Like Heart
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        if (playback.isResolvingStream) {
                            Text(
                                text = "Подбираем поток…",
                                style = MonoTimeStyle,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                        }
                        Text(
                            text = track.title,
                            style = MaterialTheme.typography.headlineSmall.copy(
                                fontSize = 23.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            color = Color.White,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(3.dp))
                        Text(
                            text = if (track.album.isNotBlank() && !track.album.equals(track.title, ignoreCase = true)) {
                                "${track.artist} › · ${track.album}"
                            } else {
                                "${track.artist} ›"
                            },
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.9f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable { onOpenArtist(track.artist) }
                        )
                    }
                    if (!hiddenPlayerElements.contains("like")) {
                        Spacer(modifier = Modifier.width(12.dp))
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(48.dp)
                                .clip(RoundedCornerShape(15.dp))
                                .background(Color.White.copy(alpha = 0.08f))
                                .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(15.dp))
                                .clickable(onClick = onToggleLike)
                                .testTag("full_player_like")
                        ) {
                            Icon(
                                imageVector = if (track.isLiked) Icons.Rounded.Favorite else Icons.Outlined.FavoriteBorder,
                                contentDescription = stringResource(R.string.cd_like),
                                tint = if (track.isLiked) LikedCoral else Color.White,
                                modifier = Modifier.size(23.dp)
                            )
                        }
                    }
                }

                if (playback.playbackError != null) {
                    ErrorBanner(errorText = playback.playbackError, onRetry = onRetryPlayback)
                }

                // Seekbar
                if (playerStyle == PlayerStyle.IMMERSIVE_WAVEFORM || playerStyle == PlayerStyle.LIQUID_GLASS) {
                    WaveformSeekBar(
                        trackId = track.id,
                        positionMsFlow = positionMsFlow,
                        durationMs = playback.durationMs,
                        onSeekTo = onSeekTo,
                        playedColor = if (useCoverColor) MaterialTheme.colorScheme.primary else Color.White,
                        unplayedColor = Color.White.copy(alpha = 0.25f),
                        barCount = 48,
                        waveformHeight = 38.dp
                    )
                } else {
                    PlaybackTimelineSection(
                        trackId = track.id,
                        positionMsFlow = positionMsFlow,
                        durationMs = playback.durationMs,
                        onSeekTo = onSeekTo
                    )
                }

                // Transport Controls Row: Shuffle · Prev · Play/Pause · Stop · Next · Repeat
                Row(
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (!hiddenPlayerElements.contains("shuffle")) {
                        IconButton(
                            onClick = onToggleShuffle,
                            modifier = Modifier
                                .size(42.dp)
                                .testTag("full_player_shuffle")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Shuffle,
                                contentDescription = stringResource(R.string.cd_shuffle),
                                tint = if (playback.isShuffleEnabled) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.80f),
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }

                    IconButton(
                        onClick = onSkipPrevious,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("full_player_prev")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SkipPrevious,
                            contentDescription = stringResource(R.string.cd_previous),
                            tint = Color.White,
                            modifier = Modifier.size(32.dp)
                        )
                    }

                    OpticalPlayButton(
                        isPlaying = playback.isPlaying,
                        isLoading = playback.isBuffering || playback.isResolvingStream,
                        onClick = onTogglePlayPause,
                        buttonSize = 64.dp,
                        iconSize = 32.dp,
                        containerColor = if (useCoverColor) MaterialTheme.colorScheme.primary else Color.White,
                        contentColor = if (useCoverColor) MaterialTheme.colorScheme.onPrimary else Color.Black,
                        modifier = Modifier.testTag("full_player_play_pause")
                    )

                    if (!hiddenPlayerElements.contains("stop")) {
                        IconButton(
                            onClick = {
                                if (playback.isPlaying) {
                                    onTogglePlayPause()
                                }
                                onSeekTo(0L)
                            },
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.08f))
                                .testTag("full_player_stop")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Stop,
                                contentDescription = "Стоп",
                                tint = Color.White.copy(alpha = 0.90f),
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }

                    IconButton(
                        onClick = onSkipNext,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("full_player_next")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SkipNext,
                            contentDescription = stringResource(R.string.cd_next),
                            tint = Color.White,
                            modifier = Modifier.size(32.dp)
                        )
                    }

                    if (!hiddenPlayerElements.contains("repeat")) {
                        IconButton(
                            onClick = onCycleRepeat,
                            modifier = Modifier
                                .size(42.dp)
                                .testTag("full_player_repeat")
                        ) {
                            Icon(
                                imageVector = if (playback.repeatMode == RepeatModeState.ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                                contentDescription = stringResource(R.string.cd_repeat),
                                tint = if (playback.repeatMode != RepeatModeState.OFF) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.80f),
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                }

                // Next track preview footer (subtle showcase touch)
                if (nextTrack != null) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color.White.copy(alpha = 0.05f))
                            .clickable(onClick = onSkipNext)
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                    ) {
                        Text(
                            text = "Далее:",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = "${nextTrack.title} — ${nextTrack.artist}",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PlayerCustomizationOverlay(
    hiddenElements: Set<String>,
    onUpdate: (Set<String>) -> Unit,
    onDismiss: () -> Unit
) {
    val allItems = PlayerCustomItem.entries
    val hiddenItems = allItems.filter { hiddenElements.contains(it.id) }
    val activeItems = allItems.filter { !hiddenElements.contains(it.id) }
    val restoreThresholdPx = with(LocalDensity.current) { 52.dp.toPx() }
    var isRestoreDropReady by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF06080E).copy(alpha = 0.84f))
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 14.dp, vertical = 12.dp)
            .clickable(enabled = false) {}
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Top center title banner
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(Color(0xFF121622).copy(alpha = 0.94f))
                    .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f), RoundedCornerShape(18.dp))
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            ) {
                Text(
                    text = "Кастомизация",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = Color.White
                )
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = "Нажмите кнопку справа чтобы убрать, или потяните слева направо на верёвочке чтобы вернуть",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    TextButton(onClick = { onUpdate(emptySet()) }) {
                        Text("Восстановить всё")
                    }
                    Button(
                        onClick = onDismiss,
                        shape = RoundedCornerShape(100.dp)
                    ) {
                        Text("Готово")
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                // Left Tray: removed buttons with damped rope-swing drag
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .weight(0.92f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(18.dp))
                        .background(Color(0xFF0F131E).copy(alpha = 0.92f))
                        .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(18.dp))
                        .padding(10.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    Text(
                        text = "Убранные кнопки",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                        color = Color.White
                    )
                    Text(
                        text = "Потяните вправо →",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary
                    )
                    if (hiddenItems.isEmpty()) {
                        Text(
                            text = "Все кнопки на месте",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextMuted,
                            modifier = Modifier.padding(top = 8.dp)
                        )
                    } else {
                        hiddenItems.forEach { item ->
                            var dragOffset by remember(item.id) { mutableStateOf(Offset.Zero) }
                            var dragVelX by remember(item.id) { mutableFloatStateOf(0f) }
                            val targetAngle = (-dragVelX * 0.45f).coerceIn(-22f, 22f)
                            val swingAngle by animateFloatAsState(
                                targetValue = targetAngle,
                                animationSpec = spring(dampingRatio = 0.48f, stiffness = Spring.StiffnessMediumLow),
                                label = "ropeSwing_${item.id}"
                            )
                            val isDragging = abs(dragOffset.x) > 4f || abs(dragOffset.y) > 4f
                            val isPastThreshold = dragOffset.x > restoreThresholdPx

                            Box(
                                modifier = Modifier
                                    .zIndex(if (isDragging) 10f else 0f)
                                    .fillMaxWidth()
                                    .offset { IntOffset(dragOffset.x.roundToInt(), dragOffset.y.roundToInt()) }
                                    .graphicsLayer {
                                        transformOrigin = TransformOrigin(0.5f, 0f)
                                        rotationZ = swingAngle
                                    }
                                    .clip(RoundedCornerShape(100.dp))
                                    .background(
                                        if (isPastThreshold) MaterialTheme.colorScheme.primary.copy(alpha = 0.34f)
                                        else Color.White.copy(alpha = 0.10f)
                                    )
                                    .border(
                                        width = 1.dp,
                                        color = if (isDragging) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.28f),
                                        shape = RoundedCornerShape(100.dp)
                                    )
                                    .pointerInput(item.id, hiddenElements) {
                                        detectDragGestures(
                                            onDragEnd = {
                                                if (dragOffset.x > restoreThresholdPx) {
                                                    onUpdate(hiddenElements - item.id)
                                                }
                                                dragOffset = Offset.Zero
                                                dragVelX = 0f
                                                isRestoreDropReady = false
                                            },
                                            onDragCancel = {
                                                dragOffset = Offset.Zero
                                                dragVelX = 0f
                                                isRestoreDropReady = false
                                            }
                                        ) { change, amount ->
                                            change.consume()
                                            dragOffset += amount
                                            dragVelX = amount.x
                                            isRestoreDropReady = dragOffset.x > restoreThresholdPx
                                        }
                                    }
                                    .clickable { onUpdate(hiddenElements - item.id) }
                                    .padding(horizontal = 12.dp, vertical = 9.dp)
                            ) {
                                Text(
                                    text = item.label,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                // Right Column: active buttons in player
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .weight(1.08f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(18.dp))
                        .background(
                            if (isRestoreDropReady) MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                            else Color(0xFF0F131E).copy(alpha = 0.80f)
                        )
                        .border(
                            width = if (isRestoreDropReady) 1.5.dp else 1.dp,
                            color = if (isRestoreDropReady) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.12f),
                            shape = RoundedCornerShape(18.dp)
                        )
                        .padding(10.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    Text(
                        text = if (isRestoreDropReady) "Отпустите чтобы вернуть" else "Сейчас в плеере",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                        color = if (isRestoreDropReady) MaterialTheme.colorScheme.primary else Color.White
                    )
                    Text(
                        text = "Нажмите чтобы убрать",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary
                    )
                    activeItems.forEach { item ->
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(100.dp))
                                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f))
                                .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.55f), RoundedCornerShape(100.dp))
                                .clickable { onUpdate(hiddenElements + item.id) }
                                .padding(horizontal = 12.dp, vertical = 9.dp)
                        ) {
                            Text(
                                text = item.label,
                                style = MaterialTheme.typography.labelMedium,
                                color = Color.White,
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
