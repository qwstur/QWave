package com.example

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DownloadDone
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.QueuePlayNext
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.data.model.AnimationStyle
import com.example.data.model.Playlist
import com.example.data.model.Track
import com.example.data.model.TrackUnavailableInfo
import com.example.ui.components.MiniPlayerBar
import com.example.ui.components.TrackCoverImage
import com.example.ui.components.UnavailableTrackBadge
import com.example.ui.screens.ArtistScreen
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.CloudSyncScreen
import com.example.ui.screens.DownloadsScreen
import com.example.ui.screens.EqualizerScreen
import com.example.ui.screens.FullPlayerScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.LibraryScreen
import com.example.ui.screens.SearchScreen
import com.example.ui.screens.ServicesImportScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.ErrorContainerDark
import com.example.ui.theme.ErrorRed
import com.example.ui.theme.GraphiteSurface
import com.example.ui.theme.GraphiteSurfaceElevated
import com.example.ui.theme.HairlineWhite
import com.example.ui.theme.LikedCoral
import com.example.ui.theme.LocalAmbientColor
import com.example.ui.theme.LocalAnimationStyle
import com.example.ui.theme.LocalReducedMotion
import com.example.ui.theme.QwstursTheme
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.qwstursGlassSurface
import com.example.ui.viewmodel.MainViewModel
import kotlin.math.abs

internal enum class DockEdge {
    LEFT,
    TOP,
    RIGHT,
    BOTTOM
}

internal fun resolveDockEdgeFromDrag(
    dx: Float,
    dy: Float,
    currentEdge: DockEdge,
    thresholdPx: Float = 36f
): DockEdge {
    if (abs(dx) < thresholdPx && abs(dy) < thresholdPx) return currentEdge
    return if (abs(dx) >= abs(dy)) {
        if (dx >= 0f) DockEdge.RIGHT else DockEdge.LEFT
    } else {
        if (dy >= 0f) DockEdge.BOTTOM else DockEdge.TOP
    }
}

