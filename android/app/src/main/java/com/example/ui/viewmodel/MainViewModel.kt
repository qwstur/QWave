package com.example.ui.viewmodel

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.QwstursApp
import com.example.data.model.AnimationStyle
import com.example.data.model.AppSettings
import com.example.data.model.ArtistProfile
import com.example.data.model.ArtistSpotlight
import com.example.data.model.AudioQuality
import com.example.data.model.AutoDownloadOnLikeMode
import com.example.data.model.CacheVerificationReport
import com.example.data.model.CornerStyle
import com.example.data.model.CrossfadeDuration
import com.example.data.model.DownloadTaskState
import com.example.data.model.EqualizerPreset
import com.example.data.model.FontChoice
import com.example.data.model.HomeMixCard
import com.example.data.model.LyricSnippetHit
import com.example.data.model.MotionIntensity
import com.example.data.model.PlayerStyle
import com.example.data.model.Playlist
import com.example.data.model.ProxyMode
import com.example.data.model.StorageStats
import com.example.data.model.SurfaceStyle
import com.example.data.model.SyncInterval
import com.example.data.model.SyncProgress
import com.example.data.model.ThemePreset
import com.example.data.model.Track
import com.example.data.model.TrackListDensity
import com.example.data.model.UserSession
import com.example.data.model.VideoCanvasMode
import com.example.data.model.WaveActivity
import com.example.data.model.WaveCharacter
import com.example.data.model.WaveMood
import com.example.data.model.WaveTuning
import com.example.data.repository.MusicRepository
import com.example.playback.PlaybackUiState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class HomeUiState(
    val waveTuning: WaveTuning = WaveTuning(),
    val isWaveLoading: Boolean = false,
    val isWaveQueueActive: Boolean = false,
    val chartTracks: List<Track> = emptyList(),
    val isChartLoading: Boolean = false,
    val chartError: String? = null,
    val mixes: List<HomeMixCard> = defaultHomeMixes(),
    val loadingMixId: String? = null,
    val loadingArtistName: String? = null
)

private fun defaultHomeMixes(): List<HomeMixCard> = listOf(
    HomeMixCard(
        id = "mix_day",
        title = "Плейлист дня",
        subtitle = "Свежий баланс любимого и нового",
        queryHint = "indie electronic pop fresh hits 2025",
        accentHex = 0xFFE5A037
    ),
    HomeMixCard(
        id = "mix_likes",
        title = "По вашим лайкам",
        subtitle = "Любимые треки в одном потоке",
        queryHint = "favorite melodic rock electronic",
        accentHex = 0xFFE26D5A
    ),
    HomeMixCard(
        id = "mix_night",
        title = "Ночной драйв",
        subtitle = "Синтвейв, дарк-поп и ночная дорога",
        queryHint = "night drive synthwave dark pop retrowave",
        accentHex = 0xFF3DA5A8
    ),
    HomeMixCard(
        id = "mix_focus",
        title = "Глубокий фокус",
        subtitle = "Lo-Fi, эмбиент и спокойный ритм",
        queryHint = "deep focus ambient lo-fi instrumental",
        accentHex = 0xFF6B8CE6
    ),
    HomeMixCard(
        id = "mix_energy",
        title = "Заряд энергии",
        subtitle = "Плотный бит для спорта и темпа",
        queryHint = "energetic workout bass phonk electronic",
        accentHex = 0xFFD97932
    )
)

data class SearchUiState(
    val query: String = "",
    val localResults: List<Track> = emptyList(),
    val onlineResults: List<Track> = emptyList(),
    val lyricsHits: List<LyricSnippetHit> = emptyList(),
    val isLyricsShazamMode: Boolean = false,
    val isSearchingOnline: Boolean = false,
    val isLoadingMoreSources: Boolean = false,
    val error: String? = null
)

data class ArtistProfileUiState(
    val artistName: String,
    val isLoading: Boolean = true,
    val profile: ArtistProfile? = null,
    val error: String? = null
)

data class AuthUiState(
    val isValidatingToken: Boolean = false,
    val error: String? = null,
    val showWebView: Boolean = false
)

data class ExternalImportUiState(
    val isImporting: Boolean = false,
    val statusMessage: String? = null,
    val error: String? = null
)

