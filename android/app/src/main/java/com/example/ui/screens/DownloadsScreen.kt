package com.example.ui.screens

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AirplanemodeActive
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.QwstursApp
import com.example.R
import com.example.data.model.DownloadTaskState
import com.example.data.model.StorageStats
import com.example.data.model.Track
import com.example.data.repository.TrackExportHelper
import com.example.playback.PlaybackUiState
import kotlinx.coroutines.launch
import com.example.ui.components.PlayingBarsIndicator
import com.example.ui.components.TrackCoverImage
import com.example.ui.components.formatBytes
import com.example.ui.components.formatDuration
import com.example.ui.theme.ErrorRed
import com.example.ui.theme.GraphiteSurface
import com.example.ui.theme.GraphiteSurfaceElevated
import com.example.ui.theme.GraphiteSurfaceHighest
import com.example.ui.theme.HairlineWhite
import com.example.ui.theme.MonoTimeStyle
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.TealAccent
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

@Composable
fun DownloadsScreen(
    downloadedTracks: List<Track>,
    storageStats: StorageStats,
    offlineModeOnly: Boolean,
    playback: PlaybackUiState,
    downloads: Map<String, DownloadTaskState>,
    bottomContentPadding: PaddingValues,
    onToggleOfflineMode: (Boolean) -> Unit,
    onPlayTracks: (List<Track>, Int) -> Unit,
    onPlayShuffled: (List<Track>) -> Unit,
    onDeleteTrackDownload: (Track) -> Unit,
    onClearNonAudioCache: () -> Unit,
    onClearAllDownloads: () -> Unit,
    onMoreTrack: (Track) -> Unit,
    exportFolderLabel: String = "",
    onExportTrack: ((Track) -> Unit)? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val appSettings by remember(context) {
        (context.applicationContext as? QwstursApp)?.repository?.settings
    }?.collectAsStateWithLifecycle(initialValue = null) ?: remember { mutableStateOf(null) }
    val resolvedExportLabel = exportFolderLabel.ifBlank {
        appSettings?.exportFolderLabel.orEmpty()
    }.ifBlank { TrackExportHelper.DEFAULT_PUBLIC_FOLDER_LABEL }

    var filterQuery by remember { mutableStateOf("") }
    var showDeleteAllDialog by remember { mutableStateOf(false) }
    var exportingTrackIds by remember { mutableStateOf<Set<String>>(emptySet()) }

    val triggerExport: (Track) -> Unit = { targetTrack ->
        if (onExportTrack != null) {
            onExportTrack(targetTrack)
        } else if (targetTrack.id !in exportingTrackIds) {
            exportingTrackIds = exportingTrackIds + targetTrack.id
            Toast.makeText(context, "Сохраняем MP3 и обложку «${targetTrack.title}»…", Toast.LENGTH_SHORT).show()
            scope.launch {
                val res = TrackExportHelper.exportTrack(context, targetTrack)
                exportingTrackIds = exportingTrackIds - targetTrack.id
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

    val filteredTracks = remember(downloadedTracks, filterQuery) {
        if (filterQuery.isBlank()) downloadedTracks
        else downloadedTracks.filter {
            it.title.contains(filterQuery, ignoreCase = true) ||
                it.artist.contains(filterQuery, ignoreCase = true)
        }
    }

    LazyColumn(
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = 12.dp,
            bottom = bottomContentPadding.calculateBottomPadding() + 24.dp
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item(key = "downloads_header") {
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "Офлайн и хранилище",
                    style = MaterialTheme.typography.headlineMedium,
                    color = TextPrimary
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "Скачанные треки работают полностью без интернета",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
            }
        }

        // 1. Full Offline Mode Switch Card
        item(key = "offline_mode_toggle") {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(
                        if (offlineModeOnly) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                        else GraphiteSurface
                    )
                    .border(
                        1.dp,
                        if (offlineModeOnly) MaterialTheme.colorScheme.primary else HairlineWhite,
                        RoundedCornerShape(18.dp)
                    )
                    .padding(horizontal = 16.dp, vertical = 14.dp)
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(
                            if (offlineModeOnly) MaterialTheme.colorScheme.primary
                            else GraphiteSurfaceElevated
                        )
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AirplanemodeActive,
                        contentDescription = null,
                        tint = if (offlineModeOnly) MaterialTheme.colorScheme.onPrimary else TextSecondary,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Полный офлайн-режим",
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary
                    )
                    Text(
                        text = if (offlineModeOnly) {
                            "Сеть отключена — играют только локальные файлы и кэш"
                        } else {
                            "Воспроизводить только скачанную музыку без трафика"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Switch(
                    checked = offlineModeOnly,
                    onCheckedChange = onToggleOfflineMode,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                        checkedTrackColor = MaterialTheme.colorScheme.primary
                    ),
                    modifier = Modifier.testTag("offline_only_switch")
                )
            }
        }

        // 2. Disk Space Breakdown & Cache Management Card
        item(key = "storage_breakdown") {
            StorageBreakdownCard(
                stats = storageStats,
                onClearNonAudioCache = onClearNonAudioCache,
                onRequestClearAll = { showDeleteAllDialog = true }
            )
        }

        // 3. Offline Playback Actions & Search Filter
        if (downloadedTracks.isNotEmpty()) {
            item(key = "downloads_actions") {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Button(
                        onClick = { onPlayTracks(downloadedTracks, 0) },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("downloads_play_all")
                    ) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Слушать всё (${downloadedTracks.size})")
                    }
                    OutlinedButton(
                        onClick = { onPlayShuffled(downloadedTracks) },
                        shape = RoundedCornerShape(14.dp),
                        border = androidx.compose.foundation.BorderStroke(1.dp, HairlineWhite),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("downloads_shuffle")
                    ) {
                        Icon(Icons.Rounded.Shuffle, contentDescription = stringResource(R.string.cd_shuffle))
                    }
                }
            }

            if (downloadedTracks.size > 3) {
                item(key = "downloads_search") {
                    OutlinedTextField(
                        value = filterQuery,
                        onValueChange = { filterQuery = it },
                        placeholder = { Text("Поиск среди скачанных…", color = TextMuted) },
                        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = TextSecondary) },
                        trailingIcon = {
                            if (filterQuery.isNotEmpty()) {
                                IconButton(onClick = { filterQuery = "" }) {
                                    Icon(Icons.Rounded.Close, contentDescription = "Очистить", tint = TextSecondary)
                                }
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = GraphiteSurfaceElevated,
                            unfocusedContainerColor = GraphiteSurface,
                            focusedBorderColor = MaterialTheme.colorScheme.primary,
                            unfocusedBorderColor = HairlineWhite
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("downloads_filter_input")
                    )
                }
            }

            item(key = "downloads_list_title") {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp)
                ) {
                    Text(
                        text = "Скачанные треки (${filteredTracks.size})",
                        style = MaterialTheme.typography.titleMedium,
                        color = TextSecondary
                    )
                    Text(
                        text = "Экспорт: $resolvedExportLabel",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(start = 8.dp)
                    )
                }
            }

            itemsIndexed(filteredTracks, key = { _, t -> "dl_${t.id}" }) { _, track ->
                val originalIndex = downloadedTracks.indexOfFirst { it.id == track.id }.coerceAtLeast(0)
                DownloadedTrackRow(
                    track = track,
                    isCurrentTrack = playback.currentTrack?.id == track.id,
                    isPlaying = playback.isPlaying,
                    isExporting = track.id in exportingTrackIds,
                    onClick = { onPlayTracks(downloadedTracks, originalIndex) },
                    onExportClick = { triggerExport(track) },
                    onDeleteClick = { onDeleteTrackDownload(track) },
                    onMoreClick = { onMoreTrack(track) }
                )
            }
        } else {
            item(key = "downloads_empty") {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .background(GraphiteSurface)
                        .border(1.dp, HairlineWhite, RoundedCornerShape(20.dp))
                        .padding(28.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DownloadDone,
                        contentDescription = null,
                        tint = TextMuted,
                        modifier = Modifier.size(40.dp)
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = "На устройстве пока нет треков",
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Скачайте отдельные треки (⋮) или целый плейлист — они появятся здесь с размером файлов и будут играть без интернета.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
            }
        }
    }

    if (showDeleteAllDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteAllDialog = false },
            containerColor = GraphiteSurfaceElevated,
            title = { Text("Удалить весь кэш и треки?") },
            text = {
                Text(
                    "Будут удалены все скачанные аудиофайлы (${formatBytes(storageStats.audioBytes)}), кэш обложек и текстов. Списки плейлистов сохранятся.",
                    color = TextSecondary
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onClearAllDownloads()
                        showDeleteAllDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ErrorRed, contentColor = Color.Black),
                    modifier = Modifier.testTag("downloads_clear_all_confirm")
                ) {
                    Text("Удалить всё")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteAllDialog = false }) {
                    Text("Отмена")
                }
            }
        )
    }
}