private enum class MainTab(
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
) {
    HOME(R.string.nav_home, Icons.Rounded.Home, Icons.Outlined.Home, "nav_home"),
    SEARCH(R.string.nav_search, Icons.Rounded.Search, Icons.Outlined.Search, "nav_search"),
    LIBRARY(R.string.nav_library, Icons.Rounded.LibraryMusic, Icons.Outlined.LibraryMusic, "nav_library"),
    DOWNLOADS(R.string.nav_downloads, Icons.Rounded.DownloadDone, Icons.Outlined.DownloadDone, "nav_downloads"),
    SETTINGS(R.string.nav_settings, Icons.Rounded.Settings, Icons.Outlined.Settings, "nav_settings")
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        preferHighestRefreshRate()
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        setContent {
            QwstursRoot()
        }
    }

    @Suppress("DEPRECATION")
    private fun preferHighestRefreshRate() {
        runCatching {
            val activeDisplay = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                display
            } else {
                windowManager.defaultDisplay
            } ?: return
            val currentMode = activeDisplay.mode
            val bestMode = activeDisplay.supportedModes
                .filter { it.physicalWidth == currentMode.physicalWidth && it.physicalHeight == currentMode.physicalHeight }
                .maxByOrNull { it.refreshRate }
                ?: return
            val attrs = window.attributes
            if (attrs.preferredDisplayModeId != bestMode.modeId) {
                attrs.preferredDisplayModeId = bestMode.modeId
                window.attributes = attrs
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun QwstursRoot(viewModel: MainViewModel = viewModel()) {
    val session by viewModel.session.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val playlists by viewModel.playlists.collectAsStateWithLifecycle()
    val playlistCollages by viewModel.playlistCoverCollages.collectAsStateWithLifecycle()
    val likedTracks by viewModel.likedTracks.collectAsStateWithLifecycle()
    val downloadedTracks by viewModel.downloadedTracks.collectAsStateWithLifecycle()
    val recentTracks by viewModel.recentTracks.collectAsStateWithLifecycle()
    val selectedPlaylist by viewModel.selectedPlaylist.collectAsStateWithLifecycle()
    val selectedPlaylistTracks by viewModel.selectedPlaylistTracks.collectAsStateWithLifecycle()
    val syncProgress by viewModel.syncProgress.collectAsStateWithLifecycle()
    val downloads by viewModel.downloads.collectAsStateWithLifecycle()
    val playback by viewModel.playback.collectAsStateWithLifecycle()
    val searchState by viewModel.searchState.collectAsStateWithLifecycle()
    val authState by viewModel.authState.collectAsStateWithLifecycle()
    val cacheSizeBytes by viewModel.cacheSizeBytes.collectAsStateWithLifecycle()
    val storageStats by viewModel.storageStats.collectAsStateWithLifecycle()
    val snackbarMessage by viewModel.snackbarMessage.collectAsStateWithLifecycle()
    val isOnline by viewModel.isOnline.collectAsStateWithLifecycle()
    val homeState by viewModel.homeState.collectAsStateWithLifecycle()
    val artistSpotlights by viewModel.artistSpotlights.collectAsStateWithLifecycle()
    val isVerifyingCache by viewModel.isVerifyingCache.collectAsStateWithLifecycle()
    val lastCacheReport by viewModel.lastCacheReport.collectAsStateWithLifecycle()
    val externalImportState by viewModel.externalImportState.collectAsStateWithLifecycle()
    val artistProfileState by viewModel.artistProfileState.collectAsStateWithLifecycle()

    // Always-on lifecycle-aware power saver: pause infinite animations & slow ticker in background
    val lifecycleOwner = LocalLifecycleOwner.current
    var appInForeground by remember { mutableStateOf(true) }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START, Lifecycle.Event.ON_RESUME -> {
                    appInForeground = true
                    viewModel.setAppInForeground(true)
                }
                Lifecycle.Event.ON_STOP -> {
                    appInForeground = false
                    viewModel.setAppInForeground(false)
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    QwstursTheme(
        themePreset = settings.themePreset,
        surfaceStyle = settings.surfaceStyle,
        animationStyle = settings.animationStyle,
        customAccentHex = settings.customAccentHex,
        ecoModeEnabled = settings.ecoModeEnabled,
        appInForeground = appInForeground,
        fontChoice = settings.fontChoice,
        dynamicCoverColor = playback.dynamicAccentColor,
        artworkPalette = playback.artworkPalette,
        motionIntensity = settings.motionIntensity,
        uiScale = settings.uiScale,
        cornerStyle = settings.cornerStyle,
        trackListDensity = settings.trackListDensity,
        useCoverColorEverywhere = settings.useCoverColorEverywhere
    ) {
        if (!session.hasEnteredApp) {
            AuthScreen(
                authState = authState,
                onOpenYandexWebView = viewModel::openYandexWebView,
                onCloseYandexWebView = viewModel::closeYandexWebView,
                onSubmitToken = { token -> viewModel.submitYandexToken(token) },
                onContinueGuest = viewModel::continueWithoutYandex
            )
            return@QwstursTheme
        }

        // Request POST_NOTIFICATIONS on Android 13+ only when notifications toggle is enabled
        val context = LocalContext.current
        val notifPermissionLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.RequestPermission()
        ) { /* Granted or denied gracefully */ }

        LaunchedEffect(settings.promptSystemNotifications) {
            if (settings.promptSystemNotifications && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val granted = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS
                ) == PackageManager.PERMISSION_GRANTED
                if (!granted) {
                    notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
        }

        var currentTab by rememberSaveable { mutableStateOf(MainTab.HOME) }
        var isFullPlayerOpen by rememberSaveable { mutableStateOf(false) }
        var isEqualizerOpen by rememberSaveable { mutableStateOf(false) }
        var isCloudSyncOpen by rememberSaveable { mutableStateOf(false) }
        var isServicesImportOpen by rememberSaveable { mutableStateOf(false) }
        var showConnectYandexModal by rememberSaveable { mutableStateOf(false) }
        var actionSheetTrack by remember { mutableStateOf<Track?>(null) }
        var addToPlaylistTrack by remember { mutableStateOf<Track?>(null) }
        var artistPickerCandidates by remember { mutableStateOf<List<String>?>(null) }

        val openArtistOrShowPicker: (String) -> Unit = { rawArtist ->
            val parts = rawArtist
                .split(Regex("\\s*(?:,|&|\\bfeat\\.?\\b|\\bft\\.?\\b|×|;)\\s*", RegexOption.IGNORE_CASE))
                .map { it.trim() }
                .filter { it.isNotEmpty() && !it.equals("неизвестный исполнитель", ignoreCase = true) }
                .distinctBy { it.lowercase() }
            when {
                parts.size > 1 -> artistPickerCandidates = parts
                parts.size == 1 -> {
                    isFullPlayerOpen = false
                    viewModel.openArtistProfile(parts.first())
                }
            }
        }

        val uiPrefs = remember(context) {
            context.getSharedPreferences("qwsturs_ui", Context.MODE_PRIVATE)
        }
        var dockEdge by remember {
            val saved = uiPrefs.getString("landscape_dock_edge", DockEdge.BOTTOM.name)
            mutableStateOf(
                DockEdge.entries.firstOrNull { it.name == saved } ?: DockEdge.BOTTOM
            )
        }
        var isDraggingDock by remember { mutableStateOf(false) }
        var previewDockEdge by remember { mutableStateOf<DockEdge?>(null) }
        var dockDragOffsetX by remember { mutableFloatStateOf(0f) }
        var dockDragOffsetY by remember { mutableFloatStateOf(0f) }

        val snackbarHostState = remember { SnackbarHostState() }
        LaunchedEffect(snackbarMessage) {
            snackbarMessage?.let { msg ->
                snackbarHostState.showSnackbar(msg)
                viewModel.clearSnackbar()
            }
        }

        val reducedMotion = LocalReducedMotion.current
        val animStyle = LocalAnimationStyle.current
        val hasMiniPlayer = playback.currentTrack != null
        val m3Decelerate = remember { CubicBezierEasing(0.05f, 0.7f, 0.1f, 1.0f) }
        val m3Accelerate = remember { CubicBezierEasing(0.3f, 0.0f, 0.8f, 0.15f) }
        val cfg = LocalConfiguration.current
        val isLandscape = cfg.orientation == Configuration.ORIENTATION_LANDSCAPE ||
            (cfg.screenWidthDp > cfg.screenHeightDp && cfg.screenWidthDp >= 520)
        val isPortraitTablet = !isLandscape && cfg.screenWidthDp >= 680

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
        ) {
            val dockTopPad = if (isLandscape && dockEdge == DockEdge.TOP) 72.dp else 0.dp
            val dockBottomPad = if (isLandscape && dockEdge == DockEdge.BOTTOM) 72.dp else 0.dp
            val dockStartPad = if (isLandscape && dockEdge == DockEdge.LEFT) 84.dp else 0.dp
            val dockEndPad = if (isLandscape && dockEdge == DockEdge.RIGHT) 84.dp else 0.dp

            Box(modifier = Modifier.fillMaxSize()) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .then(
                                if (isLandscape) {
                                    Modifier
                                        .displayCutoutPadding()
                                        .padding(
                                            start = dockStartPad,
                                            top = dockTopPad,
                                            end = dockEndPad,
                                            bottom = dockBottomPad
                                        )
                                } else {
                                    Modifier
                                }
                            )
                    ) {
                        if (isPortraitTablet) {
                            NavigationRail(
                                containerColor = MaterialTheme.colorScheme.surface,
                                modifier = Modifier
                                    .fillMaxHeight()
                                    .statusBarsPadding()
                                    .navigationBarsPadding()
                            ) {
                                Spacer(modifier = Modifier.height(12.dp))
                                MainTab.entries.forEach { tab ->
                                    val selected = currentTab == tab
                                    NavigationRailItem(
                                        selected = selected,
                                        onClick = {
                                            currentTab = tab
                                            if (tab == MainTab.SETTINGS || tab == MainTab.DOWNLOADS) {
                                                viewModel.refreshCacheSize()
                                            }
                                        },
                                        icon = {
                                            Icon(
                                                imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                                contentDescription = stringResource(tab.labelRes)
                                            )
                                        },
                                        label = { Text(stringResource(tab.labelRes)) },
                                        colors = NavigationRailItemDefaults.colors(
                                            selectedIconColor = MaterialTheme.colorScheme.onPrimary,
                                            selectedTextColor = MaterialTheme.colorScheme.primary,
                                            indicatorColor = MaterialTheme.colorScheme.primary,
                                            unselectedIconColor = TextSecondary,
                                            unselectedTextColor = TextSecondary
                                        ),
                                        modifier = Modifier.testTag(tab.testTag)
                                    )
                                }
                            }
                        }

                        Scaffold(
                            containerColor = MaterialTheme.colorScheme.background,
                            contentWindowInsets = WindowInsets(0, 0, 0, 0),
                            snackbarHost = {
                                SnackbarHost(
                                    hostState = snackbarHostState,
                                    modifier = Modifier.padding(bottom = if (hasMiniPlayer) 78.dp else 8.dp)
                                )
                            },
                            bottomBar = {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(Color.Transparent)
                                ) {
                                    if (hasMiniPlayer) {
                                        MiniPlayerBar(
                                            playback = playback,
                                            positionMsFlow = viewModel.playbackPositionMs,
                                            onExpand = { isFullPlayerOpen = true },
                                            onTogglePlayPause = viewModel.playbackManager::togglePlayPause,
                                            onSkipNext = viewModel.playbackManager::skipNext,
                                            onSkipPrevious = viewModel.playbackManager::skipPrevious,
                                            onToggleLike = viewModel.playbackManager::toggleLikeCurrentTrack,
                                            modifier = if (isLandscape) Modifier.widthIn(max = 560.dp) else Modifier
                                        )
                                    }

                                    if (!isLandscape && !isPortraitTablet) {
                                        NavigationBar(
                                            containerColor = MaterialTheme.colorScheme.surface,
                                            tonalElevation = 0.dp
                                        ) {
                                            MainTab.entries.forEach { tab ->
                                                val selected = currentTab == tab
                                                NavigationBarItem(
                                                    selected = selected,
                                                    onClick = {
                                                        currentTab = tab
                                                        if (tab == MainTab.SETTINGS || tab == MainTab.DOWNLOADS) {
                                                            viewModel.refreshCacheSize()
                                                        }
                                                    },
                                                    icon = {
                                                        Icon(
                                                            imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                                            contentDescription = stringResource(tab.labelRes)
                                                        )
                                                    },
                                                    label = {
                                                        Text(
                                                            text = stringResource(tab.labelRes),
                                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                                                            maxLines = 1,
                                                            softWrap = false,
                                                            overflow = TextOverflow.Ellipsis
                                                        )
                                                    },
                                                    colors = NavigationBarItemDefaults.colors(
                                                        selectedIconColor = MaterialTheme.colorScheme.onPrimary,
                                                        selectedTextColor = MaterialTheme.colorScheme.primary,
                                                        indicatorColor = MaterialTheme.colorScheme.primary,
                                                        unselectedIconColor = TextSecondary,
                                                        unselectedTextColor = TextSecondary
                                                    ),
                                                    modifier = Modifier.testTag(tab.testTag)
                                                )
                                            }
                                        }
                                    } else if (isPortraitTablet || (isLandscape && dockEdge != DockEdge.BOTTOM)) {
                                        Spacer(modifier = Modifier.navigationBarsPadding())
                                    }
                                }
                            }
                        ) { innerPadding ->
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .then(
                                        if (isLandscape && dockEdge == DockEdge.TOP) Modifier else Modifier.statusBarsPadding()
                                    )
                            ) {
                            AnimatedContent(
                                targetState = currentTab,
                                transitionSpec = {
                                    if (reducedMotion) {
                                        fadeIn(tween(70)) togetherWith fadeOut(tween(60))
                                    } else {
                                        fadeIn(tween(115, easing = m3Decelerate)) togetherWith fadeOut(tween(80, easing = m3Accelerate))
                                    }
                                },
                                label = "mainTabTransition"
                            ) { activeTab ->
                                when (activeTab) {
                                    MainTab.HOME -> HomeScreen(
                                        session = session,
                                        isOnline = isOnline,
                                        offlineModeOnly = settings.offlineModeOnly,
                                        homeState = homeState,
                                        playlists = playlists,
                                        recentTracks = recentTracks,
                                        artistSpotlights = artistSpotlights,
                                        playback = playback,
                                        downloads = downloads,
                                        bottomContentPadding = innerPadding,
                                        onToggleWavePlay = viewModel::toggleMyWavePlayback,
                                        onSelectWaveCharacter = viewModel::selectWaveCharacter,
                                        onSelectWaveMood = viewModel::selectWaveMood,
                                        onSelectWaveActivity = viewModel::selectWaveActivity,
                                        onToggleWaveExcludeLiked = viewModel::toggleWaveExcludeLiked,
                                        onStartWaveFromPlaylist = viewModel::startWaveFromPlaylist,
                                        onResetWaveTuning = viewModel::resetWaveTuning,
                                        onPlayMix = viewModel::playHomeMix,
                                        onRefreshChart = { viewModel.loadHomeContent(forceRefresh = true) },
                                        onPlayTracks = viewModel::playTracks,
                                        onPlayArtistRadio = viewModel::playArtistRadio,
                                        onOpenArtist = openArtistOrShowPicker,
                                        onToggleLike = viewModel::toggleLikeTrack,
                                        onMoreTrack = { actionSheetTrack = it },
                                        onOpenCloudSync = { isCloudSyncOpen = true },
                                        likedTracks = likedTracks,
                                        onResolveMixTracks = viewModel::resolveHomeMixTracks,
                                        onOpenPlaylist = { pl ->
                                            viewModel.openPlaylist(pl.id)
                                            currentTab = MainTab.LIBRARY
                                        },
                                        onPlayShuffled = viewModel::playShuffled
                                    )
                                    MainTab.LIBRARY -> LibraryScreen(
                                        session = session,
                                        isOnline = isOnline,
                                        syncProgress = syncProgress,
                                        playlists = playlists,
                                        playlistCollages = playlistCollages,
                                        likedTracks = likedTracks,
                                        recentTracks = recentTracks,
                                        selectedPlaylist = selectedPlaylist,
                                        selectedPlaylistTracks = selectedPlaylistTracks,
                                        playback = playback,
                                        downloads = downloads,
                                        bottomContentPadding = innerPadding,
                                        onOpenPlaylist = viewModel::openPlaylist,
                                        onCreatePlaylist = viewModel::createLocalPlaylist,
                                        onDeletePlaylist = viewModel::deleteLocalPlaylist,
                                        onSyncYandex = viewModel::syncYandexLibrary,
                                        onConnectYandex = { showConnectYandexModal = true },
                                        onOpenServicesImport = { isServicesImportOpen = true },
                                        onOpenSearch = { currentTab = MainTab.SEARCH },
                                        onPlayTracks = viewModel::playTracks,
                                        onPlayShuffled = viewModel::playShuffled,
                                        onDownloadPlaylist = viewModel::downloadPlaylist,
                                        onTransferTracksToPlaylist = viewModel::transferTracksToPlaylist,
                                        onCreatePlaylistWithTracks = viewModel::createPlaylistWithTracks,
                                        onRemoveTracksFromPlaylist = viewModel::removeTracksFromPlaylist,
                                        onClonePlaylistToLocal = viewModel::clonePlaylistToLocal,
                                        onUpdatePlaylistAppearance = viewModel::updatePlaylistAppearance,
                                        onPickPlaylistCoverImage = viewModel::saveCustomPlaylistCover,
                                        onStartWaveFromPlaylist = viewModel::startWaveFromPlaylist,
                                        onPlayPlaylistOrdered = viewModel::playPlaylistOrdered,
                                        onDownloadPlaylistById = viewModel::downloadPlaylistById,
                                        onExportPlaylistJson = viewModel::exportPlaylistJson,
                                        onToggleLike = viewModel::toggleLikeTrack,
                                        onMoreTrack = { actionSheetTrack = it }
                                    )
                                    MainTab.SEARCH -> SearchScreen(
                                        searchState = searchState,
                                        playback = playback,
                                        downloads = downloads,
                                        bottomContentPadding = innerPadding,
                                        onQueryChange = viewModel::onSearchQueryChanged,
                                        onToggleLyricsShazam = viewModel::toggleLyricsShazamMode,
                                        onRetry = viewModel::retryOnlineSearch,
                                        onPlayTracks = viewModel::playTracks,
                                        onToggleLike = viewModel::toggleLikeTrack,
                                        onMoreTrack = { actionSheetTrack = it }
                                    )
                                    MainTab.DOWNLOADS -> DownloadsScreen(
                                        downloadedTracks = downloadedTracks,
                                        storageStats = storageStats,
                                        offlineModeOnly = settings.offlineModeOnly,
                                        playback = playback,
                                        downloads = downloads,
                                        bottomContentPadding = innerPadding,
                                        onToggleOfflineMode = viewModel::setOfflineModeOnly,
                                        onPlayTracks = viewModel::playTracks,
                                        onPlayShuffled = viewModel::playShuffled,
                                        onDeleteTrackDownload = viewModel::removeDownload,
                                        onClearNonAudioCache = viewModel::clearImageAndLyricsCache,
                                        onClearAllDownloads = viewModel::clearAllCache,
                                        onMoreTrack = { actionSheetTrack = it },
                                        exportFolderLabel = settings.exportFolderLabel,
                                        onExportTrack = viewModel::exportTrack
                                    )
                                    MainTab.SETTINGS -> SettingsScreen(
                                        session = session,
                                        settings = settings,
                                        cacheSizeBytes = cacheSizeBytes,
                                        isSyncing = syncProgress.isSyncing,
                                        bottomContentPadding = innerPadding,
                                        onConnectYandex = { showConnectYandexModal = true },
                                        onSyncYandex = viewModel::syncYandexLibrary,
                                        onDisconnectYandex = viewModel::disconnectYandex,
                                        onOpenServicesImport = { isServicesImportOpen = true },
                                        onOpenEqualizer = { isEqualizerOpen = true },
                                        onOpenCloudSync = { isCloudSyncOpen = true },
                                        onToggleEcoMode = viewModel::setEcoModeEnabled,
                                        onSelectAutoDownloadOnLike = viewModel::setAutoDownloadOnLike,
                                        onSelectTheme = viewModel::setThemePreset,
                                        onSelectSurfaceStyle = viewModel::setSurfaceStyle,
                                        onSelectPlayerStyle = viewModel::setPlayerStyle,
                                        onTogglePlayerElementHidden = viewModel::togglePlayerElementHidden,
                                        onResetHiddenPlayerElements = viewModel::resetHiddenPlayerElements,
                                        onSelectAnimationStyle = viewModel::setAnimationStyle,
                                        onSelectCustomAccent = viewModel::setCustomAccentHex,
                                        onToggleUseCoverColorEverywhere = viewModel::setUseCoverColorEverywhere,
                                        onSelectFont = viewModel::setFontChoice,
                                        onSelectQuality = viewModel::setAudioQuality,
                                        onSelectCrossfade = viewModel::setCrossfadeDuration,
                                        onSelectVideoCanvas = viewModel::setVideoCanvasMode,
                                        onSelectMotion = viewModel::setMotionIntensity,
                                        onSelectUiScale = viewModel::setUiScale,
                                        onSelectCornerStyle = viewModel::setCornerStyle,
                                        onSelectTrackListDensity = viewModel::setTrackListDensity,
                                        onSelectProxyMode = viewModel::setProxyMode,
                                        onChangeCustomProxyUrl = viewModel::setCustomProxyUrl,
                                        onToggleNotificationsPrompt = viewModel::setPromptSystemNotifications,
                                        onTogglePreferUncensored = viewModel::setPreferUncensored,
                                        onToggleUseYandexRotor = viewModel::setUseYandexRotor,
                                        onToggleYoutubeBypass = viewModel::setYoutubeBypassEnabled,
                                        onReplaceCurrentUncensored = viewModel::replaceCurrentTrackUncensored,
                                        onSetExportFolder = viewModel::setExportFolder,
                                        onToggleSecretSettingsUnlocked = viewModel::setSecretSettingsUnlocked,
                                        onToggleAirfryerMode = viewModel::setAirfryerModeEnabled,
                                        onToggleBlockMadkid = viewModel::setBlockMadkidEnabled,
                                        onToggleBlockPhonk = viewModel::setBlockPhonkEnabled,
                                        onClearCache = viewModel::clearAllCache
                                    )
                                }
                            }
                        }
                    }
                }

                if (isLandscape) {
                    if (isDraggingDock) {
                        EdgeDropZonesOverlay(
                            activeEdge = previewDockEdge ?: dockEdge,
                            modifier = Modifier
                                .fillMaxSize()
                                .displayCutoutPadding()
                                .statusBarsPadding()
                                .navigationBarsPadding()
                        )
                    }

                    val dockAlignment = when (dockEdge) {
                        DockEdge.LEFT -> Alignment.CenterStart
                        DockEdge.RIGHT -> Alignment.CenterEnd
                        DockEdge.TOP -> Alignment.TopCenter
                        DockEdge.BOTTOM -> Alignment.BottomCenter
                    }
                    DraggableLandscapeNavDock(
                        currentTab = currentTab,
                        dockEdge = dockEdge,
                        isDragging = isDraggingDock,
                        dragOffsetX = dockDragOffsetX,
                        dragOffsetY = dockDragOffsetY,
                        onSelectTab = { tab ->
                            currentTab = tab
                            if (tab == MainTab.SETTINGS || tab == MainTab.DOWNLOADS) {
                                viewModel.refreshCacheSize()
                            }
                        },
                        onDragStart = {
                            isDraggingDock = true
                            dockDragOffsetX = 0f
                            dockDragOffsetY = 0f
                            previewDockEdge = dockEdge
                        },
                        onDragDelta = { dx, dy ->
                            dockDragOffsetX += dx
                            dockDragOffsetY += dy
                            previewDockEdge = resolveDockEdgeFromDrag(
                                dx = dockDragOffsetX,
                                dy = dockDragOffsetY,
                                currentEdge = dockEdge
                            )
                        },
                        onDragEnd = {
                            val snapped = resolveDockEdgeFromDrag(
                                dx = dockDragOffsetX,
                                dy = dockDragOffsetY,
                                currentEdge = dockEdge
                            )
                            if (snapped != dockEdge) {
                                dockEdge = snapped
                                uiPrefs.edit().putString("landscape_dock_edge", snapped.name).apply()
                            }
                            isDraggingDock = false
                            previewDockEdge = null
                            dockDragOffsetX = 0f
                            dockDragOffsetY = 0f
                        },
                        modifier = Modifier
                            .align(dockAlignment)
                            .displayCutoutPadding()
                            .statusBarsPadding()
                            .navigationBarsPadding()
                            .padding(horizontal = 10.dp, vertical = 8.dp)
                    )
                }
            }

            // Fullscreen Player Overlay with 120Hz pure-GPU snappy spring transition
            AnimatedVisibility(
                visible = isFullPlayerOpen && playback.currentTrack != null,
                enter = if (reducedMotion) fadeIn(tween(90)) else {
                    slideInVertically(
                        initialOffsetY = { (it * 0.18f).toInt() },
                        animationSpec = spring(
                            dampingRatio = 0.90f,
                            stiffness = if (animStyle == AnimationStyle.LIQUID_SPRING) 650f else 760f
                        )
                    ) + fadeIn(tween(durationMillis = 120, easing = m3Decelerate))
                },
                exit = if (reducedMotion) fadeOut(tween(80)) else slideOutVertically(
                    targetOffsetY = { (it * 0.18f).toInt() },
                    animationSpec = spring(dampingRatio = 0.94f, stiffness = 760f)
                ) + fadeOut(tween(durationMillis = 100, easing = m3Accelerate))
            ) {
                FullPlayerScreen(
                    playback = playback,
                    positionMsFlow = viewModel.playbackPositionMs,
                    themePreset = settings.themePreset,
                    playerStyle = settings.playerStyle,
                    videoCanvasMode = settings.videoCanvasMode,
                    isEqualizerEnabled = settings.equalizer.enabled,
                    hiddenPlayerElements = settings.hiddenPlayerElements,
                    onUpdateHiddenPlayerElements = viewModel::setHiddenPlayerElements,
                    downloadState = playback.currentTrack?.let { downloads[it.id] },
                    onCollapse = { isFullPlayerOpen = false },
                    onOpenEqualizer = { isEqualizerOpen = true },
                    onTogglePlayPause = viewModel.playbackManager::togglePlayPause,
                    onSkipNext = viewModel.playbackManager::skipNext,
                    onSkipPrevious = viewModel.playbackManager::skipPrevious,
                    onSeekTo = viewModel.playbackManager::seekTo,
                    onToggleShuffle = viewModel.playbackManager::toggleShuffle,
                    onCycleRepeat = viewModel.playbackManager::cycleRepeatMode,
                    onCyclePlaybackSpeed = viewModel::cyclePlaybackSpeed,
                    onToggleLike = viewModel.playbackManager::toggleLikeCurrentTrack,
                    onDownloadTrack = viewModel::downloadTrack,
                    onExportTrack = viewModel::exportTrack,
                    onRetryPlayback = viewModel.playbackManager::retryCurrentTrack,
                    onRefreshLyrics = viewModel.playbackManager::refreshLyricsForCurrentTrack,
                    onJumpToQueueIndex = viewModel.playbackManager::jumpToQueueIndex,
                    onRemoveFromQueue = viewModel.playbackManager::removeFromQueue,
                    onOpenArtist = { artistName ->
                        openArtistOrShowPicker(artistName)
                    }
                )
            }

            // Artist Profile Overlay
            AnimatedVisibility(
                visible = artistProfileState != null,
                enter = if (reducedMotion) fadeIn(tween(100)) else slideInVertically(
                    initialOffsetY = { (it * 0.14f).toInt() },
                    animationSpec = spring(dampingRatio = 0.90f, stiffness = 700f)
                ) + fadeIn(tween(140)),
                exit = if (reducedMotion) fadeOut(tween(80)) else slideOutVertically(
                    targetOffsetY = { (it * 0.14f).toInt() },
                    animationSpec = spring(dampingRatio = 0.94f, stiffness = 760f)
                ) + fadeOut(tween(100))
            ) {
                artistProfileState?.let { profileState ->
                    ArtistScreen(
                        uiState = profileState,
                        playback = playback,
                        downloads = downloads,
                        onBack = viewModel::closeArtistProfile,
                        onRetry = viewModel::retryArtistProfile,
                        onPlayTracks = viewModel::playTracks,
                        onPlayShuffled = viewModel::playShuffled,
                        onPlayArtistRadio = viewModel::playArtistRadio,
                        onOpenArtist = viewModel::openArtistProfile,
                        onToggleLike = viewModel::toggleLikeTrack,
                        onMoreTrack = { actionSheetTrack = it }
                    )
                }
            }

            // Dedicated Studio Equalizer Overlay (accessible from FullPlayer & Settings)
            AnimatedVisibility(
                visible = isEqualizerOpen,
                enter = if (reducedMotion) fadeIn() else slideInVertically(
                    initialOffsetY = { it },
                    animationSpec = spring(dampingRatio = 0.86f, stiffness = Spring.StiffnessMediumLow)
                ) + fadeIn(),
                exit = if (reducedMotion) fadeOut() else slideOutVertically(
                    targetOffsetY = { it },
                    animationSpec = spring(dampingRatio = 0.9f, stiffness = Spring.StiffnessMedium)
                ) + fadeOut()
            ) {
                EqualizerScreen(
                    eqSettings = settings.equalizer,
                    audioSessionId = viewModel.getAudioSessionId(),
                    onBack = { isEqualizerOpen = false },
                    onToggleEnabled = viewModel::setEqualizerEnabled,
                    onSelectPreset = viewModel::selectEqualizerPreset,
                    onBandChange = viewModel::setEqualizerBandGain,
                    onBassBoostChange = viewModel::setBassBoost,
                    onToggleSystemFx = viewModel::setUseSystemFx,
                    onReset = viewModel::resetEqualizer,
                    onShowMessage = viewModel::showMessage
                )
            }

            // Dedicated Cloud Sync & Offline Cache Verification Overlay
            AnimatedVisibility(
                visible = isCloudSyncOpen,
                enter = if (reducedMotion) fadeIn() else slideInVertically(
                    initialOffsetY = { it },
                    animationSpec = spring(dampingRatio = 0.86f, stiffness = Spring.StiffnessMediumLow)
                ) + fadeIn(),
                exit = if (reducedMotion) fadeOut() else slideOutVertically(
                    targetOffsetY = { it },
                    animationSpec = spring(dampingRatio = 0.9f, stiffness = Spring.StiffnessMedium)
                ) + fadeOut()
            ) {
                CloudSyncScreen(
                    session = session,
                    cloudSync = settings.cloudSync,
                    syncProgress = syncProgress,
                    isVerifyingCache = isVerifyingCache,
                    lastCacheReport = lastCacheReport,
                    onBack = { isCloudSyncOpen = false },
                    onConnectYandex = {
                        isCloudSyncOpen = false
                        showConnectYandexModal = true
                    },
                    onSyncNow = viewModel::syncYandexLibrary,
                    onVerifyCacheNow = viewModel::verifyOfflineCacheNow,
                    onSelectInterval = viewModel::setSyncInterval,
                    onToggleWifiOnly = viewModel::setSyncWifiOnly,
                    onToggleAutoVerify = viewModel::setAutoVerifyOfflineCache
                )
            }

            // Multi-Service Connections & Ordered Import Overlay (SoundCloud, Spotify, YouTube Music, Deezer, Yandex)
            AnimatedVisibility(
                visible = isServicesImportOpen,
                enter = if (reducedMotion) fadeIn() else slideInVertically(
                    initialOffsetY = { it },
                    animationSpec = spring(dampingRatio = 0.86f, stiffness = Spring.StiffnessMediumLow)
                ) + fadeIn(),
                exit = if (reducedMotion) fadeOut() else slideOutVertically(
                    targetOffsetY = { it },
                    animationSpec = spring(dampingRatio = 0.9f, stiffness = Spring.StiffnessMedium)
                ) + fadeOut()
            ) {
                ServicesImportScreen(
                    session = session,
                    isImporting = externalImportState.isImporting,
                    importStatusMessage = externalImportState.statusMessage,
                    importError = externalImportState.error,
                    onBack = { isServicesImportOpen = false },
                    onConnectYandex = {
                        isServicesImportOpen = false
                        showConnectYandexModal = true
                    },
                    onSyncYandex = viewModel::syncYandexLibrary,
                    onImportFromUrl = viewModel::importExternalPlaylistFromUrl,
                    onImportFromJson = { raw ->
                        viewModel.importPlaylistFromJson(raw) {
                            isServicesImportOpen = false
                        }
                    }
                )
            }

            // Connect Yandex Modal (triggered from Guest mode Library or Settings)
            if (showConnectYandexModal) {
                AuthScreen(
                    authState = authState,
                    onOpenYandexWebView = viewModel::openYandexWebView,
                    onCloseYandexWebView = viewModel::closeYandexWebView,
                    onSubmitToken = { token ->
                        viewModel.submitYandexToken(token) {
                            showConnectYandexModal = false
                        }
                    },
                    onContinueGuest = { showConnectYandexModal = false },
                    isModalFlow = true,
                    onDismissModal = { showConnectYandexModal = false }
                )
            }
        }

        // Track Context Action Sheet
        actionSheetTrack?.let { track ->
            ModalBottomSheet(
                onDismissRequest = { actionSheetTrack = null },
                containerColor = GraphiteSurface
            ) {
                TrackActionsContent(
                    track = track,
                    unavailableInfo = playback.unavailableTracks[track.id],
                    onRetryStream = {
                        viewModel.retryTrackPlayback(track)
                        actionSheetTrack = null
                    },
                    onPlayNext = {
                        viewModel.playbackManager.addToQueueNext(track)
                        actionSheetTrack = null
                    },
                    onToggleLike = {
                        viewModel.toggleLikeTrack(track)
                        actionSheetTrack = null
                    },
                    onDownloadOrDelete = {
                        if (track.isDownloaded) viewModel.removeDownload(track)
                        else viewModel.downloadTrack(track)
                        actionSheetTrack = null
                    },
                    onAddToPlaylist = {
                        actionSheetTrack = null
                        addToPlaylistTrack = track
                    },
                    onOpenArtist = {
                        actionSheetTrack = null
                        openArtistOrShowPicker(track.artist)
                    }
                )
            }
        }

        // Choose Playlist Bottom Sheet (supports both Yandex and custom local playlists)
        addToPlaylistTrack?.let { track ->
            val targetPlaylists = playlists.filter { !it.isLikedCollection }
            ModalBottomSheet(
                onDismissRequest = { addToPlaylistTrack = null },
                containerColor = GraphiteSurface
            ) {
                AddToPlaylistSheet(
                    track = track,
                    playlists = targetPlaylists,
                    onSelectPlaylist = { playlistId ->
                        viewModel.addTrackToPlaylist(playlistId, track)
                        addToPlaylistTrack = null
                    }
                )
            }
        }

        artistPickerCandidates?.let { candidates ->
            ModalBottomSheet(
                onDismissRequest = { artistPickerCandidates = null },
                containerColor = GraphiteSurface
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                ) {
                    Text(
                        text = "Выберите артиста",
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary,
                        modifier = Modifier.padding(bottom = 10.dp)
                    )
                    candidates.forEach { artistName ->
                        ActionSheetRow(
                            icon = Icons.Rounded.Person,
                            label = artistName,
                            onClick = {
                                artistPickerCandidates = null
                                isFullPlayerOpen = false
                                viewModel.openArtistProfile(artistName)
                            }
                        )
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                }
            }
        }
    }
}

