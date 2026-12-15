package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.model.DownloadTaskState
import com.example.data.model.Track
import com.example.playback.PlaybackUiState
import com.example.ui.components.ShimmerTrackSkeleton
import com.example.ui.components.TrackRowItem
import com.example.ui.theme.ErrorContainerDark
import com.example.ui.theme.ErrorRed
import com.example.ui.theme.GraphiteSurface
import com.example.ui.theme.GraphiteSurfaceElevated
import com.example.ui.theme.HairlineWhite
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextSecondary
import com.example.ui.viewmodel.SearchUiState

private val QUICK_SEARCH_CHIPS = listOf(
    "Скриптонит",
    "Daft Punk",
    "Земфира",
    "The Weeknd",
    "Кино",
    "Radiohead",
    "Miyagi",
    "Lo-Fi Beats"
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SearchScreen(
    searchState: SearchUiState,
    playback: PlaybackUiState,
    downloads: Map<String, DownloadTaskState>,
    bottomContentPadding: PaddingValues,
    onQueryChange: (String) -> Unit,
    onToggleLyricsShazam: (Boolean) -> Unit,
    onRetry: () -> Unit,
    onPlayTracks: (List<Track>, Int) -> Unit,
    onToggleLike: (Track) -> Unit,
    onMoreTrack: (Track) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
    ) {
        Spacer(modifier = Modifier.height(12.dp))

        Text(
            text = stringResource(R.string.nav_search),
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onBackground
        )

        Spacer(modifier = Modifier.height(12.dp))

        OutlinedTextField(
            value = searchState.query,
            onValueChange = onQueryChange,
            placeholder = {
                Text(
                    text = if (searchState.isLyricsShazamMode) {
                        "Введите строчку или слова из песни…"
                    } else {
                        stringResource(R.string.search_placeholder)
                    },
                    color = TextMuted
                )
            },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Rounded.Search,
                    contentDescription = null,
                    tint = TextSecondary
                )
            },
            trailingIcon = {
                if (searchState.query.isNotEmpty()) {
                    IconButton(
                        onClick = { onQueryChange("") },
                        modifier = Modifier.testTag("search_clear_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Очистить",
                            tint = TextSecondary
                        )
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(16.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = GraphiteSurfaceElevated,
                unfocusedContainerColor = GraphiteSurface,
                focusedBorderColor = MaterialTheme.colorScheme.primary,
                unfocusedBorderColor = HairlineWhite
            ),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("search_query_input")
        )

        Spacer(modifier = Modifier.height(10.dp))

        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val shazamActive = searchState.isLyricsShazamMode
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .clip(RoundedCornerShape(100.dp))
                    .background(
                        if (shazamActive) MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)
                        else GraphiteSurface
                    )
                    .border(
                        1.dp,
                        if (shazamActive) MaterialTheme.colorScheme.primary else HairlineWhite,
                        RoundedCornerShape(100.dp)
                    )
                    .clickable { onToggleLyricsShazam(!shazamActive) }
                    .padding(horizontal = 14.dp, vertical = 7.dp)
                    .testTag("search_lyrics_shazam_toggle")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Lyrics,
                    contentDescription = null,
                    tint = if (shazamActive) MaterialTheme.colorScheme.primary else TextSecondary,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = "По тексту (Шазам)",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (shazamActive) MaterialTheme.colorScheme.primary else TextSecondary
                )
            }
            if (shazamActive) {
                Text(
                    text = "Ищет трек по строчке или примерным словам",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextMuted,
                    maxLines = 1
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        LazyColumn(
            contentPadding = PaddingValues(
                bottom = bottomContentPadding.calculateBottomPadding() + 20.dp
            ),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            if (searchState.query.isBlank()) {
                item(key = "quick_chips") {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(
                            text = "Быстрый поиск",
                            style = MaterialTheme.typography.titleMedium,
                            color = TextSecondary
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            QUICK_SEARCH_CHIPS.forEach { chip ->
                                Text(
                                    text = chip,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(GraphiteSurface)
                                        .border(1.dp, HairlineWhite, RoundedCornerShape(12.dp))
                                        .clickable { onQueryChange(chip) }
                                        .padding(horizontal = 14.dp, vertical = 10.dp)
                                        .testTag("search_chip_$chip")
                                )
                            }
                        }
                    }
                }
            } else {
                // Local SQLite cache results
                if (searchState.localResults.isNotEmpty()) {
                    item(key = "local_header") {
                        Text(
                            text = "В кэше и коллекции (${searchState.localResults.size})",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(top = 4.dp, bottom = 2.dp)
                        )
                    }
                    itemsIndexed(
                        searchState.localResults,
                        key = { _, t -> "local_${t.id}" }
                    ) { idx, track ->
                        TrackRowItem(
                            track = track,
                            isCurrentTrack = playback.currentTrack?.id == track.id,
                            isPlaying = playback.isPlaying,
                            downloadState = downloads[track.id],
                            unavailableInfo = playback.unavailableTracks[track.id],
                            onClick = { onPlayTracks(searchState.localResults, idx) },
                            onLikeClick = { onToggleLike(track) },
                            onMoreClick = { onMoreTrack(track) }
                        )
                    }
                }

                // Online results section
                item(key = "online_header") {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp, bottom = 2.dp)
                    ) {
                        Text(
                            text = if (searchState.isLyricsShazamMode) {
                                "Совпадения по тексту (${searchState.lyricsHits.size})"
                            } else {
                                "Онлайн (Яндекс · Hitmo · YouTube · SoundCloud · Saavn)"
                            },
                            style = MaterialTheme.typography.titleMedium,
                            color = TextSecondary,
                            modifier = Modifier.weight(1f)
                        )
                        if (searchState.isLoadingMoreSources && searchState.onlineResults.isNotEmpty()) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier
                                    .padding(start = 8.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(GraphiteSurfaceElevated)
                                    .border(1.dp, HairlineWhite, RoundedCornerShape(10.dp))
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                                    .testTag("search_loading_more_badge")
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(12.dp),
                                    strokeWidth = 1.8.dp,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = "Догружаем…",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextSecondary
                                )
                            }
                        }
                    }
                }

                if (searchState.isSearchingOnline && searchState.onlineResults.isEmpty()) {
                    item(key = "online_skeleton") {
                        ShimmerTrackSkeleton(count = 6)
                    }
                } else if (searchState.error != null) {
                    item(key = "online_error") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(ErrorContainerDark)
                                .border(1.dp, ErrorRed.copy(alpha = 0.35f), RoundedCornerShape(16.dp))
                                .padding(16.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Rounded.ErrorOutline,
                                    contentDescription = null,
                                    tint = ErrorRed,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = searchState.error,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = ErrorRed
                                )
                            }
                            Spacer(modifier = Modifier.height(10.dp))
                            Button(
                                onClick = onRetry,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.testTag("search_retry_button")
                            ) {
                                Text(stringResource(R.string.retry))
                            }
                        }
                    }
                } else if (searchState.isLyricsShazamMode && searchState.lyricsHits.isNotEmpty()) {
                    val tracksList = searchState.lyricsHits.map { it.track }
                    itemsIndexed(
                        searchState.lyricsHits,
                        key = { idx, hit -> "shazam_${idx}_${hit.track.id}" }
                    ) { idx, hit ->
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = "«${hit.matchedLine}» · ${hit.source}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 8.dp)
                            )
                            TrackRowItem(
                                track = hit.track,
                                isCurrentTrack = playback.currentTrack?.id == hit.track.id,
                                isPlaying = playback.isPlaying,
                                downloadState = downloads[hit.track.id],
                                unavailableInfo = playback.unavailableTracks[hit.track.id],
                                onClick = { onPlayTracks(tracksList, idx) },
                                onLikeClick = { onToggleLike(hit.track) },
                                onMoreClick = { onMoreTrack(hit.track) }
                            )
                        }
                    }
                } else if (searchState.onlineResults.isEmpty()) {
                    item(key = "online_empty") {
                        Text(
                            text = "По запросу «${searchState.query}» онлайн ничего не найдено.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextMuted,
                            modifier = Modifier.padding(vertical = 18.dp)
                        )
                    }
                } else {
                    itemsIndexed(
                        searchState.onlineResults,
                        key = { _, t -> "online_${t.id}" }
                    ) { idx, track ->
                        TrackRowItem(
                            track = track,
                            isCurrentTrack = playback.currentTrack?.id == track.id,
                            isPlaying = playback.isPlaying,
                            downloadState = downloads[track.id],
                            unavailableInfo = playback.unavailableTracks[track.id],
                            onClick = { onPlayTracks(searchState.onlineResults, idx) },
                            onLikeClick = { onToggleLike(track) },
                            onMoreClick = { onMoreTrack(track) }
                        )
                    }
                }
            }
        }
    }
}
