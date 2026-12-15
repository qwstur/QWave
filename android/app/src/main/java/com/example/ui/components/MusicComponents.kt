package com.example.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.NightsStay
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.R
import com.example.data.model.DownloadTaskState
import com.example.data.model.Playlist
import com.example.data.model.Track
import com.example.data.model.TrackUnavailableInfo
import com.example.data.model.upgradeArtworkUrl
import com.example.ui.theme.ErrorContainerDark
import com.example.ui.theme.ErrorRed
import com.example.ui.theme.GraphiteSurfaceElevated
import com.example.ui.theme.GraphiteSurfaceHighest
import com.example.ui.theme.HairlineWhite
import com.example.ui.theme.LikedCoral
import com.example.ui.theme.LocalAppInForeground
import com.example.ui.theme.LocalEcoMode
import com.example.ui.theme.LocalReducedMotion
import com.example.ui.theme.LocalTrackListDensity
import com.example.ui.theme.MonoTimeStyle
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.scaledCorner

/**
 * Album cover with crisp 1dp 10% white hairline border (oklch(1 0 0 / 0.1)) and concentric radius.
 */
@Composable
fun TrackCoverImage(
    coverUrl: String?,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 10.dp
) {
    val shape = RoundedCornerShape(cornerRadius)
    val context = LocalContext.current
    val resolvedUrl = remember(coverUrl) { upgradeArtworkUrl(coverUrl) }
    val request = remember(resolvedUrl) {
        ImageRequest.Builder(context)
            .data(resolvedUrl)
            .crossfade(220)
            .build()
    }
    AsyncImage(
        model = request,
        contentDescription = contentDescription,
        placeholder = painterResource(id = R.drawable.img_album_placeholder_1797079171921),
        error = painterResource(id = R.drawable.img_album_placeholder_1797079171921),
        fallback = painterResource(id = R.drawable.img_album_placeholder_1797079171921),
        contentScale = ContentScale.Crop,
        modifier = modifier
            .clip(shape)
            .background(GraphiteSurfaceElevated)
            .border(1.dp, HairlineWhite, shape)
    )
}

fun playlistIconForKey(key: String?): ImageVector = when (key) {
    "heart" -> Icons.Rounded.Favorite
    "bolt" -> Icons.Rounded.Bolt
    "sparkles" -> Icons.Rounded.AutoAwesome
    "headphones" -> Icons.Rounded.Headphones
    "night" -> Icons.Rounded.NightsStay
    "star" -> Icons.Rounded.Star
    "note" -> Icons.Rounded.MusicNote
    else -> Icons.Rounded.LibraryMusic
}

/**
 * Renders a playlist's cover: custom picked photo / remote artwork if set, or a sleek
 * customizable gradient + icon cover when user customized accent/gradient/icon.
 */
@Composable
fun PlaylistArtworkThumb(
    playlist: Playlist,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 14.dp,
    iconSize: Dp = 28.dp,
    collageCoverUrls: List<String> = emptyList()
) {
    val resolvedCorner = scaledCorner(cornerRadius)
    val shape = RoundedCornerShape(resolvedCorner)
    val hasCustomPhoto = !playlist.coverUrl.isNullOrBlank() && playlist.customIconKey == null
    if (hasCustomPhoto) {
        TrackCoverImage(
            coverUrl = playlist.coverUrl,
            contentDescription = playlist.title,
            cornerRadius = resolvedCorner,
            modifier = modifier
        )
    } else if (playlist.customIconKey == null && collageCoverUrls.size >= 2) {
        val tiles = buildList {
            for (i in 0 until 4) add(collageCoverUrls[i % collageCoverUrls.size])
        }
        val context = LocalContext.current
        Column(
            modifier = modifier
                .clip(shape)
                .background(GraphiteSurfaceElevated)
                .border(1.dp, HairlineWhite, shape)
        ) {
            for (rowIdx in 0..1) {
                Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    for (colIdx in 0..1) {
                        val url = tiles[rowIdx * 2 + colIdx]
                        val req = remember(url) {
                            ImageRequest.Builder(context).data(url).crossfade(180).build()
                        }
                        AsyncImage(
                            model = req,
                            contentDescription = null,
                            placeholder = painterResource(id = R.drawable.img_album_placeholder_1797079171921),
                            error = painterResource(id = R.drawable.img_album_placeholder_1797079171921),
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.weight(1f).fillMaxHeight()
                        )
                    }
                }
            }
        }
    } else {
        val accent = playlist.customAccentHex?.let { Color(it.toInt() or (0xFF shl 24)) }
            ?: if (playlist.isLikedCollection) LikedCoral else MaterialTheme.colorScheme.primary
        val gradBottom = playlist.customGradientHex?.let { Color(it.toInt() or (0xFF shl 24)) }
            ?: accent.copy(alpha = 0.25f)
        Box(
            contentAlignment = Alignment.Center,
            modifier = modifier
                .clip(shape)
                .background(
                    Brush.linearGradient(
                        colors = listOf(
                            accent.copy(alpha = 0.78f),
                            gradBottom
                        )
                    )
                )
                .border(1.dp, HairlineWhite, shape)
        ) {
            Icon(
                imageVector = playlistIconForKey(
                    playlist.customIconKey ?: if (playlist.isLikedCollection) "heart" else "library"
                ),
                contentDescription = playlist.title,
                tint = Color.White,
                modifier = Modifier.size(iconSize)
            )
        }
    }
}

