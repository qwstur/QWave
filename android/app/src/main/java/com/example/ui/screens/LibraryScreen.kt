package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.model.DownloadTaskState
import com.example.data.model.Playlist
import com.example.data.model.SyncProgress
import com.example.data.model.Track
import com.example.data.model.UserSession
import com.example.data.repository.MusicRepository
import com.example.playback.PlaybackUiState
import com.example.ui.components.PlaylistArtworkThumb
import com.example.ui.components.TrackRowItem
import com.example.ui.components.playlistIconForKey
import com.example.ui.theme.CuratedAccentSwatches
import com.example.ui.theme.ErrorRed
import com.example.ui.theme.GraphiteSurface
import com.example.ui.theme.GraphiteSurfaceElevated
import com.example.ui.theme.HairlineWhite
import com.example.ui.theme.LikedCoral
import com.example.ui.theme.LocalAmbientColor
import com.example.ui.theme.MonoTimeStyle
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.qwstursGlassSurface

private val PlaylistIconKeys = listOf(
    "library" to "Ноты",
    "heart" to "Сердце",
    "bolt" to "Энергия",
    "sparkles" to "Магия",
    "headphones" to "Фокус",
    "night" to "Ночь",
    "star" to "Избр.",
    "note" to "Трек"
)

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    session: UserSession,
    isOnline: Boolean,
    syncProgress: SyncProgress,
    playlists: List<Playlist>,
    playlistCollages: Map<String, List<String>> = emptyMap(),
    likedTracks: List<Track>,
    recentTracks: List<Track>,
    selectedPlaylist: Playlist?,
    selectedPlaylistTracks: List<Track>,
    playback: PlaybackUiState,
    downloads: Map<String, DownloadTaskState>,
    bottomContentPadding: PaddingValues,
    onOpenPlaylist: (String?) -> Unit,
    onCreatePlaylist: (String) -> Unit,
    onDeletePlaylist: (String) -> Unit,
    onSyncYandex: () -> Unit,
    onConnectYandex: () -> Unit,
    onOpenServicesImport: () -> Unit,
    onOpenSearch: () -> Unit,
    onPlayTracks: (List<Track>, Int) -> Unit,
    onPlayShuffled: (List<Track>) -> Unit,
    onDownloadPlaylist: (List<Track>) -> Unit,
    onTransferTracksToPlaylist: (targetPlaylistId: String, tracks: List<Track>) -> Unit,
    onCreatePlaylistWithTracks: (title: String, tracks: List<Track>) -> Unit,
    onRemoveTracksFromPlaylist: (playlistId: String, trackIds: List<String>) -> Unit,
    onClonePlaylistToLocal: (sourcePlaylistId: String) -> Unit,
    onUpdatePlaylistAppearance: (
        playlistId: String,
        title: String,
        description: String,
        coverUrl: String?,
        customAccentHex: Long?,
        customGradientHex: Long?,
        customIconKey: String?
    ) -> Unit,
    onPickPlaylistCoverImage: (playlistId: String, uri: Uri, onSaved: (String) -> Unit) -> Unit,
    onStartWaveFromPlaylist: (String) -> Unit = {},
    onPlayPlaylistOrdered: (String) -> Unit = {},
    onDownloadPlaylistById: (String) -> Unit = {},
    onExportPlaylistJson: (playlistId: String, onReady: (title: String, json: String) -> Unit) -> Unit = { _, _ -> },
    onToggleLike: (Track) -> Unit,
    onMoreTrack: (Track) -> Unit
) {
    if (selectedPlaylist != null) {
        PlaylistDetailView(
            playlist = selectedPlaylist,
            collageCoverUrls = playlistCollages[selectedPlaylist.id].orEmpty(),
            tracks = selectedPlaylistTracks,
            allPlaylists = playlists,
            playback = playback,
            downloads = downloads,
            bottomContentPadding = bottomContentPadding,
            onBack = { onOpenPlaylist(null) },
            onPlayAll = { onPlayTracks(selectedPlaylistTracks, 0) },
            onShuffle = { onPlayShuffled(selectedPlaylistTracks) },
            onStartWave = { onStartWaveFromPlaylist(selectedPlaylist.id) },
            onDownloadAll = { onDownloadPlaylist(selectedPlaylistTracks) },
            onDownloadSelected = { selected -> onDownloadPlaylist(selected) },
            onTransferSelected = { targetId, orderedTracks ->
                onTransferTracksToPlaylist(targetId, orderedTracks)
            },
            onCreatePlaylistWithSelected = { name, orderedTracks ->
                onCreatePlaylistWithTracks(name, orderedTracks)
            },
            onRemoveSelected = { ids ->
                onRemoveTracksFromPlaylist(selectedPlaylist.id, ids)
            },
            onCloneToLocal = { onClonePlaylistToLocal(selectedPlaylist.id) },
            onUpdateAppearance = { title, desc, cover, accent, grad, icon ->
                onUpdatePlaylistAppearance(selectedPlaylist.id, title, desc, cover, accent, grad, icon)
            },
            onPickCoverImage = { uri, onSaved ->
                onPickPlaylistCoverImage(selectedPlaylist.id, uri, onSaved)
            },
            onExportJson = { onReady ->
                onExportPlaylistJson(selectedPlaylist.id, onReady)
            },
            onDeletePlaylist = {
                if (!selectedPlaylist.isLikedCollection && !selectedPlaylist.isYandex) {
                    onDeletePlaylist(selectedPlaylist.id)
                }
            },
            onTrackClick = { idx -> onPlayTracks(selectedPlaylistTracks, idx) },
            onToggleLike = onToggleLike,
            onMoreTrack = onMoreTrack
        )
        return
    }

    var showCreateDialog by remember { mutableStateOf(false) }
    var newPlaylistName by remember { mutableStateOf("") }
    var contextMenuPlaylist by remember { mutableStateOf<Playlist?>(null) }
    var customizingPlaylist by remember { mutableStateOf<Playlist?>(null) }
    val ambient = LocalAmbientColor.current
    val regularPlaylists = remember(playlists) { playlists.filterNot { it.isLikedCollection } }
    val likedPlaylistObj = remember(playlists) { playlists.firstOrNull { it.isLikedCollection } }

    LazyColumn(
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = 12.dp,
            bottom = bottomContentPadding.calculateBottomPadding() + 20.dp
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        // Header Row
        item(key = "header") {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.nav_library),
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = if (session.isYandexConnected) {
                            session.displayName ?: session.login ?: "Яндекс Музыка подключена"
                        } else {
                            "Локальная коллекция и импорт"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }

                if (session.isYandexConnected) {
                    IconButton(
                        onClick = onSyncYandex,
                        enabled = !syncProgress.isSyncing,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("sync_yandex_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Синхронизировать с Яндексом",
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }

                IconButton(
                    onClick = { showCreateDialog = true },
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("create_playlist_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = stringResource(R.string.create_playlist),
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }

        // Offline notice
        if (!isOnline) {
            item(key = "offline_banner") {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .qwstursGlassSurface(RoundedCornerShape(14.dp))
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CloudOff,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = "Нет сети — доступны кэшированные плейлисты и скачанные треки",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
            }
        }

        // Live Yandex Sync Progress
        if (syncProgress.isSyncing) {
            item(key = "sync_progress") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .qwstursGlassSurface(RoundedCornerShape(16.dp), elevated = true)
                        .padding(14.dp)
                ) {
                    Text(
                        text = syncProgress.statusMessage.ifBlank { stringResource(R.string.auth_syncing) },
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    LinearProgressIndicator(
                        progress = { syncProgress.progress.coerceIn(0.05f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(RoundedCornerShape(2.dp)),
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = GraphiteSurfaceElevated
                    )
                }
            }
        }

        // Multi-Service Hub Banner (Spotify, SoundCloud, YouTube Music, Deezer, Yandex)
        item(key = "services_import_card") {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .qwstursGlassSurface(
                        shape = RoundedCornerShape(18.dp),
                        elevated = true,
                        accentTint = MaterialTheme.colorScheme.primary
                    )
                    .clickable(onClick = onOpenServicesImport)
                    .padding(horizontal = 14.dp, vertical = 12.dp)
                    .testTag("library_services_import")
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.18f))
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Hub,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp)
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Сервисы и импорт плейлистов",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Яндекс · SoundCloud · Spotify · YouTube · по порядку",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    text = "Открыть",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }

        // Subtle Connect Yandex banner for Guest Mode users
        if (!session.isYandexConnected) {
            item(key = "guest_connect_card") {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .qwstursGlassSurface(RoundedCornerShape(16.dp))
                        .clickable(onClick = onConnectYandex)
                        .padding(horizontal = 14.dp, vertical = 12.dp)
                        .testTag("library_connect_yandex")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CloudDone,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Подключить Яндекс Музыку",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Синхронизировать «Мне нравится» и плейлисты по порядку",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                    }
                    Text(
                        text = "Войти",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }

        // Hero Concentric Card: «Мне нравится»
        item(key = "liked_hero") {
            val outerShape = RoundedCornerShape(22.dp)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .qwstursGlassSurface(shape = outerShape, elevated = true, accentTint = ambient)
                    .clickable { onOpenPlaylist(MusicRepository.LIKED_PLAYLIST_ID) }
                    .padding(14.dp)
                    .testTag("liked_tracks_card")
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (likedPlaylistObj != null && (likedPlaylistObj.customAccentHex != null || likedPlaylistObj.coverUrl?.startsWith("file://") == true)) {
                        PlaylistArtworkThumb(
                            playlist = likedPlaylistObj,
                            modifier = Modifier.size(64.dp),
                            cornerRadius = 14.dp,
                            iconSize = 30.dp
                        )
                    } else {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(64.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(LikedCoral.copy(alpha = 0.22f))
                                .border(1.dp, LikedCoral.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Favorite,
                                contentDescription = null,
                                tint = LikedCoral,
                                modifier = Modifier.size(30.dp)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.width(14.dp))

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = likedPlaylistObj?.title ?: stringResource(R.string.liked_tracks),
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "${likedTracks.size} треков · зажмите трек для выделения",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    if (likedTracks.isNotEmpty()) {
                        IconButton(
                            onClick = { onPlayShuffled(likedTracks) },
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary)
                                .testTag("liked_shuffle_play")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PlayArrow,
                                contentDescription = stringResource(R.string.cd_play),
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(26.dp)
                            )
                        }
                    }
                }
            }
        }

        // Section: Playlists
        item(key = "playlists_title") {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp)
            ) {
                Text(
                    text = stringResource(R.string.your_playlists),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = { showCreateDialog = true }) {
                    Text("Создать", color = MaterialTheme.colorScheme.primary)
                }
            }
        }

        if (regularPlaylists.isEmpty()) {
            item(key = "empty_playlists") {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .fillMaxWidth()
                        .qwstursGlassSurface(RoundedCornerShape(18.dp))
                        .padding(24.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.QueueMusic,
                        contentDescription = null,
                        tint = TextMuted,
                        modifier = Modifier.size(34.dp)
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = "Плейлистов пока нет",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Создайте свой плейлист или импортируйте из Spotify, SoundCloud и Яндекса.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = onOpenServicesImport,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.testTag("empty_library_open_import")
                        ) {
                            Text("Импорт")
                        }
                        OutlinedButton(
                            onClick = onOpenSearch,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.testTag("empty_library_open_search")
                        ) {
                            Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Поиск")
                        }
                    }
                }
            }
        } else {
            itemsIndexed(regularPlaylists, key = { _, p -> p.id }) { _, playlist ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .qwstursGlassSurface(RoundedCornerShape(16.dp))
                        .combinedClickable(
                            onClick = { onOpenPlaylist(playlist.id) },
                            onLongClick = { contextMenuPlaylist = playlist }
                        )
                        .padding(start = 10.dp, top = 10.dp, bottom = 10.dp, end = 4.dp)
                        .testTag("playlist_card_${playlist.id}")
                ) {
                    PlaylistArtworkThumb(
                        playlist = playlist,
                        collageCoverUrls = playlistCollages[playlist.id].orEmpty(),
                        modifier = Modifier.size(54.dp),
                        cornerRadius = 11.dp,
                        iconSize = 24.dp
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = playlist.title,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        val origin = serviceOriginLabel(playlist)
                        Text(
                            text = "$origin · ${playlist.trackCount} треков",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(
                        onClick = { contextMenuPlaylist = playlist },
                        modifier = Modifier.size(40.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.MoreVert,
                            contentDescription = "Действия с плейлистом",
                            tint = TextSecondary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }

        // Section: Recent cached tracks
        if (recentTracks.isNotEmpty()) {
            item(key = "recent_header") {
                Text(
                    text = "Недавние в кэше",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.padding(top = 8.dp)
                )
            }
            itemsIndexed(recentTracks.take(12), key = { _, t -> "recent_${t.id}" }) { index, track ->
                TrackRowItem(
                    track = track,
                    isCurrentTrack = playback.currentTrack?.id == track.id,
                    isPlaying = playback.isPlaying,
                    downloadState = downloads[track.id],
                    unavailableInfo = playback.unavailableTracks[track.id],
                    onClick = { onPlayTracks(recentTracks, index) },
                    onLikeClick = { onToggleLike(track) },
                    onMoreClick = { onMoreTrack(track) }
                )
            }
        }
    }

    if (showCreateDialog) {
        AlertDialog(
            onDismissRequest = { showCreateDialog = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            title = { Text("Новый плейлист", style = MaterialTheme.typography.titleLarge) },
            text = {
                OutlinedTextField(
                    value = newPlaylistName,
                    onValueChange = { newPlaylistName = it },
                    placeholder = { Text("Например: Ночной драйв") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("create_playlist_name_input")
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onCreatePlaylist(newPlaylistName)
                        newPlaylistName = ""
                        showCreateDialog = false
                    },
                    enabled = newPlaylistName.isNotBlank(),
                    modifier = Modifier.testTag("create_playlist_confirm")
                ) {
                    Text("Создать")
                }
            },
            dismissButton = {
                TextButton(onClick = { showCreateDialog = false }) {
                    Text("Отмена")
                }
            }
        )
    }

    contextMenuPlaylist?.let { targetPl ->
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { contextMenuPlaylist = null },
            sheetState = sheetState,
            containerColor = GraphiteSurface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                Text(
                    text = targetPl.title,
                    style = MaterialTheme.typography.titleLarge,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${serviceOriginLabel(targetPl)} · ${targetPl.trackCount} треков",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
                Spacer(modifier = Modifier.height(12.dp))

                PlaylistContextMenuItem(Icons.Rounded.PlayArrow, "Слушать по порядку") {
                    contextMenuPlaylist = null
                    onPlayPlaylistOrdered(targetPl.id)
                }
                PlaylistContextMenuItem(Icons.Rounded.AutoAwesome, "Моя волна по плейлисту") {
                    contextMenuPlaylist = null
                    onStartWaveFromPlaylist(targetPl.id)
                }
                PlaylistContextMenuItem(Icons.Rounded.Download, "Скачать весь плейлист") {
                    contextMenuPlaylist = null
                    onDownloadPlaylistById(targetPl.id)
                }
                PlaylistContextMenuItem(Icons.Rounded.Palette, "Оформление и обложка") {
                    contextMenuPlaylist = null
                    customizingPlaylist = targetPl
                }
                PlaylistContextMenuItem(Icons.Rounded.ContentCopy, "Копировать по порядку") {
                    contextMenuPlaylist = null
                    onClonePlaylistToLocal(targetPl.id)
                }
                if (!targetPl.isLikedCollection && !targetPl.isYandex) {
                    PlaylistContextMenuItem(Icons.Rounded.DeleteOutline, "Удалить плейлист", isDanger = true) {
                        contextMenuPlaylist = null
                        onDeletePlaylist(targetPl.id)
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
            }
        }
    }

    customizingPlaylist?.let { targetPl ->
        PlaylistCustomizationSheet(
            playlist = targetPl,
            onDismiss = { customizingPlaylist = null },
            onPickCoverImage = { uri, onSaved -> onPickPlaylistCoverImage(targetPl.id, uri, onSaved) },
            onSave = { title, desc, cover, accent, grad, icon ->
                onUpdatePlaylistAppearance(targetPl.id, title, desc, cover, accent, grad, icon)
                customizingPlaylist = null
            }
        )
    }
}

@Composable
private fun PlaylistContextMenuItem(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    isDanger: Boolean = false,
    onClick: () -> Unit
) {
    val tint = if (isDanger) ErrorRed else TextPrimary
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 13.dp)
    ) {
        Icon(icon, contentDescription = null, tint = if (isDanger) ErrorRed else TextSecondary, modifier = Modifier.size(21.dp))
        Spacer(modifier = Modifier.width(14.dp))
        Text(text = label, style = MaterialTheme.typography.titleSmall, color = tint)
    }
}

private fun serviceOriginLabel(playlist: Playlist): String = when {
    playlist.isYandex -> "Яндекс Музыка"
    playlist.sourceService == "SPOTIFY" -> "Spotify"
    playlist.sourceService == "SOUNDCLOUD" -> "SoundCloud"
    playlist.sourceService == "YOUTUBE" -> "YouTube Music"
    playlist.sourceService == "DEEZER" -> "Deezer"
    playlist.sourceService == "YANDEX" -> "Яндекс (копия)"
    else -> "Локальный"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlaylistDetailView(
    playlist: Playlist,
    collageCoverUrls: List<String> = emptyList(),
    tracks: List<Track>,
    allPlaylists: List<Playlist>,
    playback: PlaybackUiState,
    downloads: Map<String, DownloadTaskState>,
    bottomContentPadding: PaddingValues,
    onBack: () -> Unit,
    onPlayAll: () -> Unit,
    onShuffle: () -> Unit,
    onStartWave: () -> Unit = {},
    onDownloadAll: () -> Unit,
    onDownloadSelected: (List<Track>) -> Unit,
    onTransferSelected: (targetPlaylistId: String, orderedTracks: List<Track>) -> Unit,
    onCreatePlaylistWithSelected: (title: String, orderedTracks: List<Track>) -> Unit,
    onRemoveSelected: (List<String>) -> Unit,
    onCloneToLocal: () -> Unit,
    onUpdateAppearance: (
        title: String,
        description: String,
        coverUrl: String?,
        customAccentHex: Long?,
        customGradientHex: Long?,
        customIconKey: String?
    ) -> Unit,
    onPickCoverImage: (Uri, (String) -> Unit) -> Unit,
    onExportJson: ((title: String, json: String) -> Unit) -> Unit = {},
    onDeletePlaylist: () -> Unit,
    onTrackClick: (Int) -> Unit,
    onToggleLike: (Track) -> Unit,
    onMoreTrack: (Track) -> Unit
) {
    // Ordered list of selected track IDs preserving exact user selection order (or playlist order on Select All)
    val selectedTrackIds = remember(playlist.id) { mutableStateListOf<String>() }
    val isSelectionMode = selectedTrackIds.isNotEmpty()
    var showDestinationPicker by remember { mutableStateOf(false) }
    var showCustomizeSheet by remember { mutableStateOf(false) }
    var showShareDialog by remember { mutableStateOf(false) }
    var pendingExportJson by remember { mutableStateOf<String?>(null) }
    val shareContext = androidx.compose.ui.platform.LocalContext.current
    val exportFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        val json = pendingExportJson
        pendingExportJson = null
        if (uri != null && json != null) {
            runCatching {
                shareContext.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(json.toByteArray(Charsets.UTF_8))
                }
            }
        }
    }
    var filterQuery by remember(playlist.id) { mutableStateOf("") }

    BackHandler {
        if (isSelectionMode) {
            selectedTrackIds.clear()
        } else {
            onBack()
        }
    }

    val filteredTracks = remember(tracks, filterQuery) {
        if (filterQuery.isBlank()) tracks
        else tracks.filter {
            it.title.contains(filterQuery, ignoreCase = true) ||
                it.artist.contains(filterQuery, ignoreCase = true)
        }
    }

    fun toggleSelect(trackId: String) {
        if (trackId in selectedTrackIds) {
            selectedTrackIds.remove(trackId)
        } else {
            selectedTrackIds.add(trackId)
        }
    }

    // Resolve selected Track objects in exact playlist order 1 -> 2 -> 3
    val orderedSelectedTracks = remember(tracks, selectedTrackIds.toList()) {
        val selectedSet = selectedTrackIds.toSet()
        tracks.filter { it.id in selectedSet }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // Animated Contextual Multi-Select Top Action Bar (appears when long-pressing any track)
        AnimatedVisibility(
            visible = isSelectionMode,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 8.dp)
                    .qwstursGlassSurface(
                        shape = RoundedCornerShape(18.dp),
                        elevated = true,
                        accentTint = MaterialTheme.colorScheme.primary
                    )
                    .padding(horizontal = 10.dp, vertical = 8.dp)
                    .testTag("multi_select_action_bar")
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    IconButton(
                        onClick = { selectedTrackIds.clear() },
                        modifier = Modifier.size(40.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Отменить выделение",
                            tint = TextPrimary
                        )
                    }
                    Text(
                        text = "Выбрано: ${selectedTrackIds.size}",
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = {
                            if (selectedTrackIds.size == filteredTracks.size) {
                                selectedTrackIds.clear()
                            } else {
                                selectedTrackIds.clear()
                                selectedTrackIds.addAll(filteredTracks.map { it.id })
                            }
                        },
                        modifier = Modifier
                            .size(40.dp)
                            .testTag("multi_select_all")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SelectAll,
                            contentDescription = "Выбрать все",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Button(
                        onClick = { showDestinationPicker = true },
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(42.dp)
                            .testTag("multi_select_move_to_playlist")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.PlaylistAdd,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("В плейлист", maxLines = 1)
                    }

                    OutlinedButton(
                        onClick = {
                            onDownloadSelected(orderedSelectedTracks)
                            selectedTrackIds.clear()
                        },
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, HairlineWhite),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                        modifier = Modifier
                            .height(42.dp)
                            .testTag("multi_select_download")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Download,
                            contentDescription = "Скачать выбранные",
                            modifier = Modifier.size(18.dp)
                        )
                    }

                    OutlinedButton(
                        onClick = {
                            onRemoveSelected(selectedTrackIds.toList())
                            selectedTrackIds.clear()
                        },
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, ErrorRed.copy(alpha = 0.45f)),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                        modifier = Modifier
                            .height(42.dp)
                            .testTag("multi_select_remove")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = "Убрать из плейлиста",
                            tint = ErrorRed,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }

        LazyColumn(
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = 8.dp,
                bottom = bottomContentPadding.calculateBottomPadding() + 20.dp
            ),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            if (!isSelectionMode) {
                item(key = "detail_top_bar") {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        IconButton(
                            onClick = onBack,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("playlist_detail_back")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = stringResource(R.string.cd_back)
                            )
                        }
                        Spacer(modifier = Modifier.weight(1f))

                        // Customize Playlist Appearance Studio button
                        OutlinedButton(
                            onClick = { showCustomizeSheet = true },
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, HairlineWhite),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            modifier = Modifier
                                .height(38.dp)
                                .testTag("playlist_customize_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Palette,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Оформить", style = MaterialTheme.typography.labelMedium)
                        }

                        if (!playlist.isLikedCollection && !playlist.isYandex) {
                            Spacer(modifier = Modifier.width(4.dp))
                            IconButton(
                                onClick = onDeletePlaylist,
                                modifier = Modifier
                                    .size(44.dp)
                                    .testTag("playlist_delete_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteOutline,
                                    contentDescription = "Удалить плейлист",
                                    tint = TextSecondary
                                )
                            }
                        }
                    }
                }
            }

            item(key = "detail_hero") {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp)
                ) {
                    PlaylistArtworkThumb(
                        playlist = playlist.copy(
                            coverUrl = playlist.coverUrl ?: tracks.firstOrNull()?.coverUrl
                        ),
                        collageCoverUrls = collageCoverUrls,
                        modifier = Modifier.size(148.dp),
                        cornerRadius = 24.dp,
                        iconSize = 62.dp
                    )

                    Spacer(modifier = Modifier.height(14.dp))

                    Text(
                        text = playlist.title,
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    if (playlist.description.isNotBlank()) {
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = playlist.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "${serviceOriginLabel(playlist)} · ${tracks.size} треков · зажмите трек для выделения",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted
                    )

                    Spacer(modifier = Modifier.height(16.dp))

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Button(
                            onClick = onPlayAll,
                            enabled = tracks.isNotEmpty(),
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("playlist_play_all")
                        ) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(20.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Слушать")
                        }

                        OutlinedButton(
                            onClick = onShuffle,
                            enabled = tracks.isNotEmpty(),
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, HairlineWhite),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("playlist_shuffle")
                        ) {
                            Icon(Icons.Rounded.Shuffle, contentDescription = stringResource(R.string.cd_shuffle))
                        }

                        OutlinedButton(
                            onClick = onStartWave,
                            enabled = tracks.isNotEmpty(),
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, HairlineWhite),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("playlist_wave")
                        ) {
                            Icon(Icons.Rounded.AutoAwesome, contentDescription = "Моя волна по плейлисту")
                        }

                        OutlinedButton(
                            onClick = onDownloadAll,
                            enabled = tracks.isNotEmpty(),
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, HairlineWhite),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("playlist_download_all")
                        ) {
                            Icon(Icons.Rounded.Download, contentDescription = "Скачать плейлист")
                        }

                        OutlinedButton(
                            onClick = { showShareDialog = true },
                            enabled = tracks.isNotEmpty(),
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, HairlineWhite),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("playlist_share")
                        ) {
                            Text("Поделиться")
                        }
                    }

                    // One-tap clone Yandex playlist to customizable local copy preserving exact 1 -> 2 -> 3 order
                    if (playlist.isYandex || playlist.isLikedCollection) {
                        Spacer(modifier = Modifier.height(10.dp))
                        OutlinedButton(
                            onClick = onCloneToLocal,
                            enabled = tracks.isNotEmpty(),
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(44.dp)
                                .testTag("playlist_clone_to_local")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ContentCopy,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Перенести весь плейлист к себе (по порядку)",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }

            if (tracks.size > 4) {
                item(key = "detail_filter") {
                    OutlinedTextField(
                        value = filterQuery,
                        onValueChange = { filterQuery = it },
                        placeholder = { Text("Фильтр в плейлисте…", color = TextMuted) },
                        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = TextMuted) },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            if (filteredTracks.isEmpty()) {
                item(key = "detail_empty") {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 36.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.LibraryMusic,
                            contentDescription = null,
                            tint = TextMuted,
                            modifier = Modifier.size(40.dp)
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = if (tracks.isEmpty()) "В этом плейлисте пока пусто" else "Ничего не найдено по фильтру",
                            style = MaterialTheme.typography.titleMedium,
                            color = TextSecondary
                        )
                    }
                }
            } else {
                itemsIndexed(filteredTracks, key = { idx, t -> "pl_${playlist.id}_${idx}_${t.id}" }) { _, track ->
                    val originalIndex = tracks.indexOfFirst { it.id == track.id }.coerceAtLeast(0)
                    val isSelected = track.id in selectedTrackIds
                    TrackRowItem(
                        track = track,
                        isCurrentTrack = playback.currentTrack?.id == track.id,
                        isPlaying = playback.isPlaying,
                        downloadState = downloads[track.id],
                        unavailableInfo = playback.unavailableTracks[track.id],
                        selectionMode = isSelectionMode,
                        isSelected = isSelected,
                        onClick = {
                            if (isSelectionMode) toggleSelect(track.id)
                            else onTrackClick(originalIndex)
                        },
                        onLongClick = { toggleSelect(track.id) },
                        onLikeClick = { onToggleLike(track) },
                        onMoreClick = { onMoreTrack(track) }
                    )
                }
            }
        }
    }

    // Destination Picker Sheet for moving/copying selected tracks to Yandex OR Custom Local playlists
    if (showDestinationPicker && orderedSelectedTracks.isNotEmpty()) {
        DestinationPlaylistSheet(
            selectedCount = orderedSelectedTracks.size,
            currentPlaylistId = playlist.id,
            allPlaylists = allPlaylists,
            onDismiss = { showDestinationPicker = false },
            onSelectPlaylist = { targetId ->
                onTransferSelected(targetId, orderedSelectedTracks)
                showDestinationPicker = false
                selectedTrackIds.clear()
            },
            onCreateNewWithTracks = { title ->
                onCreatePlaylistWithSelected(title, orderedSelectedTracks)
                showDestinationPicker = false
                selectedTrackIds.clear()
            }
        )
    }

    // Playlist Customization Studio Bottom Sheet
    if (showCustomizeSheet) {
        PlaylistCustomizationSheet(
            playlist = playlist,
            onDismiss = { showCustomizeSheet = false },
            onPickCoverImage = onPickCoverImage,
            onSave = { title, desc, cover, accent, grad, icon ->
                onUpdateAppearance(title, desc, cover, accent, grad, icon)
                showCustomizeSheet = false
            }
        )
    }

    if (showShareDialog) {
        val yandexLink = remember(playlist.yandexOwnerUid, playlist.yandexKind) {
            val uid = playlist.yandexOwnerUid
            val kind = playlist.yandexKind
            if (!uid.isNullOrBlank() && kind != null) {
                "https://music.yandex.ru/users/$uid/playlists/$kind"
            } else null
        }
        AlertDialog(
            onDismissRequest = { showShareDialog = false },
            containerColor = GraphiteSurfaceElevated,
            title = { Text("Поделиться плейлистом") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Выберите способ: ссылка на сервис или файл (.qwsturs.json), который можно импортировать на другом устройстве.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                    if (yandexLink != null) {
                        Button(
                            onClick = {
                                showShareDialog = false
                                val sendIntent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(android.content.Intent.EXTRA_TEXT, yandexLink)
                                }
                                shareContext.startActivity(
                                    android.content.Intent.createChooser(sendIntent, "Поделиться ссылкой")
                                )
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Ссылка Яндекс Музыки")
                        }
                    }
                    Button(
                        onClick = {
                            showShareDialog = false
                            onExportJson { title, json ->
                                pendingExportJson = json
                                val safeName = title.replace(Regex("[^A-Za-zА-Яа-я0-9_-]+"), "_")
                                exportFileLauncher.launch("$safeName.qwsturs.json")
                            }
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Сохранить файл (.qwsturs.json)")
                    }
                    OutlinedButton(
                        onClick = {
                            showShareDialog = false
                            val lines = tracks.mapIndexed { idx, t -> "${idx + 1}. ${t.artist} — ${t.title}" }.joinToString("\n")
                            val shareText = "${playlist.title}\n\n$lines"
                            val sendIntent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(android.content.Intent.EXTRA_TEXT, shareText)
                            }
                            shareContext.startActivity(
                                android.content.Intent.createChooser(sendIntent, "Список треков")
                            )
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Отправить список треков")
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showShareDialog = false }) {
                    Text("Закрыть")
                }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DestinationPlaylistSheet(
    selectedCount: Int,
    currentPlaylistId: String,
    allPlaylists: List<Playlist>,
    onDismiss: () -> Unit,
    onSelectPlaylist: (String) -> Unit,
    onCreateNewWithTracks: (String) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var showCreateInline by remember { mutableStateOf(false) }
    var newName by remember { mutableStateOf("") }

    val yandexPlaylists = remember(allPlaylists, currentPlaylistId) {
        allPlaylists.filter { it.isYandex && it.id != currentPlaylistId }
    }
    val localPlaylists = remember(allPlaylists, currentPlaylistId) {
        allPlaylists.filter { !it.isYandex && it.id != currentPlaylistId }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 18.dp)
                .padding(bottom = 24.dp)
        ) {
            Text(
                text = "Перенести треки ($selectedCount)",
                style = MaterialTheme.typography.titleLarge,
                color = TextPrimary
            )
            Text(
                text = "Порядок 1 → 2 → 3 сохранится точно таким же",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )

            if (showCreateInline) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    OutlinedTextField(
                        value = newName,
                        onValueChange = { newName = it },
                        placeholder = { Text("Название плейлиста") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = {
                            if (newName.isNotBlank()) onCreateNewWithTracks(newName)
                        },
                        enabled = newName.isNotBlank()
                    ) {
                        Text("ОК")
                    }
                }
            } else {
                OutlinedButton(
                    onClick = { showCreateInline = true },
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(46.dp)
                        .testTag("transfer_create_new_playlist")
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Создать новый плейлист", color = MaterialTheme.colorScheme.primary)
                }
            }

            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(320.dp)
            ) {
                if (yandexPlaylists.isNotEmpty()) {
                    item(key = "header_ym") {
                        Text(
                            text = "Яндекс Музыка",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(top = 6.dp)
                        )
                    }
                    items(yandexPlaylists, key = { it.id }) { pl ->
                        DestinationPlaylistRow(playlist = pl, onClick = { onSelectPlaylist(pl.id) })
                    }
                }

                if (localPlaylists.isNotEmpty()) {
                    item(key = "header_local") {
                        Text(
                            text = "Свои и локальные плейлисты",
                            style = MaterialTheme.typography.labelLarge,
                            color = TextSecondary,
                            modifier = Modifier.padding(top = 6.dp)
                        )
                    }
                    items(localPlaylists, key = { it.id }) { pl ->
                        DestinationPlaylistRow(playlist = pl, onClick = { onSelectPlaylist(pl.id) })
                    }
                }
            }
        }
    }
}

