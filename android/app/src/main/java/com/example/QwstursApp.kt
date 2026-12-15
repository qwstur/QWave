package com.example

import android.app.Application
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import coil.Coil
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.example.data.local.QwstursDatabase
import com.example.data.local.SecureTokenStore
import com.example.data.local.SettingsStore
import com.example.data.model.CloudSyncSettings
import com.example.data.model.ProxyMode
import com.example.data.network.ExternalServiceImportClient
import com.example.data.network.InnerTubeClient
import com.example.data.network.LrclibClient
import com.example.data.network.MultiSourceAudioClient
import com.example.data.network.YandexMusicClient
import com.example.data.repository.MusicRepository
import com.example.playback.PlaybackManager
import com.example.playback.SystemAudioFxController
import com.example.sync.CloudSyncScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.SocketAddress
import java.net.URI
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

class QwstursApp : Application(), ImageLoaderFactory {

    lateinit var repository: MusicRepository
        private set

    lateinit var playbackManager: PlaybackManager
        private set

    lateinit var okHttpClient: OkHttpClient
        private set

    lateinit var mediaOkHttpClient: OkHttpClient
        private set

    @Volatile
    private var mediaStreamCache: SimpleCache? = null

    val audioFxController: SystemAudioFxController = SystemAudioFxController()

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var activeProxyMode: ProxyMode = ProxyMode.AUTO

    @Volatile
    private var activeCustomProxyUrl: String = "127.0.0.1:7890"

    @Volatile
    private var activeYoutubeBypassEnabled: Boolean = true

