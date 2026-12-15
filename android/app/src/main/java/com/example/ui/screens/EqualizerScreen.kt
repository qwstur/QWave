package com.example.ui.screens

import android.content.Intent
import android.media.audiofx.AudioEffect
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.model.EqualizerPreset
import com.example.data.model.EqualizerSettings
import com.example.playback.RustDspBridge
import com.example.ui.theme.GraphiteBg
import com.example.ui.theme.GraphiteSurface
import com.example.ui.theme.GraphiteSurfaceElevated
import com.example.ui.theme.HairlineSubtle
import com.example.ui.theme.HairlineWhite
import com.example.ui.theme.MonoTimeStyle
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EqualizerScreen(
    eqSettings: EqualizerSettings,
    audioSessionId: Int,
    onBack: () -> Unit,
    onToggleEnabled: (Boolean) -> Unit,
    onSelectPreset: (EqualizerPreset) -> Unit,
    onBandChange: (Int, Float) -> Unit,
    onBassBoostChange: (Float) -> Unit,
    onToggleSystemFx: (Boolean) -> Unit,
    onReset: () -> Unit,
    onShowMessage: (String) -> Unit
) {
    BackHandler { onBack() }

    val context = LocalContext.current
    val primary = MaterialTheme.colorScheme.primary
    val engineBadge = if (RustDspBridge.isNativeRustLoaded) {
        "Rust Native DSP · PCM-16"
    } else {
        "5-Band Biquad DSP · Rust JNI Ready"
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(GraphiteBg)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        // Top Header
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp)
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("eq_back_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = stringResource(R.string.cd_back),
                    tint = TextPrimary
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Эквалайзер",
                    style = MaterialTheme.typography.headlineSmall,
                    color = TextPrimary
                )
                Text(
                    text = engineBadge,
                    style = MonoTimeStyle,
                    color = if (eqSettings.enabled) SuccessGreen else TextMuted
                )
            }

            IconButton(
                onClick = onReset,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("eq_reset_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.RestartAlt,
                    contentDescription = "Сбросить эквалайзер",
                    tint = TextSecondary
                )
            }

            Switch(
                checked = eqSettings.enabled,
                onCheckedChange = onToggleEnabled,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                    checkedTrackColor = primary
                ),
                modifier = Modifier
                    .padding(end = 10.dp)
                    .testTag("eq_master_switch")
            )
        }

        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            // 1. Live Frequency Response Curve Canvas
            item(key = "eq_curve") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .background(GraphiteSurface)
                        .border(1.dp, HairlineWhite, RoundedCornerShape(20.dp))
                        .padding(16.dp)
                ) {
                    Row(
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "АЧХ-кривая",
                            style = MaterialTheme.typography.titleSmall,
                            color = TextSecondary
                        )
                        Text(
                            text = if (eqSettings.enabled) eqSettings.preset.label else "Байпас (0 дБ)",
                            style = MonoTimeStyle,
                            color = if (eqSettings.enabled) primary else TextMuted
                        )
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                    FrequencyResponseCanvas(
                        gainsDb = eqSettings.bandGainsDb,
                        enabled = eqSettings.enabled,
                        accentColor = primary,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(132.dp)
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        RustDspBridge.BAND_LABELS.forEach { freq ->
                            Text(
                                text = freq,
                                style = MonoTimeStyle,
                                color = TextMuted
                            )
                        }
                    }
                }
            }

            // 2. Presets (Рок, Поп, Классика, Бас-буст, Вокал, Ровный)
            item(key = "eq_presets") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(GraphiteSurface)
                        .border(1.dp, HairlineWhite, RoundedCornerShape(18.dp))
                        .padding(16.dp)
                ) {
                    Text(
                        text = "Предустановки",
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary,
                        modifier = Modifier.padding(bottom = 12.dp)
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        EqualizerPreset.entries.forEach { preset ->
                            val selected = eqSettings.preset == preset && eqSettings.enabled
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(
                                        if (selected) primary
                                        else GraphiteSurfaceElevated
                                    )
                                    .border(
                                        1.dp,
                                        if (selected) primary else HairlineWhite,
                                        RoundedCornerShape(12.dp)
                                    )
                                    .clickable { onSelectPreset(preset) }
                                    .padding(horizontal = 14.dp, vertical = 10.dp)
                                    .testTag("eq_preset_${preset.name}")
                            ) {
                                Text(
                                    text = preset.label,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (selected) MaterialTheme.colorScheme.onPrimary else TextPrimary
                                )
                            }
                        }
                    }
                }
            }

            // 3. Manual 5-Band Frequency Sliders
            item(key = "eq_bands") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(GraphiteSurface)
                        .border(1.dp, HairlineWhite, RoundedCornerShape(18.dp))
                        .padding(16.dp)
                        .alpha(if (eqSettings.enabled) 1f else 0.55f)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(bottom = 10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Tune,
                            contentDescription = null,
                            tint = primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Ручная настройка частот (±12 дБ)",
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary
                        )
                    }

                    RustDspBridge.BAND_LABELS.forEachIndexed { index, label ->
                        val gain = eqSettings.bandGainsDb.getOrElse(index) { 0f }
                        val formattedDb = if (gain > 0.05f) "+%.1f дБ".format(gain) else "%.1f дБ".format(gain)
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp)
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = TextPrimary
                                )
                                Text(
                                    text = formattedDb,
                                    style = MonoTimeStyle,
                                    color = if (gain != 0f && eqSettings.enabled) primary else TextSecondary
                                )
                            }
                            Slider(
                                value = gain,
                                onValueChange = { raw ->
                                    val snapped = (raw * 2f).roundToInt() / 2f
                                    onBandChange(index, snapped)
                                },
                                valueRange = -12f..12f,
                                colors = SliderDefaults.colors(
                                    thumbColor = TextPrimary,
                                    activeTrackColor = primary,
                                    inactiveTrackColor = Color.White.copy(alpha = 0.14f)
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("eq_band_slider_$index")
                            )
                        }
                    }
                }
            }

            // 4. Dedicated Bass Boost (80 Hz low-shelf)
            item(key = "eq_bass_boost") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(GraphiteSurface)
                        .border(1.dp, HairlineWhite, RoundedCornerShape(18.dp))
                        .padding(16.dp)
                        .alpha(if (eqSettings.enabled) 1f else 0.55f)
                ) {
                    Row(
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.GraphicEq,
                                contentDescription = null,
                                tint = primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Усиление баса (80 Гц)",
                                style = MaterialTheme.typography.titleMedium,
                                color = TextPrimary
                            )
                        }
                        Text(
                            text = "${(eqSettings.bassBoostStrength * 100).roundToInt()}%",
                            style = MonoTimeStyle,
                            color = primary
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Slider(
                        value = eqSettings.bassBoostStrength,
                        onValueChange = onBassBoostChange,
                        valueRange = 0f..1f,
                        colors = SliderDefaults.colors(
                            thumbColor = TextPrimary,
                            activeTrackColor = primary,
                            inactiveTrackColor = Color.White.copy(alpha = 0.14f)
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("eq_bass_slider")
                    )
                }
            }

            // 5. System AudioFX integration & Android EQ Panel
            item(key = "eq_system_fx") {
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
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Системный Android AudioFX",
                                style = MaterialTheme.typography.titleSmall,
                                color = TextPrimary
                            )
                            Text(
                                text = "Дублировать кривую в аппаратный эквалайзер устройства",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Switch(
                            checked = eqSettings.useSystemFx,
                            onCheckedChange = onToggleSystemFx,
                            modifier = Modifier.testTag("eq_system_fx_switch")
                        )
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    OutlinedButton(
                        onClick = {
                            val intent = Intent(AudioEffect.ACTION_DISPLAY_AUDIO_EFFECT_CONTROL_PANEL).apply {
                                putExtra(AudioEffect.EXTRA_PACKAGE_NAME, context.packageName)
                                putExtra(AudioEffect.EXTRA_CONTENT_TYPE, AudioEffect.CONTENT_TYPE_MUSIC)
                                if (audioSessionId > 0) {
                                    putExtra(AudioEffect.EXTRA_AUDIO_SESSION, audioSessionId)
                                }
                            }
                            runCatching {
                                context.startActivity(intent)
                            }.onFailure {
                                onShowMessage("На этом устройстве нет отдельного системного приложения EQ — работает встроенный DSP.")
                            }
                        },
                        shape = RoundedCornerShape(12.dp),
                        border = androidx.compose.foundation.BorderStroke(1.dp, HairlineWhite),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("eq_open_android_panel")
                    ) {
                        Icon(Icons.Rounded.Equalizer, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Открыть системный эквалайзер Android")
                    }
                }
            }
        }
    }
}

