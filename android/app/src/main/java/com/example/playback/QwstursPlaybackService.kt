package com.example.playback

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.FileDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.cache.CacheDataSink
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.example.MainActivity
import com.example.QwstursApp
import com.example.data.network.MultiSourceAudioClient

class QwstursPlaybackService : MediaSessionService() {

    private var mediaSession: MediaSession? = null
    private var exoPlayer: ExoPlayer? = null

    @OptIn(UnstableApi::class)
    override fun onCreate() {
        super.onCreate()

        val app = application as? QwstursApp

        // HTTP/2 OkHttpDataSource sharing the app's warm TLS connection pool (falls back to DefaultHttpDataSource if needed)
        val httpDataSourceFactory: DataSource.Factory = if (app != null) {
            OkHttpDataSource.Factory(app.mediaOkHttpClient)
                .setUserAgent(MultiSourceAudioClient.WEB_USER_AGENT)
                .setDefaultRequestProperties(mapOf("Accept" to "*/*"))
        } else {
            DefaultHttpDataSource.Factory()
                .setUserAgent(MultiSourceAudioClient.WEB_USER_AGENT)
                .setDefaultRequestProperties(mapOf("Accept" to "*/*"))
                .setAllowCrossProtocolRedirects(true)
                .setConnectTimeoutMs(6_000)
                .setReadTimeoutMs(12_000)
        }

        // Local file/content DataSource for offline downloads (zero cache duplication)
        val localDataSourceFactory = DefaultDataSource.Factory(this, httpDataSourceFactory)

        // Cached HTTP DataSource backed by singleton SimpleCache so seeks, repeats, and signal dips never stall
        val networkDataSourceFactory: DataSource.Factory = runCatching {
            val cache = app?.getOrCreateMediaStreamCache()
            if (cache != null) {
                CacheDataSource.Factory()
                    .setCache(cache)
                    .setUpstreamDataSourceFactory(httpDataSourceFactory)
                    .setCacheReadDataSourceFactory(FileDataSource.Factory())
                    .setCacheWriteDataSinkFactory(
                        CacheDataSink.Factory()
                            .setCache(cache)
                            .setFragmentSize(2L * 1024L * 1024L)
                    )
                    .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
            } else {
                httpDataSourceFactory
            }
        }.getOrDefault(httpDataSourceFactory)

        val progressiveCacheFactory: DataSource.Factory? = app?.let {
            GrowingCacheDataSource.Factory(it.repository)
        }

        val routingDataSourceFactory = DataSource.Factory {
            SchemeRoutingDataSource(
                localSource = localDataSourceFactory.createDataSource(),
                networkSource = networkDataSourceFactory.createDataSource(),
                progressiveCacheSource = progressiveCacheFactory?.createDataSource()
            )
        }

        // Enable constant-bitrate seeking for instant MP3/AAC duration discovery and scrub latency
        val extractorsFactory = DefaultExtractorsFactory()
            .setConstantBitrateSeekingEnabled(true)
            .setConstantBitrateSeekingAlwaysEnabled(true)

        // Smart load error policy: fast recovery on transient mobile drops, instant failover on 403/404/410/451
        val loadErrorPolicy = object : DefaultLoadErrorHandlingPolicy(4) {
            override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
                val httpErr = findHttpError(loadErrorInfo.exception)
                if (httpErr != null && httpErr.responseCode in setOf(403, 404, 410, 451)) {
                    return C.TIME_UNSET
                }
                return (loadErrorInfo.errorCount * 400L).coerceAtMost(1_600L)
            }
        }