@Composable
private fun DestinationPlaylistRow(playlist: Playlist, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .qwstursGlassSurface(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(10.dp)
    ) {
        PlaylistArtworkThumb(
            playlist = playlist,
            modifier = Modifier.size(44.dp),
            cornerRadius = 10.dp,
            iconSize = 20.dp
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = playlist.title,
                style = MaterialTheme.typography.titleSmall,
                color = TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "${serviceOriginLabel(playlist)} · ${playlist.trackCount} треков",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )
        }
        Icon(
            imageVector = Icons.Rounded.Add,
            contentDescription = "Добавить",
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(20.dp)
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlaylistCustomizationSheet(
    playlist: Playlist,
    onDismiss: () -> Unit,
    onPickCoverImage: (Uri, (String) -> Unit) -> Unit,
    onSave: (
        title: String,
        description: String,
        coverUrl: String?,
        customAccentHex: Long?,
        customGradientHex: Long?,
        customIconKey: String?
    ) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var title by remember(playlist.id) { mutableStateOf(playlist.title) }
    var description by remember(playlist.id) { mutableStateOf(playlist.description) }
    var coverUrl by remember(playlist.id) { mutableStateOf(playlist.coverUrl) }
    var accentHex by remember(playlist.id) { mutableStateOf(playlist.customAccentHex ?: CuratedAccentSwatches.first().second) }
    var iconKey by remember(playlist.id) { mutableStateOf(playlist.customIconKey) }

    // Zero-permission Android Photo Picker (compliant with Google Play policy)
    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            onPickCoverImage(uri) { savedUri ->
                coverUrl = savedUri
                iconKey = null
            }
        }
    }

    val previewPlaylist = remember(playlist, title, coverUrl, accentHex, iconKey) {
        playlist.copy(
            title = title,
            coverUrl = coverUrl,
            customAccentHex = accentHex,
            customGradientHex = 0xFF0E1118,
            customIconKey = iconKey
        )
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 26.dp)
        ) {
            Text(
                text = "Оформление плейлиста",
                style = MaterialTheme.typography.titleLarge,
                color = TextPrimary
            )

            // Live preview + Photo Picker button
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                PlaylistArtworkThumb(
                    playlist = previewPlaylist,
                    modifier = Modifier.size(82.dp),
                    cornerRadius = 18.dp,
                    iconSize = 36.dp
                )
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    OutlinedButton(
                        onClick = {
                            photoPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, HairlineWhite),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("playlist_pick_photo_button")
                    ) {
                        Icon(Icons.Rounded.Image, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Выбрать фото")
                    }
                    if (iconKey == null && coverUrl != null) {
                        TextButton(
                            onClick = {
                                coverUrl = null
                                iconKey = "sparkles"
                            },
                            contentPadding = PaddingValues(0.dp)
                        ) {
                            Text("Использовать градиент и иконку", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }

            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text("Название") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                value = description,
                onValueChange = { description = it },
                label = { Text("Описание") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            )

            Text(
                text = "Цвет обложки и градиента",
                style = MaterialTheme.typography.labelLarge,
                color = TextSecondary
            )

            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(CuratedAccentSwatches, key = { it.first }) { (_, hex) ->
                    val swatchColor = Color(hex.toInt() or (0xFF shl 24))
                    val selected = accentHex == hex
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(swatchColor)
                            .border(
                                width = if (selected) 2.5.dp else 1.dp,
                                color = if (selected) Color.White else HairlineWhite,
                                shape = CircleShape
                            )
                            .clickable {
                                accentHex = hex
                                if (iconKey == null) iconKey = "sparkles"
                            }
                    ) {
                        if (selected) {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = null,
                                tint = Color.Black,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }

            Text(
                text = "Иконка обложки",
                style = MaterialTheme.typography.labelLarge,
                color = TextSecondary
            )

            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(PlaylistIconKeys, key = { it.first }) { (key, label) ->
                    val selected = iconKey == key
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(
                                if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)
                                else GraphiteSurfaceElevated
                            )
                            .border(
                                width = 1.dp,
                                color = if (selected) MaterialTheme.colorScheme.primary else HairlineWhite,
                                shape = RoundedCornerShape(12.dp)
                            )
                            .clickable {
                                iconKey = key
                                coverUrl = null
                            }
                            .padding(horizontal = 10.dp, vertical = 8.dp)
                    ) {
                        Icon(
                            imageVector = playlistIconForKey(key),
                            contentDescription = label,
                            tint = if (selected) MaterialTheme.colorScheme.primary else TextSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (selected) TextPrimary else TextSecondary
                        )
                    }
                }
            }

            Button(
                onClick = {
                    onSave(
                        title,
                        description,
                        coverUrl,
                        accentHex,
                        0xFF0D1119,
                        iconKey
                    )
                },
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .testTag("playlist_customize_save")
            ) {
                Text("Сохранить оформление", fontWeight = FontWeight.SemiBold)
            }
        }
    }
}