@Composable
private fun TrackActionsContent(
    track: Track,
    unavailableInfo: TrackUnavailableInfo?,
    onRetryStream: () -> Unit,
    onPlayNext: () -> Unit,
    onToggleLike: () -> Unit,
    onDownloadOrDelete: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onOpenArtist: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 14.dp)
        ) {
            TrackCoverImage(
                coverUrl = track.coverUrl,
                contentDescription = track.title,
                modifier = Modifier.size(50.dp),
                cornerRadius = 10.dp
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = track.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = if (unavailableInfo != null) ErrorRed else TextPrimary,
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

        if (unavailableInfo != null) {
            Column(
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 12.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(ErrorContainerDark)
                    .border(1.dp, ErrorRed.copy(alpha = 0.42f), RoundedCornerShape(14.dp))
                    .padding(12.dp)
            ) {
                UnavailableTrackBadge(info = unavailableInfo)
                Text(
                    text = unavailableInfo.detailMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextPrimary
                )
            }
        }

        HorizontalDivider(color = HairlineWhite)
        Spacer(modifier = Modifier.height(6.dp))

        if (unavailableInfo != null) {
            ActionSheetRow(
                icon = Icons.Rounded.Refresh,
                iconTint = MaterialTheme.colorScheme.primary,
                label = "Повторить поиск потока на всех сервисах",
                onClick = onRetryStream
            )
        }
        ActionSheetRow(
            icon = Icons.Rounded.QueuePlayNext,
            label = "Воспроизвести следующим",
            onClick = onPlayNext
        )
        ActionSheetRow(
            icon = if (track.isLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
            iconTint = if (track.isLiked) LikedCoral else TextPrimary,
            label = if (track.isLiked) "Убрать из «Мне нравится»" else "Добавить в «Мне нравится»",
            onClick = onToggleLike
        )
        ActionSheetRow(
            icon = if (track.isDownloaded) Icons.Rounded.DeleteOutline else Icons.Rounded.Download,
            label = if (track.isDownloaded) "Удалить из офлайн-кэша" else "Скачать для офлайн-прослушивания",
            onClick = onDownloadOrDelete
        )
        ActionSheetRow(
            icon = Icons.Rounded.Person,
            label = "Перейти к артисту (${track.artist})",
            onClick = onOpenArtist
        )
        ActionSheetRow(
            icon = Icons.Rounded.PlaylistAdd,
            label = "Добавить в локальный плейлист",
            onClick = onAddToPlaylist
        )
        Spacer(modifier = Modifier.height(14.dp))
    }
}

@Composable
private fun AddToPlaylistSheet(
    track: Track,
    playlists: List<Playlist>,
    onSelectPlaylist: (String) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        Text(
            text = "Добавить «${track.title}» в плейлист",
            style = MaterialTheme.typography.titleMedium,
            color = TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(bottom = 12.dp)
        )
        if (playlists.isEmpty()) {
            Text(
                text = "Сначала создайте локальный плейлист в разделе «Коллекция» (+).",
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary,
                modifier = Modifier.padding(vertical = 16.dp)
            )
        } else {
            playlists.forEach { playlist ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(GraphiteSurfaceElevated)
                        .clickable { onSelectPlaylist(playlist.id) }
                        .padding(horizontal = 14.dp, vertical = 14.dp)
                ) {
                    Text(
                        text = playlist.title,
                        style = MaterialTheme.typography.titleSmall,
                        color = TextPrimary,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = "${playlist.trackCount}",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
            }
        }
        Spacer(modifier = Modifier.height(16.dp))
    }
}

@Composable
private fun ActionSheetRow(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    iconTint: Color = TextPrimary
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 14.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier.size(22.dp)
        )
        Spacer(modifier = Modifier.width(14.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = TextPrimary
        )
    }
}

