package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.theme.MonoTimeStyle
import com.example.ui.theme.TextSecondary
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.random.Random

/**
 * Interactive acoustic waveform seekbar with deterministic per-track amplitude bars.
 * Supports smooth tap-to-seek and horizontal drag scrubbing while isolating position recompositions.
 */
@Composable
fun WaveformSeekBar(
    trackId: String,
    positionMsFlow: StateFlow<Long>,
    durationMs: Long,
    onSeekTo: (Long) -> Unit,
    modifier: Modifier = Modifier,
    playedColor: Color = Color.White,
    unplayedColor: Color = Color.White.copy(alpha = 0.26f),
    barCount: Int = 56,
    waveformHeight: Dp = 46.dp
) {
    val positionMs by positionMsFlow.collectAsStateWithLifecycle()
    val safeDuration = durationMs.coerceAtLeast(1L)

    var isDragging by remember(trackId) { mutableStateOf(false) }
    var dragFraction by remember(trackId) { mutableFloatStateOf(0f) }

    LaunchedEffect(trackId) {
        isDragging = false
        dragFraction = 0f
    }

    val bars = remember(trackId, barCount) {
        generateAcousticWaveform(trackId, barCount)
    }

    val displayedFraction = if (isDragging) {
        dragFraction
    } else {
        (positionMs.toFloat() / safeDuration.toFloat()).coerceIn(0f, 1f)
    }

    val displayedPositionMs = if (isDragging) {
        (dragFraction * safeDuration).toLong()
    } else {
        positionMs
    }

    Column(modifier = modifier.fillMaxWidth()) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(waveformHeight)
                .testTag("full_player_waveform")
                .pointerInput(trackId, safeDuration) {
                    detectTapGestures { offset ->
                        val frac = (offset.x / size.width.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)
                        onSeekTo((frac * safeDuration).toLong())
                    }
                }
                .pointerInput(trackId, safeDuration) {
                    detectHorizontalDragGestures(
                        onDragStart = { offset ->
                            isDragging = true
                            dragFraction = (offset.x / size.width.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)
                        },
                        onHorizontalDrag = { change, _ ->
                            change.consume()
                            val x = change.position.x
                            dragFraction = (x / size.width.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)
                        },
                        onDragEnd = {
                            val targetMs = (dragFraction * safeDuration).toLong()
                            isDragging = false
                            onSeekTo(targetMs)
                        },
                        onDragCancel = {
                            isDragging = false
                        }
                    )
                }
        ) {
            val totalWidth = size.width
            val totalHeight = size.height
            if (totalWidth <= 0f || totalHeight <= 0f || bars.isEmpty()) return@Canvas

            val slotWidth = totalWidth / bars.size.toFloat()
            val barWidth = (slotWidth * 0.56f).coerceIn(2.dp.toPx(), 4.2.dp.toPx())
            val corner = CornerRadius(barWidth / 2f, barWidth / 2f)
            val centerY = totalHeight / 2f
            val progressX = totalWidth * displayedFraction

            for (i in bars.indices) {
                val amp = bars[i]
                val barHeight = (totalHeight * amp).coerceAtLeast(barWidth * 1.4f)
                val x = (i * slotWidth) + (slotWidth - barWidth) / 2f
                val top = centerY - (barHeight / 2f)
                val barCenterX = x + barWidth / 2f

                val isPlayed = barCenterX <= progressX
                val color = if (isPlayed) {
                    playedColor
                } else {
                    unplayedColor
                }

                drawRoundRect(
                    color = color,
                    topLeft = Offset(x, top),
                    size = Size(barWidth, barHeight),
                    cornerRadius = corner
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        Row(
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = formatDuration(displayedPositionMs),
                style = MonoTimeStyle,
                color = TextSecondary
            )
            Text(
                text = formatDuration(durationMs),
                style = MonoTimeStyle,
                color = TextSecondary
            )
        }
    }
}

private fun generateAcousticWaveform(seedKey: String, count: Int): FloatArray {
    val random = Random(seedKey.hashCode().toLong() * 31L + 17L)
    val result = FloatArray(count)
    val phase1 = random.nextDouble() * PI * 2.0
    val phase2 = random.nextDouble() * PI * 2.0
    for (i in 0 until count) {
        val t = i.toDouble() / count.coerceAtLeast(1).toDouble()
        // Natural musical envelope: gentler intro/outro with dynamic chorus peaks
        val edgeEnvelope = 0.45 + 0.55 * sin(t * PI)
        val macroWave = 0.52 + 0.28 * sin(t * PI * 5.2 + phase1) + 0.20 * sin(t * PI * 11.7 + phase2)
        val microBeat = 0.25 + 0.75 * abs(sin(i * 1.37 + phase1))
        val jitter = 0.68 + random.nextDouble() * 0.48
        val combined = (edgeEnvelope * (0.45 * macroWave + 0.55 * microBeat) * jitter)
            .toFloat()
            .coerceIn(0.16f, 0.98f)
        result[i] = combined
    }
    return result
}
