package com.example.data.repository

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.StatFs
import android.util.LruCache
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.FileDataSource
import androidx.media3.datasource.cache.CacheDataSink
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheWriter
import androidx.media3.datasource.okhttp.OkHttpDataSource
import com.example.QwstursApp
import com.example.data.local.MusicDao
import com.example.data.local.PlaylistEntity
import com.example.data.local.SecureTokenStore
import com.example.data.local.SettingsStore
import com.example.data.local.toDomain
import com.example.data.local.toEntity
import com.example.data.model.AlbumSummary
import com.example.data.model.AppSettings
import com.example.data.model.ArtistProfile
import com.example.data.model.AudioQuality
import com.example.data.model.AutoDownloadOnLikeMode
import com.example.data.model.CacheVerificationReport
import com.example.data.model.DownloadTaskState
import com.example.data.model.HomeMixCard
import com.example.data.model.LyricSnippetHit
import com.example.data.model.LyricsData
import com.example.data.model.Playlist
import com.example.data.model.ResolvedStream
import com.example.data.model.StorageStats
import com.example.data.model.StreamResolutionException
import com.example.data.model.StreamSource
import com.example.data.model.SyncProgress
import com.example.data.model.Track
import com.example.data.model.TrackUnavailableInfo
import com.example.data.model.TrackUnavailableKind
import com.example.data.model.UserSession
import com.example.data.model.VideoCanvasMode
import com.example.data.model.WaveCharacter
import com.example.data.model.WaveTuning
import com.example.data.network.ExternalServiceImportClient
import com.example.data.network.ImportedPlaylistResult
import com.example.data.network.InnerTubeClient
import com.example.data.network.LrclibClient
import com.example.data.network.MultiSourceAudioClient
import com.example.data.network.MultiSourceStreamOutcome
import com.example.data.network.YandexMusicClient
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

data class ProgressiveSearchUpdate(
    val tracks: List<Track>,
    val isStillSearching: Boolean,
    val error: String? = null
)

data class WaveBatch(
    val tracks: List<Track>,
    val isInitial: Boolean
)

class ProgressiveStreamSession(
    val key: String,
    val trackId: String,
    var partFile: File,
    val source: StreamSource,
    val mimeType: String?,
    val createdAtMs: Long = System.currentTimeMillis()
) {
    val lock: Object = Object()
    @Volatile var completedFile: File? = null
    @Volatile var bytesWritten: Long = 0L
    @Volatile var expectedTotalBytes: Long = -1L
    @Volatile var isFinished: Boolean = false
    @Volatile var failure: Throwable? = null
}