@Composable
private fun EdgeDropZonesOverlay(
    activeEdge: DockEdge,
    modifier: Modifier = Modifier
) {
    Box(modifier = modifier.padding(10.dp)) {
        listOf(
            DockEdge.TOP to Alignment.TopCenter,
            DockEdge.BOTTOM to Alignment.BottomCenter,
            DockEdge.LEFT to Alignment.CenterStart,
            DockEdge.RIGHT to Alignment.CenterEnd
        ).forEach { (edge, align) ->
            val isTarget = edge == activeEdge
            val isHorizontal = edge == DockEdge.TOP || edge == DockEdge.BOTTOM
            val accent = MaterialTheme.colorScheme.primary
            val borderColor by animateColorAsState(
                targetValue = if (isTarget) accent else Color.White.copy(alpha = 0.24f),
                label = "dropZoneBorder"
            )
            val fillColor by animateColorAsState(
                targetValue = if (isTarget) accent.copy(alpha = 0.28f) else Color.Black.copy(alpha = 0.36f),
                label = "dropZoneFill"
            )
            Box(
                modifier = Modifier
                    .align(align)
                    .then(
                        if (isHorizontal) Modifier.width(190.dp).height(46.dp)
                        else Modifier.width(56.dp).height(190.dp)
                    )
                    .clip(RoundedCornerShape(22.dp))
                    .background(fillColor)
                    .border(1.5.dp, borderColor, RoundedCornerShape(22.dp))
            )
        }
    }
}