@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as QwstursApp
    private val repository: MusicRepository = app.repository
    val playbackManager = app.playbackManager

    val session: StateFlow<UserSession> = repository.session

    val settings: StateFlow<AppSettings> = repository.settings.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = AppSettings()
    )

    val playlists: StateFlow<List<Playlist>> = repository.observePlaylists().stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptyList()
    )

    val playlistCoverCollages: StateFlow<Map<String, List<String>>> = repository
        .observePlaylistCoverCollageMap()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = emptyMap()
        )

    val likedTracks: StateFlow<List<Track>> = repository.observeLikedTracks().stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptyList()
    )

    val downloadedTracks: StateFlow<List<Track>> = repository.observeDownloadedTracks().stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptyList()
    )

    val recentTracks: StateFlow<List<Track>> = repository.observeRecentTracks().stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptyList()
    )

    val syncProgress: StateFlow<SyncProgress> = repository.syncProgress
    val downloads: StateFlow<Map<String, DownloadTaskState>> = repository.downloads
    val playback: StateFlow<PlaybackUiState> = playbackManager.state
    val playbackPositionMs: StateFlow<Long> = playbackManager.positionMs

    private val _selectedPlaylistId = MutableStateFlow<String?>(null)
    val selectedPlaylistId: StateFlow<String?> = _selectedPlaylistId.asStateFlow()

    val selectedPlaylist: StateFlow<Playlist?> = _selectedPlaylistId
        .flatMapLatest { id -> if (id == null) flowOf(null) else repository.observePlaylist(id) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val selectedPlaylistTracks: StateFlow<List<Track>> = _selectedPlaylistId
        .flatMapLatest { id -> if (id == null) flowOf(emptyList()) else repository.observeTracksInPlaylist(id) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _searchState = MutableStateFlow(SearchUiState())
    val searchState: StateFlow<SearchUiState> = _searchState.asStateFlow()

    private val _authState = MutableStateFlow(AuthUiState())
    val authState: StateFlow<AuthUiState> = _authState.asStateFlow()

    private val _cacheSizeBytes = MutableStateFlow(0L)
    val cacheSizeBytes: StateFlow<Long> = _cacheSizeBytes.asStateFlow()

    private val _storageStats = MutableStateFlow(StorageStats())
    val storageStats: StateFlow<StorageStats> = _storageStats.asStateFlow()

    private val _snackbarMessage = MutableStateFlow<String?>(null)
    val snackbarMessage: StateFlow<String?> = _snackbarMessage.asStateFlow()

    private val _isOnline = MutableStateFlow(repository.isNetworkAvailable())
    val isOnline: StateFlow<Boolean> = _isOnline.asStateFlow()

    private val _homeState = MutableStateFlow(HomeUiState())
    val homeState: StateFlow<HomeUiState> = _homeState.asStateFlow()

    private val _isVerifyingCache = MutableStateFlow(false)
    val isVerifyingCache: StateFlow<Boolean> = _isVerifyingCache.asStateFlow()

    private val _lastCacheReport = MutableStateFlow<CacheVerificationReport?>(null)
    val lastCacheReport: StateFlow<CacheVerificationReport?> = _lastCacheReport.asStateFlow()

    private val _externalImportState = MutableStateFlow(ExternalImportUiState())
    val externalImportState: StateFlow<ExternalImportUiState> = _externalImportState.asStateFlow()

    private val _artistProfileState = MutableStateFlow<ArtistProfileUiState?>(null)
    val artistProfileState: StateFlow<ArtistProfileUiState?> = _artistProfileState.asStateFlow()

    val artistSpotlights: StateFlow<List<ArtistSpotlight>> = combine(
        likedTracks,
        recentTracks,
        _homeState
    ) { liked, recent, home ->
        buildArtistSpotlights(liked, recent, home.chartTracks)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = fallbackArtistSpotlights()
    )

    private val searchQueryFlow = MutableStateFlow("")
    private var onlineSearchJob: Job? = null
    private var artistJob: Job? = null
    private var waveJob: Job? = null
    private var waveRefillJob: Job? = null

    init {
        refreshCacheSize()
        observeSearchQueries()
        observeWaveAutoRefill()
        loadHomeContent()
        viewModelScope.launch {
            playbackManager.notices.collect { notice ->
                showMessage(notice)
            }
        }
        viewModelScope.launch {
            while (true) {
                kotlinx.coroutines.delay(5 * 60_000L)
                if (repository.isNetworkAvailable()) {
                    repository.syncYandexLibrary()
                }
            }
        }
        viewModelScope.launch {
            var lastTrack: Track? = null
            playbackManager.state
                .map { it.currentTrack }
                .distinctUntilChanged { a, b -> a?.id == b?.id }
                .collect { nextTrack ->
                    val prev = lastTrack
                    lastTrack = nextTrack
                    if (prev != null && nextTrack != null && prev.id != nextTrack.id && _homeState.value.isWaveQueueActive) {
                        val posMs = playbackPositionMs.value
                        if (prev.durationMs >= 45_000L && posMs in 500L..22_000L) {
                            repository.settingsStore.recordWaveFeedback(prev.artist, prev.title, isFastSkip = true)
                        } else if (prev.durationMs > 0L && posMs >= (prev.durationMs * 0.7).toLong()) {
                            repository.settingsStore.recordWaveFeedback(prev.artist, prev.title, isFastSkip = false)
                        }
                    }
                }
        }
    }

    private fun observeWaveAutoRefill() {
        viewModelScope.launch {
            playbackManager.state
                .map { Triple(it.currentIndex, it.queue.size, it.currentTrack?.id) }
                .distinctUntilChanged()
                .collect { (idx, queueSize, _) ->
                    val home = _homeState.value
                    if (!home.isWaveQueueActive || home.isWaveLoading || queueSize == 0) return@collect
                    if (idx < (queueSize - 3).coerceAtLeast(0)) return@collect
                    if (waveRefillJob?.isActive == true) return@collect

                    val queueSnapshot = playbackManager.state.value.queue
                    val excludeIds = queueSnapshot.asSequence().map { it.id }.toSet()
                    val recentArtists = queueSnapshot.takeLast(6).map { it.artist }.filter { it.isNotBlank() }

                    waveRefillJob = viewModelScope.launch {
                        repository.buildWaveQueue(
                            tuning = _homeState.value.waveTuning,
                            excludeTrackIds = excludeIds,
                            recentArtists = recentArtists
                        ).onSuccess { moreTracks ->
                            if (_homeState.value.isWaveQueueActive) {
                                playbackManager.appendToQueue(moreTracks)
                            }
                        }
                    }
                }
        }
    }

    private fun observeSearchQueries() {
        viewModelScope.launch {
            searchQueryFlow
                .debounce(140L)
                .distinctUntilChanged()
                .collect { query ->
                    performSearch(query)
                }
        }
    }

    fun onSearchQueryChanged(newQuery: String) {
        val currentShazam = _searchState.value.isLyricsShazamMode
        _searchState.update { it.copy(query = newQuery, error = null) }
        searchQueryFlow.value = newQuery
        if (newQuery.isBlank()) {
            onlineSearchJob?.cancel()
            _searchState.value = SearchUiState(isLyricsShazamMode = currentShazam)
        } else {
            // Instant local SQLite search while typing
            viewModelScope.launch {
                val local = repository.searchLocal(newQuery)
                _searchState.update { it.copy(localResults = local) }
            }
        }
    }

    fun toggleLyricsShazamMode(enabled: Boolean = !_searchState.value.isLyricsShazamMode) {
        _searchState.update { it.copy(isLyricsShazamMode = enabled, lyricsHits = emptyList(), error = null) }
        if (_searchState.value.query.isNotBlank()) {
            performSearch(_searchState.value.query)
        }
    }

    fun retryOnlineSearch() {
        performSearch(_searchState.value.query)
    }

    private fun performSearch(query: String) {
        val trimmed = query.trim()
        if (trimmed.isBlank()) return
        onlineSearchJob?.cancel()
        val isShazam = _searchState.value.isLyricsShazamMode
        onlineSearchJob = viewModelScope.launch {
            _isOnline.value = repository.isNetworkAvailable()
            _searchState.update {
                it.copy(
                    isSearchingOnline = true,
                    isLoadingMoreSources = false,
                    onlineResults = if (isShazam) emptyList() else it.onlineResults,
                    lyricsHits = if (isShazam) emptyList() else it.lyricsHits,
                    error = null
                )
            }
            val local = repository.searchLocal(trimmed)
            _searchState.update { it.copy(localResults = local) }

            if (isShazam) {
                repository.searchTracksByLyrics(trimmed)
                    .onSuccess { hits ->
                        _searchState.update {
                            it.copy(
                                lyricsHits = hits,
                                onlineResults = hits.map { h -> h.track },
                                isSearchingOnline = false,
                                isLoadingMoreSources = false,
                                error = if (hits.isEmpty()) "Не найдено песен по этой строчке. Попробуйте другое слово или фразу." else null
                            )
                        }
                    }
                    .onFailure { err ->
                        _searchState.update {
                            it.copy(
                                isSearchingOnline = false,
                                isLoadingMoreSources = false,
                                error = err.message ?: "Ошибка поиска по тексту"
                            )
                        }
                    }
                return@launch
            }

            repository.searchOnlineProgressive(trimmed).collect { update ->
                if (update.tracks.isEmpty() && update.isStillSearching) {
                    _searchState.update {
                        it.copy(
                            isSearchingOnline = true,
                            isLoadingMoreSources = false,
                            error = null
                        )
                    }
                } else if (update.tracks.isNotEmpty()) {
                    _searchState.update {
                        it.copy(
                            onlineResults = update.tracks,
                            isSearchingOnline = false,
                            isLoadingMoreSources = update.isStillSearching,
                            error = null
                        )
                    }
                } else {
                    _searchState.update {
                        it.copy(
                            onlineResults = emptyList(),
                            isSearchingOnline = false,
                            isLoadingMoreSources = false,
                            error = update.error
                        )
                    }
                }
            }
        }
    }

    fun openYandexWebView() {
        _authState.update { it.copy(showWebView = true, error = null) }
    }

    fun closeYandexWebView() {
        _authState.update { it.copy(showWebView = false) }
    }

    fun submitYandexToken(token: String, onSuccess: () -> Unit = {}) {
        viewModelScope.launch {
            _authState.update { it.copy(isValidatingToken = true, error = null, showWebView = false) }
            val result = repository.signInWithYandexToken(token)
            result.onSuccess {
                _authState.update { it.copy(isValidatingToken = false, error = null) }
                onSuccess()
                syncYandexLibrary()
            }.onFailure { err ->
                _authState.update {
                    it.copy(
                        isValidatingToken = false,
                        error = err.message ?: "Не удалось проверить токен Яндекса"
                    )
                }
            }
        }
    }

    fun continueWithoutYandex() {
        viewModelScope.launch {
            repository.continueAsGuest()
        }
    }

    fun disconnectYandex() {
        viewModelScope.launch {
            repository.disconnectYandex(keepGuestMode = true)
            showMessage("Аккаунт Яндекса отключён. Локальные треки сохранены.")
        }
    }

    fun syncYandexLibrary() {
        viewModelScope.launch {
            _isOnline.value = repository.isNetworkAvailable()
            val result = repository.syncYandexLibrary()
            result.onSuccess {
                showMessage("Плейлисты Яндекс Музыки обновлены")
            }.onFailure { err ->
                showMessage(err.message ?: "Ошибка синхронизации")
            }
        }
    }

    fun openPlaylist(playlistId: String?) {
        _selectedPlaylistId.value = playlistId
    }

    fun createLocalPlaylist(title: String) {
        viewModelScope.launch {
            val playlist = repository.createLocalPlaylist(title)
            showMessage("Создан плейлист «${playlist.title}»")
        }
    }

    fun deleteLocalPlaylist(playlistId: String) {
        viewModelScope.launch {
            repository.deleteLocalPlaylist(playlistId)
            if (_selectedPlaylistId.value == playlistId) {
                _selectedPlaylistId.value = null
            }
            showMessage("Плейлист удалён")
        }
    }

    fun addTrackToPlaylist(playlistId: String, track: Track) {
        viewModelScope.launch {
            val result = repository.addTracksToPlaylistOrdered(playlistId, listOf(track))
            result.onSuccess {
                showMessage("Трек добавлен в плейлист")
            }.onFailure { err ->
                showMessage(err.message ?: "Не удалось добавить трек")
            }
        }
    }

    fun transferTracksToPlaylist(targetPlaylistId: String, tracks: List<Track>) {
        if (tracks.isEmpty()) return
        viewModelScope.launch {
            val targetName = playlists.value.firstOrNull { it.id == targetPlaylistId }?.title ?: "плейлист"
            val result = repository.addTracksToPlaylistOrdered(targetPlaylistId, tracks)
            result.onSuccess { count ->
                showMessage("Перенесено по порядку ($count) в «$targetName»")
            }.onFailure { err ->
                showMessage(err.message ?: "Не удалось перенести треки")
            }
        }
    }

    fun createPlaylistWithTracks(title: String, tracks: List<Track>) {
        viewModelScope.launch {
            val playlist = repository.createLocalPlaylist(title)
            if (tracks.isNotEmpty()) {
                repository.addTracksToPlaylistOrdered(playlist.id, tracks)
                showMessage("Создан «${playlist.title}» (${tracks.size} треков по порядку)")
            } else {
                showMessage("Создан плейлист «${playlist.title}»")
            }
        }
    }

    fun removeTracksFromPlaylist(playlistId: String, trackIds: List<String>) {
        if (trackIds.isEmpty()) return
        viewModelScope.launch {
            repository.removeTracksFromPlaylist(playlistId, trackIds)
            showMessage("Удалено из плейлиста: ${trackIds.size}")
        }
    }

    fun clonePlaylistToLocal(sourcePlaylistId: String) {
        viewModelScope.launch {
            val result = repository.clonePlaylistToLocal(sourcePlaylistId)
            result.onSuccess { created ->
                showMessage("Плейлист «${created.title}» перенесён по порядку (${created.trackCount})")
                _selectedPlaylistId.value = created.id
            }.onFailure { err ->
                showMessage(err.message ?: "Не удалось перенести плейлист")
            }
        }
    }

    fun updatePlaylistAppearance(
        playlistId: String,
        title: String,
        description: String,
        coverUrl: String?,
        customAccentHex: Long?,
        customGradientHex: Long?,
        customIconKey: String?
    ) {
        viewModelScope.launch {
            repository.updatePlaylistAppearance(
                playlistId = playlistId,
                title = title,
                description = description,
                coverUrl = coverUrl,
                customAccentHex = customAccentHex,
                customGradientHex = customGradientHex,
                customIconKey = customIconKey
            )
            showMessage("Оформление плейлиста обновлено")
        }
    }

    fun saveCustomPlaylistCover(playlistId: String, uri: Uri, onSaved: (String) -> Unit) {
        viewModelScope.launch {
            val result = repository.saveCustomPlaylistCover(playlistId, uri)
            result.onSuccess { savedUri ->
                onSaved(savedUri)
                showMessage("Обложка плейлиста сохранена")
            }.onFailure { err ->
                showMessage(err.message ?: "Не удалось сохранить обложку")
            }
        }
    }

    fun importExternalPlaylistFromUrl(url: String) {
        val cleaned = url.trim()
        if (cleaned.isBlank()) {
            _externalImportState.update {
                it.copy(error = "Вставьте ссылку на плейлист, альбом или трек")
            }
            return
        }
        viewModelScope.launch {
            _externalImportState.value = ExternalImportUiState(
                isImporting = true,
                statusMessage = "Загружаем треки с сохранением порядка 1 → 2 → 3…",
                error = null
            )
            val result = repository.importExternalPlaylistFromUrl(cleaned)
            result.onSuccess { imported ->
                val msg = "${imported.serviceName}: импортирован «${imported.playlist.title}» (${imported.tracks.size} треков по порядку)"
                _externalImportState.value = ExternalImportUiState(
                    isImporting = false,
                    statusMessage = msg,
                    error = null
                )
                showMessage(msg)
            }.onFailure { err ->
                val errMsg = err.message ?: "Не удалось импортировать плейлист по этой ссылке"
                _externalImportState.value = ExternalImportUiState(
                    isImporting = false,
                    statusMessage = null,
                    error = errMsg
                )
                showMessage(errMsg)
            }
        }
    }

    fun toggleLikeTrack(track: Track) {
        viewModelScope.launch {
            val newLiked = repository.toggleLike(track)
            playbackManager.syncTrackLikeInQueue(track.id, newLiked)
            _searchState.update { s ->
                s.copy(
                    localResults = s.localResults.map { if (it.id == track.id) it.copy(isLiked = newLiked) else it },
                    onlineResults = s.onlineResults.map { if (it.id == track.id) it.copy(isLiked = newLiked) else it }
                )
            }
            if (newLiked && !track.isDownloaded && repository.shouldAutoDownloadOnLike(settings.value)) {
                launch {
                    val res = repository.downloadTrack(track.copy(isLiked = true))
                    if (res.isSuccess) {
                        val savedPath = res.getOrNull()?.absolutePath
                        refreshCacheSize()
                        if (!savedPath.isNullOrBlank()) {
                            _searchState.update { s ->
                                s.copy(
                                    localResults = s.localResults.map {
                                        if (it.id == track.id) it.copy(localFilePath = savedPath) else it
                                    },
                                    onlineResults = s.onlineResults.map {
                                        if (it.id == track.id) it.copy(localFilePath = savedPath) else it
                                    }
                                )
                            }
                        }
                        showMessage("«${track.title}» автоматически сохранён в офлайн")
                    }
                }
            }
        }
    }

    fun playTracks(tracks: List<Track>, startIndex: Int) {
        val target = tracks.getOrNull(startIndex)
        if (target != null) {
            val unavailable = playback.value.unavailableTracks[target.id]
            if (unavailable != null && playback.value.currentTrack != null) {
                showMessage("${unavailable.kind.badgeLabel} · ${unavailable.detailMessage}")
                return
            }
        }
        _homeState.update { it.copy(isWaveQueueActive = false) }
        playbackManager.playQueue(tracks, startIndex)
    }

    fun retryTrackPlayback(track: Track) {
        repository.invalidateCachedStream(track.id)
        playbackManager.clearUnavailableMark(track.id)
        _homeState.update { it.copy(isWaveQueueActive = false) }
        val currentQueue = playback.value.queue
        val idxInQueue = currentQueue.indexOfFirst { it.id == track.id }
        if (idxInQueue >= 0) {
            playbackManager.jumpToQueueIndex(idxInQueue)
        } else {
            playbackManager.playQueue(listOf(track), 0)
        }
    }

    fun playShuffled(tracks: List<Track>) {
        if (tracks.isEmpty()) return
        _homeState.update { it.copy(isWaveQueueActive = false) }
        playbackManager.playQueue(tracks.shuffled(), 0)
    }

    // --- Home Screen: "Моя волна", Chart, Mixes & Artist Radio ---

    fun loadHomeContent(forceRefresh: Boolean = false) {
        if (_homeState.value.isChartLoading) return
        if (!forceRefresh && _homeState.value.chartTracks.isNotEmpty() && _homeState.value.mixes.size > 5) return
        viewModelScope.launch {
            _isOnline.value = repository.isNetworkAvailable()
            _homeState.update { it.copy(isChartLoading = true, chartError = null) }
            repository.loadHomeContent(forceRefresh = forceRefresh)
                .onSuccess { bundle ->
                    _homeState.update {
                        it.copy(
                            mixes = bundle.mixes.ifEmpty { it.mixes },
                            chartTracks = bundle.chartTracks,
                            isChartLoading = false,
                            chartError = null
                        )
                    }
                }
                .onFailure { err ->
                    _homeState.update {
                        it.copy(
                            isChartLoading = false,
                            chartError = err.message ?: "Не удалось загрузить тренды"
                        )
                    }
                }
        }
    }

    fun loadHomeChart(forceRefresh: Boolean = false) = loadHomeContent(forceRefresh = forceRefresh)

    suspend fun resolveHomeMixTracks(mix: HomeMixCard): Result<List<Track>> =
        repository.loadMixTracks(mix)

    fun openArtistProfile(artistName: String) {
        val clean = artistName.trim()
        if (clean.isBlank() || clean.equals("Неизвестный исполнитель", ignoreCase = true)) return
        artistJob?.cancel()
        _artistProfileState.value = ArtistProfileUiState(artistName = clean, isLoading = true)
        artistJob = viewModelScope.launch {
            repository.loadArtistProfile(clean)
                .onSuccess { prof ->
                    _artistProfileState.value = ArtistProfileUiState(
                        artistName = prof.name,
                        isLoading = false,
                        profile = prof
                    )
                }
                .onFailure { err ->
                    _artistProfileState.value = ArtistProfileUiState(
                        artistName = clean,
                        isLoading = false,
                        error = err.message ?: "Не удалось загрузить профиль артиста"
                    )
                }
        }
    }

    fun closeArtistProfile() {
        artistJob?.cancel()
        _artistProfileState.value = null
    }

    fun retryArtistProfile() {
        val name = _artistProfileState.value?.artistName ?: return
        openArtistProfile(name)
    }

    fun toggleMyWavePlayback() {
        val home = _homeState.value
        val currentPlayback = playback.value
        if (home.isWaveQueueActive && currentPlayback.currentTrack != null) {
            playbackManager.togglePlayPause()
        } else {
            launchMyWave(home.waveTuning)
        }
    }

    fun selectWaveCharacter(character: WaveCharacter) {
        val current = _homeState.value.waveTuning
        val updated = current.copy(character = if (current.character == character) null else character)
        _homeState.update { it.copy(waveTuning = updated) }
        launchMyWave(updated)
    }

    fun selectWaveMood(mood: WaveMood) {
        val current = _homeState.value.waveTuning
        val updated = current.copy(mood = if (current.mood == mood) null else mood)
        _homeState.update { it.copy(waveTuning = updated) }
        launchMyWave(updated)
    }

    fun selectWaveActivity(activity: WaveActivity) {
        val current = _homeState.value.waveTuning
        val updated = current.copy(activity = if (current.activity == activity) null else activity)
        _homeState.update { it.copy(waveTuning = updated) }
        launchMyWave(updated)
    }

    fun toggleWaveExcludeLiked() {
        val current = _homeState.value.waveTuning
        val updated = current.copy(excludeLiked = !current.excludeLiked)
        _homeState.update { it.copy(waveTuning = updated) }
        if (_homeState.value.isWaveQueueActive) {
            launchMyWave(updated)
        }
    }

    fun resetWaveTuning() {
        val defaultTuning = WaveTuning()
        _homeState.update { it.copy(waveTuning = defaultTuning) }
        if (_homeState.value.isWaveQueueActive) {
            launchMyWave(defaultTuning)
        }
    }

    private fun launchMyWave(tuning: WaveTuning) {
        waveJob?.cancel()
        waveJob = viewModelScope.launch {
            _homeState.update { it.copy(isWaveLoading = true) }
            repository.buildWaveQueueProgressive(tuning).collect { result ->
                result.onSuccess { batch ->
                    if (batch.isInitial) {
                        _homeState.update { it.copy(isWaveLoading = false, isWaveQueueActive = true) }
                        playbackManager.playQueue(batch.tracks, 0)
                    } else if (_homeState.value.isWaveQueueActive) {
                        playbackManager.appendToQueue(batch.tracks)
                    }
                }.onFailure { err ->
                    _homeState.update { it.copy(isWaveLoading = false) }
                    showMessage(err.message ?: "Не удалось пересобрать «Мою волну»")
                }
            }
        }
    }

    fun startWaveFromPlaylist(playlistId: String) {
        waveJob?.cancel()
        waveJob = viewModelScope.launch {
            _homeState.update { it.copy(isWaveLoading = true) }
            val plTitle = playlists.value.firstOrNull { it.id == playlistId }?.title ?: "плейлисту"
            val result = repository.buildWaveFromPlaylist(playlistId, _homeState.value.waveTuning)
            result.onSuccess { tracks ->
                _homeState.update { it.copy(isWaveLoading = false, isWaveQueueActive = true) }
                playbackManager.playQueue(tracks, 0)
                showMessage("Моя волна по «$plTitle»")
            }.onFailure { err ->
                _homeState.update { it.copy(isWaveLoading = false) }
                showMessage(err.message ?: "Не удалось запустить волну по плейлисту")
            }
        }
    }

    fun playPlaylistOrdered(playlistId: String) {
        viewModelScope.launch {
            val tracks = repository.getPlaylistTracksOnce(playlistId)
            if (tracks.isEmpty()) {
                showMessage("Плейлист пуст")
                return@launch
            }
            _homeState.update { it.copy(isWaveQueueActive = false) }
            playbackManager.playQueue(tracks, 0)
        }
    }

    fun downloadPlaylistById(playlistId: String) {
        viewModelScope.launch {
            val tracks = repository.getPlaylistTracksOnce(playlistId)
            if (tracks.isEmpty()) {
                showMessage("Плейлист пуст")
                return@launch
            }
            downloadPlaylist(tracks)
        }
    }

    fun playHomeMix(mix: HomeMixCard) {
        viewModelScope.launch {
            _homeState.update { it.copy(loadingMixId = mix.id) }
            repository.loadMixTracks(mix)
                .onSuccess { tracks ->
                    _homeState.update { it.copy(loadingMixId = null, isWaveQueueActive = false) }
                    if (tracks.isNotEmpty()) {
                        playbackManager.playQueue(tracks, 0)
                        showMessage("Запущен микс «${mix.title}»")
                    } else {
                        showMessage("В подборке «${mix.title}» пока нет треков")
                    }
                }
                .onFailure { err ->
                    _homeState.update { it.copy(loadingMixId = null) }
                    showMessage(err.message ?: "Не удалось запустить подборку")
                }
        }
    }

    fun playArtistRadio(artistName: String) {
        viewModelScope.launch {
            _homeState.update { it.copy(loadingArtistName = artistName) }
            repository.loadArtistRadio(artistName)
                .onSuccess { tracks ->
                    _homeState.update { it.copy(loadingArtistName = null, isWaveQueueActive = false) }
                    if (tracks.isNotEmpty()) {
                        playbackManager.playQueue(tracks, 0)
                        showMessage("Радио в стиле $artistName")
                    }
                }
                .onFailure { err ->
                    _homeState.update { it.copy(loadingArtistName = null) }
                    showMessage(err.message ?: "Не удалось подобрать треки $artistName")
                }
        }
    }

    // --- Cloud Sync Settings & Cache Verification ---

    fun setSyncInterval(interval: SyncInterval) = viewModelScope.launch {
        val current = settings.value.cloudSync
        repository.settingsStore.updateCloudSync(current.copy(interval = interval))
        showMessage("Интервал синхронизации: ${interval.label}")
    }

    fun setSyncWifiOnly(wifiOnly: Boolean) = viewModelScope.launch {
        val current = settings.value.cloudSync
        repository.settingsStore.updateCloudSync(current.copy(wifiOnly = wifiOnly))
    }

    fun setAutoVerifyOfflineCache(enabled: Boolean) = viewModelScope.launch {
        val current = settings.value.cloudSync
        repository.settingsStore.updateCloudSync(current.copy(autoVerifyOfflineCache = enabled))
    }

    fun verifyOfflineCacheNow() {
        if (_isVerifyingCache.value) return
        viewModelScope.launch {
            _isVerifyingCache.value = true
            val report = repository.verifyOfflineCache()
            _lastCacheReport.value = report
            _isVerifyingCache.value = false
            refreshCacheSize()
            showMessage(report.summary)
        }
    }

    private fun buildArtistSpotlights(
        liked: List<Track>,
        recent: List<Track>,
        chart: List<Track>
    ): List<ArtistSpotlight> {
        val seen = LinkedHashMap<String, ArtistSpotlight>()
        val sourceTracks = recent + liked + chart
        for (track in sourceTracks) {
            val primaryArtist = track.artist.split(",", "&", "feat.", "ft.").firstOrNull()?.trim().orEmpty()
            if (primaryArtist.length < 2 || primaryArtist.equals("Неизвестный исполнитель", ignoreCase = true)) continue
            val key = primaryArtist.lowercase()
            if (key !in seen) {
                seen[key] = ArtistSpotlight(
                    name = primaryArtist,
                    genreHint = track.album.ifBlank { "Похожие треки" },
                    avatarUrl = track.coverUrl
                )
            }
            if (seen.size >= 10) break
        }
        if (seen.size < 6) {
            for (fallback in fallbackArtistSpotlights()) {
                val key = fallback.name.lowercase()
                if (key !in seen) seen[key] = fallback
                if (seen.size >= 8) break
            }
        }
        return seen.values.toList()
    }

    private fun fallbackArtistSpotlights(): List<ArtistSpotlight> = listOf(
        ArtistSpotlight("Miyagi & Эндшпиль", "Хип-хоп · Регги"),
        ArtistSpotlight("Скриптонит", "Альтернативный рэп"),
        ArtistSpotlight("Daft Punk", "Электроника · Хаус"),
        ArtistSpotlight("The Weeknd", "Синт-поп · R&B"),
        ArtistSpotlight("Молчат Дома", "Пост-панк"),
        ArtistSpotlight("M83", "Шугейз · Синтвейв")
    )

    fun downloadTrack(track: Track) {
        viewModelScope.launch {
            val res = repository.downloadTrack(track)
            res.onSuccess {
                refreshCacheSize()
                showMessage("Трек «${track.title}» сохранён в офлайн")
            }.onFailure { err ->
                showMessage(err.message ?: "Не удалось скачать трек")
            }
        }
    }

    fun downloadPlaylist(tracks: List<Track>) {
        val pending = tracks.filter { !it.isDownloaded }
        if (pending.isEmpty()) {
            showMessage("Все треки плейлиста уже в офлайн-кэше")
            return
        }
        viewModelScope.launch {
            showMessage("Скачиваем ${pending.size} треков в офлайн…")
            var okCount = 0
            for (track in pending) {
                if (repository.downloadTrack(track).isSuccess) {
                    okCount++
                }
            }
            refreshCacheSize()
            showMessage("Сохранено в офлайн: $okCount из ${pending.size}")
        }
    }

    fun removeDownload(track: Track) {
        viewModelScope.launch {
            repository.removeDownloadedTrack(track.id)
            refreshCacheSize()
            showMessage("Файл удалён из офлайн-кэша")
        }
    }

    fun refreshCacheSize() {
        viewModelScope.launch {
            val stats = repository.getStorageStats()
            _storageStats.value = stats
            _cacheSizeBytes.value = stats.totalAppBytes
        }
    }

    fun clearImageAndLyricsCache() {
        viewModelScope.launch {
            repository.clearImageAndLyricsCache()
            refreshCacheSize()
            showMessage("Кэш обложек и текстов очищен. Скачанные треки сохранены.")
        }
    }

    fun clearAllCache() {
        viewModelScope.launch {
            repository.clearAllDownloadsAndCache()
            refreshCacheSize()
            showMessage("Кэш и скачанные треки очищены")
        }
    }

    fun setOfflineModeOnly(enabled: Boolean) = viewModelScope.launch {
        repository.settingsStore.setOfflineModeOnly(enabled)
        showMessage(
            if (enabled) "Полный офлайн-режим включён"
            else "Офлайн-режим выключен — доступен онлайн-стриминг"
        )
    }

    fun setEqualizerEnabled(enabled: Boolean) = viewModelScope.launch {
        val current = settings.value.equalizer
        repository.settingsStore.updateEqualizer(current.copy(enabled = enabled))
    }

    fun selectEqualizerPreset(preset: EqualizerPreset) = viewModelScope.launch {
        val current = settings.value.equalizer
        val next = if (preset == EqualizerPreset.CUSTOM) {
            current.copy(enabled = true, preset = EqualizerPreset.CUSTOM)
        } else {
            current.copy(
                enabled = true,
                preset = preset,
                bandGainsDb = preset.bandGainsDb,
                bassBoostStrength = preset.defaultBassBoost
            )
        }
        repository.settingsStore.updateEqualizer(next)
    }

    fun setEqualizerBandGain(bandIndex: Int, gainDb: Float) = viewModelScope.launch {
        val current = settings.value.equalizer
        val updatedBands = current.bandGainsDb.toMutableList()
        if (bandIndex in updatedBands.indices) {
            updatedBands[bandIndex] = gainDb.coerceIn(-12f, 12f)
            repository.settingsStore.updateEqualizer(
                current.copy(
                    enabled = true,
                    preset = EqualizerPreset.CUSTOM,
                    bandGainsDb = updatedBands
                )
            )
        }
    }

    fun setBassBoost(strength: Float) = viewModelScope.launch {
        val current = settings.value.equalizer
        repository.settingsStore.updateEqualizer(
            current.copy(
                enabled = true,
                bassBoostStrength = strength.coerceIn(0f, 1f)
            )
        )
    }

    fun setUseSystemFx(enabled: Boolean) = viewModelScope.launch {
        val current = settings.value.equalizer
        repository.settingsStore.updateEqualizer(current.copy(useSystemFx = enabled))
    }

    fun resetEqualizer() = viewModelScope.launch {
        val current = settings.value.equalizer
        repository.settingsStore.updateEqualizer(
            current.copy(
                preset = EqualizerPreset.FLAT,
                bandGainsDb = EqualizerPreset.FLAT.bandGainsDb,
                bassBoostStrength = 0f
            )
        )
        showMessage("Эквалайзер сброшен в 0 дБ")
    }

    fun getAudioSessionId(): Int = app.audioFxController.currentAudioSessionId()

    fun setThemePreset(preset: ThemePreset) = viewModelScope.launch {
        repository.settingsStore.setThemePreset(preset)
    }

    fun setSurfaceStyle(style: SurfaceStyle) = viewModelScope.launch {
        repository.settingsStore.setSurfaceStyle(style)
    }

    fun setPlayerStyle(style: PlayerStyle) = viewModelScope.launch {
        repository.settingsStore.setPlayerStyle(style)
    }

    fun setHiddenPlayerElements(hidden: Set<String>) = viewModelScope.launch {
        repository.settingsStore.setHiddenPlayerElements(hidden)
    }

    fun togglePlayerElementHidden(id: String) = viewModelScope.launch {
        repository.settingsStore.togglePlayerElementHidden(id)
    }

    fun resetHiddenPlayerElements() = viewModelScope.launch {
        repository.settingsStore.setHiddenPlayerElements(emptySet())
        showMessage("Все кнопки плеера восстановлены")
    }

    fun setAnimationStyle(style: AnimationStyle) = viewModelScope.launch {
        repository.settingsStore.setAnimationStyle(style)
    }

    fun setCustomAccentHex(accentHex: Long?) = viewModelScope.launch {
        repository.settingsStore.setCustomAccentHex(accentHex)
    }

    fun setEcoModeEnabled(enabled: Boolean) = viewModelScope.launch {
        repository.settingsStore.setEcoModeEnabled(enabled)
        if (enabled) {
            app.trimCachesForEcoMode()
            showMessage("Эко-режим включён: экономия батареи, RAM и трафика")
        } else {
            showMessage("Эко-режим выключен")
        }
    }

    fun setAutoDownloadOnLike(mode: AutoDownloadOnLikeMode) = viewModelScope.launch {
        repository.settingsStore.setAutoDownloadOnLike(mode)
        showMessage(
            when (mode) {
                AutoDownloadOnLikeMode.OFF -> "Автоскачивание при лайке выключено"
                AutoDownloadOnLikeMode.WIFI_ONLY -> "Лайкнутые треки будут скачиваться по Wi-Fi"
                AutoDownloadOnLikeMode.ALWAYS -> "Лайкнутые треки будут скачиваться по Wi-Fi и сети"
            }
        )
    }

    fun cyclePlaybackSpeed() {
        playbackManager.cyclePlaybackSpeed()
    }

    fun setAppInForeground(inForeground: Boolean) {
        playbackManager.setAppInForeground(inForeground)
    }

    fun setFontChoice(font: FontChoice) = viewModelScope.launch {
        repository.settingsStore.setFontChoice(font)
    }

    fun setAudioQuality(quality: AudioQuality) = viewModelScope.launch {
        repository.settingsStore.setAudioQuality(quality)
    }

    fun setVideoCanvasMode(mode: VideoCanvasMode) = viewModelScope.launch {
        repository.settingsStore.setVideoCanvasMode(mode)
    }

    fun setMotionIntensity(intensity: MotionIntensity) = viewModelScope.launch {
        repository.settingsStore.setMotionIntensity(intensity)
    }

    fun setCrossfadeDuration(duration: CrossfadeDuration) = viewModelScope.launch {
        repository.settingsStore.setCrossfadeDuration(duration)
    }

    fun setUiScale(scale: Float) = viewModelScope.launch {
        repository.settingsStore.setUiScale(scale)
    }

    fun setCornerStyle(style: CornerStyle) = viewModelScope.launch {
        repository.settingsStore.setCornerStyle(style)
    }

    fun setTrackListDensity(density: TrackListDensity) = viewModelScope.launch {
        repository.settingsStore.setTrackListDensity(density)
    }

    fun setProxyMode(mode: ProxyMode) = viewModelScope.launch {
        repository.settingsStore.setProxyMode(mode)
    }

    fun setCustomProxyUrl(url: String) = viewModelScope.launch {
        repository.settingsStore.setCustomProxyUrl(url)
    }

    fun setPromptSystemNotifications(enabled: Boolean) = viewModelScope.launch {
        repository.settingsStore.setPromptSystemNotifications(enabled)
    }

    fun setUseCoverColorEverywhere(enabled: Boolean) = viewModelScope.launch {
        repository.settingsStore.setUseCoverColorEverywhere(enabled)
    }

    fun setPreferUncensored(enabled: Boolean) = viewModelScope.launch {
        repository.settingsStore.setPreferUncensored(enabled)
        showMessage(
            if (enabled) "Режим 18+ (без цензуры) включён"
            else "Приоритет оригинала без 18+ фильтра"
        )
    }

    fun setUseYandexRotor(enabled: Boolean) = viewModelScope.launch {
        repository.settingsStore.setUseYandexRotor(enabled)
        showMessage(
            if (enabled) "Яндекс Ротор включён в Моей волне"
            else "Яндекс Ротор отключён — чистая вкус-волна"
        )
    }

    fun setExportFolder(uri: String?, label: String) = viewModelScope.launch {
        repository.settingsStore.setExportFolder(uri, label)
        showMessage(if (uri.isNullOrBlank()) "Папка экспорта сброшена" else "Папка экспорта: $label")
    }

    fun exportTrack(track: Track) = viewModelScope.launch {
        showMessage("Сохраняем MP3 и обложку «${track.title}»…")
        val s = settings.value
        com.example.data.repository.TrackExportHelper.exportTrack(
            context = app,
            track = track,
            exportFolderUri = s.exportFolderUri,
            exportFolderLabel = s.exportFolderLabel
        ).onSuccess {
            showMessage("Сохранено: ${it.audioFileName} (${it.folderLabel})")
        }.onFailure { err ->
            showMessage(err.message ?: "Не удалось экспортировать трек")
        }
    }

    fun setYoutubeBypassEnabled(enabled: Boolean) = viewModelScope.launch {
        repository.settingsStore.setYoutubeBypassEnabled(enabled)
        showMessage(
            if (enabled) "Обход YouTube без VPN (DoH 1.1.1.1) включён"
            else "Обход YouTube выключен"
        )
    }

    fun setSecretSettingsUnlocked(unlocked: Boolean) = viewModelScope.launch {
        repository.settingsStore.setSecretSettingsUnlocked(unlocked)
        showMessage(if (unlocked) "Секретные настройки открыты!" else "Секретные настройки скрыты")
    }

    fun setAirfryerModeEnabled(enabled: Boolean) = viewModelScope.launch {
        repository.settingsStore.setAirfryerModeEnabled(enabled)
        showMessage(if (enabled) "Аэрогрильные треки 🔥 включены" else "Аэрогрильные треки выключены")
    }

    fun setBlockMadkidEnabled(enabled: Boolean) = viewModelScope.launch {
        repository.settingsStore.setBlockMadkidEnabled(enabled)
        showMessage(
            if (enabled) "Madkid / m1kid (и все фиты с ним) отключены"
            else "Фильтр Madkid / m1kid снят"
        )
    }

    fun setBlockPhonkEnabled(enabled: Boolean) = viewModelScope.launch {
        repository.settingsStore.setBlockPhonkEnabled(enabled)
        showMessage(
            if (enabled) "Фонки отключены в Моей волне"
            else "Фильтр фонков снят"
        )
    }

    fun replaceCurrentTrackUncensored() {
        val pb = playbackManager.state.value
        val track = pb.currentTrack ?: run {
            showMessage("Сначала включите трек")
            return
        }
        viewModelScope.launch {
            showMessage("Ищем версию без цензуры (18+)…")
            repository.resolveUncensoredStream(track).onSuccess {
                val baseQueue = pb.queue.ifEmpty { listOf(track) }
                val idx = pb.currentIndex.coerceIn(0, (baseQueue.size - 1).coerceAtLeast(0))
                val cleanedQueue = baseQueue.mapIndexed { i, t ->
                    if (i == idx || t.id == track.id) t.copy(localFilePath = null) else t
                }
                playbackManager.playQueue(cleanedQueue, idx)
                showMessage("Включена версия без цензуры")
            }.onFailure { err ->
                showMessage(err.message ?: "Не удалось найти версию без цензуры")
            }
        }
    }

    fun getPlaylistShareLink(playlist: com.example.data.model.Playlist): String? {
        return repository.getPlaylistShareLink(playlist)
    }

    fun exportPlaylistJson(playlistId: String, onReady: (title: String, json: String) -> Unit) {
        viewModelScope.launch {
            val playlistTitle = playlists.value.firstOrNull { it.id == playlistId }?.title ?: "playlist"
            repository.exportPlaylistJson(playlistId).onSuccess { json ->
                onReady(playlistTitle, json)
            }.onFailure { err ->
                showMessage(err.message ?: "Не удалось подготовить файл плейлиста")
            }
        }
    }

    fun importPlaylistFromJson(rawJson: String, onSuccess: (String) -> Unit = {}) {
        viewModelScope.launch {
            repository.importPlaylistFromJson(rawJson).onSuccess { pl ->
                showMessage("Импортировано: ${pl.title} (${pl.trackCount} треков)")
                onSuccess(pl.id)
            }.onFailure { err ->
                showMessage(err.message ?: "Ошибка импорта файла")
            }
        }
    }

    fun clearSnackbar() {
        _snackbarMessage.value = null
    }

    fun showMessage(msg: String) {
        _snackbarMessage.value = msg
    }
}