/**
 * Circular Play/Pause control with optical centering (+1.5dp offset on Play triangle)
 * and spring tactile press physics.
 */
@Composable
fun OpticalPlayButton(
    isPlaying: Boolean,
    isLoading: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    buttonSize: Dp = 64.dp,
    iconSize: Dp = 32.dp,
    containerColor: Color = MaterialTheme.colorScheme.primary,
    contentColor: Color = MaterialTheme.colorScheme.onPrimary
) {
    val reducedMotion = LocalReducedMotion.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && !reducedMotion) 0.93f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "playScale"
    )

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(buttonSize)
            .scale(scale)
            .clip(CircleShape)
            .background(containerColor)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            )
    ) {
        when {
            isLoading -> {
                CircularProgressIndicator(
                    modifier = Modifier.size(iconSize * 0.72f),
                    strokeWidth = 2.5.dp,
                    color = contentColor
                )
            }
            isPlaying -> {
                Icon(
                    imageVector = Icons.Rounded.Pause,
                    contentDescription = stringResource(R.string.cd_pause),
                    tint = contentColor,
                    modifier = Modifier.size(iconSize)
                )
            }
            else -> {
                // Optical centering: shift Play triangle slightly right toward its visual centroid
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = stringResource(R.string.cd_play),
                    tint = contentColor,
                    modifier = Modifier
                        .size(iconSize)
                        .offset(x = 1.5.dp)
                )
            }
        }
    }
}

