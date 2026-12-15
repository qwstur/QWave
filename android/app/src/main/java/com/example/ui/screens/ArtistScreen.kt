package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.model.DownloadTaskState
import com.example.data.model.Track
import com.example.playback.PlaybackUiState
import com.example.ui.components.TrackCoverImage
import com.example.ui.components.TrackRowItem
import com.example.ui.theme.GraphiteBg
import com.example.ui.theme.GraphiteSurface
import com.example.ui.theme.HairlineWhite
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.viewmodel.ArtistProfileUiState

@Composable
fun ArtistScreen(
    uiState: ArtistProfileUiState,
    playback: PlaybackUiState,
    downloads: Map<String, DownloadTaskState>,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onPlayTracks: (List<Track>, Int) -> Unit,
    onPlayShuffled: (List<Track>) -> Unit,
    onPlayArtistRadio: (String) -> Unit,
    onOpenArtist: (String) -> Unit,
    onToggleLike: (Track) -> Unit,
    onMoreTrack: (Track) -> Unit
) {
    BackHandler(onBack = onBack)

    val profile = uiState.profile
    val primary = MaterialTheme.colorScheme.primary

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(GraphiteBg)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Top bar
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.testTag("artist_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Назад",
                        tint = TextPrimary
                    )
                }
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = uiState.artistName,
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            }

            when {
                uiState.isLoading -> {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                        CircularProgressIndicator(color = primary)
                    }
                }
                uiState.error != null || profile == null -> {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.padding(24.dp)
                        ) {
                            Text(
                                text = uiState.error ?: "Не удалось загрузить артиста",
                                style = MaterialTheme.typography.bodyLarge,
                                color = TextSecondary
                            )
                            Button(onClick = onRetry) {
                                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Повторить")
                            }
                        }
                    }
                }
                else -> {
                    LazyColumn(
                        contentPadding = PaddingValues(bottom = 28.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        // Hero header
                        item(key = "artist_hero") {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(
                                        Brush.verticalGradient(
                                            colors = listOf(
                                                primary.copy(alpha = 0.20f),
                                                Color.Transparent
                                            )
                                        )
                                    )
                                    .padding(horizontal = 20.dp, vertical = 14.dp)
                            ) {
                                TrackCoverImage(
                                    coverUrl = profile.avatarUrl,
                                    contentDescription = profile.name,
                                    cornerRadius = 999.dp,
                                    modifier = Modifier
                                        .size(116.dp)
                                        .clip(CircleShape)
                                        .border(1.5.dp, HairlineWhite, CircleShape)
                                )
                                Spacer(modifier = Modifier.height(12.dp))
                                Text(
                                    text = profile.name,
                                    style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                                    color = TextPrimary
                                )
                                Text(
                                    text = "${profile.topTracks.size} треков · ${profile.albums.size} альбомов",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary
                                )
                                Spacer(modifier = Modifier.height(14.dp))
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Button(
                                        onClick = { onPlayTracks(profile.topTracks, 0) },
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Слушать")
                                    }
                                    OutlinedButton(
                                        onClick = { onPlayShuffled(profile.topTracks) },
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(Icons.Rounded.Shuffle, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Микс")
                                    }
                                    OutlinedButton(
                                        onClick = { onPlayArtistRadio(profile.name) },
                                        shape = RoundedCornerShape(14.dp)
                                    ) {
                                        Icon(Icons.Rounded.AutoAwesome, contentDescription = "Волна", modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                        }

                        // Albums row
                        if (profile.albums.isNotEmpty()) {
                            item(key = "artist_albums") {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(
                                        text = "Альбомы и релизы",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = TextPrimary,
                                        modifier = Modifier.padding(horizontal = 16.dp)
                                    )
                                    LazyRow(
                                        contentPadding = PaddingValues(horizontal = 16.dp),
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        items(profile.albums, key = { it.title }) { album ->
                                            Column(
                                                modifier = Modifier
                                                    .width(126.dp)
                                                    .clip(RoundedCornerShape(14.dp))
                                                    .background(GraphiteSurface)
                                                    .border(0.8.dp, HairlineWhite, RoundedCornerShape(14.dp))
                                                    .clickable { onPlayTracks(album.tracks, 0) }
                                                    .padding(8.dp)
                                            ) {
                                                TrackCoverImage(
                                                    coverUrl = album.coverUrl,
                                                    contentDescription = album.title,
                                                    cornerRadius = 10.dp,
                                                    modifier = Modifier.size(110.dp)
                                                )
                                                Spacer(modifier = Modifier.height(6.dp))
                                                Text(
                                                    text = album.title,
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = TextPrimary,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    text = "${album.tracks.size} трек(а)",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = TextSecondary
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // Related artists
                        if (profile.relatedArtists.isNotEmpty()) {
                            item(key = "artist_related") {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(
                                        text = "Совместные и похожие",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = TextPrimary,
                                        modifier = Modifier.padding(horizontal = 16.dp)
                                    )
                                    LazyRow(
                                        contentPadding = PaddingValues(horizontal = 16.dp),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        items(profile.relatedArtists, key = { it }) { rel ->
                                            Text(
                                                text = rel,
                                                style = MaterialTheme.typography.labelMedium,
                                                color = TextPrimary,
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(100.dp))
                                                    .background(GraphiteSurface)
                                                    .border(0.8.dp, HairlineWhite, RoundedCornerShape(100.dp))
                                                    .clickable { onOpenArtist(rel) }
                                                    .padding(horizontal = 14.dp, vertical = 8.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // Top tracks
                        item(key = "artist_tracks_header") {
                            Text(
                                text = "Популярные треки",
                                style = MaterialTheme.typography.titleMedium,
                                color = TextPrimary,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp)
                            )
                        }
                        itemsIndexed(
                            profile.topTracks,
                            key = { idx, t -> "art_${idx}_${t.id}" }
                        ) { idx, track ->
                            Box(modifier = Modifier.padding(horizontal = 16.dp)) {
                                TrackRowItem(
                                    track = track,
                                    isCurrentTrack = playback.currentTrack?.id == track.id,
                                    isPlaying = playback.isPlaying,
                                    downloadState = downloads[track.id],
                                    unavailableInfo = playback.unavailableTracks[track.id],
                                    onClick = { onPlayTracks(profile.topTracks, idx) },
                                    onLikeClick = { onToggleLike(track) },
                                    onMoreClick = { onMoreTrack(track) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