class MusicRepository(
    private val context: Context,
    private val dao: MusicDao,
    val tokenStore: SecureTokenStore,
    val settingsStore: SettingsStore,
    private val httpClient: OkHttpClient,
    private val yandexClient: YandexMusicClient,
    private val innerTubeClient: InnerTubeClient,
    private val multiSourceClient: MultiSourceAudioClient,
    private val lrclibClient: LrclibClient,
    private val externalImportClient: ExternalServiceImportClient
) {
    val session: StateFlow<UserSession> = tokenStore.session
    val settings: Flow<AppSettings> = settingsStore.settingsFlow

    private val _syncProgress = MutableStateFlow(SyncProgress())
    val syncProgress: StateFlow<SyncProgress> = _syncProgress.asStateFlow()

    private val _downloads = MutableStateFlow<Map<String, DownloadTaskState>>(emptyMap())
    val downloads: StateFlow<Map<String, DownloadTaskState>> = _downloads.asStateFlow()

    private val tracksDir: File by lazy {
        File(context.filesDir, "tracks").apply { mkdirs() }
    }

    private val streamTracksCacheDir: File by lazy {
        File(context.cacheDir, "stream_tracks_cache").apply { mkdirs() }
    }

    private val streamDownloadClient: OkHttpClient by lazy {
        httpClient.newBuilder()
            .connectTimeout(3, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .callTimeout(60, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false)
            .build()
    }

    private val playlistCoversDir: File by lazy {
        File(context.filesDir, "playlist_covers").apply { mkdirs() }
    }

    private data class CachedStreamEntry(
        val stream: ResolvedStream,
        val cachedAtMs: Long,
        val quality: AudioQuality
    )

    private val streamCache = LruCache<String, CachedStreamEntry>(100)
    private val searchResultsCache = LruCache<String, Pair<Long, List<Track>>>(32)
    private val searchTimeoutCooldownUntil = ConcurrentHashMap<String, Long>()
    private val backgroundIoScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val inFlightFullDownloads = ConcurrentHashMap<String, Deferred<Result<ResolvedStream>>>()
    private val activeProgressiveSessions = ConcurrentHashMap<String, ProgressiveStreamSession>()
    private val progressiveSessionsByKey = ConcurrentHashMap<String, ProgressiveStreamSession>()
    private val inFlightProgressiveReady = ConcurrentHashMap<String, Deferred<Result<ResolvedStream>>>()
    private val streamCacheCleanupLock = Any()

    fun getProgressiveStreamSession(key: String): ProgressiveStreamSession? =
        progressiveSessionsByKey[key]

    // Lightweight source health tracking: if a host repeatedly fails/times out, deprioritize for 90s
    private val sourceFailCounts = ConcurrentHashMap<StreamSource, Int>()
    private val sourceCooldownUntil = ConcurrentHashMap<StreamSource, Long>()

    private fun isSourceOnCooldown(source: StreamSource): Boolean {
        val until = sourceCooldownUntil[source] ?: return false
        return System.currentTimeMillis() < until
    }

    private fun recordSourceSuccess(source: StreamSource) {
        sourceFailCounts.remove(source)
        sourceCooldownUntil.remove(source)
    }

    private fun recordSourceFailure(source: StreamSource) {
        val count = (sourceFailCounts[source] ?: 0) + 1
        sourceFailCounts[source] = count
        if (count >= 2) {
            sourceCooldownUntil[source] = System.currentTimeMillis() + SOURCE_COOLDOWN_MS
        }
    }

    fun invalidateCachedStream(trackId: String) {
        synchronized(streamCache) {
            streamCache.remove(trackId)
        }
        deleteCachedStreamFilesForTrack(trackId)
    }

    private fun deleteCachedStreamFilesForTrack(trackId: String) {
        val prefix = "${sha256Hex(trackId)}__"
        val legacyPrefix = "${sha256Hex(trackId)}."
        synchronized(streamCacheCleanupLock) {
            streamTracksCacheDir.listFiles()?.forEach { file ->
                if (file.name.startsWith(prefix) || file.name.startsWith(legacyPrefix)) {
                    runCatching { file.delete() }
                }
            }
        }
    }

    private fun parseCachedAudioFileMetadata(file: File, track: Track): ResolvedStream? {
        if (!file.exists() || file.isDirectory || file.name.endsWith(".part")) return null
        val minBytes = if (track.durationMs >= 75_000L) MIN_LONG_TRACK_BYTES else 16_384L
        if (file.length() < minBytes) return null

        val nameWithoutExt = file.name.substringBeforeLast('.')
        val ext = file.name.substringAfterLast('.', "").lowercase()
        val sourceName = nameWithoutExt.substringAfter("__", "")
        val source = runCatching { StreamSource.valueOf(sourceName) }.getOrNull() ?: StreamSource.UNKNOWN
        val mime = when (ext) {
            "mp3" -> "audio/mpeg"
            "opus", "webm" -> "audio/webm"
            "m4a", "mp4" -> "audio/mp4"
            else -> null
        }
        return ResolvedStream(
            audioUrl = file.toURI().toString(),
            videoCanvasUrl = null,
            source = source,
            youtubeVideoId = track.youtubeVideoId,
            mimeType = mime
        )
    }

    private fun findCompleteCachedAudioStream(track: Track): ResolvedStream? {
        val prefix = "${sha256Hex(track.id)}__"
        val files = streamTracksCacheDir.listFiles { f ->
            f.isFile && f.name.startsWith(prefix) && !f.name.endsWith(".part")
        } ?: return null
        for (file in files.sortedByDescending { it.lastModified() }) {
            val stream = parseCachedAudioFileMetadata(file, track)
            if (stream != null) {
                runCatching { file.setLastModified(System.currentTimeMillis()) }
                return stream
            } else {
                runCatching { file.delete() }
            }
        }
        return null
    }

    /**
     * Synchronous 0ms check for an already-valid local file (permanent offline OR complete stream cache).
     */
    fun getInstantLocalStreamIfReady(track: Track): ResolvedStream? {
        val path = track.localFilePath
        if (!path.isNullOrBlank()) {
            val file = File(path)
            if (file.exists() && file.length() > 4096L && isPathInsideTracksDir(file)) {
                return ResolvedStream(
                    audioUrl = file.toURI().toString(),
                    videoCanvasUrl = null,
                    source = StreamSource.LOCAL_CACHE,
                    youtubeVideoId = track.youtubeVideoId
                )
            }
        }
        return findCompleteCachedAudioStream(track)
    }

    /**
     * Synchronous 0ms check returning either a finished local cache file OR an in-flight
     * prefetched ProgressiveStreamSession that has already buffered >= PROGRESSIVE_START_BYTES.
     */
    fun getInstantPlayableStreamIfReady(track: Track): ResolvedStream? {
        getInstantLocalStreamIfReady(track)?.let { return it }
        for (session in activeProgressiveSessions.values) {
            if (session.trackId != track.id || session.failure != null) continue
            synchronized(session.lock) {
                val done = session.completedFile?.takeIf { it.exists() }
                if (done != null) {
                    return ResolvedStream(
                        audioUrl = done.toURI().toString(),
                        videoCanvasUrl = null,
                        source = session.source,
                        youtubeVideoId = track.youtubeVideoId,
                        mimeType = session.mimeType
                    )
                }
                if (!session.isFinished &&
                    session.bytesWritten >= PROGRESSIVE_START_BYTES &&
                    session.partFile.exists()
                ) {
                    return ResolvedStream(
                        audioUrl = "qwsturs-cache://${session.key}",
                        videoCanvasUrl = null,
                        source = session.source,
                        youtubeVideoId = track.youtubeVideoId,
                        mimeType = session.mimeType
                    )
                }
            }
        }
        return null
    }

    /**
     * Synchronous 0ms check for a fresh in-memory or search-pre-resolved stream URL.
     */
    fun getInstantCachedStream(trackId: String): ResolvedStream? {
        val now = System.currentTimeMillis()
        val cached = synchronized(streamCache) { streamCache.get(trackId) }
        if (cached != null && now - cached.cachedAtMs < STREAM_CACHE_TTL_MS) {
            return cached.stream
        }
        return multiSourceClient.getPreResolvedStream(trackId)
    }

    /**
     * Fast Room lookup for an already-downloaded file (by track ID OR by matching artist + title),
     * ensuring downloaded tracks ALWAYS play locally with zero network lookups!
     */
    suspend fun findLocalDownloadedStream(track: Track): ResolvedStream? = withContext(Dispatchers.IO) {
        getInstantLocalStreamIfReady(track)?.let { return@withContext it }

        val byId = dao.getTrackById(track.id)
        if (byId != null && !byId.localFilePath.isNullOrBlank()) {
            val file = File(byId.localFilePath)
            val dur = if (track.durationMs > 0L) track.durationMs else byId.durationMs
            val validSize = file.length() > 20_000L && !((dur == 0L || dur >= 50_000L) && file.length() < 950_000L)
            if (file.exists() && validSize && isPathInsideTracksDir(file)) {
                return@withContext ResolvedStream(
                    audioUrl = file.toURI().toString(),
                    videoCanvasUrl = null,
                    source = StreamSource.LOCAL_CACHE,
                    youtubeVideoId = byId.youtubeVideoId ?: track.youtubeVideoId
                )
            }
        }

        val cleanTargetTitle = track.title.trim()
        if (cleanTargetTitle.length >= 2) {
            val titleMatches = dao.findDownloadedTracksByExactTitle(cleanTargetTitle)
            val normTargetArtist = normalizeArtistForMatch(track.artist)
            for (cand in titleMatches) {
                val path = cand.localFilePath ?: continue
                val normCandArtist = normalizeArtistForMatch(cand.artist)
                val artistMatches = normTargetArtist.isBlank() ||
                    normCandArtist == normTargetArtist ||
                    normCandArtist.contains(normTargetArtist) ||
                    normTargetArtist.contains(normCandArtist)
                if (!artistMatches) continue
                val file = File(path)
                if (file.exists() && file.length() > 4096L && isPathInsideTracksDir(file)) {
                    return@withContext ResolvedStream(
                        audioUrl = file.toURI().toString(),
                        videoCanvasUrl = null,
                        source = StreamSource.LOCAL_CACHE,
                        youtubeVideoId = cand.youtubeVideoId ?: track.youtubeVideoId
                    )
                }
            }
        }
        null
    }

    private fun normalizeArtistForMatch(artist: String): String {
        return artist.lowercase()
            .replace('ё', 'е')
            .substringBefore(",")
            .substringBefore(" feat")
            .substringBefore(" ft.")
            .replace(Regex("""[^\p{L}\p{Nd}\s]"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
    }

    fun shouldAutoDownloadOnLike(settings: AppSettings): Boolean {
        if (settings.offlineModeOnly) return false
        return when (settings.autoDownloadOnLike) {
            AutoDownloadOnLikeMode.OFF -> false
            AutoDownloadOnLikeMode.WIFI_ONLY -> isOnWifi()
            AutoDownloadOnLikeMode.ALWAYS -> isNetworkAvailable()
        }
    }

    /**
     * Pre-warms the first ~384 KB of an online HTTPS audio stream straight into ExoPlayer's
     * shared Media3 SimpleCache so skipping to the next track plays with near-zero buffering!
     */
    @OptIn(UnstableApi::class)
    suspend fun warmAudioBytesInCache(
        audioUrl: String,
        maxBytes: Long = PREFETCH_WARM_BYTES
    ) = withContext(Dispatchers.IO) {
        if (!audioUrl.startsWith("http", ignoreCase = true)) return@withContext
        if (audioUrl.contains(".m3u8", ignoreCase = true)) return@withContext
        val app = context.applicationContext as? QwstursApp ?: return@withContext
        runCatching {
            val cache = app.getOrCreateMediaStreamCache()
            val upstreamFactory = OkHttpDataSource.Factory(app.mediaOkHttpClient)
                .setUserAgent(MultiSourceAudioClient.WEB_USER_AGENT)
                .setDefaultRequestProperties(mapOf("Accept" to "*/*"))
            val cacheDataSource = CacheDataSource.Factory()
                .setCache(cache)
                .setUpstreamDataSourceFactory(upstreamFactory)
                .setCacheReadDataSourceFactory(FileDataSource.Factory())
                .setCacheWriteDataSinkFactory(
                    CacheDataSink.Factory()
                        .setCache(cache)
                        .setFragmentSize(2L * 1024L * 1024L)
                )
                .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
                .createDataSource()

            val dataSpec = DataSpec.Builder()
                .setUri(audioUrl)
                .setPosition(0L)
                .setLength(maxBytes)
                .build()

            withTimeoutOrNull(4_500L) {
                CacheWriter(cacheDataSource, dataSpec, ByteArray(16 * 1024), null).cache()
            }
        }
    }

    private fun pruneStreamTracksCacheIfNeeded() {
        val activePartPaths = progressiveSessionsByKey.values
            .filter { !it.isFinished }
            .map { it.partFile.absolutePath }
            .toHashSet()
        val now = System.currentTimeMillis()
        progressiveSessionsByKey.entries.removeIf { (_, s) ->
            s.isFinished && now - s.createdAtMs > 20L * 60_000L
        }
        synchronized(streamCacheCleanupLock) {
            val allFiles = streamTracksCacheDir.listFiles()?.toList().orEmpty()
            // Remove stale unfinished .part files older than 5 minutes (skipping active sessions)
            allFiles.filter {
                it.name.endsWith(".part") &&
                    it.absolutePath !in activePartPaths &&
                    now - it.lastModified() > 5L * 60_000L
            }.forEach { runCatching { it.delete() } }

            val cachedFiles = allFiles.filter { it.isFile && !it.name.endsWith(".part") }
            var totalBytes = cachedFiles.sumOf { it.length() }
            if (totalBytes <= STREAM_TRACKS_CACHE_MAX_BYTES) return

            for (oldest in cachedFiles.sortedBy { it.lastModified() }) {
                if (totalBytes <= STREAM_TRACKS_CACHE_TRIM_TARGET_BYTES) break
                val len = oldest.length()
                if (runCatching { oldest.delete() }.getOrDefault(false)) {
                    totalBytes -= len
                }
            }
        }
    }

    private fun downloadCandidateToCacheFile(
        track: Track,
        stream: ResolvedStream
    ): CacheDownloadOutcome {
        val ext = when {
            stream.mimeType?.contains("webm") == true || stream.audioUrl.contains(".webm", ignoreCase = true) -> "webm"
            stream.mimeType?.contains("mpeg") == true || stream.audioUrl.contains(".mp3", ignoreCase = true) -> "mp3"
            else -> "m4a"
        }
        val hash = sha256Hex(track.id)
        val partFile = File(streamTracksCacheDir, "${hash}__${stream.source.name}_${System.currentTimeMillis()}.part")
        val targetFile = File(streamTracksCacheDir, "${hash}__${stream.source.name}.$ext")

        val request = Request.Builder()
            .url(stream.audioUrl)
            .header("User-Agent", stream.audioUserAgent ?: MultiSourceAudioClient.WEB_USER_AGENT)
            .header("Accept", "*/*")
            .get()
            .build()

        return try {
            streamDownloadClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return CacheDownloadOutcome.Failed(
                        "HTTP ${response.code}",
                        httpCode = response.code
                    )
                }
                val contentType = response.header("Content-Type")?.lowercase().orEmpty()
                if (contentType.contains("text/html") || contentType.contains("mpegurl")) {
                    return CacheDownloadOutcome.Failed("Unsupported content type: $contentType")
                }
                val body = response.body ?: return CacheDownloadOutcome.Failed("Empty response body")
                val expectedLen = body.contentLength()
                if (expectedLen > MAX_CACHEABLE_TRACK_BYTES) {
                    return CacheDownloadOutcome.TooLarge
                }

                var downloaded = 0L
                body.byteStream().use { input ->
                    FileOutputStream(partFile).use { output ->
                        val buffer = ByteArray(16 * 1024)
                        var read: Int
                        while (input.read(buffer).also { read = it } != -1) {
                            downloaded += read
                            if (downloaded > MAX_CACHEABLE_TRACK_BYTES) {
                                runCatching { partFile.delete() }
                                return CacheDownloadOutcome.TooLarge
                            }
                            output.write(buffer, 0, read)
                        }
                    }
                }

                if (expectedLen > 0L && downloaded < expectedLen) {
                    runCatching { partFile.delete() }
                    return CacheDownloadOutcome.Failed("Truncated download ($downloaded/$expectedLen)")
                }
                val minBytes = if (track.durationMs >= 75_000L) MIN_LONG_TRACK_BYTES else 16_384L
                if (downloaded < minBytes) {
                    runCatching { partFile.delete() }
                    return CacheDownloadOutcome.Failed("Preview or incomplete audio ($downloaded bytes)")
                }

                synchronized(streamCacheCleanupLock) {
                    deleteCachedStreamFilesForTrack(track.id)
                    if (!partFile.renameTo(targetFile)) {
                        partFile.copyTo(targetFile, overwrite = true)
                        runCatching { partFile.delete() }
                    }
                }
                pruneStreamTracksCacheIfNeeded()

                val mime = when (ext) {
                    "mp3" -> "audio/mpeg"
                    "webm" -> "audio/webm"
                    else -> "audio/mp4"
                }
                CacheDownloadOutcome.Cached(
                    stream.copy(
                        audioUrl = targetFile.toURI().toString(),
                        audioUserAgent = null,
                        mimeType = mime
                    )
                )
            }
        } catch (t: Throwable) {
            runCatching { partFile.delete() }
            CacheDownloadOutcome.Failed(t.message ?: "Download failed")
        }
    }

    private sealed interface CacheDownloadOutcome {
        data class Cached(val stream: ResolvedStream) : CacheDownloadOutcome
        data object TooLarge : CacheDownloadOutcome
        data class Failed(val reason: String, val httpCode: Int? = null) : CacheDownloadOutcome
    }

    /**
     * Sub-second progressive download-to-cache stream for active playback:
     * Opens ONE sequential HTTP GET writing to stream_tracks_cache and starts playback
     * as soon as the initial ~160 KB arrives (~0.4–1.5s), while downloading the full track
     * in the background so seeking anywhere is local and immune to CDN 403/416 drops.
     */
    suspend fun resolveAndStreamWithLocalCache(
        track: Track,
        excludedSources: Set<StreamSource> = emptySet(),
        forceRefresh: Boolean = false
    ): Result<ResolvedStream> = withContext(Dispatchers.IO) {
        findLocalDownloadedStream(track)?.let { return@withContext Result.success(it) }

        if (forceRefresh) {
            invalidateCachedStream(track.id)
        } else {
            findCompleteCachedAudioStream(track)?.let { cachedLocal ->
                if (cachedLocal.source !in excludedSources) {
                    return@withContext Result.success(cachedLocal)
                }
            }
        }

        val currentSettings = settingsStore.settingsFlow.first()
        if (currentSettings.offlineModeOnly) {
            return@withContext Result.failure(
                StreamResolutionException(
                    TrackUnavailableInfo(
                        kind = TrackUnavailableKind.SOURCE_ERROR,
                        detailMessage = "Включён режим «Только офлайн». Скачайте трек заранее или отключите офлайн-режим."
                    )
                )
            )
        }
        if (!isNetworkAvailable()) {
            return@withContext Result.failure(
                StreamResolutionException(
                    TrackUnavailableInfo(
                        kind = TrackUnavailableKind.SOURCE_ERROR,
                        detailMessage = "Нет подключения к интернету. Доступны только скачанные треки."
                    )
                )
            )
        }

        val dedupKey = "${track.id}|${excludedSources.joinToString(",") { it.name }}"
        if (!forceRefresh) {
            activeProgressiveSessions[dedupKey]?.let { existing ->
                if (existing.failure == null) {
                    synchronized(existing.lock) {
                        existing.completedFile?.takeIf { it.exists() }?.let { doneFile ->
                            findCompleteCachedAudioStream(track)?.let { return@withContext Result.success(it) }
                        }
                        if (!existing.isFinished &&
                            existing.bytesWritten >= PROGRESSIVE_START_BYTES &&
                            existing.partFile.exists()
                        ) {
                            return@withContext Result.success(
                                ResolvedStream(
                                    audioUrl = "qwsturs-cache://${existing.key}",
                                    videoCanvasUrl = null,
                                    source = existing.source,
                                    youtubeVideoId = track.youtubeVideoId,
                                    mimeType = existing.mimeType
                                )
                            )
                        }
                    }
                    inFlightProgressiveReady[dedupKey]?.let { readyDef ->
                        if (readyDef.isActive || readyDef.isCompleted) {
                            val r = runCatching { readyDef.await() }.getOrNull()
                            if (r != null && r.isSuccess) return@withContext r
                        }
                    }
                }
            }
            inFlightProgressiveReady[dedupKey]?.let { existing ->
                if (existing.isActive) return@withContext existing.await()
            }
        }

        val readyDeferred = CompletableDeferred<Result<ResolvedStream>>()
        if (!forceRefresh) {
            val existingDef = inFlightProgressiveReady.putIfAbsent(dedupKey, readyDeferred)
            if (existingDef != null && existingDef.isActive) {
                return@withContext existingDef.await()
            }
            inFlightProgressiveReady[dedupKey] = readyDeferred
        }

        backgroundIoScope.launch {
            try {
                val workingExcluded = excludedSources.toMutableSet()
                var lastFailure: Throwable? = null
                var directFallbackForLargeMix: ResolvedStream? = null
                val deadlineMs = System.currentTimeMillis() + 9_500L

                for (attempt in 0 until 2) {
                    if (attempt > 0 && System.currentTimeMillis() >= deadlineMs) break
                    val candidateRes = resolveStreamForTrack(
                        track = track,
                        excludedSources = workingExcluded,
                        progressiveOnly = true
                    )
                    val candidate = candidateRes.getOrElse { err ->
                        lastFailure = err
                        break
                    }
                    if (candidate.source == StreamSource.LOCAL_CACHE ||
                        candidate.audioUrl.startsWith("file:", ignoreCase = true) ||
                        isLongMixOrPodcast(track)
                    ) {
                        readyDeferred.complete(Result.success(candidate))
                        return@launch
                    }

                    val ext = when {
                        candidate.mimeType?.contains("webm") == true || candidate.audioUrl.contains(".webm", ignoreCase = true) -> "webm"
                        candidate.mimeType?.contains("mpeg") == true || candidate.audioUrl.contains(".mp3", ignoreCase = true) -> "mp3"
                        else -> "m4a"
                    }
                    val hash = sha256Hex(track.id)
                    val sessionKey = "${hash}_${System.nanoTime()}"
                    val partFile = File(streamTracksCacheDir, "${hash}__${candidate.source.name}_${System.currentTimeMillis()}.part")
                    val targetFile = File(streamTracksCacheDir, "${hash}__${candidate.source.name}.$ext")
                    val mime = when (ext) {
                        "mp3" -> "audio/mpeg"
                        "webm" -> "audio/webm"
                        else -> "audio/mp4"
                    }

                    val req = Request.Builder()
                        .url(candidate.audioUrl)
                        .header("User-Agent", candidate.audioUserAgent ?: MultiSourceAudioClient.WEB_USER_AGENT)
                        .header("Accept", "*/*")
                        .get()
                        .build()

                    var shouldTryNextCandidate = false
                    try {
                        streamDownloadClient.newCall(req).execute().use { response ->
                            if (!response.isSuccessful) {
                                lastFailure = StreamResolutionException(
                                    TrackUnavailableInfo(
                                        kind = if (response.code == 451) TrackUnavailableKind.GEO_BLOCKED else TrackUnavailableKind.SOURCE_ERROR,
                                        detailMessage = "HTTP ${response.code}",
                                        httpCode = response.code
                                    )
                                )
                                shouldTryNextCandidate = true
                            } else {
                                val contentType = response.header("Content-Type")?.lowercase().orEmpty()
                                val body = response.body
                                val expectedLen = body?.contentLength() ?: -1L
                                val minBytes = if (track.durationMs >= 75_000L) MIN_LONG_TRACK_BYTES else 16_384L

                                if (contentType.contains("text/html") || contentType.contains("mpegurl") || body == null) {
                                    lastFailure = StreamResolutionException(
                                        TrackUnavailableInfo(TrackUnavailableKind.SOURCE_ERROR, "Неподдерживаемый поток: $contentType")
                                    )
                                    shouldTryNextCandidate = true
                                } else if (expectedLen > MAX_CACHEABLE_TRACK_BYTES) {
                                    directFallbackForLargeMix = candidate
                                    readyDeferred.complete(Result.success(candidate))
                                    return@launch
                                } else if (expectedLen in 1L until minBytes) {
                                    lastFailure = StreamResolutionException(
                                        TrackUnavailableInfo(TrackUnavailableKind.SOURCE_ERROR, "Ознакомительный 30с фрагмент ($expectedLen байт)")
                                    )
                                    shouldTryNextCandidate = true
                                } else {
                                    val session = ProgressiveStreamSession(
                                        key = sessionKey,
                                        trackId = track.id,
                                        partFile = partFile,
                                        source = candidate.source,
                                        mimeType = mime
                                    ).apply {
                                        expectedTotalBytes = expectedLen
                                    }
                                    progressiveSessionsByKey[sessionKey] = session
                                    activeProgressiveSessions[dedupKey] = session

                                    var downloaded = 0L
                                    var signalledReady = false
                                    try {
                                        body.byteStream().use { input ->
                                            FileOutputStream(partFile).use { output ->
                                                val buffer = ByteArray(16 * 1024)
                                                var read: Int
                                                while (input.read(buffer).also { read = it } != -1) {
                                                    output.write(buffer, 0, read)
                                                    output.flush()
                                                    downloaded += read
                                                    synchronized(session.lock) {
                                                        session.bytesWritten = downloaded
                                                        session.lock.notifyAll()
                                                    }
                                                    if (!signalledReady && downloaded >= PROGRESSIVE_START_BYTES) {
                                                        signalledReady = true
                                                        recordSourceSuccess(candidate.source)
                                                        readyDeferred.complete(
                                                            Result.success(
                                                                candidate.copy(
                                                                    audioUrl = "qwsturs-cache://$sessionKey",
                                                                    audioUserAgent = null,
                                                                    mimeType = mime
                                                                )
                                                            )
                                                        )
                                                    }
                                                }
                                            }
                                        }

                                        if (expectedLen > 0L && downloaded < expectedLen) {
                                            throw IllegalStateException("Truncated download ($downloaded/$expectedLen)")
                                        }
                                        if (downloaded < minBytes) {
                                            throw IllegalStateException("Incomplete audio ($downloaded bytes)")
                                        }

                                        synchronized(streamCacheCleanupLock) {
                                            deleteCachedStreamFilesForTrack(track.id)
                                            if (!partFile.renameTo(targetFile)) {
                                                partFile.copyTo(targetFile, overwrite = true)
                                                runCatching { partFile.delete() }
                                            }
                                        }
                                        synchronized(session.lock) {
                                            session.completedFile = targetFile
                                            session.bytesWritten = targetFile.length()
                                            session.isFinished = true
                                            session.lock.notifyAll()
                                        }
                                        pruneStreamTracksCacheIfNeeded()
                                        if (!signalledReady) {
                                            recordSourceSuccess(candidate.source)
                                            readyDeferred.complete(
                                                Result.success(
                                                    candidate.copy(
                                                        audioUrl = targetFile.toURI().toString(),
                                                        audioUserAgent = null,
                                                        mimeType = mime
                                                    )
                                                )
                                            )
                                        }
                                        return@launch
                                    } catch (dlErr: Throwable) {
                                        runCatching { partFile.delete() }
                                        synchronized(session.lock) {
                                            session.failure = dlErr
                                            session.isFinished = true
                                            session.lock.notifyAll()
                                        }
                                        activeProgressiveSessions.remove(dedupKey, session)
                                        if (signalledReady) {
                                            // Audio was already playing; playback listener will handle failover if needed
                                            return@launch
                                        }
                                        lastFailure = StreamResolutionException(
                                            TrackUnavailableInfo(
                                                TrackUnavailableKind.SOURCE_ERROR,
                                                dlErr.message ?: "Ошибка скачивания потока"
                                            )
                                        )
                                        shouldTryNextCandidate = true
                                    }
                                }
                            }
                        }
                    } catch (netErr: Throwable) {
                        runCatching { partFile.delete() }
                        lastFailure = StreamResolutionException(
                            TrackUnavailableInfo(TrackUnavailableKind.SOURCE_ERROR, netErr.message ?: "Сетевая ошибка")
                        )
                        shouldTryNextCandidate = true
                    }

                    if (shouldTryNextCandidate) {
                        recordSourceFailure(candidate.source)
                        synchronized(streamCache) { streamCache.remove(track.id) }
                        if (candidate.source != StreamSource.UNKNOWN) {
                            workingExcluded.add(candidate.source)
                        } else {
                            break
                        }
                    }
                }

                directFallbackForLargeMix?.let {
                    readyDeferred.complete(Result.success(it))
                    return@launch
                }

                val hlsFallback = resolveStreamForTrack(
                    track = track,
                    excludedSources = workingExcluded,
                    progressiveOnly = false
                )
                val hlsCandidate = hlsFallback.getOrNull()
                if (hlsCandidate != null && hlsCandidate.audioUrl.contains(".m3u8", ignoreCase = true)) {
                    readyDeferred.complete(Result.success(hlsCandidate))
                    return@launch
                }

                readyDeferred.complete(
                    Result.failure(lastFailure ?: hlsFallback.exceptionOrNull() ?: IllegalStateException("Не удалось загрузить «${track.title}»"))
                )
            } finally {
                inFlightProgressiveReady.remove(dedupKey, readyDeferred)
            }
        }

        readyDeferred.await()
    }

    /**
     * Resolves an audio stream, downloads the complete file into stream_tracks_cache (<= 18 MB),
     * validates integrity, and returns a local file:// ResolvedStream for instant 0ms seek & uninterrupted playback.
     */
    suspend fun resolveAndDownloadFullTrackToCache(
        track: Track,
        excludedSources: Set<StreamSource> = emptySet(),
        forceRefresh: Boolean = false
    ): Result<ResolvedStream> = withContext(Dispatchers.IO) {
        findLocalDownloadedStream(track)?.let { return@withContext Result.success(it) }

        if (forceRefresh) {
            invalidateCachedStream(track.id)
        } else {
            findCompleteCachedAudioStream(track)?.let { cachedLocal ->
                if (cachedLocal.source !in excludedSources) {
                    return@withContext Result.success(cachedLocal)
                }
            }
        }

        val currentSettings = settingsStore.settingsFlow.first()
        if (currentSettings.offlineModeOnly) {
            return@withContext Result.failure(
                StreamResolutionException(
                    TrackUnavailableInfo(
                        kind = TrackUnavailableKind.SOURCE_ERROR,
                        detailMessage = "Включён режим «Только офлайн». Скачайте трек заранее или отключите офлайн-режим."
                    )
                )
            )
        }
        if (!isNetworkAvailable()) {
            return@withContext Result.failure(
                StreamResolutionException(
                    TrackUnavailableInfo(
                        kind = TrackUnavailableKind.SOURCE_ERROR,
                        detailMessage = "Нет подключения к интернету. Доступны только скачанные треки."
                    )
                )
            )
        }

        val dedupKey = "${track.id}|${excludedSources.joinToString(",") { it.name }}"
        if (!forceRefresh) {
            inFlightFullDownloads[dedupKey]?.let { existingJob ->
                if (existingJob.isActive) {
                    return@withContext existingJob.await()
                }
            }
        }

        val deferred = backgroundIoScope.async {
            try {
                val workingExcluded = excludedSources.toMutableSet()
                var lastFailure: Throwable? = null
                var directFallbackForLargeMix: ResolvedStream? = null
                val deadlineMs = System.currentTimeMillis() + 12_000L

                for (attempt in 0 until 2) {
                    if (attempt > 0 && System.currentTimeMillis() >= deadlineMs) break
                    val resolvedRes = resolveStreamForTrack(
                        track = track,
                        excludedSources = workingExcluded,
                        progressiveOnly = true
                    )
                    val candidate = resolvedRes.getOrElse { err ->
                        lastFailure = err
                        break
                    }

                    if (candidate.source == StreamSource.LOCAL_CACHE ||
                        candidate.audioUrl.startsWith("file:", ignoreCase = true)
                    ) {
                        return@async Result.success(candidate)
                    }

                    if (isLongMixOrPodcast(track)) {
                        return@async Result.success(candidate)
                    }

                    when (val dlOutcome = downloadCandidateToCacheFile(track, candidate)) {
                        is CacheDownloadOutcome.Cached -> {
                            recordSourceSuccess(candidate.source)
                            return@async Result.success(dlOutcome.stream)
                        }
                        CacheDownloadOutcome.TooLarge -> {
                            directFallbackForLargeMix = candidate
                            return@async Result.success(candidate)
                        }
                        is CacheDownloadOutcome.Failed -> {
                            recordSourceFailure(candidate.source)
                            synchronized(streamCache) { streamCache.remove(track.id) }
                            if (candidate.source != StreamSource.UNKNOWN) {
                                workingExcluded.add(candidate.source)
                            } else {
                                lastFailure = StreamResolutionException(
                                    TrackUnavailableInfo(
                                        kind = TrackUnavailableKind.SOURCE_ERROR,
                                        detailMessage = dlOutcome.reason,
                                        httpCode = dlOutcome.httpCode
                                    )
                                )
                                break
                            }
                            lastFailure = StreamResolutionException(
                                TrackUnavailableInfo(
                                    kind = if (dlOutcome.httpCode == 451) TrackUnavailableKind.GEO_BLOCKED else TrackUnavailableKind.SOURCE_ERROR,
                                    detailMessage = dlOutcome.reason,
                                    httpCode = dlOutcome.httpCode
                                )
                            )
                        }
                    }
                }

                directFallbackForLargeMix?.let { return@async Result.success(it) }

                // Final fallback: ONLY use HLS (.m3u8) from non-excluded sources, never re-emit failed progressive 403 URLs!
                val hlsFallback = resolveStreamForTrack(
                    track = track,
                    excludedSources = workingExcluded,
                    progressiveOnly = false
                )
                val hlsCandidate = hlsFallback.getOrNull()
                if (hlsCandidate != null && hlsCandidate.audioUrl.contains(".m3u8", ignoreCase = true)) {
                    return@async Result.success(hlsCandidate)
                }

                Result.failure(
                    lastFailure ?: hlsFallback.exceptionOrNull() ?: IllegalStateException("Не удалось загрузить «${track.title}»")
                )
            } finally {
                inFlightFullDownloads.remove(dedupKey)
            }
        }

        val prior = inFlightFullDownloads.putIfAbsent(dedupKey, deferred)
        if (prior != null && prior.isActive && !forceRefresh) {
            deferred.cancel()
            return@withContext prior.await()
        }
        inFlightFullDownloads[dedupKey] = deferred
        deferred.await()
    }

    /**
     * Full smart prefetch for an upcoming queue track:
     * 1) Uses unified progressive cache (`resolveAndStreamWithLocalCache`) so even skipping after 2-3s
     *    reuses the live buffered `qwsturs-cache://` session in 0ms while finishing to disk in background.
     * 2) Prefetches lyrics into Room lyrics_cache in parallel.
     */
    suspend fun prefetchTrackFully(
        track: Track,
        warmAudioBytes: Boolean = true,
        prefetchLyrics: Boolean = true,
        @Suppress("UNUSED_PARAMETER") warmBytesLimit: Long = PREFETCH_WARM_BYTES
    ) = withContext(Dispatchers.IO) {
        val currentSettings = settingsStore.settingsFlow.first()
        if (currentSettings.offlineModeOnly || !isNetworkAvailable()) return@withContext

        coroutineScope {
            if (prefetchLyrics) {
                launch {
                    val cachedLyrics = dao.getLyricsCache(track.id)
                    if (cachedLyrics == null || !cachedLyrics.toDomain().hasAnyLyrics) {
                        runCatching { getOrFetchLyrics(track, forceRefresh = false) }
                    }
                }
            }
            val localHit = findLocalDownloadedStream(track)
            if (localHit != null) return@coroutineScope
            if (warmAudioBytes) {
                resolveAndStreamWithLocalCache(track)
            } else {
                resolveStreamForTrack(track, progressiveOnly = true)
            }
        }
    }

    suspend fun prefetchStreamForTrack(track: Track) {
        prefetchTrackFully(track, warmAudioBytes = true, prefetchLyrics = true)
    }

    suspend fun prefetchStreams(tracks: List<Track>, warmAudioBytes: Boolean = true, prefetchLyrics: Boolean = true) {
        if (tracks.isEmpty()) return
        val distinct = tracks.distinctBy { it.id }.take(3)
        val firstReady = CompletableDeferred<Unit>()
        coroutineScope {
            distinct.forEachIndexed { idx, track ->
                launch(Dispatchers.IO) {
                    runCatching {
                        if (idx == 0) {
                            try {
                                prefetchTrackFully(
                                    track = track,
                                    warmAudioBytes = warmAudioBytes,
                                    prefetchLyrics = prefetchLyrics
                                )
                            } finally {
                                firstReady.complete(Unit)
                            }
                        } else {
                            // Resolve CDN stream URL + lyrics immediately in parallel,
                            // then start full progressive caching right after Track+1 clears 64 KB!
                            val metaDef = async {
                                resolveStreamForTrack(track, progressiveOnly = true)
                            }
                            val lyricsJob = if (prefetchLyrics && idx < 3) {
                                launch {
                                    val cachedLyrics = dao.getLyricsCache(track.id)
                                    if (cachedLyrics == null || !cachedLyrics.toDomain().hasAnyLyrics) {
                                        runCatching { getOrFetchLyrics(track, forceRefresh = false) }
                                    }
                                }
                            } else null
                            metaDef.await()
                            if (warmAudioBytes) {
                                withTimeoutOrNull(650L) { firstReady.await() }
                                resolveAndStreamWithLocalCache(track)
                            }
                            lyricsJob?.join()
                        }
                    }
                }
            }
        }
    }

    fun observePlaylists(): Flow<List<Playlist>> =
        dao.observePlaylists().map { list -> list.map { it.toDomain() } }

    fun observePlaylist(playlistId: String): Flow<Playlist?> =
        dao.observePlaylist(playlistId).map { it?.toDomain() }

    fun observeTracksInPlaylist(playlistId: String): Flow<List<Track>> =
        if (playlistId == LIKED_PLAYLIST_ID) {
            dao.observeLikedTracks().map { list -> list.map { it.toDomain() } }
        } else {
            dao.observeTracksInPlaylist(playlistId).map { list -> list.map { it.toDomain() } }
        }

    fun observeLikedTracks(): Flow<List<Track>> =
        dao.observeLikedTracks().map { list -> list.map { it.toDomain() } }

    fun observeDownloadedTracks(): Flow<List<Track>> =
        dao.observeDownloadedTracks().map { list -> list.map { it.toDomain() } }

    fun observeRecentTracks(): Flow<List<Track>> =
        dao.observeRecentTracks().map { list -> list.map { it.toDomain() } }

    suspend fun ensureDefaultPlaylists() {
        val liked = dao.getPlaylist(LIKED_PLAYLIST_ID)
        if (liked == null) {
            dao.upsertPlaylist(
                PlaylistEntity(
                    id = LIKED_PLAYLIST_ID,
                    yandexKind = 3L,
                    yandexOwnerUid = null,
                    title = "Мне нравится",
                    description = "Любимые треки",
                    coverUrl = null,
                    trackCount = 0,
                    isLikedCollection = true,
                    isYandex = false,
                    updatedAt = System.currentTimeMillis()
                )
            )
        }
    }

    suspend fun continueAsGuest() {
        ensureDefaultPlaylists()
        tokenStore.enterGuestMode()
    }

    suspend fun signInWithYandexToken(rawToken: String): Result<UserSession> {
        val cleaned = rawToken.trim().removePrefix("OAuth ").removePrefix("Bearer ").trim()
        if (cleaned.length < 16) {
            return Result.failure(IllegalArgumentException("Токен слишком короткий. Проверьте строку OAuth."))
        }
        val accountResult = yandexClient.fetchAccountStatus(cleaned)
        return accountResult.map { account ->
            tokenStore.saveYandexSession(
                token = cleaned,
                uid = account.uid,
                displayName = account.displayName,
                login = account.login
            )
            ensureDefaultPlaylists()
            tokenStore.session.value
        }
    }

    suspend fun disconnectYandex(keepGuestMode: Boolean = true) {
        tokenStore.signOutYandex(keepGuestMode = keepGuestMode)
        dao.deleteAllYandexPlaylists()
    }

    suspend fun syncYandexLibrary(): Result<Unit> = withContext(Dispatchers.IO) {
        val token = tokenStore.getYandexToken()
        val uid = tokenStore.session.value.yandexUid
        if (token.isNullOrBlank() || uid.isNullOrBlank()) {
            return@withContext Result.failure(IllegalStateException("Аккаунт Яндекса не подключён"))
        }

        _syncProgress.value = SyncProgress(
            isSyncing = true,
            statusMessage = "Загружаем «Мне нравится»…",
            progress = 0.15f
        )

        return@withContext runCatching {
            ensureDefaultPlaylists()
            val likedIdsResult = yandexClient.fetchLikedTrackIds(token, uid)
            val likedIdPairs = likedIdsResult.getOrThrow()
            val rawLikedIds = likedIdPairs.map { it.substringBefore(":") }.toSet()

            _syncProgress.value = SyncProgress(
                isSyncing = true,
                statusMessage = "Загружаем треки (${likedIdPairs.size})…",
                progress = 0.35f
            )

            val likedTracks = yandexClient.fetchTracksByIds(token, likedIdPairs, markLiked = true)
                .getOrDefault(emptyList())

            val existingLiked = dao.getPlaylist(LIKED_PLAYLIST_ID)
            dao.upsertPlaylist(
                PlaylistEntity(
                    id = LIKED_PLAYLIST_ID,
                    yandexKind = 3L,
                    yandexOwnerUid = uid,
                    title = existingLiked?.title?.ifBlank { "Мне нравится" } ?: "Мне нравится",
                    description = existingLiked?.description?.ifBlank { "Синхронизировано с Яндекс Музыкой" }
                        ?: "Синхронизировано с Яндекс Музыкой",
                    coverUrl = existingLiked?.coverUrl?.takeIf { it.startsWith("file://") }
                        ?: likedTracks.firstOrNull()?.coverUrl,
                    trackCount = likedTracks.size,
                    isLikedCollection = true,
                    isYandex = false,
                    updatedAt = System.currentTimeMillis(),
                    customAccentHex = existingLiked?.customAccentHex,
                    customGradientHex = existingLiked?.customGradientHex,
                    customIconKey = existingLiked?.customIconKey,
                    sourceService = "YANDEX"
                )
            )
            dao.replacePlaylistTracks(LIKED_PLAYLIST_ID, likedTracks.map { it.toEntity() })

            _syncProgress.value = SyncProgress(
                isSyncing = true,
                statusMessage = "Загружаем ваши плейлисты…",
                progress = 0.6f
            )

            val playlists = yandexClient.fetchUserPlaylists(token, uid).getOrDefault(emptyList())
            val mergedPlaylists = playlists.map { incoming ->
                val prev = dao.getPlaylist(incoming.id)
                incoming.toEntity().copy(
                    coverUrl = prev?.coverUrl?.takeIf { it.startsWith("file://") } ?: incoming.coverUrl,
                    customAccentHex = prev?.customAccentHex,
                    customGradientHex = prev?.customGradientHex,
                    customIconKey = prev?.customIconKey
                )
            }
            dao.upsertPlaylists(mergedPlaylists)

            playlists.forEachIndexed { index, playlist ->
                val kind = playlist.yandexKind ?: return@forEachIndexed
                val owner = playlist.yandexOwnerUid ?: uid
                val fraction = 0.6f + (0.38f * (index + 1) / playlists.size.coerceAtLeast(1))
                _syncProgress.value = SyncProgress(
                    isSyncing = true,
                    statusMessage = "Плейлист «${playlist.title}»…",
                    progress = fraction
                )
                val tracks = yandexClient.fetchPlaylistTracks(token, owner, kind, rawLikedIds)
                    .getOrDefault(emptyList())
                if (tracks.isNotEmpty()) {
                    dao.replacePlaylistTracks(playlist.id, tracks.map { it.toEntity() })
                }
            }

            settingsStore.recordSyncCompleted(System.currentTimeMillis())

            _syncProgress.value = SyncProgress(
                isSyncing = false,
                statusMessage = "Синхронизация завершена",
                progress = 1f
            )
        }.onFailure { err ->
            _syncProgress.value = SyncProgress(
                isSyncing = false,
                statusMessage = "",
                progress = 0f,
                error = err.message ?: "Не удалось синхронизировать библиотеку"
            )
        }
    }

    suspend fun createLocalPlaylist(
        title: String,
        description: String = "Локальный плейлист",
        customAccentHex: Long? = null,
        customGradientHex: Long? = null,
        customIconKey: String? = null
    ): Playlist {
        val cleanTitle = title.trim().ifBlank { "Новый плейлист" }
        val playlist = Playlist(
            id = "local_${UUID.randomUUID().toString().take(8)}",
            title = cleanTitle,
            description = description.trim().ifBlank { "Локальный плейлист" },
            isYandex = false,
            updatedAt = System.currentTimeMillis(),
            customAccentHex = customAccentHex,
            customGradientHex = customGradientHex,
            customIconKey = customIconKey,
            sourceService = "LOCAL"
        )
        dao.upsertPlaylist(playlist.toEntity())
        return playlist
    }

    suspend fun deleteLocalPlaylist(playlistId: String) {
        if (playlistId != LIKED_PLAYLIST_ID) {
            dao.deletePlaylist(playlistId)
        }
    }

    suspend fun addTrackToPlaylist(playlistId: String, track: Track) {
        addTracksToPlaylistOrdered(playlistId, listOf(track))
    }

    /**
     * Adds tracks in exact 1 -> 2 -> 3 order to any local or Yandex playlist.
     * If target is a Yandex playlist and the user is signed in, syncs Yandex-backed tracks remotely too.
     */
    suspend fun addTracksToPlaylistOrdered(playlistId: String, tracks: List<Track>): Result<Int> =
        withContext(Dispatchers.IO) {
            runCatching {
                if (tracks.isEmpty()) return@runCatching 0
                if (playlistId == LIKED_PLAYLIST_ID) {
                    tracks.forEach { t ->
                        val updated = t.copy(isLiked = true)
                        dao.addTrackToPlaylistTop(LIKED_PLAYLIST_ID, updated.toEntity())
                        dao.updateTrackLiked(t.id, true)
                    }
                    val token = tokenStore.getYandexToken()
                    val uid = tokenStore.session.value.yandexUid
                    if (!token.isNullOrBlank() && !uid.isNullOrBlank()) {
                        tracks.mapNotNull { it.yandexId }.forEach { yId ->
                            yandexClient.setTrackLike(token, uid, yId, true)
                        }
                    }
                    return@runCatching tracks.size
                }

                dao.addTracksToPlaylistOrdered(playlistId, tracks.map { it.toEntity() })

                val targetPlaylist = dao.getPlaylist(playlistId)
                if (targetPlaylist?.isYandex == true && targetPlaylist.yandexKind != null) {
                    val token = tokenStore.getYandexToken()
                    val ownerUid = targetPlaylist.yandexOwnerUid ?: tokenStore.session.value.yandexUid
                    if (!token.isNullOrBlank() && !ownerUid.isNullOrBlank()) {
                        yandexClient.addTracksToPlaylist(
                            token = token,
                            ownerUid = ownerUid,
                            kind = targetPlaylist.yandexKind,
                            tracks = tracks
                        )
                    }
                }
                tracks.size
            }
        }

    suspend fun removeTracksFromPlaylist(playlistId: String, trackIds: List<String>) =
        withContext(Dispatchers.IO) {
            if (trackIds.isEmpty()) return@withContext
            dao.removeTracksFromPlaylist(playlistId, trackIds)
            if (playlistId == LIKED_PLAYLIST_ID) {
                trackIds.forEach { id ->
                    val t = dao.getTrackById(id)
                    dao.updateTrackLiked(id, false)
                    val token = tokenStore.getYandexToken()
                    val uid = tokenStore.session.value.yandexUid
                    if (!token.isNullOrBlank() && !uid.isNullOrBlank() && !t?.yandexId.isNullOrBlank()) {
                        yandexClient.setTrackLike(token, uid, t!!.yandexId!!, false)
                    }
                }
                val count = dao.observeLikedTracks().first().size
                dao.updatePlaylistCount(LIKED_PLAYLIST_ID, count, System.currentTimeMillis())
            }
        }

    /**
     * Clones a playlist (e.g., Yandex Music playlist) into a customizable local playlist
     * while preserving exact 1 -> 2 -> 3 track order.
     */
    suspend fun clonePlaylistToLocal(sourcePlaylistId: String, customTitle: String? = null): Result<Playlist> =
        withContext(Dispatchers.IO) {
            runCatching {
                val source = dao.getPlaylist(sourcePlaylistId)
                    ?: throw IllegalStateException("Плейлист не найден")
                val orderedTracks = if (sourcePlaylistId == LIKED_PLAYLIST_ID) {
                    dao.observeLikedTracks().first()
                } else {
                    dao.getTracksInPlaylist(sourcePlaylistId)
                }
                val newTitle = customTitle?.trim()?.takeIf { it.isNotBlank() }
                    ?: "${source.title} (моя копия)"
                val created = Playlist(
                    id = "local_${UUID.randomUUID().toString().take(8)}",
                    title = newTitle,
                    description = source.description.ifBlank { "Перенесено по порядку · ${orderedTracks.size} треков" },
                    coverUrl = source.coverUrl,
                    trackCount = orderedTracks.size,
                    isLikedCollection = false,
                    isYandex = false,
                    updatedAt = System.currentTimeMillis(),
                    customAccentHex = source.customAccentHex,
                    customGradientHex = source.customGradientHex,
                    customIconKey = source.customIconKey,
                    sourceService = source.sourceService
                )
                dao.upsertPlaylist(created.toEntity())
                if (orderedTracks.isNotEmpty()) {
                    dao.replacePlaylistTracks(created.id, orderedTracks)
                }
                created
            }
        }

    suspend fun updatePlaylistAppearance(
        playlistId: String,
        title: String,
        description: String,
        coverUrl: String?,
        customAccentHex: Long?,
        customGradientHex: Long?,
        customIconKey: String?
    ) = withContext(Dispatchers.IO) {
        val cleanTitle = title.trim().ifBlank { "Плейлист" }
        dao.updatePlaylistAppearance(
            playlistId = playlistId,
            title = cleanTitle,
            description = description.trim(),
            coverUrl = coverUrl,
            customAccentHex = customAccentHex,
            customGradientHex = customGradientHex,
            customIconKey = customIconKey,
            updatedAt = System.currentTimeMillis()
        )
    }

    /**
     * Copies a user-selected image URI (from zero-permission Android Photo Picker) into app-private
     * storage so the custom playlist cover survives app restarts and reboots.
     */
    suspend fun saveCustomPlaylistCover(playlistId: String, sourceUri: Uri): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                val safeName = playlistId.replace(Regex("""[^A-Za-z0-9_\-]"""), "_")
                val targetFile = File(playlistCoversDir, "${safeName}_${System.currentTimeMillis()}.jpg")
                // Remove older custom covers for the same playlist to save storage
                playlistCoversDir.listFiles()
                    ?.filter { it.name.startsWith("${safeName}_") && it.name != targetFile.name }
                    ?.forEach { runCatching { it.delete() } }

                val input = context.contentResolver.openInputStream(sourceUri)
                    ?: throw IllegalStateException("Не удалось открыть выбранное изображение")
                input.use { src ->
                    FileOutputStream(targetFile).use { dst ->
                        src.copyTo(dst)
                    }
                }
                if (!targetFile.exists() || targetFile.length() == 0L) {
                    throw IllegalStateException("Файл обложки пуст")
                }
                targetFile.toURI().toString()
            }
        }

    /**
     * Imports a playlist/album/track from Spotify, SoundCloud, YouTube Music, Deezer, or Yandex Music
     * in exact original 1 -> 2 -> 3 order and saves it as a local playable playlist.
     */
    suspend fun importExternalPlaylistFromUrl(url: String): Result<ImportedPlaylistResult> =
        withContext(Dispatchers.IO) {
            val token = tokenStore.getYandexToken()
            externalImportClient.importFromUrl(url, token).map { imported ->
                dao.upsertPlaylist(imported.playlist.toEntity())
                dao.replacePlaylistTracks(imported.playlist.id, imported.tracks.map { it.toEntity() })
                imported
            }
        }

    suspend fun toggleLike(track: Track): Boolean {
        val newLiked = !track.isLiked
        val existing = dao.getTrackById(track.id)
        if (existing == null) {
            dao.upsertTrack(track.copy(isLiked = newLiked).toEntity())
        } else {
            dao.updateTrackLiked(track.id, newLiked)
        }
        if (newLiked) {
            dao.addTrackToPlaylistTop(LIKED_PLAYLIST_ID, track.copy(isLiked = true).toEntity())
        } else {
            dao.removeTrackFromPlaylist(LIKED_PLAYLIST_ID, track.id)
        }
        val likedCount = dao.observeLikedTracks().first().size
        dao.updatePlaylistCount(LIKED_PLAYLIST_ID, likedCount, System.currentTimeMillis())

        // Sync back to Yandex if connected and track has a Yandex ID
        val token = tokenStore.getYandexToken()
        val uid = tokenStore.session.value.yandexUid
        if (!token.isNullOrBlank() && !uid.isNullOrBlank() && !track.yandexId.isNullOrBlank()) {
            yandexClient.setTrackLike(token, uid, track.yandexId, newLiked)
        }
        return newLiked
    }

    suspend fun searchLocal(query: String): List<Track> {
        if (query.isBlank()) return emptyList()
        return dao.searchLocalTracks(query.trim()).map { it.toDomain() }
    }

    /**
     * Progressive streaming multi-service search:
     * Launches Yandex Music, Hitmo, JioSaavn, YouTube Music, SoundCloud, Audius (and delayed Piped fallback)
     * independently in parallel and emits merged deduplicated results THE INSTANT each source replies!
     * Also annotates matching tracks with existing offline localFilePath for instant 0ms playback.
     */
    fun searchOnlineProgressive(query: String): Flow<ProgressiveSearchUpdate> = channelFlow {
        val trimmed = query.trim()
        if (trimmed.isBlank()) {
            send(ProgressiveSearchUpdate(emptyList(), isStillSearching = false))
            return@channelFlow
        }
        val cacheKey = trimmed.lowercase()
        val now = System.currentTimeMillis()
        synchronized(searchResultsCache) { searchResultsCache.get(cacheKey) }?.let { (ts, cachedList) ->
            if (now - ts < 120_000L && cachedList.isNotEmpty()) {
                send(ProgressiveSearchUpdate(cachedList, isStillSearching = false))
                return@channelFlow
            }
        }
        if (!isNetworkAvailable()) {
            send(
                ProgressiveSearchUpdate(
                    tracks = emptyList(),
                    isStillSearching = false,
                    error = "Нет подключения к интернету"
                )
            )
            return@channelFlow
        }

        val token = tokenStore.getYandexToken()
        val downloadedByKeyDeferred = async(Dispatchers.IO) {
            dao.getDownloadedTracks().associateBy {
                "${normalizeArtistForMatch(it.artist)}|${it.title.lowercase().trim()}"
            }
        }

        val buckets = ConcurrentHashMap<Int, List<Track>>()
        val remaining = AtomicInteger(0)
        val youtubeReturnedAny = AtomicBoolean(false)

        fun buildMergedList(downloadedByKey: Map<String, com.example.data.local.TrackEntity>): List<Track> {
            val ordered = buckets.entries
                .sortedBy { it.key }
                .flatMap { it.value }
            val seen = HashSet<String>(ordered.size)
            val result = ArrayList<Track>(ordered.size)
            for (t in ordered) {
                val key = "${normalizeArtistForMatch(t.artist)}|${t.title.lowercase().trim()}"
                if (!seen.add(key)) continue
                val offlineMatch = downloadedByKey[key]
                result.add(
                    if (offlineMatch != null && t.localFilePath.isNullOrBlank()) {
                        t.copy(
                            localFilePath = offlineMatch.localFilePath,
                            fileSizeBytes = offlineMatch.fileSizeBytes
                        )
                    } else t
                )
            }
            return result
        }

        suspend fun emitProgress() {
            val left = remaining.get()
            val downloadedByKey = downloadedByKeyDeferred.await()
            val merged = buildMergedList(downloadedByKey)
            if (left <= 0 && merged.isNotEmpty()) {
                synchronized(searchResultsCache) {
                    searchResultsCache.put(cacheKey, System.currentTimeMillis() to merged)
                }
            }
            send(
                ProgressiveSearchUpdate(
                    tracks = merged,
                    isStillSearching = left > 0
                )
            )
        }

        fun isSearchSourceReady(key: String): Boolean {
            val until = searchTimeoutCooldownUntil[key] ?: return true
            return System.currentTimeMillis() >= until
        }

        data class SearchTaskSpec(
            val priority: Int,
            val key: String,
            val timeoutMs: Long,
            val run: suspend () -> List<Track>
        )

        val providerTasks: List<SearchTaskSpec> = buildList {
            if (!token.isNullOrBlank() && isSearchSourceReady("YANDEX")) {
                add(SearchTaskSpec(0, "YANDEX", 1_850L) {
                    yandexClient.searchTracks(token, trimmed).getOrThrow()
                })
            }
            if (isSearchSourceReady("HITMO")) {
                add(SearchTaskSpec(1, "HITMO", 1_850L) {
                    multiSourceClient.searchHitmoTracks(trimmed, limit = 12)
                })
            }
            if (isSearchSourceReady("INNERTUBE")) {
                add(SearchTaskSpec(2, "INNERTUBE", 1_850L) {
                    val yt = innerTubeClient.searchMusicTracks(trimmed, limit = 18).getOrThrow()
                    if (yt.isNotEmpty()) youtubeReturnedAny.set(true)
                    yt
                })
            }
            if (isSearchSourceReady("SAAVN")) {
                add(SearchTaskSpec(3, "SAAVN", 1_500L) {
                    multiSourceClient.searchSaavnTracks(trimmed, limit = 8)
                })
            }
            if (isSearchSourceReady("SOUNDCLOUD")) {
                add(SearchTaskSpec(4, "SOUNDCLOUD", 1_500L) {
                    multiSourceClient.searchSoundCloudTracks(trimmed, limit = 10)
                })
            }
            if (isSearchSourceReady("AUDIUS")) {
                add(SearchTaskSpec(5, "AUDIUS", 1_500L) {
                    multiSourceClient.searchAudiusTracks(trimmed, limit = 6)
                })
            }
            if (isSearchSourceReady("PIPED")) {
                add(SearchTaskSpec(6, "PIPED", 1_350L) {
                    delay(320L)
                    val primaryCount = (buckets[0]?.size ?: 0) + (buckets[1]?.size ?: 0) + (buckets[2]?.size ?: 0)
                    if (youtubeReturnedAny.get() || primaryCount >= 3) emptyList()
                    else multiSourceClient.searchPipedTracks(trimmed, limit = 12)
                })
            }
        }

        if (providerTasks.isEmpty()) {
            searchTimeoutCooldownUntil.clear()
            send(ProgressiveSearchUpdate(emptyList(), isStillSearching = false))
            return@channelFlow
        }

        remaining.set(providerTasks.size)

        coroutineScope {
            providerTasks.forEach { spec ->
                launch(Dispatchers.IO) {
                    val found = withTimeoutOrNull(spec.timeoutMs) {
                        runCatching { spec.run() }.onFailure {
                            searchTimeoutCooldownUntil[spec.key] = System.currentTimeMillis() + 45_000L
                        }.getOrNull()
                    }
                    if (found == null) {
                        searchTimeoutCooldownUntil[spec.key] = System.currentTimeMillis() + 45_000L
                    } else {
                        searchTimeoutCooldownUntil.remove(spec.key)
                        if (found.isNotEmpty()) {
                            buckets[spec.priority] = found
                        }
                    }
                    remaining.decrementAndGet()
                    emitProgress()
                }
            }
        }
    }

    suspend fun searchOnline(query: String): Result<List<Track>> = withContext(Dispatchers.IO) {
        var last = ProgressiveSearchUpdate(emptyList(), isStillSearching = false)
        searchOnlineProgressive(query).collect { last = it }
        if (last.error != null && last.tracks.isEmpty()) {
            Result.failure(IllegalStateException(last.error))
        } else {
            Result.success(last.tracks)
        }
    }

    /**
     * Ultra-fast hybrid audio stream resolver:
     * 1) Instant 0ms local offline file check (by ID OR artist+title) — NEVER blocks on network/Video Canvas!
     * 2) Instant 0ms in-memory resolved stream cache + pre-resolved search URL hit (Hitmo/Saavn)
     * 3) True ALL-PARALLEL multi-service race (Yandex Direct + Hitmo + Saavn + InnerTube + Piped + SoundCloud + Audius)
     *    with 90s negative cooldown on failing/blocked sources and tight 8.5s ceiling.
     */
    suspend fun resolveStreamForTrack(
        track: Track,
        excludedSources: Set<StreamSource> = emptySet(),
        progressiveOnly: Boolean = false
    ): Result<ResolvedStream> = withContext(Dispatchers.IO) {
        // 1. TRUE 0ms OFFLINE FAST-PATH: if downloaded on disk, return IMMEDIATELY with ZERO network calls!
        findLocalDownloadedStream(track)?.let { localStream ->
            return@withContext Result.success(localStream)
        }

        val latest = dao.getTrackById(track.id)?.toDomain() ?: track
        val currentSettings = settingsStore.settingsFlow.first()
        val offlineOnly = currentSettings.offlineModeOnly

        if (offlineOnly) {
            return@withContext Result.failure(
                StreamResolutionException(
                    TrackUnavailableInfo(
                        kind = TrackUnavailableKind.SOURCE_ERROR,
                        detailMessage = "Включён режим «Только офлайн». Скачайте трек заранее или отключите офлайн-режим."
                    )
                )
            )
        }

        if (!isNetworkAvailable()) {
            return@withContext Result.failure(
                StreamResolutionException(
                    TrackUnavailableInfo(
                        kind = TrackUnavailableKind.SOURCE_ERROR,
                        detailMessage = "Нет подключения к интернету. Доступны только скачанные треки."
                    )
                )
            )
        }

        // 2. Fast-path: reuse freshly resolved HTTPS stream URL from memory cache OR Search pre-resolved URL
        val now = System.currentTimeMillis()
        val cached = synchronized(streamCache) { streamCache.get(latest.id) }
        if (cached != null &&
            cached.stream.source !in excludedSources &&
            (!progressiveOnly || !cached.stream.audioUrl.contains(".m3u8", ignoreCase = true)) &&
            cached.quality == currentSettings.audioQuality &&
            now - cached.cachedAtMs < STREAM_CACHE_TTL_MS
        ) {
            return@withContext Result.success(cached.stream)
        }

        val preResolved = multiSourceClient.getPreResolvedStream(latest.id)
        if (preResolved != null &&
            preResolved.source !in excludedSources &&
            (!progressiveOnly || !preResolved.audioUrl.contains(".m3u8", ignoreCase = true))
        ) {
            synchronized(streamCache) {
                streamCache.put(
                    latest.id,
                    CachedStreamEntry(preResolved, System.currentTimeMillis(), currentSettings.audioQuality)
                )
            }
            return@withContext Result.success(preResolved)
        }

        fun cacheAndReturn(resolved: ResolvedStream): Result<ResolvedStream> {
            recordSourceSuccess(resolved.source)
            synchronized(streamCache) {
                streamCache.put(
                    latest.id,
                    CachedStreamEntry(resolved, System.currentTimeMillis(), currentSettings.audioQuality)
                )
            }
            return Result.success(resolved)
        }

        val sawGeoBlock = AtomicBoolean(false)
        val geoBlockHttpCode = AtomicReference<Int?>(null)
        val geoBlockReason = AtomicReference<String?>(null)
        val token = tokenStore.getYandexToken()

        // 3. True ALL-PARALLEL multi-service race: returns the instant ANY source wins (never blocks on slow HTTP calls!)
        val raceJob = SupervisorJob()
        val raceScope = CoroutineScope(Dispatchers.IO + raceJob)
        val winner = CompletableDeferred<ResolvedStream?>()

        fun submitSuccess(stream: ResolvedStream) {
            if (progressiveOnly && stream.audioUrl.contains(".m3u8", ignoreCase = true)) return
            winner.complete(stream)
        }

        fun noteGeoBlock(code: Int, reason: String) {
            sawGeoBlock.set(true)
            geoBlockHttpCode.compareAndSet(null, code)
            geoBlockReason.compareAndSet(null, reason)
        }

        val racedStream: ResolvedStream? = try {
            val jobs = buildList {
                // 0. Yandex Direct stream (in parallel — NEVER blocks other sources if unavailable!)
                if (!token.isNullOrBlank() &&
                    !latest.yandexId.isNullOrBlank() &&
                    StreamSource.YANDEX_DIRECT !in excludedSources
                ) {
                    add(raceScope.launch {
                        if (currentSettings.preferUncensored) delay(350L)
                        withTimeoutOrNull(2_800L) {
                            when (val yandexOutcome = yandexClient.resolveDirectStreamDetailed(
                                token = token,
                                yandexTrackId = latest.yandexId,
                                quality = currentSettings.audioQuality,
                                trackDurationMs = latest.durationMs
                            )) {
                                is YandexMusicClient.YandexDirectOutcome.Success -> {
                                    submitSuccess(
                                        ResolvedStream(
                                            audioUrl = yandexOutcome.url,
                                            videoCanvasUrl = null,
                                            source = StreamSource.YANDEX_DIRECT,
                                            youtubeVideoId = latest.youtubeVideoId,
                                            mimeType = "audio/mpeg"
                                        )
                                    )
                                }
                                is YandexMusicClient.YandexDirectOutcome.GeoBlocked -> {
                                    noteGeoBlock(
                                        yandexOutcome.httpCode,
                                        "Трек ограничен в вашем регионе на Яндекс Музыке (HTTP ${yandexOutcome.httpCode})"
                                    )
                                }
                                YandexMusicClient.YandexDirectOutcome.Unavailable -> Unit
                            }
                        }
                    })
                }

                // A. Hitmo MP3 (works fast in Russia & globally without VPN, uncensored catalog)
                if (StreamSource.HITMO !in excludedSources) {
                    add(raceScope.launch {
                        if (isSourceOnCooldown(StreamSource.HITMO)) delay(350L)
                        withTimeoutOrNull(2_900L) {
                            when (val res = multiSourceClient.resolveHitmoStream(latest.artist, latest.title, latest.durationMs)) {
                                is MultiSourceStreamOutcome.Success -> submitSuccess(res.stream)
                                is MultiSourceStreamOutcome.GeoBlocked -> noteGeoBlock(res.httpCode, res.reason)
                                MultiSourceStreamOutcome.NotFound -> recordSourceFailure(StreamSource.HITMO)
                            }
                        }
                    })
                }

                // B. JioSaavn Direct AAC/MP4
                if (StreamSource.SAAVN !in excludedSources) {
                    add(raceScope.launch {
                        if (isSourceOnCooldown(StreamSource.SAAVN)) delay(450L)
                        withTimeoutOrNull(3_800L) {
                            when (val res = multiSourceClient.resolveSaavnStream(latest.artist, latest.title, latest.durationMs, currentSettings.audioQuality)) {
                                is MultiSourceStreamOutcome.Success -> submitSuccess(res.stream)
                                is MultiSourceStreamOutcome.GeoBlocked -> noteGeoBlock(res.httpCode, res.reason)
                                MultiSourceStreamOutcome.NotFound -> recordSourceFailure(StreamSource.SAAVN)
                            }
                        }
                    })
                }

                // C. YouTube Music / InnerTube + Invidious fallback
                if (StreamSource.INNERTUBE !in excludedSources || StreamSource.INVIDIOUS !in excludedSources) {
                    add(raceScope.launch {
                        if (isSourceOnCooldown(StreamSource.INNERTUBE)) delay(450L)
                        withTimeoutOrNull(4_200L) {
                            val videoId = latest.youtubeVideoId ?: innerTubeClient.findBestVideoId(
                                artist = latest.artist,
                                title = latest.title,
                                targetDurationMs = latest.durationMs
                            )
                            if (!videoId.isNullOrBlank()) {
                                runCatching {
                                    if (dao.getTrackById(latest.id) == null) {
                                        dao.upsertTrack(latest.copy(youtubeVideoId = videoId).toEntity())
                                    } else {
                                        dao.updateTrackYoutubeVideoId(latest.id, videoId)
                                    }
                                }
                                if (StreamSource.INNERTUBE !in excludedSources) {
                                    when (val ytOutcome = innerTubeClient.resolvePlayableStreamDetailed(
                                        videoId = videoId,
                                        quality = currentSettings.audioQuality,
                                        includeVideoCanvas = false
                                    )) {
                                        is InnerTubeClient.InnerTubeResolveOutcome.Success -> {
                                            submitSuccess(ytOutcome.stream)
                                            return@withTimeoutOrNull
                                        }
                                        is InnerTubeClient.InnerTubeResolveOutcome.GeoBlocked -> {
                                            noteGeoBlock(ytOutcome.httpCode, ytOutcome.reason)
                                        }
                                        InnerTubeClient.InnerTubeResolveOutcome.Unavailable -> {
                                            recordSourceFailure(StreamSource.INNERTUBE)
                                        }
                                    }
                                }
                                if (StreamSource.INVIDIOUS !in excludedSources) {
                                    when (val invOutcome = multiSourceClient.resolveInvidiousStream(videoId, currentSettings.audioQuality)) {
                                        is MultiSourceStreamOutcome.Success -> submitSuccess(invOutcome.stream)
                                        is MultiSourceStreamOutcome.GeoBlocked -> noteGeoBlock(invOutcome.httpCode, invOutcome.reason)
                                        MultiSourceStreamOutcome.NotFound -> recordSourceFailure(StreamSource.INVIDIOUS)
                                    }
                                }
                            } else {
                                recordSourceFailure(StreamSource.INNERTUBE)
                            }
                        }
                    })
                }

                // D. Piped Multi-Instance Parallel Relay
                if (StreamSource.PIPED !in excludedSources) {
                    add(raceScope.launch {
                        if (isSourceOnCooldown(StreamSource.PIPED)) delay(450L)
                        withTimeoutOrNull(3_800L) {
                            when (val pipedOutcome = multiSourceClient.resolvePipedStream(
                                videoId = latest.youtubeVideoId,
                                artist = latest.artist,
                                title = latest.title,
                                targetDurationMs = latest.durationMs,
                                quality = currentSettings.audioQuality
                            )) {
                                is MultiSourceStreamOutcome.Success -> submitSuccess(pipedOutcome.stream)
                                is MultiSourceStreamOutcome.GeoBlocked -> noteGeoBlock(pipedOutcome.httpCode, pipedOutcome.reason)
                                MultiSourceStreamOutcome.NotFound -> recordSourceFailure(StreamSource.PIPED)
                            }
                        }
                    })
                }

                // E. SoundCloud (direct ID or cross-service match)
                if (StreamSource.SOUNDCLOUD !in excludedSources) {
                    add(raceScope.launch {
                        if (isSourceOnCooldown(StreamSource.SOUNDCLOUD)) delay(450L)
                        withTimeoutOrNull(3_800L) {
                            val scOutcome = if (latest.source == "SOUNDCLOUD" || latest.id.startsWith("sc_")) {
                                multiSourceClient.resolveSoundCloudById(latest.id.removePrefix("sc_"), progressiveOnly)
                            } else {
                                multiSourceClient.resolveSoundCloudStream(latest.artist, latest.title, latest.durationMs, progressiveOnly)
                            }
                            when (scOutcome) {
                                is MultiSourceStreamOutcome.Success -> submitSuccess(scOutcome.stream)
                                is MultiSourceStreamOutcome.GeoBlocked -> noteGeoBlock(scOutcome.httpCode, scOutcome.reason)
                                MultiSourceStreamOutcome.NotFound -> recordSourceFailure(StreamSource.SOUNDCLOUD)
                            }
                        }
                    })
                }

                // F. Audius Open Music Network
                if (StreamSource.AUDIUS !in excludedSources) {
                    add(raceScope.launch {
                        if (isSourceOnCooldown(StreamSource.AUDIUS)) delay(450L)
                        withTimeoutOrNull(3_600L) {
                            val auOutcome = if (latest.source == "AUDIUS" || latest.id.startsWith("au_")) {
                                multiSourceClient.resolveAudiusById(latest.id.removePrefix("au_"))
                            } else {
                                multiSourceClient.resolveAudiusStream(latest.artist, latest.title, latest.durationMs)
                            }
                            when (auOutcome) {
                                is MultiSourceStreamOutcome.Success -> submitSuccess(auOutcome.stream)
                                is MultiSourceStreamOutcome.GeoBlocked -> noteGeoBlock(auOutcome.httpCode, auOutcome.reason)
                                MultiSourceStreamOutcome.NotFound -> recordSourceFailure(StreamSource.AUDIUS)
                            }
                        }
                    })
                }
            }

            raceScope.launch {
                jobs.forEach { it.join() }
                if (!winner.isCompleted) winner.complete(null)
            }

            withTimeoutOrNull(3_600L) {
                winner.await()
            }
        } finally {
            raceJob.cancel()
        }

        if (racedStream != null) {
            return@withContext cacheAndReturn(racedStream)
        }

        val unavailableInfo = if (sawGeoBlock.get()) {
            val code = geoBlockHttpCode.get() ?: 451
            TrackUnavailableInfo(
                kind = TrackUnavailableKind.GEO_BLOCKED,
                detailMessage = geoBlockReason.get()
                    ?: "Трек «${latest.title}» недоступен в вашем регионе (HTTP $code) на всех проверенных источниках.",
                httpCode = code
            )
        } else {
            TrackUnavailableInfo(
                kind = TrackUnavailableKind.NOT_FOUND,
                detailMessage = "Аудиопоток для «${latest.title}» не найден (проверены Яндекс, Hitmo, Saavn, YouTube Music, Piped, SoundCloud и Audius)."
            )
        }
        Result.failure(StreamResolutionException(unavailableInfo))
    }

    /**
     * Non-blocking asynchronous Video Canvas loader called ONLY after audio playback has already started.
     */
    suspend fun resolveVideoCanvasAsync(track: Track): String? =
        resolveVideoCanvasDetailedAsync(track)?.first

    suspend fun resolveVideoCanvasDetailedAsync(track: Track): Pair<String, String?>? = withContext(Dispatchers.IO) {
        val currentSettings = settingsStore.settingsFlow.first()
        if (currentSettings.offlineModeOnly ||
            currentSettings.ecoModeEnabled ||
            !shouldLoadVideoCanvas(currentSettings.videoCanvasMode)
        ) {
            return@withContext null
        }
        resolveVideoCanvasOnly(track, currentSettings.audioQuality)
    }

    private suspend fun resolveVideoCanvasOnly(track: Track, quality: AudioQuality): Pair<String, String?>? {
        return runCatching {
            val primaryId = track.youtubeVideoId ?: innerTubeClient.findBestVideoId(
                artist = track.artist,
                title = track.title,
                targetDurationMs = track.durationMs
            )
            if (!primaryId.isNullOrBlank()) {
                val primaryStream = innerTubeClient.resolvePlayableStream(primaryId, quality, includeVideoCanvas = true)
                if (primaryStream?.videoCanvasUrl != null) {
                    return@runCatching primaryStream.videoCanvasUrl to primaryStream.videoCanvasUserAgent
                }
            }
            // Fallback: YouTube Music art-tracks have no video stream; search official clip video instead
            val clipId = innerTubeClient.findBestVideoClipId(track.artist, track.title)
                ?.takeIf { it != primaryId }
                ?: return@runCatching null
            val clipStream = innerTubeClient.resolvePlayableStream(clipId, quality, includeVideoCanvas = true)
            clipStream?.videoCanvasUrl?.let { it to clipStream.videoCanvasUserAgent }
        }.getOrNull()
    }

    suspend fun getOrFetchLyrics(
        track: Track,
        forceRefresh: Boolean = false
    ): Result<LyricsData> = withContext(Dispatchers.IO) {
        if (!forceRefresh) {
            val cached = dao.getLyricsCache(track.id)
            if (cached != null && !LrclibClient.isStaleBadLyricsCache(cached.syncedLyricsRaw, cached.plainLyrics)) {
                val domain = cached.toDomain()
                if (domain.hasAnyLyrics) {
                    return@withContext Result.success(domain)
                }
            }
        }
        val offlineOnly = settingsStore.settingsFlow.first().offlineModeOnly
        if (offlineOnly) {
            return@withContext Result.failure(
                IllegalStateException("Текст не сохранён в офлайн-кэше")
            )
        }
        val fetched = lrclibClient.fetchLyrics(
            trackId = track.id,
            artist = track.artist,
            title = track.title,
            album = track.album,
            durationMs = track.durationMs,
            yandexToken = tokenStore.getYandexToken(),
            yandexTrackId = track.yandexId
        ) ?: return@withContext Result.failure(
            IllegalStateException("Текст для этого трека не найден")
        )
        val existingCached = dao.getLyricsCache(track.id)
        val merged = if (existingCached != null &&
            !existingCached.syncedLyricsRaw.isNullOrBlank() &&
            fetched.syncedLyricsRaw.isNullOrBlank()
        ) {
            fetched.copy(syncedLyricsRaw = existingCached.syncedLyricsRaw)
        } else {
            fetched
        }
        val domain = merged.toDomain()
        if (!domain.hasAnyLyrics) {
            return@withContext Result.failure(
                IllegalStateException("Текст для этого трека не найден")
            )
        }
        dao.upsertLyricsCache(merged)
        Result.success(domain)
    }

    suspend fun downloadTrack(track: Track): Result<File> = withContext(Dispatchers.IO) {
        _downloads.update {
            it + (track.id to DownloadTaskState(track.id, progress = 0.04f, isDownloading = true))
        }
        var targetFileRef: File? = null
        return@withContext runCatching {
            if (dao.getTrackById(track.id) == null) {
                dao.upsertTrack(track.toEntity())
            }
            // Start fetching & caching timecoded lyrics IN PARALLEL with downloading audio so offline has LRC timecodes!
            val cachedLyrics = dao.getLyricsCache(track.id)
            val needsTimecodedLyrics = cachedLyrics == null ||
                cachedLyrics.syncedLyricsRaw.isNullOrBlank() ||
                LrclibClient.isStaleBadLyricsCache(cachedLyrics.syncedLyricsRaw, cachedLyrics.plainLyrics)
            val lyricsJob = if (needsTimecodedLyrics && isNetworkAvailable()) {
                async { runCatching { getOrFetchLyrics(track, forceRefresh = cachedLyrics != null) } }
            } else null

            findCompleteCachedAudioStream(track)?.let { cachedLocal ->
                val srcFile = runCatching { File(Uri.parse(cachedLocal.audioUrl).path.orEmpty()) }.getOrNull()
                if (srcFile != null && srcFile.exists() && srcFile.length() > 16_384L) {
                    val ext = srcFile.extension.ifBlank { "m4a" }
                    val targetFile = File(tracksDir, "${sha256Hex(track.id)}.$ext")
                    targetFileRef = targetFile
                    require(isPathInsideTracksDir(targetFile)) { "Некорректный путь кэша" }
                    srcFile.copyTo(targetFile, overwrite = true)
                    if (targetFile.length() >= 8_192L) {
                        dao.updateTrackDownload(track.id, targetFile.absolutePath, targetFile.length())
                        lyricsJob?.let { withTimeoutOrNull(6_500L) { it.await() } }
                        _downloads.update { it - track.id }
                        return@runCatching targetFile
                    }
                }
            }

            val stream = resolveStreamForTrack(track, progressiveOnly = true).getOrThrow()
            if (stream.source == StreamSource.LOCAL_CACHE) {
                lyricsJob?.let { withTimeoutOrNull(3_500L) { it.await() } }
                val existing = File(track.localFilePath.orEmpty())
                if (existing.exists() && existing.length() > 4096L) {
                    _downloads.update { it - track.id }
                    return@runCatching existing
                }
            }

            val ext = when {
                stream.mimeType?.contains("webm") == true -> "opus"
                stream.mimeType?.contains("mpeg") == true || stream.audioUrl.contains(".mp3", ignoreCase = true) -> "mp3"
                else -> "m4a"
            }
            val safeName = "${sha256Hex(track.id)}.$ext"
            val targetFile = File(tracksDir, safeName)
            targetFileRef = targetFile
            require(isPathInsideTracksDir(targetFile)) { "Некорректный путь кэша" }

            val request = Request.Builder()
                .url(stream.audioUrl)
                .header("User-Agent", stream.audioUserAgent ?: MultiSourceAudioClient.WEB_USER_AGENT)
                .header("Accept", "*/*")
                .get()
                .build()

            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw IllegalStateException("Ошибка скачивания (HTTP ${response.code})")
                }
                val contentType = response.header("Content-Type")?.lowercase().orEmpty()
                if (contentType.contains("text/html") || contentType.contains("mpegurl")) {
                    throw IllegalStateException("Источник вернул неподдерживаемый формат потока")
                }
                val body = response.body ?: throw IllegalStateException("Пустой аудиопоток")
                val total = body.contentLength()
                var downloaded = 0L
                var lastProgressEmitMs = 0L

                body.byteStream().use { input ->
                    FileOutputStream(targetFile).use { output ->
                        val buffer = ByteArray(16 * 1024)
                        var read: Int
                        while (input.read(buffer).also { read = it } != -1) {
                            output.write(buffer, 0, read)
                            downloaded += read
                            val nowMs = System.currentTimeMillis()
                            if (nowMs - lastProgressEmitMs >= 120L) {
                                lastProgressEmitMs = nowMs
                                val fraction = if (total > 0L) {
                                    (downloaded.toFloat() / total.toFloat()).coerceIn(0.06f, 0.99f)
                                } else {
                                    ((downloaded.toFloat() / (4f * 1024f * 1024f)).coerceIn(0.08f, 0.92f))
                                }
                                _downloads.update { map ->
                                    map + (track.id to DownloadTaskState(track.id, progress = fraction, isDownloading = true))
                                }
                            }
                        }
                    }
                }
            }

            if (targetFile.length() < 8_192L) {
                targetFile.delete()
                throw IllegalStateException("Скачанный файл повреждён или пуст")
            }

            dao.updateTrackDownload(track.id, targetFile.absolutePath, targetFile.length())
            // Wait cleanly for the parallel timecoded-lyrics job so offline mode opens lyrics + timecodes instantly
            lyricsJob?.let { withTimeoutOrNull(6_500L) { it.await() } }
            _downloads.update { it - track.id }
            targetFile
        }.onFailure { err ->
            targetFileRef?.let { if (it.exists()) it.delete() }
            _downloads.update {
                it + (track.id to DownloadTaskState(track.id, isDownloading = false, error = err.message))
            }
        }
    }

    suspend fun removeDownloadedTrack(trackId: String) = withContext(Dispatchers.IO) {
        val track = dao.getTrackById(trackId)
        track?.localFilePath?.let { path ->
            val file = File(path)
            if (isPathInsideTracksDir(file) && file.exists()) {
                file.delete()
            }
        }
        dao.updateTrackDownload(trackId, null, 0L)
    }

    suspend fun calculateCacheSizeBytes(): Long = withContext(Dispatchers.IO) {
        getStorageStats().totalAppBytes
    }

    suspend fun getStorageStats(): StorageStats = withContext(Dispatchers.IO) {
        val audioBytes = tracksDir.listFiles()?.sumOf { it.length() } ?: 0L
        val imageCacheDir = File(context.cacheDir, "image_cache")
        val streamCacheBytes = streamTracksCacheDir.listFiles()?.sumOf { it.length() } ?: 0L
        val imageBytes = (imageCacheDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }) + streamCacheBytes
        val lyricsCount = dao.countLyricsCache()
        val downloadedCount = dao.getDownloadedTracks().size
        val statFs = runCatching { StatFs(context.filesDir.absolutePath) }.getOrNull()
        val freeBytes = statFs?.availableBytes ?: 0L
        val totalBytes = (statFs?.totalBytes ?: 1L).coerceAtLeast(1L)

        StorageStats(
            audioBytes = audioBytes,
            imageCacheBytes = imageBytes,
            lyricsCount = lyricsCount,
            downloadedTrackCount = downloadedCount,
            deviceFreeBytes = freeBytes,
            deviceTotalBytes = totalBytes
        )
    }

    suspend fun clearImageAndLyricsCache() = withContext(Dispatchers.IO) {
        File(context.cacheDir, "image_cache").deleteRecursively()
        synchronized(streamCacheCleanupLock) {
            streamTracksCacheDir.listFiles()?.forEach { runCatching { it.delete() } }
        }
        dao.clearLyricsCache()
    }

    suspend fun clearAllDownloadsAndCache() = withContext(Dispatchers.IO) {
        tracksDir.listFiles()?.forEach { it.delete() }
        File(context.cacheDir, "image_cache").deleteRecursively()
        synchronized(streamCacheCleanupLock) {
            streamTracksCacheDir.listFiles()?.forEach { runCatching { it.delete() } }
        }
        dao.clearAllDownloadRecords()
        dao.clearLyricsCache()
    }

    /**
     * Verifies integrity of all downloaded audio tracks on disk and cleans orphaned files/records.
     */
    suspend fun verifyOfflineCache(): CacheVerificationReport = withContext(Dispatchers.IO) {
        val dbDownloaded = dao.getDownloadedTracks()
        val validPaths = mutableSetOf<String>()
        var verified = 0
        var repaired = 0
        var totalBytes = 0L

        for (entity in dbDownloaded) {
            val path = entity.localFilePath
            val file = path?.let { File(it) }
            if (file != null && file.exists() && file.length() > 1024L && isPathInsideTracksDir(file)) {
                val canonical = file.canonicalPath
                validPaths.add(canonical)
                totalBytes += file.length()
                if (entity.fileSizeBytes != file.length()) {
                    dao.updateTrackDownload(entity.id, file.absolutePath, file.length())
                    repaired++
                }
                verified++
            } else {
                dao.updateTrackDownload(entity.id, null, 0L)
                repaired++
            }
        }

        var removedOrphans = 0
        tracksDir.listFiles()?.forEach { diskFile ->
            if (diskFile.isFile && diskFile.canonicalPath !in validPaths) {
                if (diskFile.delete()) removedOrphans++
            }
        }

        val summary = buildString {
            append("Проверено: $verified треков")
            if (repaired > 0) append(" · исправлено: $repaired")
            if (removedOrphans > 0) append(" · очищено лишних файлов: $removedOrphans")
        }
        settingsStore.recordCacheVerification(System.currentTimeMillis(), summary)

        CacheVerificationReport(
            verifiedCount = verified,
            repairedRecords = repaired,
            removedOrphanFiles = removedOrphans,
            totalAudioBytes = totalBytes,
            summary = summary
        )
    }

    /**
     * Progressive multithreaded "Моя волна" generator:
     * - Offline / Favorite-local -> emits immediately (0ms).
     * - Online -> launches Rotor, Yandex Search, Hitmo, Saavn, Audius, SoundCloud, InnerTube & Chart
     *   in independent parallel coroutines and emits the initial batch as soon as >= 6 valid tracks arrive
     *   (or after a short 1,000ms grace window), while remaining slower sources keep populating and append
     *   extra diverse tracks seamlessly in the background.
     */
    fun buildWaveQueueProgressive(
        tuning: WaveTuning,
        excludeTrackIds: Set<String> = emptySet(),
        rotorSeedTrackId: String? = null
    ): Flow<Result<WaveBatch>> = channelFlow {
        val currentSettings = settingsStore.settingsFlow.first()
        if (currentSettings.offlineModeOnly) {
            val allOffline = dao.getDownloadedTracks().map { it.toDomain() }
            val freshOffline = allOffline.filter { it.id !in excludeTrackIds }.ifEmpty { allOffline }.shuffled()
            if (freshOffline.isNotEmpty()) {
                send(Result.success(WaveBatch(freshOffline, isInitial = true)))
            } else {
                send(Result.failure(IllegalStateException("В офлайн-режиме нет скачанных треков для «Моей волны»")))
            }
            return@channelFlow
        }

        val likedRaw = dao.observeLikedTracks().first().map { it.toDomain() }
        val recentRaw = dao.observeRecentTracks().first().map { it.toDomain() }
        val liked = likedRaw.filter {
            (!currentSettings.blockMadkidEnabled || !isBlockedMadkidTrack(it)) &&
                (!currentSettings.blockPhonkEnabled || !isBlockedPhonkTrack(it))
        }
        val recent = recentRaw.filter {
            (!currentSettings.blockMadkidEnabled || !isBlockedMadkidTrack(it)) &&
                (!currentSettings.blockPhonkEnabled || !isBlockedPhonkTrack(it))
        }

        if (tuning.character == WaveCharacter.FAVORITE &&
            liked.size >= 4 &&
            tuning.mood == null &&
            tuning.activity == null &&
            excludeTrackIds.isEmpty()
        ) {
            send(Result.success(WaveBatch(interleaveWaveTracks(liked.shuffled()), isInitial = true)))
            return@channelFlow
        }

        val seedArtists = (liked + recent)
            .map { InnerTubeClient.cleanArtistName(it.artist) }
            .filter { it.length >= 2 && !it.equals("Неизвестный исполнитель", ignoreCase = true) }
            .groupingBy { it.lowercase() }
            .eachCount()
            .entries
            .sortedByDescending { it.value }
            .take(5)
            .map { it.key }
        val seedArtist = seedArtists.shuffled().firstOrNull()
        val query = buildString {
            if (tuning.activity != null) {
                append(tuning.activity.searchHint)
            } else if (tuning.mood != null) {
                append(tuning.mood.searchHint)
            } else if (tuning.character != null) {
                append(tuning.character.searchHint)
            } else if (seedArtist != null) {
                append("$seedArtist mix")
            } else {
                append("top hits electronic indie pop rock")
            }
            if (tuning.mood != null && tuning.activity != null) {
                append(" ")
                append(tuning.mood.searchHint.substringBefore(" "))
            }
            if (tuning.character == WaveCharacter.FAVORITE && seedArtist != null) {
                append(" ")
                append(seedArtist)
            }
        }.trim()

        val secondarySeed = seedArtists.filterNot { it == seedArtist }.shuffled().firstOrNull()
        val token = tokenStore.getYandexToken()
        val skipCooldowns = settingsStore.getWaveFeedbackCooldowns()
        val blockMadkid = currentSettings.blockMadkidEnabled
        val blockPhonk = currentSettings.blockPhonkEnabled
        val airfryerMode = currentSettings.airfryerModeEnabled

        val knownKeys = (liked + recent)
            .map { "${it.artist.lowercase().trim()}|${it.title.lowercase().trim()}" }
            .toSet()
        val likedIdSet = liked.map { it.id }.toSet()
        val likedKeySet = liked
            .map { "${it.artist.lowercase().trim()}|${it.title.lowercase().trim()}" }
            .toSet()

        fun isLikedTrack(t: Track): Boolean =
            t.id in likedIdSet ||
                "${t.artist.lowercase().trim()}|${t.title.lowercase().trim()}" in likedKeySet ||
                t.isLiked

        fun isOnSkipCooldown(t: Track): Boolean {
            val k = "${t.artist.lowercase().trim()}|${t.title.lowercase().trim()}"
            return (skipCooldowns[k] ?: 0L) > System.currentTimeMillis()
        }

        fun isAllowedWaveCandidate(t: Track): Boolean =
            t.id !in excludeTrackIds &&
                (!tuning.excludeLiked || !isLikedTrack(t)) &&
                (!blockMadkid || !isBlockedMadkidTrack(t)) &&
                (!blockPhonk || !isBlockedPhonkTrack(t)) &&
                !isOnSkipCooldown(t) &&
                !isLongMixOrPodcast(t) &&
                (t.durationMs <= 0L || t.durationMs >= 45_000L)

        val genreCounts = mutableMapOf<String, Int>()
        (liked + recent).forEach { t ->
            extractGenreTags(t).forEach { g ->
                if (!(blockPhonk && g == "phonk")) genreCounts[g] = (genreCounts[g] ?: 0) + 1
            }
        }
        val topGenreHint = genreCounts.entries.sortedByDescending { it.value }.map { it.key }.shuffled().firstOrNull()

        fun rankAndBuildWaveTracks(
            rotorTracks: List<Track>,
            otherTracks: List<Track>,
            allowFallbackToKnown: Boolean
        ): List<Track> {
            val discovered = (rotorTracks + otherTracks)
                .distinctBy { "${it.artist.lowercase().trim()}|${it.title.lowercase().trim()}" }

            val fullDiscovered = discovered
                .filter {
                    (it.durationMs <= 0L || it.durationMs >= 45_000L) &&
                        !isLongMixOrPodcast(it) &&
                        (!blockMadkid || !isBlockedMadkidTrack(it)) &&
                        (!blockPhonk || !isBlockedPhonkTrack(it)) &&
                        !isOnSkipCooldown(it)
                }
                .sortedByDescending { cand ->
                    var score = Math.random() * 4.5
                    val cTags = extractGenreTags(cand)
                    cTags.forEach { g -> score += (genreCounts[g] ?: 0) * 1.1 }
                    if (topGenreHint != null && topGenreHint in cTags) score += 2.0
                    if (airfryerMode) {
                        val hay = "${cand.title} ${cand.artist}"
                        if (!blockPhonk && AIRFRYER_BOOST_REGEX.containsMatchIn(hay)) score += 5.0
                        else if (Regex("\\b(remix|bass|house|dnb|dance|electronic|аэрогриль)\\b", RegexOption.IGNORE_CASE).containsMatchIn(hay)) score += 5.0
                    }
                    score
                }
                .let { list ->
                    val perArtist = mutableMapOf<String, Int>()
                    list.filter { t ->
                        val art = t.artist.split(",", "&", "feat.", "ft.").firstOrNull()?.trim()?.lowercase().orEmpty()
                        val cnt = perArtist[art] ?: 0
                        if (art.isNotBlank() && cnt >= 2) false
                        else {
                            if (art.isNotBlank()) perArtist[art] = cnt + 1
                            true
                        }
                    }
                }

            val rotorAccepted = rotorTracks.filter { isAllowedWaveCandidate(it) }
            val combined = when (tuning.character) {
                WaveCharacter.FAVORITE -> if (tuning.excludeLiked) {
                    (rotorAccepted + fullDiscovered)
                } else {
                    (liked.shuffled().take(8) + rotorAccepted + fullDiscovered)
                }
                WaveCharacter.DISCOVER -> {
                    val unseen = fullDiscovered.filter {
                        "${it.artist.lowercase().trim()}|${it.title.lowercase().trim()}" !in knownKeys
                    }
                    if (unseen.isNotEmpty()) (rotorAccepted + unseen) else (rotorAccepted + fullDiscovered)
                }
                WaveCharacter.SHAKE_UP -> (rotorAccepted + fullDiscovered.shuffled() + recent.shuffled().take(4))
                else -> {
                    val favoriteSparks = if (excludeTrackIds.isEmpty() && !tuning.excludeLiked) liked.shuffled().take(3) else emptyList()
                    (rotorAccepted + fullDiscovered + favoriteSparks)
                }
            }
                .distinctBy { it.id }
                .distinctBy { "${it.artist.lowercase().trim()}|${it.title.lowercase().trim()}" }

            val filtered = combined.filter { isAllowedWaveCandidate(it) }
            val pool = when {
                filtered.isNotEmpty() -> filtered
                !allowFallbackToKnown -> emptyList()
                combined.isNotEmpty() && !tuning.excludeLiked -> combined.filter {
                    (!blockMadkid || !isBlockedMadkidTrack(it)) && (!blockPhonk || !isBlockedPhonkTrack(it))
                }
                !tuning.excludeLiked && (liked.isNotEmpty() || recent.isNotEmpty()) -> (liked + recent).filter {
                    (!blockMadkid || !isBlockedMadkidTrack(it)) && (!blockPhonk || !isBlockedPhonkTrack(it))
                }.distinctBy { it.id }.shuffled()
                else -> recent.filterNot {
                    isLikedTrack(it) || (blockMadkid && isBlockedMadkidTrack(it)) || (blockPhonk && isBlockedPhonkTrack(it))
                }.distinctBy { it.id }.shuffled()
            }
            return if (pool.isNotEmpty()) interleaveWaveTracks(pool).take(28) else emptyList()
        }

        val ytQuery = if (secondarySeed != null && tuning.activity == null && tuning.mood == null) {
            "$secondarySeed $query"
        } else {
            query
        }

        val buckets = ConcurrentHashMap<Int, List<Track>>()
        val remainingTasks = AtomicInteger(0)
        val initialEmitted = AtomicBoolean(false)
        val emittedIds = ConcurrentHashMap.newKeySet<String>()
        val emitMutex = kotlinx.coroutines.sync.Mutex()

        suspend fun tryEmitWaveProgress(forceInitial: Boolean = false, isFinal: Boolean = false) {
            emitMutex.lock()
            try {
                val rotorList = buckets[0].orEmpty()
                val othersList = listOfNotNull(
                    buckets[1], buckets[2], buckets[3], buckets[4], buckets[5], buckets[6], buckets[7]
                ).flatten()

                if (!initialEmitted.get()) {
                    val candidateBatch = rankAndBuildWaveTracks(
                        rotorTracks = rotorList,
                        otherTracks = othersList,
                        allowFallbackToKnown = isFinal
                    )
                    val fastThresholdMet = candidateBatch.size >= 6 && (rotorList.isNotEmpty() || othersList.isNotEmpty())
                    val canEmitEarly = fastThresholdMet || (forceInitial && candidateBatch.isNotEmpty())
                    if (canEmitEarly || isFinal) {
                        initialEmitted.set(true)
                        if (candidateBatch.isNotEmpty()) {
                            candidateBatch.forEach { emittedIds.add(it.id) }
                            send(Result.success(WaveBatch(candidateBatch, isInitial = true)))
                        } else if (isFinal) {
                            send(Result.failure(IllegalStateException("Не удалось запустить «Мою волну». Проверьте подключение к сети.")))
                        }
                    }
                } else if (isFinal) {
                    val fullBatch = rankAndBuildWaveTracks(
                        rotorTracks = rotorList,
                        otherTracks = othersList,
                        allowFallbackToKnown = false
                    )
                    val extra = fullBatch.filter { it.id !in emittedIds }
                    if (extra.isNotEmpty()) {
                        extra.forEach { emittedIds.add(it.id) }
                        send(Result.success(WaveBatch(extra, isInitial = false)))
                    }
                }
            } finally {
                emitMutex.unlock()
            }
        }

        val sourceJobsSpec = buildList<Pair<Int, suspend () -> List<Track>>> {
            if (!token.isNullOrBlank()) {
                add(0 to { yandexClient.createRotorSession(token, tuning, seedTrackId = rotorSeedTrackId).getOrNull()?.tracks.orEmpty() })
            }
            add(1 to { yandexClient.searchTracks(token, query).getOrDefault(emptyList()) })
            add(2 to { multiSourceClient.searchHitmoTracks(query, limit = 10) })
            add(3 to { innerTubeClient.searchMusicTracks(ytQuery, limit = 16).getOrDefault(emptyList()) })
            add(4 to { multiSourceClient.searchSaavnTracks(query, limit = 6) })
            add(5 to { multiSourceClient.searchSoundCloudTracks(query, limit = 10) })
            add(6 to { multiSourceClient.searchAudiusTracks(query, limit = 6) })
            if (tuning.character == WaveCharacter.POPULAR || (liked.isEmpty() && recent.isEmpty())) {
                add(7 to { yandexClient.fetchChartTracks(token).getOrDefault(emptyList()) })
            }
        }

        remainingTasks.set(sourceJobsSpec.size)

        coroutineScope {
            val graceTimer = launch {
                delay(1_000L)
                if (!initialEmitted.get()) {
                    tryEmitWaveProgress(forceInitial = true, isFinal = false)
                }
            }
            sourceJobsSpec.forEach { (bucketIdx, fetcher) ->
                launch(Dispatchers.IO) {
                    val tracks = withTimeoutOrNull(3_000L) {
                        runCatching { fetcher() }.getOrDefault(emptyList())
                    }.orEmpty()
                    if (tracks.isNotEmpty()) {
                        buckets[bucketIdx] = tracks
                    }
                    val left = remainingTasks.decrementAndGet()
                    if (left <= 0) {
                        graceTimer.cancel()
                        tryEmitWaveProgress(forceInitial = true, isFinal = true)
                    } else if (tracks.isNotEmpty() && !initialEmitted.get()) {
                        tryEmitWaveProgress(forceInitial = false, isFinal = false)
                    }
                }
            }
        }
    }

    /**
     * Compatibility suspend wrapper returning merged Wave tracks (e.g. for endless queue refills).
     */
    suspend fun buildWaveQueue(
        tuning: WaveTuning,
        excludeTrackIds: Set<String> = emptySet(),
        rotorSeedTrackId: String? = null
    ): Result<List<Track>> = withContext(Dispatchers.IO) {
        val merged = mutableListOf<Track>()
        var lastError: Throwable? = null
        buildWaveQueueProgressive(tuning, excludeTrackIds, rotorSeedTrackId).collect { res ->
            res.onSuccess { batch -> merged.addAll(batch.tracks) }
                .onFailure { err -> lastError = err }
        }
        val distinct = merged.distinctBy { it.id }
        if (distinct.isNotEmpty()) {
            Result.success(distinct.take(28))
        } else {
            Result.failure(lastError ?: IllegalStateException("Не удалось запустить «Мою волну». Проверьте подключение к сети."))
        }
    }

    fun observePlaylistCoverCollageMap(): Flow<Map<String, List<String>>> =
        dao.observePlaylistCoverRows().map { rows ->
            val grouped = LinkedHashMap<String, LinkedHashSet<String>>()
            for (row in rows) {
                val set = grouped.getOrPut(row.playlistId) { LinkedHashSet() }
                if (set.size < 4) set.add(row.coverUrl)
            }
            grouped.mapValues { it.value.toList() }
        }

    suspend fun getPlaylistTracksOnce(playlistId: String): List<Track> = withContext(Dispatchers.IO) {
        if (playlistId == LIKED_PLAYLIST_ID) {
            dao.observeLikedTracks().first().map { it.toDomain() }
        } else {
            dao.getTracksInPlaylist(playlistId).map { it.toDomain() }
        }
    }

    suspend fun buildWaveFromPlaylist(
        playlistId: String,
        tuning: WaveTuning = WaveTuning()
    ): Result<List<Track>> = withContext(Dispatchers.IO) {
        val seedTracks = getPlaylistTracksOnce(playlistId)
        if (seedTracks.isEmpty()) {
            return@withContext Result.failure(IllegalStateException("В плейлисте пока нет треков для волны"))
        }
        val currentSettings = settingsStore.settingsFlow.first()
        if (currentSettings.offlineModeOnly) {
            val offlinePool = (seedTracks.filter { it.isDownloaded } + dao.getDownloadedTracks().map { it.toDomain() })
                .distinctBy { it.id }
                .shuffled()
            return@withContext if (offlinePool.isNotEmpty()) {
                Result.success(interleaveWaveTracks(offlinePool))
            } else {
                Result.failure(IllegalStateException("В офлайн-режиме нет скачанных треков"))
            }
        }

        val topArtists = seedTracks
            .map { InnerTubeClient.cleanArtistName(it.artist) }
            .filter { it.length >= 2 && !it.equals("Неизвестный исполнитель", ignoreCase = true) }
            .groupingBy { it.lowercase() }
            .eachCount()
            .entries
            .sortedByDescending { it.value }
            .take(3)
            .map { it.key }

        val moodHint = tuning.mood?.searchHint ?: tuning.activity?.searchHint ?: ""
        val queries = (topArtists.map { "$it $moodHint".trim() } + listOfNotNull(
            seedTracks.shuffled().firstOrNull()?.let { "${InnerTubeClient.cleanArtistName(it.artist)} similar mix".trim() }
        )).distinct().take(3)

        val token = tokenStore.getYandexToken()
        val discovered = coroutineScope {
            queries.map { q ->
                async {
                    val ym = yandexClient.searchTracks(token, q).getOrDefault(emptyList())
                    val multi = multiSourceClient.searchAcrossServices(q, limitPerService = 6, includePiped = false)
                    val yt = innerTubeClient.searchMusicTracks(q, limit = 8).getOrDefault(emptyList())
                    ym + multi + yt
                }
            }.flatMap { it.await() }
        }

        val combined = (seedTracks.shuffled().take(10) + discovered.shuffled())
            .distinctBy { "${it.artist.lowercase().trim()}|${it.title.lowercase().trim()}" }
        val result = interleaveWaveTracks(combined)
        if (result.isNotEmpty()) Result.success(result)
        else Result.failure(IllegalStateException("Не удалось собрать волну по плейлисту"))
    }

    /**
     * Prevents consecutive same-artist clustering in wave queues.
     */
    private fun interleaveWaveTracks(input: List<Track>): List<Track> {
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

    suspend fun fetchTrendingChart(): Result<List<Track>> = withContext(Dispatchers.IO) {
        val currentSettings = settingsStore.settingsFlow.first()
        if (currentSettings.offlineModeOnly) {
            return@withContext Result.success(dao.getDownloadedTracks().map { it.toDomain() }.take(10))
        }
        val token = tokenStore.getYandexToken()
        val yandexChart = yandexClient.fetchChartTracks(token).getOrDefault(emptyList())
        if (yandexChart.isNotEmpty()) {
            return@withContext Result.success(yandexChart)
        }
        val fallback = coroutineScope {
            val multiDef = async { multiSourceClient.searchAcrossServices("top hits 2025", limitPerService = 10, includePiped = false) }
            val ytDef = async { innerTubeClient.searchMusicTracks("top hits chart 2025", limit = 15).getOrDefault(emptyList()) }
            (multiDef.await() + ytDef.await())
                .distinctBy { "${it.artist.lowercase().trim()}|${it.title.lowercase().trim()}" }
        }
        if (fallback.isNotEmpty()) Result.success(fallback)
        else Result.failure(IllegalStateException("Не удалось загрузить тренды"))
    }

    suspend fun loadMixTracks(mix: HomeMixCard): Result<List<Track>> = withContext(Dispatchers.IO) {
        if (mix.id == "mix_likes") {
            val liked = dao.observeLikedTracks().first().map { it.toDomain() }
            if (liked.isNotEmpty()) return@withContext Result.success(liked.shuffled())
        }
        val token = tokenStore.getYandexToken()
        val combined = coroutineScope {
            val ymDef = async { yandexClient.searchTracks(token, mix.queryHint).getOrDefault(emptyList()) }
            val multiDef = async { multiSourceClient.searchAcrossServices(mix.queryHint, limitPerService = 10, includePiped = false) }
            val ytDef = async { innerTubeClient.searchMusicTracks(mix.queryHint, limit = 16).getOrDefault(emptyList()) }
            (ymDef.await() + multiDef.await() + ytDef.await())
                .distinctBy { "${it.artist.lowercase().trim()}|${it.title.lowercase().trim()}" }
        }
        if (combined.isNotEmpty()) Result.success(combined.shuffled())
        else Result.failure(IllegalStateException("Не удалось загрузить подборку «${mix.title}»"))
    }

    suspend fun loadArtistRadio(artistName: String): Result<List<Track>> = withContext(Dispatchers.IO) {
        val token = tokenStore.getYandexToken()
        val combined = coroutineScope {
            val ymDef = async { yandexClient.searchTracks(token, artistName).getOrDefault(emptyList()) }
            val multiDef = async { multiSourceClient.searchAcrossServices(artistName, limitPerService = 10, includePiped = false) }
            val ytDef = async { innerTubeClient.searchMusicTracks("$artistName top songs", limit = 14).getOrDefault(emptyList()) }
            (ymDef.await() + multiDef.await() + ytDef.await())
                .distinctBy { "${it.artist.lowercase().trim()}|${it.title.lowercase().trim()}" }
        }
        if (combined.isNotEmpty()) Result.success(combined)
        else Result.failure(IllegalStateException("Не удалось подобрать треки в стиле $artistName"))
    }

    /**
     * Lyrics Shazam: identifies songs from a partial or approximate lyric snippet and resolves playable Tracks.
     */
    suspend fun searchTracksByLyrics(snippet: String): Result<List<LyricSnippetHit>> = withContext(Dispatchers.IO) {
        val clean = snippet.trim()
        if (clean.length < 4) return@withContext Result.success(emptyList())
        if (!isNetworkAvailable()) {
            return@withContext Result.failure(IllegalStateException("Нет подключения к сети для поиска по тексту"))
        }
        val candidates = lrclibClient.searchByLyricsSnippet(clean)
        if (candidates.isEmpty()) return@withContext Result.success(emptyList())

        val token = tokenStore.getYandexToken()
        val resolvedHits = coroutineScope {
            candidates.take(6).map { cand ->
                async {
                    val query = "${cand.artist} ${cand.title}".trim()
                    val ym = yandexClient.searchTracks(token, query).getOrDefault(emptyList()).firstOrNull()
                    val track = ym ?: innerTubeClient.searchMusicTracks(query, limit = 3).getOrDefault(emptyList()).firstOrNull()
                        ?: multiSourceClient.searchAcrossServices(query, limitPerService = 2, includePiped = false).firstOrNull()
                        ?: Track(
                            id = "lrc_${sha256Hex("${cand.artist}|${cand.title}")}",
                            title = cand.title,
                            artist = cand.artist,
                            album = "",
                            durationMs = 0L,
                            source = cand.source.uppercase()
                        )
                    LyricSnippetHit(track = track, matchedLine = cand.matchedLine, source = cand.source)
                }
            }.map { it.await() }
        }.distinctBy { "${it.track.artist.lowercase().trim()}|${it.track.title.lowercase().trim()}" }

        Result.success(resolvedHits)
    }

    /**
     * Builds full artist profile page (top tracks, grouped albums, related artists) from local DB + online services.
     */
    suspend fun loadArtistProfile(artistName: String): Result<ArtistProfile> = withContext(Dispatchers.IO) {
        val cleanName = InnerTubeClient.cleanArtistName(artistName).ifBlank { artistName.trim() }
        if (cleanName.isBlank()) {
            return@withContext Result.failure(IllegalStateException("Не указан исполнитель"))
        }
        val localMatches = runCatching { dao.searchLocalTracks(cleanName).map { it.toDomain() } }.getOrDefault(emptyList())
        val onlineMatches = if (isNetworkAvailable()) {
            val token = tokenStore.getYandexToken()
            coroutineScope {
                val ymDef = async { yandexClient.searchTracks(token, cleanName).getOrDefault(emptyList()) }
                val ytDef = async { innerTubeClient.searchMusicTracks(cleanName, limit = 18).getOrDefault(emptyList()) }
                val multiDef = async { multiSourceClient.searchAcrossServices(cleanName, limitPerService = 10, includePiped = false) }
                ymDef.await() + ytDef.await() + multiDef.await()
            }
        } else {
            emptyList()
        }

        val targetNorm = normalizeArtistForMatch(cleanName)
        val merged = (localMatches + onlineMatches)
            .distinctBy { "${it.artist.lowercase().trim()}|${it.title.lowercase().trim()}" }
            .sortedByDescending { track ->
                val norm = normalizeArtistForMatch(track.artist)
                when {
                    norm == targetNorm -> 3
                    norm.contains(targetNorm) || targetNorm.contains(norm) -> 2
                    else -> 1
                }
            }

        if (merged.isEmpty()) {
            return@withContext Result.failure(IllegalStateException("Треки исполнителя «$cleanName» не найдены"))
        }

        val albums = merged
            .filter { it.album.isNotBlank() && !it.album.equals("Single", ignoreCase = true) && !it.album.equals("YouTube Music", ignoreCase = true) }
            .groupBy { it.album.trim() }
            .entries
            .map { (albumTitle, tracks) ->
                AlbumSummary(
                    title = albumTitle,
                    artist = cleanName,
                    coverUrl = tracks.firstOrNull { !it.coverUrl.isNullOrBlank() }?.coverUrl,
                    tracks = tracks
                )
            }
            .sortedByDescending { it.tracks.size }
            .take(10)

        val related = merged
            .flatMap { it.artist.split(",", "&", "feat.", "ft.") }
            .map { it.trim() }
            .filter { it.length >= 2 && normalizeArtistForMatch(it) != targetNorm && !it.equals("неизвестный исполнитель", ignoreCase = true) }
            .distinctBy { it.lowercase() }
            .take(8)

        val avatar = merged.firstOrNull { !it.coverUrl.isNullOrBlank() }?.coverUrl
        Result.success(
            ArtistProfile(
                name = cleanName,
                avatarUrl = avatar,
                topTracks = merged.take(30),
                albums = albums,
                relatedArtists = related
            )
        )
    }

    suspend fun resolveUncensoredStream(track: Track): Result<ResolvedStream> {
        invalidateCachedStream(track.id)
        return resolveAndStreamWithLocalCache(
            track = track,
            excludedSources = setOf(StreamSource.YANDEX_DIRECT),
            forceRefresh = true
        )
    }

    fun getPlaylistShareLink(playlist: Playlist): String? {
        val kind = playlist.yandexKind
        val owner = playlist.yandexOwnerUid
        if (kind != null && !owner.isNullOrBlank()) {
            return "https://music.yandex.ru/users/$owner/playlists/$kind"
        }
        return null
    }

    suspend fun exportPlaylistJson(playlistId: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val playlist = dao.getPlaylist(playlistId)?.toDomain()
                ?: error("Плейлист не найден")
            val tracks = getPlaylistTracksOnce(playlistId)
            val json = JSONObject().apply {
                put("format", "qwsturs-playlist-v1")
                put("exportedAt", System.currentTimeMillis())
                put("title", playlist.title)
                put("description", playlist.description)
                put("sourceService", playlist.sourceService ?: "LOCAL")
                getPlaylistShareLink(playlist)?.let { put("externalUrl", it) }
                put("tracks", JSONArray().apply {
                    tracks.forEach { t ->
                        put(JSONObject().apply {
                            put("id", t.id)
                            put("title", t.title)
                            put("artist", t.artist)
                            put("album", t.album)
                            put("durationMs", t.durationMs)
                            t.coverUrl?.let { put("coverUrl", it) }
                            t.yandexId?.let { put("yandexId", it) }
                            t.youtubeVideoId?.let { put("youtubeVideoId", it) }
                        })
                    }
                })
            }
            json.toString(2)
        }
    }

    suspend fun importPlaylistFromJson(rawJson: String): Result<Playlist> = withContext(Dispatchers.IO) {
        runCatching {
            val obj = JSONObject(rawJson.trim())
            val rawTracks = obj.optJSONArray("tracks")
                ?: error("Файл не содержит списка треков (.qwsturs.json)")
            val tracks = buildList {
                for (i in 0 until rawTracks.length()) {
                    val item = rawTracks.optJSONObject(i) ?: continue
                    val title = item.optString("title").trim()
                    val artist = item.optString("artist").trim().ifBlank { "Неизвестный исполнитель" }
                    if (title.isBlank()) continue
                    val yId = item.optString("yandexId").takeIf { it.isNotBlank() && it != "null" }
                    val ytId = item.optString("youtubeVideoId").takeIf { it.isNotBlank() && it != "null" }
                    val id = item.optString("id").takeIf { it.isNotBlank() && it != "null" }
                        ?: "imp_${sha256Hex("$title|$artist|$i").take(12)}"
                    add(
                        Track(
                            id = id,
                            title = title,
                            artist = artist,
                            album = item.optString("album"),
                            durationMs = item.optLong("durationMs", 0L),
                            coverUrl = item.optString("coverUrl").takeIf { it.isNotBlank() && it != "null" },
                            yandexId = yId,
                            youtubeVideoId = ytId
                        )
                    )
                }
            }
            if (tracks.isEmpty()) error("В файле нет ни одного корректного трека")
            val title = obj.optString("title").trim().ifBlank { "Импорт из файла" }
            val desc = obj.optString("description").trim().ifBlank { "Импортировано · ${tracks.size} треков" }
            val pl = Playlist(
                id = "local_${UUID.randomUUID().toString().take(8)}",
                title = title,
                description = desc,
                coverUrl = tracks.firstOrNull { !it.coverUrl.isNullOrBlank() }?.coverUrl,
                trackCount = tracks.size,
                isLikedCollection = false,
                isYandex = false,
                updatedAt = System.currentTimeMillis(),
                sourceService = obj.optString("sourceService").takeIf { it.isNotBlank() && it != "null" } ?: "FILE"
            )
            dao.upsertPlaylist(pl.toEntity())
            dao.replacePlaylistTracks(pl.id, tracks.map { it.toEntity() })
            pl
        }
    }

    fun isNetworkAvailable(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return true
        val active = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(active) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    fun isOnWifi(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false
        val active = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(active) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
    }

    private fun shouldLoadVideoCanvas(mode: VideoCanvasMode): Boolean = when (mode) {
        VideoCanvasMode.ALWAYS -> isNetworkAvailable()
        VideoCanvasMode.WIFI_ONLY -> isOnWifi()
        VideoCanvasMode.OFF -> false
    }

    private fun isPathInsideTracksDir(file: File): Boolean {
        val base = tracksDir.canonicalPath + File.separator
        return file.canonicalPath.startsWith(base)
    }

    private fun sha256Hex(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }.take(24)
    }

    companion object {
        const val LIKED_PLAYLIST_ID = "liked"
        private const val STREAM_CACHE_TTL_MS = 25L * 60L * 1000L
        private const val SOURCE_COOLDOWN_MS = 90_000L
        private const val PREFETCH_WARM_BYTES = 512L * 1024L
        private const val STREAM_TRACKS_CACHE_MAX_BYTES = 300L * 1024L * 1024L
        private const val STREAM_TRACKS_CACHE_TRIM_TARGET_BYTES = 240L * 1024L * 1024L
        private const val MAX_CACHEABLE_TRACK_BYTES = 18L * 1024L * 1024L
        private const val MIN_LONG_TRACK_BYTES = 650L * 1024L
        private const val PROGRESSIVE_START_BYTES = 64L * 1024L

        private val MADKID_REGEX = Regex(
            "(?:^|[^a-zа-яё0-9])(mad\\s*k[i1]d|m[a1]dk[i1]d|m1k[i1]d|моткид|мадкид|м[а1]дкид|м1кид|мэдкид)(?:$|[^a-zа-яё0-9])",
            RegexOption.IGNORE_CASE
        )
        private val AIRFRYER_BOOST_REGEX = Regex(
            "\\b(phonk|drift|remix|bass|house|dnb|аэрогриль)\\b",
            RegexOption.IGNORE_CASE
        )

        private val PHONK_REGEX = Regex(
            "(phonk|фонк|drift|дрифт|cowbell|memphis|lxst|kordhell|dvrst|hensonn|moondeity|ghostface\\s*playa|kslv|mupp|raizhell|pharmacist|shadxwbxrn|interworld|dxrk|zwe1hvndxr|hxlxst|automotivo|montagem)",
            RegexOption.IGNORE_CASE
        )

        private val LONG_MIX_REGEX = Regex(
            "\\b(?:dj\\s*mix|megamix|continuous\\s*mix|full\\s*album|mix\\s+by|live\\s+set|podcast)\\b",
            RegexOption.IGNORE_CASE
        )

        fun isLongMixOrPodcast(track: Track): Boolean {
            return track.durationMs > 600_000L || LONG_MIX_REGEX.containsMatchIn(track.title)
        }

        fun isBlockedMadkidTrack(track: Track): Boolean {
            return MADKID_REGEX.containsMatchIn("${track.artist} ${track.title}")
        }

        fun isBlockedPhonkTrack(track: Track): Boolean {
            return PHONK_REGEX.containsMatchIn("${track.title} ${track.artist} ${track.album}")
        }

        private fun extractGenreTags(track: Track): List<String> {
            val hay = "${track.title} ${track.artist} ${track.album}"
            val tags = mutableListOf<String>()
            if (Regex("\\b(phonk|drift|cowbell|фонк|дрифт)\\b", RegexOption.IGNORE_CASE).containsMatchIn(hay)) tags.add("phonk")
            if (Regex("\\b(rap|hip[\\s-]?hop|trap|drill|рэп|трэп|хип-хоп)\\b", RegexOption.IGNORE_CASE).containsMatchIn(hay)) tags.add("rap")
            if (Regex("\\b(rock|metal|punk|рок|метал|панк)\\b", RegexOption.IGNORE_CASE).containsMatchIn(hay)) tags.add("rock")
            if (Regex("\\b(indie|dream[\\s-]?pop|инди)\\b", RegexOption.IGNORE_CASE).containsMatchIn(hay)) tags.add("indie")
            if (Regex("\\b(house|techno|edm|dnb|electro|хаус|техно|электро)\\b", RegexOption.IGNORE_CASE).containsMatchIn(hay)) tags.add("electronic")
            if (Regex("\\b(synthwave|retrowave|синтвейв)\\b", RegexOption.IGNORE_CASE).containsMatchIn(hay)) tags.add("synthwave")
            if (Regex("\\b(lofi|lo-fi|chill|ambient|чилл|спокойн)\\b", RegexOption.IGNORE_CASE).containsMatchIn(hay)) tags.add("lofi")
            if (Regex("\\b(remix|slowed|reverb|nightcore|ремикс)\\b", RegexOption.IGNORE_CASE).containsMatchIn(hay)) tags.add("remix")
            return tags
        }
    }
}