@Composable
fun UnavailableTrackBadge(
    info: TrackUnavailableInfo,
    modifier: Modifier = Modifier
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(ErrorContainerDark)
            .border(1.dp, ErrorRed.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
            .padding(horizontal = 7.dp, vertical = 2.dp)
            .testTag("unavailable_badge_${info.kind.name}")
    ) {
        Icon(
            imageVector = Icons.Rounded.WarningAmber,
            contentDescription = null,
            tint = ErrorRed,
            modifier = Modifier.size(12.dp)
        )
        Spacer(modifier = Modifier.width(4.dp))
        Text(
            text = info.kind.badgeLabel,
            style = MaterialTheme.typography.labelSmall,
            color = ErrorRed,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TrackRowItem(
    track: Track,
    isCurrentTrack: Boolean,
    isPlaying: Boolean,
    downloadState: DownloadTaskState?,
    onClick: () -> Unit,
    onLikeClick: () -> Unit,
    onMoreClick: () -> Unit,
    modifier: Modifier = Modifier,
    unavailableInfo: TrackUnavailableInfo? = null,
    selectionMode: Boolean = false,
    isSelected: Boolean = false,
    onLongClick: (() -> Unit)? = null
) {
    val isUnavailable = unavailableInfo != null
    val listDensity = LocalTrackListDensity.current
    val coverSize = listDensity.coverDp.dp
    val coverCorner = scaledCorner(10.dp)
    val rowShape = RoundedCornerShape(scaledCorner(14.dp))
    val rowBg = when {
        isSelected -> MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)
        isUnavailable -> ErrorRed.copy(alpha = 0.11f)
        isCurrentTrack -> MaterialTheme.colorScheme.primary.copy(alpha = 0.10f)
        else -> Color.Transparent
    }
    val rowBorderColor = when {
        isSelected -> MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)
        isUnavailable -> ErrorRed.copy(alpha = 0.40f)
        else -> Color.Transparent
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .clip(rowShape)
            .background(rowBg)
            .then(
                if (isSelected || isUnavailable) Modifier.border(1.dp, rowBorderColor, rowShape)
                else Modifier
            )
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
            .padding(horizontal = 12.dp, vertical = listDensity.verticalDp.dp)
            .testTag("track_row_${track.id}")
    ) {
        if (selectionMode) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(24.dp)
                    .clip(CircleShape)
                    .background(
                        if (isSelected) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.08f)
                    )
                    .border(
                        width = 1.5.dp,
                        color = if (isSelected) MaterialTheme.colorScheme.primary else HairlineWhite,
                        shape = CircleShape
                    )
            ) {
                if (isSelected) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = "Выбрано",
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(15.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.width(10.dp))
        }

        Box(contentAlignment = Alignment.Center) {
            TrackCoverImage(
                coverUrl = track.coverUrl,
                contentDescription = stringResource(R.string.cd_cover),
                modifier = Modifier.size(coverSize),
                cornerRadius = coverCorner
            )
            if (isCurrentTrack && !isUnavailable) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(coverSize)
                        .clip(RoundedCornerShape(coverCorner))
                        .background(Color.Black.copy(alpha = 0.45f))
                ) {
                    PlayingBarsIndicator(isAnimating = isPlaying)
                }
            } else if (isUnavailable) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(coverSize)
                        .clip(RoundedCornerShape(coverCorner))
                        .background(ErrorContainerDark.copy(alpha = 0.72f))
                ) {
                    Icon(
                        imageVector = Icons.Rounded.WarningAmber,
                        contentDescription = unavailableInfo?.kind?.badgeLabel,
                        tint = ErrorRed,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = track.title,
                style = MaterialTheme.typography.titleMedium,
                color = when {
                    isUnavailable -> ErrorRed
                    isCurrentTrack -> MaterialTheme.colorScheme.primary
                    else -> MaterialTheme.colorScheme.onSurface
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (downloadState?.isDownloading == true) {
                    CircularProgressIndicator(
                        progress = { downloadState.progress },
                        modifier = Modifier.size(12.dp),
                        strokeWidth = 1.8.dp,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                } else if (track.isDownloaded) {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = "Скачано",
                        tint = SuccessGreen,
                        modifier = Modifier.size(13.dp)
                    )
                    Spacer(modifier = Modifier.width(5.dp))
                }
                Text(
                    text = track.artist,
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (track.durationMs > 0L) {
                    Text(
                        text = " · ${formatDuration(track.durationMs)}",
                        style = MonoTimeStyle,
                        color = TextMuted
                    )
                }
            }
            if (unavailableInfo != null) {
                Spacer(modifier = Modifier.height(4.dp))
                UnavailableTrackBadge(info = unavailableInfo)
            }
        }

        IconButton(
            onClick = onLikeClick,
            modifier = Modifier
                .size(44.dp)
                .testTag("track_like_${track.id}")
        ) {
            Icon(
                imageVector = if (track.isLiked) Icons.Rounded.Favorite else Icons.Outlined.FavoriteBorder,
                contentDescription = stringResource(R.string.cd_like),
                tint = if (track.isLiked) LikedCoral else TextMuted,
                modifier = Modifier.size(20.dp)
            )
        }

        IconButton(
            onClick = onMoreClick,
            modifier = Modifier
                .size(40.dp)
                .testTag("track_more_${track.id}")
        ) {
            Icon(
                imageVector = Icons.Rounded.MoreVert,
                contentDescription = stringResource(R.string.cd_more),
                tint = TextSecondary,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
fun PlayingBarsIndicator(isAnimating: Boolean) {
    val reduced = LocalReducedMotion.current
    val ecoMode = LocalEcoMode.current
    val inForeground = LocalAppInForeground.current
    val shouldAnimate = isAnimating && !reduced && !ecoMode && inForeground

    val heights = if (shouldAnimate) {
        val transition = rememberInfiniteTransition(label = "eqBars")
        val bar1 by transition.animateFloat(
            initialValue = 0.3f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(420, easing = LinearEasing), RepeatMode.Reverse),
            label = "b1"
        )
        val bar2 by transition.animateFloat(
            initialValue = 0.9f,
            targetValue = 0.25f,
            animationSpec = infiniteRepeatable(tween(520, easing = LinearEasing), RepeatMode.Reverse),
            label = "b2"
        )
        val bar3 by transition.animateFloat(
            initialValue = 0.45f,
            targetValue = 0.95f,
            animationSpec = infiniteRepeatable(tween(360, easing = LinearEasing), RepeatMode.Reverse),
            label = "b3"
        )
        listOf(bar1, bar2, bar3)
    } else {
        listOf(0.45f, 0.75f, 0.35f)
    }

    Row(
        horizontalArrangement = Arrangement.spacedBy(2.5.dp),
        verticalAlignment = Alignment.Bottom,
        modifier = Modifier.height(16.dp)
    ) {
        heights.forEach { frac ->
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height((16 * frac).dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(MaterialTheme.colorScheme.primary)
            )
        }
    }
}

@Composable
fun ShimmerTrackSkeleton(count: Int = 6) {
    val reduced = LocalReducedMotion.current || LocalEcoMode.current || !LocalAppInForeground.current
    val alpha = if (reduced) {
        0.55f
    } else {
        val transition = rememberInfiniteTransition(label = "shimmer")
        val animated by transition.animateFloat(
            initialValue = 0.35f,
            targetValue = 0.75f,
            animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
            label = "shimmerAlpha"
        )
        animated
    }
    val shimmerBrush = Brush.horizontalGradient(
        listOf(
            GraphiteSurfaceElevated.copy(alpha = alpha),
            GraphiteSurfaceHighest.copy(alpha = alpha),
            GraphiteSurfaceElevated.copy(alpha = alpha)
        )
    )

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        repeat(count) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(shimmerBrush)
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.65f)
                            .height(14.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(shimmerBrush)
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.42f)
                            .height(11.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(shimmerBrush)
                    )
                }
            }
        }
    }
}

fun formatDuration(ms: Long): String {
    if (ms <= 0L) return "0:00"
    val totalSeconds = ms / 1000L
    val minutes = totalSeconds / 60L
    val seconds = totalSeconds % 60L
    return "%d:%02d".format(minutes, seconds)
}

fun formatBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 МБ"
    val mb = bytes / (1024.0 * 1024.0)
    return if (mb >= 1024.0) {
        String.format("%.2f ГБ", mb / 1024.0)
    } else {
        String.format("%.1f МБ", mb)
    }
}
