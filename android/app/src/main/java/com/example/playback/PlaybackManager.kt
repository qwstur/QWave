package com.example.playback

import android.content.ComponentName
import android.content.Context
import android.graphics.drawable.BitmapDrawable
import android.net.Uri
import android.util.LruCache
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.HttpDataSource
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.palette.graphics.Palette
import coil.Coil
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.example.QwstursApp
import com.example.data.model.CrossfadeDuration
import com.example.data.model.LyricsData
import com.example.data.model.RepeatModeState
import com.example.data.model.ResolvedStream
import com.example.data.model.StreamResolutionException
import com.example.data.model.StreamSource
import com.example.data.model.Track
import com.example.data.model.TrackUnavailableInfo
import com.example.data.model.TrackUnavailableKind
import com.example.data.model.upgradeArtworkUrl
import com.example.data.network.MultiSourceAudioClient
import com.example.data.repository.MusicRepository
import okhttp3.OkHttpClient
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.pow

data class ArtworkPaletteColors(
    val primaryGlow: Color,
    val secondaryGlow: Color,
    val surfaceTint: Color
)

data class PlaybackUiState(
    val queue: List<Track> = emptyList(),
    val currentIndex: Int = -1,
    val isPlaying: Boolean = false,
    val isResolvingStream: Boolean = false,
    val isBuffering: Boolean = false,
    val durationMs: Long = 0L,
    val isShuffleEnabled: Boolean = false,
    val repeatMode: RepeatModeState = RepeatModeState.OFF,
    val playbackSpeed: Float = 1.0f,
    val streamSource: StreamSource = StreamSource.UNKNOWN,
    val videoCanvasUrl: String? = null,
    val videoCanvasUserAgent: String? = null,
    val dynamicAccentColor: Color? = null,
    val artworkPalette: ArtworkPaletteColors? = null,
    val lyrics: LyricsData? = null,
    val isLyricsLoading: Boolean = false,
    val lyricsError: String? = null,
    val playbackError: String? = null,
    val unavailableTracks: Map<String, TrackUnavailableInfo> = emptyMap()
) {
    val currentTrack: Track?
        get() = queue.getOrNull(currentIndex)
}