@Composable
private fun StorageBreakdownCard(
    stats: StorageStats,
    onClearNonAudioCache: () -> Unit,
    onRequestClearAll: () -> Unit
) {
    val primary = MaterialTheme.colorScheme.primary
    val denom = (stats.totalAppBytes.coerceAtLeast(1L) + (stats.deviceFreeBytes / 20L).coerceAtLeast(100L * 1024 * 1024))
    val audioFraction = (stats.audioBytes.toFloat() / denom.toFloat()).coerceIn(if (stats.audioBytes > 0) 0.04f else 0f, 0.85f)
    val imageFraction = (stats.imageCacheBytes.toFloat() / denom.toFloat()).coerceIn(if (stats.imageCacheBytes > 0) 0.03f else 0f, 0.35f)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(GraphiteSurface)
            .border(1.dp, HairlineWhite, RoundedCornerShape(18.dp))
            .padding(16.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(
                imageVector = Icons.Rounded.Storage,
                contentDescription = null,
                tint = primary,
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "Занято на диске",
                style = MaterialTheme.typography.titleMedium,
                color = TextPrimary,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = formatBytes(stats.totalAppBytes),
                style = MonoTimeStyle,
                color = primary
            )
        }

        Spacer(modifier = Modifier.height(12.dp))

        // Segmented storage bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(GraphiteSurfaceHighest)
        ) {
            if (audioFraction > 0f) {
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(audioFraction)
                        .background(primary)
                )
            }
            if (imageFraction > 0f) {
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(imageFraction)
                        .background(TealAccent)
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        StorageMetricRow(dotColor = primary, label = "Аудиофайлы (${stats.downloadedTrackCount} треков)", value = formatBytes(stats.audioBytes))
        Spacer(modifier = Modifier.height(6.dp))
        StorageMetricRow(dotColor = TealAccent, label = "Кэш обложек", value = formatBytes(stats.imageCacheBytes))
        Spacer(modifier = Modifier.height(6.dp))
        StorageMetricRow(dotColor = SuccessGreen, label = "Тексты LRCLIB в SQLite", value = "${stats.lyricsCount} шт.")
        Spacer(modifier = Modifier.height(6.dp))
        StorageMetricRow(dotColor = TextMuted, label = "Свободно на телефоне", value = formatBytes(stats.deviceFreeBytes))

        Spacer(modifier = Modifier.height(14.dp))

        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            OutlinedButton(
                onClick = onClearNonAudioCache,
                shape = RoundedCornerShape(12.dp),
                border = androidx.compose.foundation.BorderStroke(1.dp, HairlineWhite),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                modifier = Modifier
                    .weight(1f)
                    .height(44.dp)
                    .testTag("downloads_clear_cache_only")
            ) {
                Icon(Icons.Rounded.CleaningServices, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Кэш обложек", style = MaterialTheme.typography.labelMedium, maxLines = 1)
            }
            OutlinedButton(
                onClick = onRequestClearAll,
                shape = RoundedCornerShape(12.dp),
                border = androidx.compose.foundation.BorderStroke(1.dp, HairlineWhite),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = ErrorRed),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                modifier = Modifier
                    .weight(1f)
                    .height(44.dp)
                    .testTag("downloads_clear_all_button")
            ) {
                Icon(Icons.Rounded.DeleteSweep, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Удалить всё", style = MaterialTheme.typography.labelMedium, maxLines = 1)
            }
        }
    }
}