@Composable
private fun DraggableLandscapeNavDock(
    currentTab: MainTab,
    dockEdge: DockEdge,
    isDragging: Boolean,
    dragOffsetX: Float,
    dragOffsetY: Float,
    onSelectTab: (MainTab) -> Unit,
    onDragStart: () -> Unit,
    onDragDelta: (Float, Float) -> Unit,
    onDragEnd: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isVertical = dockEdge == DockEdge.LEFT || dockEdge == DockEdge.RIGHT
    val haptic = LocalHapticFeedback.current
    val ambient = LocalAmbientColor.current
    val primary = MaterialTheme.colorScheme.primary
    val dragScale by animateFloatAsState(
        targetValue = if (isDragging) 1.04f else 1f,
        animationSpec = spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMedium),
        label = "dockScale"
    )

    val containerModifier = modifier
        .graphicsLayer {
            translationX = if (isDragging) dragOffsetX.coerceIn(-240f, 240f) else 0f
            translationY = if (isDragging) dragOffsetY.coerceIn(-200f, 200f) else 0f
            scaleX = dragScale
            scaleY = dragScale
        }
        .pointerInput(dockEdge) {
            detectDragGesturesAfterLongPress(
                onDragStart = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    onDragStart()
                },
                onDrag = { change, dragAmount ->
                    change.consume()
                    onDragDelta(dragAmount.x, dragAmount.y)
                },
                onDragEnd = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    onDragEnd()
                },
                onDragCancel = {
                    onDragEnd()
                }
            )
        }
        .qwstursGlassSurface(
            shape = RoundedCornerShape(24.dp),
            elevated = true,
            accentTint = if (isDragging) primary else ambient
        )
        .then(
            if (isDragging) {
                Modifier.border(1.5.dp, primary.copy(alpha = 0.72f), RoundedCornerShape(24.dp))
            } else {
                Modifier
            }
        )
        .testTag("landscape_nav_dock")

    if (isVertical) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
            modifier = containerModifier
                .width(70.dp)
                .verticalScroll(rememberScrollState())
                .padding(vertical = 8.dp, horizontal = 5.dp)
        ) {
            Box(
                modifier = Modifier
                    .width(22.dp)
                    .height(3.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = if (isDragging) 0.7f else 0.28f))
            )
            Spacer(modifier = Modifier.height(2.dp))
            MainTab.entries.forEach { tab ->
                val selected = currentTab == tab
                val bg by animateColorAsState(
                    targetValue = if (selected) primary.copy(alpha = 0.22f) else Color.Transparent,
                    label = "dockItemBgV"
                )
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(bg)
                        .clickable { onSelectTab(tab) }
                        .padding(vertical = 7.dp, horizontal = 2.dp)
                        .testTag(tab.testTag)
                ) {
                    Icon(
                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                        contentDescription = stringResource(tab.labelRes),
                        tint = if (selected) primary else TextSecondary,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = stringResource(tab.labelRes),
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                        color = if (selected) primary else TextSecondary,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    } else {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = containerModifier.padding(horizontal = 10.dp, vertical = 6.dp)
        ) {
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height(20.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = if (isDragging) 0.7f else 0.28f))
            )
            MainTab.entries.forEach { tab ->
                val selected = currentTab == tab
                val bg by animateColorAsState(
                    targetValue = if (selected) primary.copy(alpha = 0.22f) else Color.Transparent,
                    label = "dockItemBgH"
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .background(bg)
                        .clickable { onSelectTab(tab) }
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                        .testTag(tab.testTag)
                ) {
                    Icon(
                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                        contentDescription = stringResource(tab.labelRes),
                        tint = if (selected) primary else TextSecondary,
                        modifier = Modifier.size(19.dp)
                    )
                    Text(
                        text = stringResource(tab.labelRes),
                        style = MaterialTheme.typography.labelMedium,
                        color = if (selected) primary else TextSecondary,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }
    }
}