class PlaybackManager(
    private val context: Context,
    private val repository: MusicRepository
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _state = MutableStateFlow(PlaybackUiState())
    val state: StateFlow<PlaybackUiState> = _state.asStateFlow()

    // Dedicated high-frequency position flow so only timeline/lyrics composables recompose on ticks
    private val _positionMs = MutableStateFlow(0L)
    val positionMs: StateFlow<Long> = _positionMs.asStateFlow()

    private val _notices = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val notices: SharedFlow<String> = _notices.asSharedFlow()

    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var mediaController: MediaController? = null
    private var controllerReady = CompletableDeferred<MediaController>()
    private var consecutiveAutoSkips: Int = 0
    private var failedTrackId: String? = null
    private val failedSourcesForTrack = mutableSetOf<StreamSource>()

    private var resolveJob: Job? = null
    private var prefetchJob: Job? = null
    private var lyricsJob: Job? = null
    private var paletteJob: Job? = null
    private var videoCanvasJob: Job? = null
    private var positionTickerJob: Job? = null
    private var volumeFadeJob: Job? = null
    private var stallWatchdogJob: Job? = null
    private var lastObservedPositionMs: Long = 0L

    @Volatile
    private var lastStallWatchdogArmMs: Long = 0L

    @Volatile
    private var hasReachedReadyForCurrentTrack: Boolean = false

    private var lastPrefetchWindowKey: String? = null

    @Volatile
    private var crossfadeDurationMs: Long = CrossfadeDuration.FOUR_SEC.durationMs

    @Volatile
    private var isTransitioningTrack: Boolean = false

    @Volatile
    private var expectedMediaId: String? = null

    @Volatile
    private var pendingFadeInMs: Long = 0L

    @Volatile
    private var endCrossfadeTriggeredForTrackId: String? = null

    @Volatile
    private var ecoModeEnabled: Boolean = false

    @Volatile
    private var isAppInForeground: Boolean = true

    private var loadGeneration: Long = 0L
    private val shuffleHistory = ArrayDeque<Int>()
    private val paletteCache = LruCache<String, ArtworkPaletteColors>(32)

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (isTransitioningTrack) return
            _state.update { it.copy(isPlaying = isPlaying) }
            if (isPlaying) {
                if ((mediaController?.currentPosition ?: 0L) > 0L) {
                    hasReachedReadyForCurrentTrack = true
                }
                armStallWatchdog(loadGeneration)
            } else if (mediaController?.playWhenReady != true && _state.value.playbackError == null) {
                clearStallWatchdog()
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (isTransitioningTrack) return
            val buffering = playbackState == Player.STATE_BUFFERING
            _state.update { it.copy(isBuffering = buffering) }
            if (buffering && mediaController?.playWhenReady == true) {
                armStallWatchdog(loadGeneration)
            }
            if (playbackState == Player.STATE_READY) {
                hasReachedReadyForCurrentTrack = true
                val controller = mediaController
                val realDur = controller?.duration?.takeIf { it > 0L }
                if (realDur != null) {
                    _state.update { it.copy(durationMs = realDur) }
                }
                val pendingSeek = pendingSeekAfterReadyMs
                if (pendingSeek != null && controller != null) {
                    pendingSeekAfterReadyMs = null
                    val targetPos = if (realDur != null && realDur > 1_200L) {
                        pendingSeek.coerceIn(0L, realDur - 350L)
                    } else {
                        pendingSeek.coerceAtLeast(0L)
                    }
                    if (kotlin.math.abs(controller.currentPosition - targetPos) > 1_200L) {
                        seekHoldPosMs = targetPos
                        seekHoldUntilMs = System.currentTimeMillis() + 650L
                        controller.seekTo(targetPos)
                        _positionMs.value = targetPos
                    }
                }
                val fadeIn = pendingFadeInMs
                if (fadeIn > 0L && controller != null && controller.playWhenReady) {
                    pendingFadeInMs = 0L
                    startVolumeFadeIn(controller, fadeIn)
                }
                prefetchUpcomingTracks()
            } else if (playbackState == Player.STATE_ENDED) {
                clearStallWatchdog()
                val currentTrack = _state.value.currentTrack
                val currentSource = _state.value.streamSource
                val ctrlDur = mediaController?.duration?.takeIf { it > 0L } ?: 0L
                val reachedPos = maxOf(mediaController?.currentPosition ?: 0L, lastObservedPositionMs)
                if (currentTrack != null &&
                    ctrlDur > 45_000L &&
                    reachedPos in 10_000L..(ctrlDur - 12_000L) &&
                    currentSource != StreamSource.UNKNOWN &&
                    currentSource != StreamSource.LOCAL_CACHE
                ) {
                    if (failedTrackId != currentTrack.id) {
                        failedTrackId = currentTrack.id
                        failedSourcesForTrack.clear()
                    }
                    failedSourcesForTrack.add(currentSource)
                    if (failedSourcesForTrack.size <= 2) {
                        repository.invalidateCachedStream(currentTrack.id)
                        loadAndPlayTrack(
                            track = currentTrack,
                            autoPlay = true,
                            excludedSources = failedSourcesForTrack.toSet(),
                            skipOutgoingFadeOut = true,
                            initialSeekMs = reachedPos
                        )
                        return
                    }
                }
                handleTrackCompleted()
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            if (isTransitioningTrack) return
            cancelVolumeFadeAndRestore()
            val failedTrack = _state.value.currentTrack
            val currentSource = _state.value.streamSource
            if (failedTrack != null) {
                val resumePosMs = if (
                    hasReachedReadyForCurrentTrack &&
                    mediaController?.currentMediaItem?.mediaId == failedTrack.id
                ) {
                    maxOf(
                        mediaController?.currentPosition ?: 0L,
                        lastObservedPositionMs,
                        _positionMs.value
                    ).coerceAtLeast(0L)
                } else {
                    0L
                }
                repository.invalidateCachedStream(failedTrack.id)
                if (currentSource != StreamSource.UNKNOWN && currentSource != StreamSource.LOCAL_CACHE) {
                    if (failedTrackId != failedTrack.id) {
                        failedTrackId = failedTrack.id
                        failedSourcesForTrack.clear()
                    }
                    failedSourcesForTrack.add(currentSource)
                    // Seamless automatic failover to another working music service (up to 2 retries)
                    if (failedSourcesForTrack.size <= 2) {
                        loadAndPlayTrack(
                            track = failedTrack,
                            autoPlay = true,
                            excludedSources = failedSourcesForTrack.toSet(),
                            skipOutgoingFadeOut = true,
                            initialSeekMs = resumePosMs
                        )
                        return
                    }
                }
            }
            val httpCause = findHttpInvalidResponseCause(error)
            val info = when {
                httpCause?.responseCode == 451 -> TrackUnavailableInfo(
                    kind = TrackUnavailableKind.GEO_BLOCKED,
                    detailMessage = "Источник вернул HTTP 451 — трек недоступен в вашем регионе.",
                    httpCode = 451
                )
                httpCause?.responseCode == 403 || httpCause?.responseCode == 410 -> TrackUnavailableInfo(
                    kind = TrackUnavailableKind.SOURCE_ERROR,
                    detailMessage = "Ссылка источника истекла или отклонена (HTTP ${httpCause.responseCode}).",
                    httpCode = httpCause.responseCode
                )
                else -> TrackUnavailableInfo(
                    kind = TrackUnavailableKind.SOURCE_ERROR,
                    detailMessage = "Не удалось воспроизвести поток. Нажмите «Повторить» или переключите трек."
                )
            }

            if (failedTrack != null) {
                markTrackUnavailableAndMaybeAdvance(failedTrack, info, autoAdvance = true)
            } else {
                _state.update {
                    it.copy(
                        isPlaying = false,
                        isBuffering = false,
                        playbackError = info.detailMessage
                    )
                }
            }
        }
    }

    init {
        MultiSourceAudioClient.setHlsCacheDir(File(context.cacheDir, "stream_tracks_cache"))
        observePlaybackSettings()
        connectController()
        startPositionTicker()
    }

    private fun observePlaybackSettings() {
        scope.launch {
            repository.settings
                .map { it.crossfadeDuration.durationMs to it.ecoModeEnabled }
                .distinctUntilChanged()
                .collect { (durationMs, eco) ->
                    crossfadeDurationMs = durationMs
                    ecoModeEnabled = eco
                    if (durationMs <= 0L) {
                        cancelVolumeFadeAndRestore()
                    }
                    if (eco) {
                        synchronized(paletteCache) { paletteCache.trimToSize(12) }
                    }
                }
        }
    }

    fun setAppInForeground(inForeground: Boolean) {
        isAppInForeground = inForeground
        if (inForeground) {
            mediaController?.let { controller ->
                if (controller.mediaItemCount > 0 &&
                    !isTransitioningTrack &&
                    hasReachedReadyForCurrentTrack &&
                    controller.currentMediaItem?.mediaId == expectedMediaId
                ) {
                    _positionMs.value = controller.currentPosition.coerceAtLeast(0L)
                }
            }
        }
    }

    fun setPlaybackSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.5f, 2.0f)
        _state.update { it.copy(playbackSpeed = clamped) }
        mediaController?.setPlaybackSpeed(clamped)
    }

    fun cyclePlaybackSpeed() {
        val current = _state.value.playbackSpeed
        val steps = listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f)
        val currentIdx = steps.indexOfFirst { kotlin.math.abs(it - current) < 0.05f }
        val next = steps[(currentIdx + 1) % steps.size]
        setPlaybackSpeed(next)
    }

    private fun connectController() {
        val sessionToken = SessionToken(
            context,
            ComponentName(context, QwstursPlaybackService::class.java)
        )
        val future = MediaController.Builder(context, sessionToken).buildAsync()
        controllerFuture = future
        future.addListener(
            {
                runCatching { future.get() }.onSuccess { controller ->
                    mediaController = controller
                    controller.volume = 1f
                    controller.setPlaybackSpeed(_state.value.playbackSpeed)
                    controller.addListener(playerListener)
                    if (!controllerReady.isCompleted) {
                        controllerReady.complete(controller)
                    }
                }.onFailure {
                    // Retry binding once cleanly if cold-start service bind raced
                    scope.launch {
                        delay(500L)
                        if (mediaController == null) {
                            connectController()
                        }
                    }
                }
            },
            ContextCompat.getMainExecutor(context)
        )
    }

    private fun startPositionTicker() {
        positionTickerJob?.cancel()
        positionTickerJob = scope.launch {
            while (isActive) {
                val controller = mediaController
                val isSameItem = controller?.currentMediaItem?.mediaId == expectedMediaId
                val activePlaying = controller != null && controller.isPlaying && !isTransitioningTrack && isSameItem
                if (controller != null &&
                    controller.mediaItemCount > 0 &&
                    !isTransitioningTrack &&
                    hasReachedReadyForCurrentTrack &&
                    isSameItem
                ) {
                    val pos = controller.currentPosition.coerceAtLeast(0L)
                    val dur = controller.duration.takeIf { it > 0L }
                        ?: _state.value.currentTrack?.durationMs
                        ?: 0L

                    val nowSeekMs = System.currentTimeMillis()
                    val effectivePos = if (nowSeekMs < seekHoldUntilMs && kotlin.math.abs(pos - seekHoldPosMs) > 1_200L) {
                        seekHoldPosMs
                    } else {
                        pos
                    }
                    if (isAppInForeground && _positionMs.value != effectivePos) {
                        _positionMs.value = effectivePos
                    }
                    if (kotlin.math.abs(effectivePos - lastObservedPositionMs) > 25L) {
                        lastObservedPositionMs = effectivePos
                        if (effectivePos >= 500L) consecutiveAutoSkips = 0
                        if (activePlaying && nowSeekMs - lastStallWatchdogArmMs >= 1_500L) {
                            armStallWatchdog(loadGeneration)
                        }
                    }
                    if (dur > 0L && _state.value.durationMs != dur) {
                        _state.update { it.copy(durationMs = dur) }
                    }

                    // Smooth automatic end-of-track crossfade
                    val currentState = _state.value
                    val currentTrack = currentState.currentTrack
                    val cfMs = crossfadeDurationMs
                    if (activePlaying &&
                        cfMs > 0L &&
                        currentTrack != null &&
                        currentState.repeatMode != RepeatModeState.ONE &&
                        dur > cfMs + 4_000L &&
                        hasNextTrackForAutoAdvance(currentState)
                    ) {
                        val remainingMs = dur - pos
                        if (remainingMs in 1L..cfMs) {
                            if (volumeFadeJob?.isActive != true) {
                                val fraction = (remainingMs.toFloat() / cfMs.toFloat()).coerceIn(0.02f, 1f)
                                controller.volume = fraction.pow(1.35f)
                            }
                            if (remainingMs <= 360L && endCrossfadeTriggeredForTrackId != currentTrack.id) {
                                endCrossfadeTriggeredForTrackId = currentTrack.id
                                skipNext(fromAutoEnd = true)
                            }
                        } else if (remainingMs > cfMs + 500L &&
                            volumeFadeJob?.isActive != true &&
                            controller.volume < 0.99f
                        ) {
                            controller.volume = 1f
                        }
                    }
                }
                // Adaptive battery-saving tick cadence:
                // - Background + paused: deep idle (2500ms)
                // - Background + playing: low-power cadence (1000ms, accelerates near crossfade)
                // - Eco-mode foreground: 450ms
                // - Standard foreground playing: 180ms
                val tickDelayMs = when {
                    !activePlaying && !isAppInForeground -> 2_500L
                    !activePlaying -> 1_100L
                    !isAppInForeground -> 1_000L
                    ecoModeEnabled -> 450L
                    else -> 150L
                }
                delay(tickDelayMs)
            }
        }
    }

    private fun hasNextTrackForAutoAdvance(state: PlaybackUiState): Boolean {
        if (state.queue.size <= 1) return false
        if (state.isShuffleEnabled || state.repeatMode == RepeatModeState.ALL) return true
        return findNextPlayableIndex(state, state.unavailableTracks, allowWrap = false) != null
    }

    private fun prefetchUpcomingTracks(forceRestart: Boolean = false) {
        val current = _state.value
        if (current.queue.size <= 1) return
        // Smart prefetch policy: pre-resolve & pre-warm 3 upcoming tracks on Wi-Fi, 2 on cellular, 1 (URL only) in Eco-Mode
        val isWifi = repository.isOnWifi()
        val maxPrefetch = when {
            ecoModeEnabled -> 1
            isWifi -> 3
            else -> 2
        }
        val candidates = buildList {
            val size = current.queue.size
            for (offset in 1 until size) {
                val rawIdx = current.currentIndex + offset
                val idx = when {
                    rawIdx < size -> rawIdx
                    current.repeatMode == RepeatModeState.ALL -> rawIdx % size
                    else -> break
                }
                val track = current.queue[idx]
                if (track.id !in current.unavailableTracks) {
                    add(track)
                }
                if (this.size >= maxPrefetch) break
            }
        }
        if (candidates.isEmpty()) return

        val windowKey = candidates.joinToString("|") { it.id }
        // Never cancel an already in-flight prefetch for the exact same upcoming tracks!
        if (!forceRestart && windowKey == lastPrefetchWindowKey && prefetchJob?.isActive == true) {
            return
        }
        lastPrefetchWindowKey = windowKey

        prefetchJob?.cancel()
        prefetchJob = scope.launch(Dispatchers.IO) {
            runCatching {
                repository.prefetchStreams(
                    tracks = candidates,
                    warmAudioBytes = !ecoModeEnabled,
                    prefetchLyrics = true
                )
            }
        }
    }

    fun playQueue(tracks: List<Track>, startIndex: Int = 0) {
        if (tracks.isEmpty()) return
        consecutiveAutoSkips = 0
        shuffleHistory.clear()
        val safeIndex = startIndex.coerceIn(0, tracks.lastIndex)
        val target = tracks[safeIndex]
        _positionMs.value = 0L
        _state.update {
            it.copy(
                queue = tracks,
                currentIndex = safeIndex,
                durationMs = target.durationMs,
                playbackError = null
            )
        }
        loadAndPlayTrack(target, autoPlay = true)
    }

    fun appendToQueue(newTracks: List<Track>): Int {
        if (newTracks.isEmpty()) return 0
        var addedCount = 0
        _state.update { current ->
            val existingIds = current.queue.asSequence().map { it.id }.toHashSet()
            val toAdd = newTracks.filter { it.id !in existingIds }
            if (toAdd.isEmpty()) return@update current
            addedCount = toAdd.size
            current.copy(queue = current.queue + toAdd)
        }
        if (addedCount > 0) {
            prefetchUpcomingTracks()
        }
        return addedCount
    }

    fun clearUnavailableMark(trackId: String) {
        _state.update { current ->
            if (trackId !in current.unavailableTracks) current
            else current.copy(unavailableTracks = current.unavailableTracks - trackId)
        }
    }

    fun addToQueueNext(track: Track) {
        _state.update { current ->
            if (current.queue.isEmpty()) {
                return@update current
            }
            val mutable = current.queue.toMutableList()
            val insertAt = (current.currentIndex + 1).coerceAtMost(mutable.size)
            mutable.add(insertAt, track)
            current.copy(queue = mutable)
        }
        if (_state.value.queue.isEmpty()) {
            playQueue(listOf(track), 0)
        } else {
            prefetchUpcomingTracks()
        }
    }

    fun jumpToQueueIndex(index: Int) {
        val current = _state.value
        val track = current.queue.getOrNull(index) ?: return
        val knownUnavailable = current.unavailableTracks[track.id]
        if (knownUnavailable != null && current.currentIndex != index) {
            _notices.tryEmit("${knownUnavailable.kind.badgeLabel} · ${track.title}: ${knownUnavailable.detailMessage}")
            return
        }
        consecutiveAutoSkips = 0
        _positionMs.value = 0L
        _state.update {
            it.copy(
                currentIndex = index,
                durationMs = track.durationMs,
                playbackError = null
            )
        }
        loadAndPlayTrack(track, autoPlay = true)
    }

    fun removeFromQueue(index: Int) {
        val current = _state.value
        if (index !in current.queue.indices) return
        val mutable = current.queue.toMutableList()
        mutable.removeAt(index)
        if (mutable.isEmpty()) {
            loadGeneration++
            isTransitioningTrack = false
            resolveJob?.cancel()
            cancelVolumeFadeAndRestore()
            mediaController?.stop()
            mediaController?.clearMediaItems()
            _positionMs.value = 0L
            _state.value = PlaybackUiState(unavailableTracks = current.unavailableTracks)
            return
        }
        when {
            index < current.currentIndex -> {
                _state.update { it.copy(queue = mutable, currentIndex = current.currentIndex - 1) }
            }
            index == current.currentIndex -> {
                val nextIdx = index.coerceAtMost(mutable.lastIndex)
                _positionMs.value = 0L
                _state.update { it.copy(queue = mutable, currentIndex = nextIdx) }
                loadAndPlayTrack(mutable[nextIdx], autoPlay = current.isPlaying)
            }
            else -> {
                _state.update { it.copy(queue = mutable) }
            }
        }
    }

    fun togglePlayPause() {
        val controller = mediaController ?: return
        if (_state.value.currentTrack == null) return
        if (controller.isPlaying) {
            clearStallWatchdog()
            val fadeOutMs = if (crossfadeDurationMs > 0L) 150L else 0L
            if (fadeOutMs > 0L) {
                volumeFadeJob?.cancel()
                volumeFadeJob = scope.launch {
                    val startVol = controller.volume.coerceIn(0.05f, 1f)
                    fadeVolume(controller, startVol, 0f, fadeOutMs, power = 1.2f)
                    controller.pause()
                    controller.volume = 1f
                }
            } else {
                cancelVolumeFadeAndRestore()
                controller.pause()
            }
        } else {
            if (controller.playbackState == Player.STATE_IDLE || controller.mediaItemCount == 0) {
                _state.value.currentTrack?.let { loadAndPlayTrack(it, autoPlay = true) }
            } else {
                val fadeInMs = if (crossfadeDurationMs > 0L) 220L else 0L
                if (fadeInMs > 0L) {
                    controller.volume = 0.05f
                    controller.play()
                    startVolumeFadeIn(controller, fadeInMs)
                } else {
                    cancelVolumeFadeAndRestore()
                    controller.play()
                }
            }
        }
    }

    fun retryCurrentTrack() {
        val track = _state.value.currentTrack ?: return
        repository.invalidateCachedStream(track.id)
        clearUnavailableMark(track.id)
        consecutiveAutoSkips = 0
        loadAndPlayTrack(track, autoPlay = true, skipOutgoingFadeOut = true)
    }

    private var seekHoldUntilMs = 0L
    private var seekHoldPosMs = 0L

    @Volatile
    private var pendingSeekAfterReadyMs: Long? = null

    fun seekTo(positionMs: Long) {
        val realDur = mediaController?.duration?.takeIf { it > 0L }
            ?: _state.value.durationMs.takeIf { it > 0L }
        val clamped = if (realDur != null && realDur > 1_200L) {
            positionMs.coerceIn(0L, realDur - 350L)
        } else {
            positionMs.coerceAtLeast(0L)
        }
        seekHoldPosMs = clamped
        seekHoldUntilMs = System.currentTimeMillis() + 650L
        pendingSeekAfterReadyMs = null
        endCrossfadeTriggeredForTrackId = null
        cancelVolumeFadeAndRestore()
        mediaController?.seekTo(clamped)
        _positionMs.value = clamped
    }

    fun skipNext() {
        skipNext(fromAutoEnd = false, keepConsecutiveSkips = false)
    }

    private fun skipNext(fromAutoEnd: Boolean, keepConsecutiveSkips: Boolean = false) {
        val current = _state.value
        if (current.queue.isEmpty()) return

        val nextIndex: Int? = if (current.isShuffleEnabled && current.queue.size > 1) {
            val playablePool = current.queue.indices.filter {
                it != current.currentIndex && current.queue[it].id !in current.unavailableTracks
            }
            when {
                playablePool.isNotEmpty() -> playablePool.random()
                !fromAutoEnd -> current.queue.indices.filter { it != current.currentIndex }.randomOrNull()
                else -> null
            }
        } else {
            val playable = findNextPlayableIndex(
                state = current,
                unavailable = current.unavailableTracks,
                allowWrap = current.repeatMode == RepeatModeState.ALL
            )
            when {
                playable != null -> playable
                !fromAutoEnd -> {
                    val immediate = current.currentIndex + 1
                    when {
                        immediate < current.queue.size -> immediate
                        current.repeatMode == RepeatModeState.ALL -> 0
                        else -> null
                    }
                }
                else -> null
            }
        }

        if (nextIndex == null) {
            if (fromAutoEnd) {
                cancelVolumeFadeAndRestore()
                _state.update { it.copy(isPlaying = false) }
            }
            return
        }

        if (current.isShuffleEnabled && current.currentIndex in current.queue.indices) {
            shuffleHistory.addLast(current.currentIndex)
            while (shuffleHistory.size > 50) shuffleHistory.removeFirst()
        }

        val target = current.queue[nextIndex]
        if (!fromAutoEnd && target.id in current.unavailableTracks) {
            clearUnavailableMark(target.id)
        }

        if (!keepConsecutiveSkips) {
            consecutiveAutoSkips = 0
        }
        _positionMs.value = 0L
        _state.update {
            it.copy(
                currentIndex = nextIndex,
                durationMs = target.durationMs,
                playbackError = null
            )
        }

        val cfMs = crossfadeDurationMs
        val autoFadeInMs = if (fromAutoEnd && cfMs > 0L) {
            (cfMs * 55L / 100L).coerceIn(700L, 2_400L)
        } else {
            0L
        }

        loadAndPlayTrack(
            track = target,
            autoPlay = true,
            incomingFadeInMs = autoFadeInMs,
            skipOutgoingFadeOut = fromAutoEnd
        )
    }

    fun skipPrevious() {
        val current = _state.value
        if (current.queue.isEmpty()) return
        if (_positionMs.value > 3_500L) {
            seekTo(0L)
            return
        }

        val prevIndex: Int = if (current.isShuffleEnabled && shuffleHistory.isNotEmpty()) {
            var popped: Int? = null
            while (shuffleHistory.isNotEmpty()) {
                val candidate = shuffleHistory.removeLast()
                if (candidate in current.queue.indices && candidate != current.currentIndex) {
                    popped = candidate
                    break
                }
            }
            popped ?: findPreviousPlayableIndex(
                state = current,
                unavailable = current.unavailableTracks,
                allowWrap = current.repeatMode == RepeatModeState.ALL
            ) ?: (current.currentIndex - 1).coerceAtLeast(0)
        } else {
            findPreviousPlayableIndex(
                state = current,
                unavailable = current.unavailableTracks,
                allowWrap = current.repeatMode == RepeatModeState.ALL
            ) ?: if (current.currentIndex > 0) {
                current.currentIndex - 1
            } else if (current.repeatMode == RepeatModeState.ALL) {
                current.queue.lastIndex
            } else {
                0
            }
        }

        val target = current.queue[prevIndex]
        if (target.id in current.unavailableTracks) {
            clearUnavailableMark(target.id)
        }
        consecutiveAutoSkips = 0
        _positionMs.value = 0L
        _state.update {
            it.copy(
                currentIndex = prevIndex,
                durationMs = target.durationMs,
                playbackError = null
            )
        }
        loadAndPlayTrack(target, autoPlay = true)
    }

    fun toggleShuffle() {
        _state.update { it.copy(isShuffleEnabled = !it.isShuffleEnabled) }
    }

    fun cycleRepeatMode() {
        _state.update {
            val next = when (it.repeatMode) {
                RepeatModeState.OFF -> RepeatModeState.ALL
                RepeatModeState.ALL -> RepeatModeState.ONE
                RepeatModeState.ONE -> RepeatModeState.OFF
            }
            it.copy(repeatMode = next)
        }
    }

    fun toggleLikeCurrentTrack() {
        val track = _state.value.currentTrack ?: return
        scope.launch {
            val newLiked = repository.toggleLike(track)
            updateTrackInQueue(track.id) { it.copy(isLiked = newLiked) }
            if (newLiked && !track.isDownloaded) {
                val currentSettings = withContext(Dispatchers.IO) {
                    repository.settingsStore.settingsFlow.firstOrNull()
                } ?: com.example.data.model.AppSettings()
                if (repository.shouldAutoDownloadOnLike(currentSettings)) {
                    _notices.tryEmit("Автоскачивание «${track.title}» в офлайн…")
                    launch(Dispatchers.IO) {
                        val dlRes = repository.downloadTrack(track.copy(isLiked = true))
                        dlRes.onSuccess { file ->
                            withContext(Dispatchers.Main) {
                                updateTrackInQueue(track.id) {
                                    it.copy(localFilePath = file.absolutePath, fileSizeBytes = file.length())
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    fun syncTrackLikeInQueue(trackId: String, liked: Boolean) {
        updateTrackInQueue(trackId) { it.copy(isLiked = liked) }
    }

    fun refreshLyricsForCurrentTrack() {
        val track = _state.value.currentTrack ?: return
        fetchLyricsForTrack(track, forceRefresh = true)
    }

    private fun updateTrackInQueue(trackId: String, transform: (Track) -> Track) {
        _state.update { current ->
            current.copy(queue = current.queue.map { if (it.id == trackId) transform(it) else it })
        }
    }

    private fun handleTrackCompleted() {
        val current = _state.value
        when (current.repeatMode) {
            RepeatModeState.ONE -> {
                endCrossfadeTriggeredForTrackId = null
                cancelVolumeFadeAndRestore()
                seekTo(0L)
                mediaController?.play()
            }
            RepeatModeState.ALL -> skipNext(fromAutoEnd = true)
            RepeatModeState.OFF -> {
                if (hasNextTrackForAutoAdvance(current)) {
                    skipNext(fromAutoEnd = true)
                } else {
                    cancelVolumeFadeAndRestore()
                    _state.update { it.copy(isPlaying = false) }
                }
            }
        }
    }

    private fun loadAndPlayTrack(
        track: Track,
        autoPlay: Boolean,
        excludedSources: Set<StreamSource> = emptySet(),
        incomingFadeInMs: Long = 0L,
        skipOutgoingFadeOut: Boolean = false,
        initialSeekMs: Long = 0L
    ) {
        val existingController = mediaController
        val myGen = ++loadGeneration
        clearStallWatchdog()
        lastObservedPositionMs = 0L
        hasReachedReadyForCurrentTrack = false
        isTransitioningTrack = true
        expectedMediaId = track.id
        endCrossfadeTriggeredForTrackId = null
        seekHoldUntilMs = 0L
        seekHoldPosMs = 0L
        val targetStartPosMs = initialSeekMs.takeIf { it > 1_000L } ?: 0L
        pendingSeekAfterReadyMs = targetStartPosMs.takeIf { it > 0L }
        _positionMs.value = targetStartPosMs

        if (excludedSources.isEmpty()) {
            failedTrackId = track.id
            failedSourcesForTrack.clear()
            extractDynamicColor(upgradeArtworkUrl(track.coverUrl))
            fetchLyricsForTrack(track)
        }

        resolveJob?.cancel()
        videoCanvasJob?.cancel()
        volumeFadeJob?.cancel()

        // TRUE 0ms FAST-PATH: local file OR complete stream cache OR active progressive session (>= 64 KB ready)
        val instantLocalStream = if (excludedSources.isEmpty()) {
            repository.getInstantPlayableStreamIfReady(track)
        } else {
            null
        }
        val instantStream = instantLocalStream

        val cfMs = crossfadeDurationMs
        val isAutoCrossfade = skipOutgoingFadeOut && incomingFadeInMs > 0L
        val wasAudiblyPlaying = existingController != null && existingController.isPlaying && (isAutoCrossfade || instantStream != null)
        if (!isAutoCrossfade && instantStream == null && existingController != null) {
            // Stop outgoing song immediately when switching to an online track that needs downloading
            existingController.pause()
        }
        val fadeOutMs = when {
            !wasAudiblyPlaying -> 0L
            instantLocalStream != null -> if (cfMs > 0L) 110L else 0L
            else -> 0L
        }

        val desiredFadeInMs = when {
            !autoPlay -> 0L
            incomingFadeInMs > 0L -> incomingFadeInMs
            wasAudiblyPlaying && cfMs > 0L -> (cfMs * 35L / 100L).coerceIn(400L, 1_300L)
            cfMs > 0L -> (cfMs * 22L / 100L).coerceIn(280L, 700L)
            else -> 100L
        }

        _state.update {
            it.copy(
                // Show loading while downloading the full track, NEVER when complete local cache exists
                isResolvingStream = instantStream == null,
                isPlaying = if (!isAutoCrossfade && instantStream == null) false else it.isPlaying,
                isBuffering = false,
                playbackError = null,
                videoCanvasUrl = null,
                streamSource = instantStream?.source
                    ?: if (track.isDownloaded) StreamSource.LOCAL_CACHE else StreamSource.UNKNOWN
            )
        }

        // Smoothly fade out outgoing track in parallel with resolving the new track
        val fadeOutJob: Job? = if (fadeOutMs > 0L && existingController != null) {
            scope.launch {
                val startVol = existingController.volume.coerceIn(0.05f, 1f)
                fadeVolume(existingController, startVol, 0f, fadeOutMs, power = 1.4f)
                if (myGen == loadGeneration) {
                    existingController.pause()
                }
            }.also { volumeFadeJob = it }
        } else {
            if (existingController != null && existingController.isPlaying && !skipOutgoingFadeOut) {
                existingController.pause()
            }
            null
        }

        resolveJob = scope.launch {
            val result = if (instantStream != null) {
                Result.success(instantStream)
            } else {
                repository.resolveAndStreamWithLocalCache(track, excludedSources = excludedSources)
            }
            if (myGen != loadGeneration) return@launch

            val controller = mediaController ?: withTimeoutOrNull(8_000L) {
                controllerReady.await()
            }
            if (myGen != loadGeneration) return@launch
            if (controller == null) {
                isTransitioningTrack = false
                _state.update {
                    it.copy(
                        isResolvingStream = false,
                        isBuffering = false,
                        playbackError = "Аудиосервис запускается — нажмите «Повторить»."
                    )
                }
                return@launch
            }

            fadeOutJob?.join()
            if (myGen != loadGeneration) return@launch

            result.onSuccess { rawStream ->
                val rawIsHls = rawStream.mimeType?.contains("mpegurl", ignoreCase = true) == true ||
                    rawStream.audioUrl.contains(".m3u8", ignoreCase = true)
                val stream = if (rawIsHls && rawStream.audioUrl.startsWith("http", ignoreCase = true)) {
                    cacheHlsStreamLocally(track, rawStream) ?: rawStream
                } else {
                    rawStream
                }
                if (myGen != loadGeneration) return@launch

                val metadata = MediaMetadata.Builder()
                    .setTitle(track.title)
                    .setArtist(track.artist)
                    .setAlbumTitle(track.album)
                    .apply {
                        upgradeArtworkUrl(track.coverUrl)?.let { setArtworkUri(Uri.parse(it)) }
                    }
                    .build()

                val isHls = stream.mimeType?.contains("mpegurl", ignoreCase = true) == true ||
                    stream.audioUrl.contains(".m3u8", ignoreCase = true)
                val mediaItem = MediaItem.Builder()
                    .setMediaId(track.id)
                    .setUri(stream.audioUrl)
                    .apply {
                        if (isHls) setMimeType(MimeTypes.APPLICATION_M3U8)
                    }
                    .setMediaMetadata(metadata)
                    .build()

                pendingFadeInMs = desiredFadeInMs
                controller.volume = if (desiredFadeInMs > 0L) 0.02f else 1f
                controller.setPlaybackSpeed(_state.value.playbackSpeed)
                controller.setMediaItem(mediaItem, targetStartPosMs)
                controller.prepare()
                isTransitioningTrack = false

                if (autoPlay) {
                    controller.play()
                    armStallWatchdog(myGen)
                    if (controller.playbackState == Player.STATE_READY && pendingFadeInMs > 0L) {
                        val fadeIn = pendingFadeInMs
                        pendingFadeInMs = 0L
                        startVolumeFadeIn(controller, fadeIn)
                    }
                } else {
                    controller.volume = 1f
                    pendingFadeInMs = 0L
                }

                _state.update {
                    it.copy(
                        isResolvingStream = false,
                        streamSource = stream.source,
                        videoCanvasUrl = stream.videoCanvasUrl,
                        videoCanvasUserAgent = stream.videoCanvasUserAgent,
                        playbackError = null,
                        unavailableTracks = it.unavailableTracks - track.id
                    )
                }

                // Immediately kick off multithreaded next-3-track preload as soon as current stream starts preparing
                prefetchUpcomingTracks()

                // Load Video Canvas asynchronously AFTER audio has already started (never blocks offline/online start!)
                if (stream.videoCanvasUrl == null && !ecoModeEnabled) {
                    videoCanvasJob = scope.launch(Dispatchers.IO) {
                        val canvasInfo = repository.resolveVideoCanvasDetailedAsync(track)
                        if (canvasInfo != null && myGen == loadGeneration) {
                            withContext(Dispatchers.Main) {
                                _state.update {
                                    it.copy(
                                        videoCanvasUrl = canvasInfo.first,
                                        videoCanvasUserAgent = canvasInfo.second
                                    )
                                }
                            }
                        }
                    }
                }
            }.onFailure { err ->
                isTransitioningTrack = false
                cancelVolumeFadeAndRestore()
                val info = when (err) {
                    is StreamResolutionException -> err.unavailableInfo
                    else -> TrackUnavailableInfo(
                        kind = TrackUnavailableKind.SOURCE_ERROR,
                        detailMessage = err.message ?: "Не удалось загрузить трек «${track.title}»"
                    )
                }
                markTrackUnavailableAndMaybeAdvance(track, info, autoAdvance = autoPlay)
            }
        }
    }

    private fun startVolumeFadeIn(controller: MediaController, durationMs: Long) {
        volumeFadeJob?.cancel()
        if (durationMs <= 0L) {
            controller.volume = 1f
            return
        }
        volumeFadeJob = scope.launch {
            val startVol = controller.volume.coerceIn(0.02f, 0.95f)
            fadeVolume(controller, startVol, 1f, durationMs, power = 0.85f)
            controller.volume = 1f
        }
    }

    private suspend fun fadeVolume(
        controller: MediaController,
        fromVolume: Float,
        toVolume: Float,
        durationMs: Long,
        power: Float
    ) {
        val stepMs = 25L
        val steps = (durationMs / stepMs).toInt().coerceAtLeast(1)
        for (step in 1..steps) {
            val linearT = step.toFloat() / steps.toFloat()
            val curvedT = linearT.pow(power)
            val vol = (fromVolume + (toVolume - fromVolume) * curvedT).coerceIn(0f, 1f)
            controller.volume = vol
            delay(stepMs)
        }
        controller.volume = toVolume.coerceIn(0f, 1f)
    }

    private fun cancelVolumeFadeAndRestore() {
        volumeFadeJob?.cancel()
        volumeFadeJob = null
        pendingFadeInMs = 0L
        mediaController?.volume = 1f
    }

    private fun markTrackUnavailableAndMaybeAdvance(
        track: Track,
        info: TrackUnavailableInfo,
        autoAdvance: Boolean
    ) {
        val updatedMap = _state.value.unavailableTracks + (track.id to info)
        _state.update {
            it.copy(
                isResolvingStream = false,
                isBuffering = false,
                isPlaying = false,
                playbackError = "${info.kind.badgeLabel}: ${info.detailMessage}",
                unavailableTracks = updatedMap
            )
        }

        val current = _state.value
        val nextPlayableIndex = if (autoAdvance && current.queue.size > 1 && consecutiveAutoSkips < 3) {
            findNextPlayableIndex(
                state = current,
                unavailable = updatedMap,
                allowWrap = current.repeatMode == RepeatModeState.ALL
            )
        } else {
            null
        }

        if (nextPlayableIndex != null) {
            consecutiveAutoSkips++
            val nextTrack = current.queue[nextPlayableIndex]
            _notices.tryEmit("${info.kind.badgeLabel} («${track.title}») — переходим к «${nextTrack.title}»")
            _positionMs.value = 0L
            _state.update {
                it.copy(
                    currentIndex = nextPlayableIndex,
                    durationMs = nextTrack.durationMs,
                    playbackError = null
                )
            }
            loadAndPlayTrack(nextTrack, autoPlay = true, skipOutgoingFadeOut = true)
        } else {
            _notices.tryEmit("${info.kind.badgeLabel} · ${track.title}: ${info.detailMessage}")
        }
    }

    private fun clearStallWatchdog() {
        stallWatchdogJob?.cancel()
        stallWatchdogJob = null
    }

    private fun armStallWatchdog(expectedGen: Long) {
        clearStallWatchdog()
        lastStallWatchdogArmMs = System.currentTimeMillis()
        val current = _state.value
        val canFailover = hasReachedReadyForCurrentTrack &&
            current.streamSource != StreamSource.LOCAL_CACHE &&
            current.streamSource != StreamSource.UNKNOWN &&
            failedSourcesForTrack.size < 2
        if (expectedGen != loadGeneration || (!hasNextTrackForAutoAdvance(current) && !canFailover)) return

        val timeoutMs = when {
            current.playbackError != null -> 2_500L
            hasReachedReadyForCurrentTrack -> 8_500L
            else -> 10_000L
        }
        stallWatchdogJob = scope.launch {
            delay(timeoutMs)
            if (expectedGen != loadGeneration || isTransitioningTrack) return@launch
            val controller = mediaController
            val latestState = _state.value
            val isIntentionalPause = controller?.playWhenReady == false && latestState.playbackError == null
            if (isIntentionalPause) return@launch

            val pos = controller?.currentPosition ?: 0L
            val stuck = latestState.playbackError != null ||
                latestState.isBuffering ||
                controller?.isPlaying != true ||
                kotlin.math.abs(pos - lastObservedPositionMs) <= 25L
            if (!stuck) return@launch

            val currentTrack = latestState.currentTrack
            val currentSource = latestState.streamSource
            if (currentTrack != null &&
                hasReachedReadyForCurrentTrack &&
                currentSource != StreamSource.LOCAL_CACHE &&
                currentSource != StreamSource.UNKNOWN
            ) {
                if (failedTrackId != currentTrack.id) {
                    failedTrackId = currentTrack.id
                    failedSourcesForTrack.clear()
                }
                failedSourcesForTrack.add(currentSource)
                if (failedSourcesForTrack.size <= 2) {
                    val resumePosMs = maxOf(pos, lastObservedPositionMs, _positionMs.value).coerceAtLeast(0L)
                    repository.invalidateCachedStream(currentTrack.id)
                    loadAndPlayTrack(
                        track = currentTrack,
                        autoPlay = true,
                        excludedSources = failedSourcesForTrack.toSet(),
                        skipOutgoingFadeOut = true,
                        initialSeekMs = resumePosMs
                    )
                    return@launch
                }
            }

            if (!hasNextTrackForAutoAdvance(latestState)) return@launch
            val maxSkips = latestState.queue.size.coerceAtMost(6)
            if (consecutiveAutoSkips >= maxSkips) {
                _notices.tryEmit("Не удалось воспроизвести несколько треков подряд")
                return@launch
            }
            consecutiveAutoSkips++
            _notices.tryEmit("Трек не играет — включаю следующий")
            skipNext(fromAutoEnd = false, keepConsecutiveSkips = true)
        }
    }

    private suspend fun cacheHlsStreamLocally(track: Track, stream: ResolvedStream): ResolvedStream? =
        withContext(Dispatchers.IO) {
            runCatching {
                val app = context.applicationContext as? QwstursApp
                val client = (app?.mediaOkHttpClient ?: OkHttpClient()).newBuilder()
                    .connectTimeout(4000, TimeUnit.MILLISECONDS)
                    .readTimeout(8000, TimeUnit.MILLISECONDS)
                    .callTimeout(25000, TimeUnit.MILLISECONDS)
                    .build()
                val cacheDir = File(context.cacheDir, "stream_tracks_cache").apply { mkdirs() }
                val hash = MessageDigest.getInstance("SHA-256")
                    .digest(track.id.toByteArray(Charsets.UTF_8))
                    .joinToString("") { "%02x".format(it) }
                val partFile = File(cacheDir, "${hash}__${stream.source.name}_${System.currentTimeMillis()}.part")
                val minBytes = if (track.durationMs >= 75_000L) 650L * 1024L else 16_384L
                val headers = buildMap {
                    put("User-Agent", stream.audioUserAgent ?: MultiSourceAudioClient.WEB_USER_AGENT)
                }
                val tmpTarget = File(cacheDir, "${hash}__${stream.source.name}.hls_tmp")
                val dl = MultiSourceAudioClient.downloadHlsToFileWithClient(
                    client = client,
                    m3u8Url = stream.audioUrl,
                    partFile = partFile,
                    targetFile = tmpTarget,
                    headers = headers,
                    minBytes = minBytes
                ).getOrNull() ?: return@runCatching null

                val ext = if (dl.mimeType == "audio/mp4") "m4a" else "mp3"
                val finalFile = File(cacheDir, "${hash}__${stream.source.name}.$ext")
                if (finalFile.exists()) runCatching { finalFile.delete() }
                if (!tmpTarget.renameTo(finalFile)) {
                    tmpTarget.copyTo(finalFile, overwrite = true)
                    runCatching { tmpTarget.delete() }
                }
                stream.copy(
                    audioUrl = finalFile.toURI().toString(),
                    audioUserAgent = null,
                    mimeType = dl.mimeType
                )
            }.getOrNull()
        }

    private fun findNextPlayableIndex(
        state: PlaybackUiState,
        unavailable: Map<String, TrackUnavailableInfo>,
        allowWrap: Boolean = state.repeatMode == RepeatModeState.ALL
    ): Int? {
        if (state.queue.size <= 1) return null
        val size = state.queue.size
        for (offset in 1 until size) {
            val idx = state.currentIndex + offset
            if (idx < size) {
                if (state.queue[idx].id !in unavailable) return idx
            } else if (allowWrap) {
                val wrapped = idx % size
                if (state.queue[wrapped].id !in unavailable) return wrapped
            }
        }
        return null
    }

    private fun findPreviousPlayableIndex(
        state: PlaybackUiState,
        unavailable: Map<String, TrackUnavailableInfo>,
        allowWrap: Boolean = state.repeatMode == RepeatModeState.ALL
    ): Int? {
        if (state.queue.size <= 1) return null
        val size = state.queue.size
        for (offset in 1 until size) {
            val idx = state.currentIndex - offset
            if (idx >= 0) {
                if (state.queue[idx].id !in unavailable) return idx
            } else if (allowWrap) {
                val wrapped = ((idx % size) + size) % size
                if (state.queue[wrapped].id !in unavailable) return wrapped
            }
        }
        return null
    }

    private fun findHttpInvalidResponseCause(error: Throwable): HttpDataSource.InvalidResponseCodeException? {
        var cur: Throwable? = error
        var depth = 0
        while (cur != null && depth < 8) {
            if (cur is HttpDataSource.InvalidResponseCodeException) return cur
            cur = cur.cause
            depth++
        }
        return null
    }

    private fun fetchLyricsForTrack(track: Track, forceRefresh: Boolean = false) {
        lyricsJob?.cancel()
        _state.update {
            it.copy(
                lyrics = null,
                isLyricsLoading = true,
                lyricsError = null
            )
        }
        lyricsJob = scope.launch {
            val result = repository.getOrFetchLyrics(track, forceRefresh = forceRefresh)
            if (_state.value.currentTrack?.id != track.id) return@launch
            result.onSuccess { data ->
                _state.update {
                    it.copy(
                        lyrics = data,
                        isLyricsLoading = false,
                        lyricsError = null
                    )
                }
            }.onFailure { err ->
                _state.update {
                    it.copy(
                        lyrics = null,
                        isLyricsLoading = false,
                        lyricsError = err.message ?: "Текст не найден"
                    )
                }
            }
        }
    }

    private fun extractDynamicColor(coverUrl: String?) {
        paletteJob?.cancel()
        if (coverUrl.isNullOrBlank()) {
            _state.update { it.copy(dynamicAccentColor = null, artworkPalette = null) }
            return
        }
        val cachedPalette = synchronized(paletteCache) { paletteCache.get(coverUrl) }
        if (cachedPalette != null) {
            _state.update {
                it.copy(
                    dynamicAccentColor = cachedPalette.primaryGlow,
                    artworkPalette = cachedPalette
                )
            }
            return
        }
        paletteJob = scope.launch(Dispatchers.IO) {
            val extracted = runCatching {
                val loader = Coil.imageLoader(context)
                val req = ImageRequest.Builder(context)
                    .data(coverUrl)
                    .allowHardware(false)
                    .size(160)
                    .build()
                val res = loader.execute(req) as? SuccessResult
                val bitmap = (res?.drawable as? BitmapDrawable)?.bitmap ?: return@runCatching null
                val palette = Palette.from(bitmap)
                    .maximumColorCount(16)
                    .generate()

                val primarySwatch = palette.vibrantSwatch
                    ?: palette.lightVibrantSwatch
                    ?: palette.dominantSwatch
                    ?: palette.mutedSwatch
                val secondarySwatch = palette.darkVibrantSwatch
                    ?: palette.mutedSwatch
                    ?: palette.darkMutedSwatch
                    ?: primarySwatch
                val surfaceSwatch = palette.darkMutedSwatch
                    ?: palette.mutedSwatch
                    ?: secondarySwatch

                val primaryColor = primarySwatch?.rgb?.let { liftDarkCoverColor(Color(it)) }
                    ?: return@runCatching null
                val secondaryColor = secondarySwatch?.rgb?.let { liftDarkCoverColor(Color(it)) }
                    ?: primaryColor
                val surfaceColor = surfaceSwatch?.rgb?.let { liftDarkCoverColor(Color(it), minLightness = 0.22f) }
                    ?: secondaryColor

                ArtworkPaletteColors(
                    primaryGlow = primaryColor,
                    secondaryGlow = secondaryColor,
                    surfaceTint = surfaceColor
                )
            }.getOrNull()

            if (extracted != null) {
                synchronized(paletteCache) {
                    paletteCache.put(coverUrl, extracted)
                }
            }

            withContext(Dispatchers.Main) {
                _state.update {
                    it.copy(
                        dynamicAccentColor = extracted?.primaryGlow,
                        artworkPalette = extracted
                    )
                }
            }
        }
    }

    private fun liftDarkCoverColor(color: Color, minLightness: Float = 0.30f): Color {
        if (color.luminance() >= 0.08f) return color
        val argb = android.graphics.Color.argb(
            (color.alpha * 255f).toInt().coerceIn(0, 255),
            (color.red * 255f).toInt().coerceIn(0, 255),
            (color.green * 255f).toInt().coerceIn(0, 255),
            (color.blue * 255f).toInt().coerceIn(0, 255)
        )
        val hsl = FloatArray(3)
        ColorUtils.colorToHSL(argb, hsl)
        if (hsl[2] < minLightness) {
            hsl[2] = minLightness
        }
        if (hsl[1] in 0.02f..0.24f) {
            hsl[1] = 0.28f
        }
        return Color(ColorUtils.HSLToColor(hsl))
    }
}