@Composable
private fun StorageMetricRow(dotColor: Color, label: String, value: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth()
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(dotColor)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = TextSecondary,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = value,
            style = MonoTimeStyle,
            color = TextPrimary
        )
    }
}

@Composable
private fun DownloadedTrackRow(
    track: Track,
    isCurrentTrack: Boolean,
    isPlaying: Boolean,
    isExporting: Boolean,
    onClick: () -> Unit,
    onExportClick: () -> Unit,
    onDeleteClick: () -> Unit,
    onMoreClick: () -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(
                if (isCurrentTrack) MaterialTheme.colorScheme.primary.copy(alpha = 0.10f)
                else GraphiteSurface
            )
            .border(1.dp, HairlineWhite, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp)
            .testTag("downloaded_row_${track.id}")
    ) {
        Box(contentAlignment = Alignment.Center) {
            TrackCoverImage(
                coverUrl = track.coverUrl,
                contentDescription = track.title,
                modifier = Modifier.size(48.dp),
                cornerRadius = 10.dp
            )
            if (isCurrentTrack) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color.Black.copy(alpha = 0.48f))
                ) {
                    PlayingBarsIndicator(isAnimating = isPlaying)
                }
            }
        }

        Spacer(modifier = Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = track.title,
                style = MaterialTheme.typography.titleMedium,
                color = if (isCurrentTrack) MaterialTheme.colorScheme.primary else TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = track.artist,
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            val meta = buildString {
                if (track.fileSizeBytes > 0L) append(formatBytes(track.fileSizeBytes))
                if (track.durationMs > 0L) {
                    if (isNotEmpty()) append(" · ")
                    append(formatDuration(track.durationMs))
                }
            }
            if (meta.isNotBlank()) {
                Text(
                    text = meta,
                    style = MonoTimeStyle,
                    color = SuccessGreen
                )
            }
        }

        IconButton(
            onClick = onExportClick,
            enabled = !isExporting,
            modifier = Modifier
                .size(42.dp)
                .testTag("downloaded_export_${track.id}")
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
                    contentDescription = "Экспорт MP3 и обложки в папку",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
            }
        }

        IconButton(
            onClick = onDeleteClick,
            modifier = Modifier
                .size(42.dp)
                .testTag("downloaded_delete_${track.id}")
        ) {
            Icon(
                imageVector = Icons.Rounded.DeleteOutline,
                contentDescription = "Удалить с устройства",
                tint = ErrorRed.copy(alpha = 0.85f),
                modifier = Modifier.size(20.dp)
            )
        }
    }
}