        // Balanced low-latency & stall-proof LoadControl:
        // - 350ms initial playback threshold for near-instant start
        // - 20s..60s forward cushion + 1.8s rebuffer cushion + 10s back-buffer to prevent mobile stalling
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                20_000, // minBufferMs
                60_000, // maxBufferMs
                350,    // bufferForPlaybackMs (sub-half-second start)
                1_800   // bufferForPlaybackAfterRebufferMs (prevents stutter loops)
            )
            .setBackBuffer(10_000, true)
            .setTargetBufferBytes(C.LENGTH_UNSET)
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()

        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()

        // Custom RenderersFactory with async MediaCodec buffer queueing + zero-overhead EQ pass-through
        val eqProcessor = QwstursEqualizerAudioProcessor()
        val renderersFactory = object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean
            ): AudioSink {
                return DefaultAudioSink.Builder(context)
                    .setAudioProcessors(arrayOf(eqProcessor))
                    .setEnableFloatOutput(false)
                    .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                    .build()
            }
        }
            .forceEnableMediaCodecAsynchronousQueueing()
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER)

        val mediaSourceFactory = DefaultMediaSourceFactory(routingDataSourceFactory, extractorsFactory)
            .setLoadErrorHandlingPolicy(loadErrorPolicy)

        val player = ExoPlayer.Builder(this, renderersFactory)
            .setMediaSourceFactory(mediaSourceFactory)
            .setLoadControl(loadControl)
            .setAudioAttributes(audioAttributes, true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NONE)
            .setPauseAtEndOfMediaItems(false)
            .build()

        exoPlayer = player

        val fxController = app?.audioFxController
        if (player.audioSessionId != C.AUDIO_SESSION_ID_UNSET) {
            fxController?.attachToSession(player.audioSessionId)
        }
        player.addListener(object : Player.Listener {
            override fun onAudioSessionIdChanged(audioSessionId: Int) {
                if (audioSessionId != C.AUDIO_SESSION_ID_UNSET) {
                    fxController?.attachToSession(audioSessionId)
                }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                // Only hold CPU/Wi-Fi wake lock while audio is actively playing
                player.setWakeMode(if (isPlaying) C.WAKE_MODE_NETWORK else C.WAKE_MODE_NONE)
            }
        })

        // ForwardingPlayer routes notification/lockscreen/Bluetooth Next & Previous commands
        // into PlaybackManager so lazy hybrid stream resolution works seamlessly in background.
        val sessionPlayer = object : ForwardingPlayer(player) {
            override fun getAvailableCommands(): Player.Commands {
                return super.getAvailableCommands().buildUpon()
                    .add(COMMAND_SEEK_TO_NEXT)
                    .add(COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
                    .add(COMMAND_SEEK_TO_PREVIOUS)
                    .add(COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
                    .build()
            }

            override fun isCommandAvailable(command: Int): Boolean {
                return when (command) {
                    COMMAND_SEEK_TO_NEXT,
                    COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
                    COMMAND_SEEK_TO_PREVIOUS,
                    COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM -> true
                    else -> super.isCommandAvailable(command)
                }
            }

            override fun hasNextMediaItem(): Boolean = true
            override fun hasPreviousMediaItem(): Boolean = true

            override fun seekToNext() {
                (application as? QwstursApp)?.playbackManager?.skipNext()
            }

            override fun seekToNextMediaItem() {
                (application as? QwstursApp)?.playbackManager?.skipNext()
            }

            override fun seekToPrevious() {
                (application as? QwstursApp)?.playbackManager?.skipPrevious()
            }

            override fun seekToPreviousMediaItem() {
                (application as? QwstursApp)?.playbackManager?.skipPrevious()
            }
        }

        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val sessionActivityPendingIntent = PendingIntent.getActivity(
            this,
            0,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        mediaSession = MediaSession.Builder(this, sessionPlayer)
            .setSessionActivity(sessionActivityPendingIntent)
            .build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? {
        return mediaSession
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = exoPlayer
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        (application as? QwstursApp)?.audioFxController?.release()
        mediaSession?.run {
            release()
        }
        mediaSession = null
        exoPlayer?.release()
        exoPlayer = null
        super.onDestroy()
    }

    @OptIn(UnstableApi::class)
    private fun findHttpError(error: Throwable?): HttpDataSource.InvalidResponseCodeException? {
        var cur: Throwable? = error
        var depth = 0
        while (cur != null && depth < 8) {
            if (cur is HttpDataSource.InvalidResponseCodeException) return cur
            cur = cur.cause
            depth++
        }
        return null
    }

    /**
     * Routes http/https streams through the cached OkHttp pipeline while bypassing SimpleCache
     * for already-local file:// and content:// offline tracks.
     */
    @OptIn(UnstableApi::class)
    private class SchemeRoutingDataSource(
        private val localSource: DataSource,
        private val networkSource: DataSource,
        private val progressiveCacheSource: DataSource? = null
    ) : DataSource {

        private var activeSource: DataSource? = null
        private val transferListeners = mutableListOf<TransferListener>()

        override fun addTransferListener(transferListener: TransferListener) {
            transferListeners.add(transferListener)
            localSource.addTransferListener(transferListener)
            networkSource.addTransferListener(transferListener)
            progressiveCacheSource?.addTransferListener(transferListener)
        }

        override fun open(dataSpec: DataSpec): Long {
            val scheme = dataSpec.uri.scheme?.lowercase()
            val chosen = when {
                scheme == "qwsturs-cache" && progressiveCacheSource != null -> progressiveCacheSource
                scheme == "http" || scheme == "https" -> networkSource
                else -> localSource
            }
            activeSource = chosen
            return chosen.open(dataSpec)
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            return activeSource?.read(buffer, offset, length) ?: C.RESULT_END_OF_INPUT
        }

        override fun getUri(): Uri? = activeSource?.uri

        override fun getResponseHeaders(): Map<String, List<String>> =
            activeSource?.responseHeaders ?: emptyMap()

        override fun close() {
            activeSource?.close()
            activeSource = null
        }
    }
}