    private val dohCache = ConcurrentHashMap<String, Pair<Long, List<InetAddress>>>()
    private val dohNegativeUntil = ConcurrentHashMap<String, Long>()
    private val dohClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(900, TimeUnit.MILLISECONDS)
            .readTimeout(1100, TimeUnit.MILLISECONDS)
            .callTimeout(1400, TimeUnit.MILLISECONDS)
            .retryOnConnectionFailure(false)
            .build()
    }

    private val dynamicDohDns = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            val lower = hostname.lowercase()
            val isTarget = activeYoutubeBypassEnabled &&
                activeProxyMode == ProxyMode.DIRECT &&
                (lower.contains("youtube") || lower.contains("googlevideo") || lower.contains("ytimg") || lower.contains("ggpht") || lower.contains("soundcloud"))
            if (isTarget) {
                val now = System.currentTimeMillis()
                dohCache[lower]?.let { (ts, cached) ->
                    if (now - ts < 15 * 60_000L && cached.isNotEmpty()) return cached
                }
                val negUntil = dohNegativeUntil[lower] ?: 0L
                if (now >= negUntil) {
                    val endpoints = listOf(
                        "https://1.1.1.1/dns-query?name=$lower&type=A",
                        "https://dns.google/resolve?name=$lower&type=A"
                    )
                    for (endpoint in endpoints) {
                        val resolved = runCatching {
                            val req = Request.Builder()
                                .url(endpoint)
                                .header("Accept", "application/dns-json")
                                .build()
                            dohClient.newCall(req).execute().use { resp ->
                                if (!resp.isSuccessful) return@use emptyList<InetAddress>()
                                val body = resp.body?.string().orEmpty()
                                val answers = JSONObject(body).optJSONArray("Answer") ?: return@use emptyList<InetAddress>()
                                buildList {
                                    for (i in 0 until answers.length()) {
                                        val obj = answers.optJSONObject(i) ?: continue
                                        if (obj.optInt("type") == 1) {
                                            val ip = obj.optString("data")
                                            if (ip.isNotBlank()) add(InetAddress.getByName(ip))
                                        }
                                    }
                                }
                            }
                        }.getOrNull().orEmpty()
                        if (resolved.isNotEmpty()) {
                            dohCache[lower] = now to resolved
                            dohNegativeUntil.remove(lower)
                            return resolved
                        }
                    }
                    dohNegativeUntil[lower] = now + 120_000L
                }
            }
            return Dns.SYSTEM.lookup(hostname)
        }
    }

    private val systemDefaultProxySelector: ProxySelector? = runCatching { ProxySelector.getDefault() }.getOrNull()

    private val dynamicProxySelector = object : ProxySelector() {
        override fun select(uri: URI?): List<Proxy> {
            return when (activeProxyMode) {
                ProxyMode.DIRECT -> listOf(Proxy.NO_PROXY)
                ProxyMode.CUSTOM -> {
                    val parsed = parseProxyAddress(activeCustomProxyUrl)
                    if (parsed != null) listOf(parsed) else listOf(Proxy.NO_PROXY)
                }
                ProxyMode.AUTO -> {
                    val sys = runCatching { systemDefaultProxySelector?.select(uri) }.getOrNull().orEmpty()
                    if (sys.isEmpty()) listOf(Proxy.NO_PROXY) else (sys + Proxy.NO_PROXY).distinct()
                }
            }
        }

        override fun connectFailed(uri: URI?, sa: SocketAddress?, ioe: IOException?) {
            // Let OkHttp fail fast and fall back to next candidate
        }
    }

    private fun parseProxyAddress(raw: String): Proxy? {
        val cleaned = raw.trim().removeSuffix("/")
        if (cleaned.isBlank()) return null
        val isSocks = cleaned.startsWith("socks", ignoreCase = true)
        val hostPort = cleaned.substringAfter("://", cleaned)
        val host = hostPort.substringBefore(":").trim().ifBlank { return null }
        val port = hostPort.substringAfter(":", "").toIntOrNull()
            ?.takeIf { it in 1..65535 } ?: 7890
        val type = if (isSocks) Proxy.Type.SOCKS else Proxy.Type.HTTP
        return Proxy(type, InetSocketAddress(host, port))
    }

    @OptIn(UnstableApi::class)
    fun getOrCreateMediaStreamCache(): SimpleCache {
        mediaStreamCache?.let { return it }
        return synchronized(this) {
            mediaStreamCache ?: run {
                val cacheDir = File(cacheDir, "media3_stream_cache").apply { mkdirs() }
                val evictor = LeastRecentlyUsedCacheEvictor(120L * 1024L * 1024L)
                val dbProvider = StandaloneDatabaseProvider(this)
                SimpleCache(cacheDir, evictor, dbProvider).also { mediaStreamCache = it }
            }
        }
    }

    @OptIn(UnstableApi::class)
    override fun onCreate() {
        super.onCreate()

        val database = QwstursDatabase.getInstance(this)
        val tokenStore = SecureTokenStore(this)
        val settingsStore = SettingsStore(this)

        val dispatcher = Dispatcher().apply {
            maxRequests = 64
            maxRequestsPerHost = 16
        }

        okHttpClient = OkHttpClient.Builder()
            .dispatcher(dispatcher)
            .connectionPool(ConnectionPool(12, 5, TimeUnit.MINUTES))
            .dns(dynamicDohDns)
            .proxySelector(dynamicProxySelector)
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(16, TimeUnit.SECONDS)
            .writeTimeout(16, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()

        // Dedicated streaming client sharing the warm HTTP/2 connection pool & dispatcher
        mediaOkHttpClient = okHttpClient.newBuilder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .retryOnConnectionFailure(true)
            .build()

        // Warm up Media3 disk stream cache off the main thread before playback starts
        appScope.launch {
            runCatching { getOrCreateMediaStreamCache() }
        }

        val yandexClient = YandexMusicClient(okHttpClient)
        val innerTubeClient = InnerTubeClient(okHttpClient)
        val multiSourceClient = MultiSourceAudioClient(okHttpClient)
        val lrclibClient = LrclibClient(okHttpClient)
        val externalImportClient = ExternalServiceImportClient(okHttpClient, yandexClient)

        repository = MusicRepository(
            context = this,
            dao = database.musicDao(),
            tokenStore = tokenStore,
            settingsStore = settingsStore,
            httpClient = okHttpClient,
            yandexClient = yandexClient,
            innerTubeClient = innerTubeClient,
            multiSourceClient = multiSourceClient,
            lrclibClient = lrclibClient,
            externalImportClient = externalImportClient
        )

        playbackManager = PlaybackManager(
            context = this,
            repository = repository
        )

        appScope.launch {
            repository.ensureDefaultPlaylists()
        }

        // Pre-warm SoundCloud client_id quietly in the background so interactive Search never downloads JS bundles
        appScope.launch {
            runCatching { multiSourceClient.warmUpInBackground() }
        }

        appScope.launch {
            settingsStore.settingsFlow
                .map { Triple(it.proxyMode, it.customProxyUrl, it.youtubeBypassEnabled) }
                .distinctUntilChanged()
                .collect { (mode, url, ytBypass) ->
                    activeProxyMode = mode
                    activeCustomProxyUrl = url
                    activeYoutubeBypassEnabled = ytBypass
                }
        }

        // Keep DSP Equalizer + Android System AudioFX synchronized with saved DataStore settings
        appScope.launch {
            settingsStore.settingsFlow
                .map { it.equalizer }
                .distinctUntilChanged()
                .collect { eqSettings ->
                    audioFxController.applySettings(eqSettings)
                }
        }

        // Keep WorkManager periodic cloud sync schedule synced with user CloudSyncSettings
        appScope.launch {
            settingsStore.settingsFlow
                .map { Triple(it.cloudSync.interval, it.cloudSync.wifiOnly, it.cloudSync.autoVerifyOfflineCache) }
                .distinctUntilChanged()
                .collect { (interval, wifiOnly, autoVerify) ->
                    CloudSyncScheduler.applySchedule(
                        this@QwstursApp,
                        CloudSyncSettings(
                            interval = interval,
                            wifiOnly = wifiOnly,
                            autoVerifyOfflineCache = autoVerify
                        )
                    )
                }
        }
    }

    fun trimCachesForEcoMode() {
        runCatching {
            Coil.imageLoader(this).memoryCache?.clear()
        }
    }

    /**
     * Global tuned Coil ImageLoader sharing OkHttp's connection pool with balanced RAM + 100MB disk cache
     * to keep memory pressure low while keeping album art instantaneous.
     */
    override fun newImageLoader(): ImageLoader {
        return ImageLoader.Builder(this)
            .okHttpClient { okHttpClient }
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(0.16)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(File(cacheDir, "image_cache"))
                    .maxSizeBytes(100L * 1024L * 1024L)
                    .build()
            }
            .respectCacheHeaders(false)
            .crossfade(160)
            .build()
    }
}