@Composable
private fun FrequencyResponseCanvas(
    gainsDb: List<Float>,
    enabled: Boolean,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    val lineColor = if (enabled) accentColor else TextMuted
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val padY = 14.dp.toPx()
        val usableH = (h - padY * 2f).coerceAtLeast(1f)
        val midY = h / 2f

        // Horizontal dB reference lines (+12, 0, -12)
        listOf(padY, midY, h - padY).forEachIndexed { idx, y ->
            drawLine(
                color = if (idx == 1) HairlineWhite else HairlineSubtle,
                start = Offset(0f, y),
                end = Offset(w, y),
                strokeWidth = if (idx == 1) 1.5f else 1f
            )
        }

        // Compute 5 band control points
        val points = List(5) { idx ->
            val gain = if (enabled) gainsDb.getOrElse(idx) { 0f }.coerceIn(-12f, 12f) else 0f
            val x = if (idx == 0) 8.dp.toPx()
            else if (idx == 4) w - 8.dp.toPx()
            else (w - 16.dp.toPx()) * (idx / 4f) + 8.dp.toPx()
            val norm = 1f - ((gain + 12f) / 24f)
            val y = padY + norm * usableH
            Offset(x, y)
        }

        // Vertical frequency guide hairlines
        points.forEach { pt ->
            drawLine(
                color = HairlineSubtle,
                start = Offset(pt.x, padY),
                end = Offset(pt.x, h - padY),
                strokeWidth = 1f
            )
        }

        // Smooth cubic Bezier path through frequency bands
        val strokePath = Path().apply {
            moveTo(points.first().x, points.first().y)
            for (i in 0 until points.lastIndex) {
                val p0 = points[i]
                val p1 = points[i + 1]
                val cx = (p0.x + p1.x) / 2f
                cubicTo(cx, p0.y, cx, p1.y, p1.x, p1.y)
            }
        }

        val fillPath = Path().apply {
            addPath(strokePath)
            lineTo(points.last().x, h - padY)
            lineTo(points.first().x, h - padY)
            close()
        }

        drawPath(
            path = fillPath,
            brush = Brush.verticalGradient(
                colors = listOf(
                    lineColor.copy(alpha = if (enabled) 0.28f else 0.08f),
                    Color.Transparent
                ),
                startY = padY,
                endY = h - padY
            )
        )

        drawPath(
            path = strokePath,
            color = lineColor,
            style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round)
        )

        // Band nodes
        points.forEach { pt ->
            drawCircle(
                color = GraphiteBg,
                radius = 5.5.dp.toPx(),
                center = pt
            )
            drawCircle(
                color = lineColor,
                radius = 4.dp.toPx(),
                center = pt
            )
        }
    }
}
