package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BatterySaver
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.PersonOutline
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.QwstursApp
import com.example.R
import com.example.data.repository.TrackExportHelper
import com.example.data.model.AnimationStyle
import com.example.data.model.AppSettings
import com.example.data.model.AudioQuality
import com.example.data.model.AutoDownloadOnLikeMode
import com.example.data.model.CornerStyle
import com.example.data.model.CrossfadeDuration
import com.example.data.model.FontChoice
import com.example.data.model.MotionIntensity
import com.example.data.model.PlayerCustomItem
import com.example.data.model.PlayerStyle
import com.example.data.model.ProxyMode
import com.example.data.model.SurfaceStyle
import com.example.data.model.ThemePreset
import com.example.data.model.TrackListDensity
import com.example.data.model.UiScalePreset
import com.example.data.model.UserSession
import com.example.data.model.VideoCanvasMode
import kotlin.math.abs
import com.example.ui.components.formatBytes
import com.example.ui.theme.CuratedAccentSwatches
import com.example.ui.theme.ErrorRed
import com.example.ui.theme.GraphiteSurfaceElevated
import com.example.ui.theme.HairlineWhite
import com.example.ui.theme.MonoTimeStyle
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.fontFamilyFor
import com.example.ui.theme.qwstursGlassSurface

@Composable
fun SettingsScreen(
    session: UserSession,
    settings: AppSettings,
    cacheSizeBytes: Long,
    isSyncing: Boolean,
    bottomContentPadding: PaddingValues,
    onConnectYandex: () -> Unit,
    onSyncYandex: () -> Unit,
    onDisconnectYandex: () -> Unit,
    onOpenServicesImport: () -> Unit,
    onOpenEqualizer: () -> Unit,
    onOpenCloudSync: () -> Unit,
    onToggleEcoMode: (Boolean) -> Unit,
    onSelectAutoDownloadOnLike: (AutoDownloadOnLikeMode) -> Unit,
    onSelectTheme: (ThemePreset) -> Unit,
    onSelectSurfaceStyle: (SurfaceStyle) -> Unit,
    onSelectPlayerStyle: (PlayerStyle) -> Unit,
    onTogglePlayerElementHidden: (String) -> Unit = {},
    onResetHiddenPlayerElements: () -> Unit = {},
    onSelectAnimationStyle: (AnimationStyle) -> Unit,
    onSelectCustomAccent: (Long?) -> Unit,
    onToggleUseCoverColorEverywhere: (Boolean) -> Unit,
    onSelectFont: (FontChoice) -> Unit,
    onSelectQuality: (AudioQuality) -> Unit,
    onSelectCrossfade: (CrossfadeDuration) -> Unit,
    onSelectVideoCanvas: (VideoCanvasMode) -> Unit,
    onSelectMotion: (MotionIntensity) -> Unit,
    onSelectUiScale: (Float) -> Unit,
    onSelectCornerStyle: (CornerStyle) -> Unit,
    onSelectTrackListDensity: (TrackListDensity) -> Unit,
    onSelectProxyMode: (ProxyMode) -> Unit,
    onChangeCustomProxyUrl: (String) -> Unit,
    onToggleNotificationsPrompt: (Boolean) -> Unit,
    onTogglePreferUncensored: (Boolean) -> Unit = {},
    onToggleUseYandexRotor: ((Boolean) -> Unit)? = null,
    onToggleYoutubeBypass: (Boolean) -> Unit = {},
    onReplaceCurrentUncensored: () -> Unit = {},
    onToggleSecretSettingsUnlocked: (Boolean) -> Unit = {},
    onToggleAirfryerMode: (Boolean) -> Unit = {},
    onToggleBlockMadkid: (Boolean) -> Unit = {},
    onToggleBlockPhonk: (Boolean) -> Unit = {},
    onSetExportFolder: ((uri: String?, label: String) -> Unit)? = null,
    onClearCache: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var showClearCacheDialog by remember { mutableStateOf(false) }

    val applyExportFolder: (String?, String) -> Unit = { uri, label ->
        if (onSetExportFolder != null) {
            onSetExportFolder(uri, label)
        } else {
            scope.launch {
                (context.applicationContext as? QwstursApp)?.repository?.settingsStore?.setExportFolder(uri, label)
                val msg = if (uri.isNullOrBlank()) {
                    "Папка экспорта сброшена (${TrackExportHelper.DEFAULT_PUBLIC_FOLDER_LABEL})"
                } else {
                    "Папка экспорта: $label"
                }
                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
            }
        }
    }

    val exportFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { treeUri ->
        if (treeUri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    treeUri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            }
            val label = TrackExportHelper.formatTreeUriLabel(context, treeUri)
            applyExportFolder(treeUri.toString(), label)
        }
    }

    val initialHue = remember(settings.customAccentHex) {
        val colorInt = settings.customAccentHex?.toInt()
            ?: Color(settings.themePreset.previewAccentHex).toArgb()
        val hsv = FloatArray(3)
        android.graphics.Color.colorToHSV(colorInt, hsv)
        hsv[0]
    }
    var customHue by remember(initialHue) { mutableFloatStateOf(initialHue) }

    LazyColumn(
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = 12.dp,
            bottom = bottomContentPadding.calculateBottomPadding() + 28.dp
        ),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item(key = "settings_title") {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Image(
                    painter = painterResource(id = R.drawable.ic_qwsturs_avatar_1797080033145),
                    contentDescription = stringResource(R.string.app_name),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .border(1.dp, HairlineWhite, RoundedCornerShape(12.dp))
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column {
                    Text(
                        text = stringResource(R.string.settings_title),
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = "qwsturs music · Кастомизация и оптимизация",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
            }
        }

        // 0. Battery & RAM Eco-Mode Card
        item(key = "eco_mode_section") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .qwstursGlassSurface(
                        shape = RoundedCornerShape(18.dp),
                        accentTint = if (settings.ecoModeEnabled) SuccessGreen else null
                    )
                    .padding(16.dp)
                    .testTag("settings_eco_mode_card")
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(42.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(
                                if (settings.ecoModeEnabled) SuccessGreen.copy(alpha = 0.20f)
                                else MaterialTheme.colorScheme.surfaceVariant
                            )
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.BatterySaver,
                            contentDescription = null,
                            tint = if (settings.ecoModeEnabled) SuccessGreen else TextSecondary
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Эко-режим (батарея и RAM)",
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary
                        )
                        Text(
                            text = if (settings.ecoModeEnabled) {
                                "Активен · максимум автономности"
                            } else {
                                "Авто-экономия в фоне всегда включена"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (settings.ecoModeEnabled) SuccessGreen else TextSecondary
                        )
                    }
                    Switch(
                        checked = settings.ecoModeEnabled,
                        onCheckedChange = onToggleEcoMode,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.Black,
                            checkedTrackColor = SuccessGreen
                        ),
                        modifier = Modifier.testTag("settings_eco_mode_switch")
                    )
                }
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "Отключает фоновые клипы (Video Canvas), облегчает стеклянные слои и анимации, ограничивает предзагрузку до 1 трека и очищает лишний кэш RAM.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
            }
        }

        // 0.5 Auto-Download on Like Card (Wi-Fi / Mobile / Off)
        item(key = "auto_download_on_like_section") {
            SettingsSectionCard(title = "Автоскачивание при лайке") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    AutoDownloadOnLikeMode.entries.forEach { mode ->
                        OptionSelectRow(
                            title = mode.label,
                            subtitle = mode.subtitle,
                            selected = settings.autoDownloadOnLike == mode,
                            onClick = { onSelectAutoDownloadOnLike(mode) },
                            testTag = "settings_auto_dl_like_${mode.name}"
                        )
                    }
                    Text(
                        text = "При любом скачивании трека текст песни тоже сохраняется в офлайн автоматически, а скачанные треки включаются мгновенно без поиска потока.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
            }
        }

        // Services & Multi-Platform Import Entry Card
        item(key = "services_import_entry") {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .qwstursGlassSurface(shape = RoundedCornerShape(18.dp), accentTint = MaterialTheme.colorScheme.primary)
                    .clickable(onClick = onOpenServicesImport)
                    .padding(16.dp)
                    .testTag("settings_open_services_import")
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(42.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.18f))
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Hub,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Сервисы и импорт плейлистов",
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary
                    )
                    Text(
                        text = "Яндекс, SoundCloud, Spotify, YouTube Music, Deezer · порядок 1→2→3",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                    contentDescription = null,
                    tint = TextSecondary
                )
            }
        }

        // Equalizer Quick Entry Card
        item(key = "equalizer_entry") {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .qwstursGlassSurface(shape = RoundedCornerShape(18.dp))
                    .clickable(onClick = onOpenEqualizer)
                    .padding(16.dp)
                    .testTag("settings_open_equalizer")
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(42.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(
                            if (settings.equalizer.enabled) MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)
                            else MaterialTheme.colorScheme.surfaceVariant
                        )
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Tune,
                        contentDescription = null,
                        tint = if (settings.equalizer.enabled) MaterialTheme.colorScheme.primary else TextSecondary
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Эквалайзер и Бас-буст",
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary
                    )
                    Text(
                        text = if (settings.equalizer.enabled) {
                            "Включён · ${settings.equalizer.preset.label}"
                        } else {
                            "Выключен · 5-полосный DSP + системный EQ"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (settings.equalizer.enabled) MaterialTheme.colorScheme.primary else TextSecondary
                    )
                }
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                    contentDescription = null,
                    tint = TextSecondary
                )
            }
        }

        // Dedicated Cloud Sync & Offline Cache Verification Entry Card
        item(key = "cloud_sync_entry") {
            val syncCfg = settings.cloudSync
            val subtitleText = buildString {
                append(syncCfg.interval.label)
                if (syncCfg.interval.intervalHours > 0L && syncCfg.wifiOnly) {
                    append(" · Wi-Fi")
                }
                if (syncCfg.autoVerifyOfflineCache) {
                    append(" · Проверка кэша")
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .qwstursGlassSurface(shape = RoundedCornerShape(18.dp))
                    .clickable(onClick = onOpenCloudSync)
                    .padding(16.dp)
                    .testTag("settings_open_cloud_sync")
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(42.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(
                            if (syncCfg.interval.intervalHours > 0L) MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)
                            else MaterialTheme.colorScheme.surfaceVariant
                        )
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CloudSync,
                        contentDescription = null,
                        tint = if (syncCfg.interval.intervalHours > 0L) MaterialTheme.colorScheme.primary else TextSecondary
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Облачная синхронизация",
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary
                    )
                    Text(
                        text = subtitleText,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (syncCfg.interval.intervalHours > 0L) MaterialTheme.colorScheme.primary else TextSecondary
                    )
                }
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                    contentDescription = null,
                    tint = TextSecondary
                )
            }
        }

        // 1. Fullscreen Player Style Selector
        item(key = "player_style_section") {
            SettingsSectionCard(title = "Стиль полноэкранного плеера") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    PlayerStyle.entries.forEach { style ->
                        val selected = settings.playerStyle == style
                        OptionSelectRow(
                            title = style.label,
                            subtitle = style.subtitle,
                            selected = selected,
                            onClick = { onSelectPlayerStyle(style) },
                            testTag = "settings_player_style_${style.name}"
                        )
                    }
                    CoverColorEverywhereRow(
                        enabled = settings.useCoverColorEverywhere,
                        onToggle = onToggleUseCoverColorEverywhere,
                        testTag = "settings_player_cover_glow_toggle"
                    )
                }
            }
        }

        // 1.5 Fullscreen Player Button Customization
        item(key = "player_buttons_custom_section") {
            SettingsSectionCard(title = "Кнопки полноэкранного плеера") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "Скрывайте или возвращайте любые кнопки плеера",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                            modifier = Modifier.weight(1f)
                        )
                        if (settings.hiddenPlayerElements.isNotEmpty()) {
                            TextButton(onClick = onResetHiddenPlayerElements) {
                                Text("Показать все")
                            }
                        }
                    }
                    PlayerCustomItem.entries.chunked(3).forEach { rowItems ->
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            rowItems.forEach { item ->
                                val visible = !settings.hiddenPlayerElements.contains(item.id)
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(
                                            if (visible) MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)
                                            else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                                        )
                                        .border(
                                            width = if (visible) 1.4.dp else 1.dp,
                                            color = if (visible) MaterialTheme.colorScheme.primary else HairlineWhite,
                                            shape = RoundedCornerShape(12.dp)
                                        )
                                        .clickable { onTogglePlayerElementHidden(item.id) }
                                        .padding(horizontal = 6.dp, vertical = 10.dp)
                                        .testTag("settings_player_btn_${item.id}")
                                ) {
                                    Text(
                                        text = item.label,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (visible) TextPrimary else TextMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            repeat(3 - rowItems.size) {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }

        // 2. Surface Material Selector (Liquid Glass / Graphite / AMOLED)
        item(key = "surface_style_section") {
            SettingsSectionCard(title = "Материал поверхностей") {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    SurfaceStyle.entries.forEach { style ->
                        val selected = settings.surfaceStyle == style
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(14.dp))
                                .background(
                                    if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                                    else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)
                                )
                                .border(
                                    width = if (selected) 1.5.dp else 1.dp,
                                    color = if (selected) MaterialTheme.colorScheme.primary else HairlineWhite,
                                    shape = RoundedCornerShape(14.dp)
                                )
                                .clickable { onSelectSurfaceStyle(style) }
                                .padding(horizontal = 8.dp, vertical = 12.dp)
                                .testTag("settings_surface_${style.name}")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Layers,
                                contentDescription = null,
                                tint = if (selected) MaterialTheme.colorScheme.primary else TextSecondary,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = style.label,
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                                ),
                                color = if (selected) TextPrimary else TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = style.subtitle,
                                style = MaterialTheme.typography.labelSmall,
                                color = TextMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }

        // 3. Expanded Palette Showcase + Custom Accent Studio
        item(key = "palette_section") {
            SettingsSectionCard(title = "Палитра интерфейса (${ThemePreset.entries.size} тем)") {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    items(ThemePreset.entries, key = { it.name }) { preset ->
                        val selected = settings.themePreset == preset
                        val bgPreview = Color(preset.previewBgHex)
                        val accentPreview = Color(preset.previewAccentHex)
                        Column(
                            modifier = Modifier
                                .width(138.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(
                                    Brush.linearGradient(
                                        listOf(bgPreview, accentPreview.copy(alpha = 0.24f))
                                    )
                                )
                                .border(
                                    width = if (selected) 2.dp else 1.dp,
                                    color = if (selected) accentPreview else HairlineWhite,
                                    shape = RoundedCornerShape(16.dp)
                                )
                                .clickable { onSelectTheme(preset) }
                                .padding(12.dp)
                                .testTag("settings_theme_${preset.name}")
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                    Box(
                                        modifier = Modifier
                                            .size(18.dp)
                                            .clip(CircleShape)
                                            .background(bgPreview)
                                            .border(1.dp, HairlineWhite, CircleShape)
                                    )
                                    Box(
                                        modifier = Modifier
                                            .size(18.dp)
                                            .clip(CircleShape)
                                            .background(accentPreview)
                                            .border(1.dp, Color.White.copy(alpha = 0.35f), CircleShape)
                                    )
                                }
                                if (selected) {
                                    Icon(
                                        imageVector = Icons.Rounded.Check,
                                        contentDescription = "Выбрано",
                                        tint = accentPreview,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(10.dp))
                            Text(
                                text = preset.label,
                                style = MaterialTheme.typography.titleSmall,
                                color = TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = preset.subtitle,
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                // Custom Accent Studio (Quick Swatches + Live Hue Slider)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Свой акцентный цвет",
                        style = MaterialTheme.typography.titleSmall,
                        color = TextPrimary
                    )
                    if (settings.customAccentHex != null) {
                        TextButton(
                            onClick = { onSelectCustomAccent(null) },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                            modifier = Modifier.testTag("settings_reset_custom_accent")
                        ) {
                            Text("Сбросить к теме", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    items(CuratedAccentSwatches, key = { it.second }) { (swatchLabel, hex) ->
                        val swatchColor = Color(hex)
                        val isSelected = settings.customAccentHex == hex
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(swatchColor)
                                .border(
                                    width = if (isSelected) 2.5.dp else 1.dp,
                                    color = if (isSelected) Color.White else HairlineWhite,
                                    shape = CircleShape
                                )
                                .clickable {
                                    onSelectCustomAccent(hex)
                                    val hsv = FloatArray(3)
                                    android.graphics.Color.colorToHSV(hex.toInt(), hsv)
                                    customHue = hsv[0]
                                }
                                .testTag("settings_accent_swatch_$hex")
                        ) {
                            if (isSelected) {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = swatchLabel,
                                    tint = Color.Black,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
                val sliderColor = Color(
                    android.graphics.Color.HSVToColor(floatArrayOf(customHue, 0.72f, 0.94f))
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Box(
                        modifier = Modifier
                            .size(22.dp)
                            .clip(CircleShape)
                            .background(sliderColor)
                            .border(1.dp, HairlineWhite, CircleShape)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Slider(
                        value = customHue,
                        onValueChange = { hue ->
                            customHue = hue
                            val rgb = android.graphics.Color.HSVToColor(floatArrayOf(hue, 0.72f, 0.94f))
                            onSelectCustomAccent(rgb.toLong() and 0xFFFFFFFFL)
                        },
                        valueRange = 0f..360f,
                        colors = SliderDefaults.colors(
                            thumbColor = sliderColor,
                            activeTrackColor = sliderColor,
                            inactiveTrackColor = HairlineWhite
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("settings_custom_accent_hue_slider")
                    )
                }

                Spacer(modifier = Modifier.height(14.dp))
                CoverColorEverywhereRow(
                    enabled = settings.useCoverColorEverywhere,
                    onToggle = onToggleUseCoverColorEverywhere,
                    testTag = "settings_palette_cover_color_toggle"
                )
            }
        }

        // 4. Animation Character + Intensity
        item(key = "animation_style_section") {
            SettingsSectionCard(title = "Анимации и физика интерфейса") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    AnimationStyle.entries.forEach { style ->
                        OptionSelectRow(
                            title = style.label,
                            subtitle = style.subtitle,
                            selected = settings.animationStyle == style,
                            onClick = { onSelectAnimationStyle(style) },
                            testTag = "settings_anim_style_${style.name}"
                        )
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = "Интенсивность переходов",
                    style = MaterialTheme.typography.labelMedium,
                    color = TextSecondary,
                    modifier = Modifier.padding(bottom = 8.dp)
                )
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    MotionIntensity.entries.forEach { intensity ->
                        OptionSelectRow(
                            title = intensity.label,
                            selected = settings.motionIntensity == intensity,
                            onClick = { onSelectMotion(intensity) },
                            testTag = "settings_motion_${intensity.name}"
                        )
                    }
                }
            }
        }

        // 4.5 Interface Scale, Corners & List Density + Proxy + Notifications
        item(key = "layout_scale_section") {
            SettingsSectionCard(title = "Масштаб, скругления и списки") {
                Text(
                    text = "Масштаб интерфейса",
                    style = MaterialTheme.typography.labelMedium,
                    color = TextSecondary,
                    modifier = Modifier.padding(bottom = 8.dp)
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    UiScalePreset.entries.forEach { preset ->
                        val selected = abs(settings.uiScale - preset.scaleFactor) < 0.03f
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(
                                    if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)
                                    else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)
                                )
                                .border(
                                    1.dp,
                                    if (selected) MaterialTheme.colorScheme.primary else HairlineWhite,
                                    RoundedCornerShape(10.dp)
                                )
                                .clickable { onSelectUiScale(preset.scaleFactor) }
                                .padding(vertical = 10.dp)
                                .testTag("settings_scale_${preset.name}")
                        ) {
                            Text(
                                text = preset.label,
                                style = MaterialTheme.typography.labelLarge,
                                color = if (selected) MaterialTheme.colorScheme.primary else TextPrimary
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))
                Text(
                    text = "Скругление элементов",
                    style = MaterialTheme.typography.labelMedium,
                    color = TextSecondary,
                    modifier = Modifier.padding(bottom = 8.dp)
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    CornerStyle.entries.forEach { corner ->
                        val selected = settings.cornerStyle == corner
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(
                                    if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)
                                    else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)
                                )
                                .border(
                                    1.dp,
                                    if (selected) MaterialTheme.colorScheme.primary else HairlineWhite,
                                    RoundedCornerShape(10.dp)
                                )
                                .clickable { onSelectCornerStyle(corner) }
                                .padding(vertical = 10.dp, horizontal = 4.dp)
                        ) {
                            Text(
                                text = corner.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (selected) MaterialTheme.colorScheme.primary else TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))
                Text(
                    text = "Плотность списков треков",
                    style = MaterialTheme.typography.labelMedium,
                    color = TextSecondary,
                    modifier = Modifier.padding(bottom = 8.dp)
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    TrackListDensity.entries.forEach { density ->
                        val selected = settings.trackListDensity == density
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(
                                    if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)
                                    else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)
                                )
                                .border(
                                    1.dp,
                                    if (selected) MaterialTheme.colorScheme.primary else HairlineWhite,
                                    RoundedCornerShape(10.dp)
                                )
                                .clickable { onSelectTrackListDensity(density) }
                                .padding(vertical = 10.dp, horizontal = 4.dp)
                        ) {
                            Text(
                                text = density.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (selected) MaterialTheme.colorScheme.primary else TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }

        item(key = "network_proxy_section") {
            SettingsSectionCard(title = "Сеть, прокси и уведомления") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ProxyMode.entries.forEach { mode ->
                        OptionSelectRow(
                            title = mode.label,
                            subtitle = mode.subtitle,
                            selected = settings.proxyMode == mode,
                            onClick = { onSelectProxyMode(mode) },
                            testTag = "settings_proxy_${mode.name}"
                        )
                    }
                    if (settings.proxyMode == ProxyMode.CUSTOM) {
                        var proxyText by remember(settings.customProxyUrl) { mutableStateOf(settings.customProxyUrl) }
                        OutlinedTextField(
                            value = proxyText,
                            onValueChange = {
                                proxyText = it
                                onChangeCustomProxyUrl(it)
                            },
                            label = { Text("Адрес прокси (host:port или socks5://...)") },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Системные уведомления",
                                style = MaterialTheme.typography.titleSmall,
                                color = TextPrimary
                            )
                            Text(
                                text = "Запрашивать разрешение для фонового виджета плеера (Android 13+)",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                        }
                        Switch(
                            checked = settings.promptSystemNotifications,
                            onCheckedChange = onToggleNotificationsPrompt,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color.Black,
                                checkedTrackColor = MaterialTheme.colorScheme.primary
                            )
                        )
                    }
                }
            }
        }

        // 5. Yandex Account Section
        item(key = "account_section") {
            SettingsSectionCard(title = "Аккаунт Яндекс Музыки") {
                if (session.isYandexConnected) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(42.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f))
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CloudDone,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = session.displayName ?: "Аккаунт Яндекса",
                                style = MaterialTheme.typography.titleMedium,
                                color = TextPrimary
                            )
                            Text(
                                text = session.login?.let { "@$it" } ?: "OAuth-токен зашифрован в Keystore",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = onSyncYandex,
                            enabled = !isSyncing,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(46.dp)
                                .testTag("settings_sync_yandex")
                        ) {
                            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(if (isSyncing) "Синхронизация…" else "Синхронизировать")
                        }
                        OutlinedButton(
                            onClick = onDisconnectYandex,
                            shape = RoundedCornerShape(12.dp),
                            border = androidx.compose.foundation.BorderStroke(1.dp, HairlineWhite),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = ErrorRed),
                            modifier = Modifier
                                .height(46.dp)
                                .testTag("settings_disconnect_yandex")
                        ) {
                            Text("Выйти")
                        }
                    }
                } else {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(42.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PersonOutline,
                                contentDescription = null,
                                tint = TextSecondary
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Режим без Яндекса",
                                style = MaterialTheme.typography.titleMedium,
                                color = TextPrimary
                            )
                            Text(
                                text = "Привяжите аккаунт для синхронизации плейлистов в точном порядке",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                    Button(
                        onClick = onConnectYandex,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("settings_connect_yandex")
                    ) {
                        Text("Войти через Яндекс")
                    }
                }
            }
        }

        // 6. Interface Font Selector
        item(key = "font_section") {
            SettingsSectionCard(title = "Шрифт интерфейса") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    FontChoice.entries.forEach { choice ->
                        val selected = settings.fontChoice == choice
                        OptionSelectRow(
                            title = choice.label,
                            selected = selected,
                            fontPreview = choice,
                            onClick = { onSelectFont(choice) },
                            testTag = "settings_font_${choice.name}"
                        )
                    }
                }
            }
        }

        // 7. Smooth Audio Transition (Crossfade)
        item(key = "crossfade_section") {
            SettingsSectionCard(title = "Плавный переход музыки") {
                Text(
                    text = "Плавное затухание и нарастание громкости при любом переключении трека и в конце композиции.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                    modifier = Modifier.padding(bottom = 10.dp)
                )
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    CrossfadeDuration.entries.forEach { option ->
                        OptionSelectRow(
                            title = option.label,
                            selected = settings.crossfadeDuration == option,
                            onClick = { onSelectCrossfade(option) },
                            testTag = "settings_crossfade_${option.name}"
                        )
                    }
                }
            }
        }

        // 8. Audio Quality
        item(key = "quality_section") {
            SettingsSectionCard(title = "Качество аудиопотока") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    AudioQuality.entries.forEach { quality ->
                        OptionSelectRow(
                            title = quality.label,
                            selected = settings.audioQuality == quality,
                            onClick = { onSelectQuality(quality) },
                            testTag = "settings_quality_${quality.name}"
                        )
                    }
                }
            }
        }

        // 9. Video Canvas
        item(key = "video_canvas_section") {
            SettingsSectionCard(title = "Фоновые клипы (Video Canvas)") {
                Text(
                    text = if (settings.ecoModeEnabled) {
                        "Сейчас приостановлены активным Эко-режимом для экономии заряда батареи."
                    } else {
                        "Беззвучный фоновый клип в полноэкранном плеере. Автоматически ставится на паузу при сворачивании."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (settings.ecoModeEnabled) SuccessGreen else TextSecondary,
                    modifier = Modifier.padding(bottom = 10.dp)
                )
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    VideoCanvasMode.entries.forEach { mode ->
                        OptionSelectRow(
                            title = mode.label,
                            selected = settings.videoCanvasMode == mode,
                            onClick = { onSelectVideoCanvas(mode) },
                            testTag = "settings_canvas_${mode.name}"
                        )
                    }
                }
            }
        }

        // 10. Storage & Cache
        item(key = "cache_section") {
            SettingsSectionCard(title = "Кэш и офлайн-загрузки") {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Занято на устройстве",
                            style = MaterialTheme.typography.titleSmall,
                            color = TextPrimary
                        )
                        Text(
                            text = formatBytes(cacheSizeBytes),
                            style = MonoTimeStyle,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    OutlinedButton(
                        onClick = { showClearCacheDialog = true },
                        shape = RoundedCornerShape(12.dp),
                        border = androidx.compose.foundation.BorderStroke(1.dp, HairlineWhite),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = ErrorRed),
                        modifier = Modifier
                            .height(44.dp)
                            .testTag("settings_clear_cache")
                    ) {
                        Icon(Icons.Rounded.DeleteSweep, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Очистить")
                    }
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Папка загрузок: приватное хранилище приложения (/files/tracks)",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted
                )

                Spacer(modifier = Modifier.height(14.dp))
                HorizontalDivider(color = HairlineWhite)
                Spacer(modifier = Modifier.height(14.dp))

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Папка для экспорта (MP3 + обложка)",
                        style = MaterialTheme.typography.titleSmall,
                        color = TextPrimary
                    )
                    Text(
                        text = settings.exportFolderLabel.ifBlank {
                            "По умолчанию: ${TrackExportHelper.DEFAULT_PUBLIC_FOLDER_LABEL}"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (!settings.exportFolderUri.isNullOrBlank()) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            TextSecondary
                        },
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        OutlinedButton(
                            onClick = {
                                val initial = settings.exportFolderUri?.let { runCatching { Uri.parse(it) }.getOrNull() }
                                exportFolderLauncher.launch(initial)
                            },
                            shape = RoundedCornerShape(12.dp),
                            border = androidx.compose.foundation.BorderStroke(1.dp, HairlineWhite),
                            modifier = Modifier
                                .weight(1f)
                                .height(42.dp)
                                .testTag("settings_pick_export_folder")
                        ) {
                            Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Выбрать папку", maxLines = 1)
                        }
                        if (!settings.exportFolderUri.isNullOrBlank()) {
                            TextButton(
                                onClick = { applyExportFolder(null, "") },
                                modifier = Modifier
                                    .height(42.dp)
                                    .testTag("settings_reset_export_folder")
                            ) {
                                Text("Сбросить")
                            }
                        }
                    }
                }
            }
        }

        item(key = "uncensored_and_bypass") {
            SettingsSectionCard(title = "Музыка без цензуры (18+) и обход YouTube") {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Музыка без цензуры (18+)",
                            style = MaterialTheme.typography.titleSmall,
                            color = TextPrimary
                        )
                        Text(
                            text = "Искать незацензуренные версии треков в обход запиканных оригиналов",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                    }
                    androidx.compose.material3.Switch(
                        checked = settings.preferUncensored,
                        onCheckedChange = onTogglePreferUncensored
                    )
                }
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedButton(
                    onClick = onReplaceCurrentUncensored,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Найти 18+ версию для текущего трека")
                }
                Spacer(modifier = Modifier.height(14.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Яндекс Ротор в Моей волне",
                            style = MaterialTheme.typography.titleSmall,
                            color = TextPrimary
                        )
                        Text(
                            text = "Использовать серверный поток Яндекс.Музыки (может содержать 30-сек. превью и цензуру)",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                    }
                    Switch(
                        checked = settings.useYandexRotor,
                        onCheckedChange = { enabled ->
                            if (onToggleUseYandexRotor != null) {
                                onToggleUseYandexRotor(enabled)
                            } else {
                                scope.launch {
                                    (context.applicationContext as? QwstursApp)?.repository?.settingsStore?.setUseYandexRotor(enabled)
                                    Toast.makeText(
                                        context,
                                        if (enabled) "Яндекс Ротор в Моей волне включён"
                                        else "Яндекс Ротор отключён (чистая волна)",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                            }
                        },
                        modifier = Modifier.testTag("settings_use_yandex_rotor")
                    )
                }
                Spacer(modifier = Modifier.height(14.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Обход YouTube без VPN (DoH 1.1.1.1)",
                            style = MaterialTheme.typography.titleSmall,
                            color = TextPrimary
                        )
                        Text(
                            text = "DNS-over-HTTPS для YouTube и SoundCloud без включения VPN (при полной блокировке по IP нужен прокси)",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                    }
                    androidx.compose.material3.Switch(
                        checked = settings.youtubeBypassEnabled,
                        onCheckedChange = onToggleYoutubeBypass
                    )
                }
            }
        }

        item(key = "tg_channel") {
            val context = androidx.compose.ui.platform.LocalContext.current
            val scope = rememberCoroutineScope()
            SettingsSectionCard(
                title = "Сообщество"
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Телеграм-канал @qwstur",
                            style = MaterialTheme.typography.titleSmall,
                            color = TextPrimary
                        )
                        Text(
                            text = "Обновления, релизы и новости — t.me/qwstur",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.primary)
                            .pointerInput(settings.secretSettingsUnlocked) {
                                detectTapGestures(
                                    onTap = {
                                        runCatching {
                                            context.startActivity(
                                                Intent(Intent.ACTION_VIEW, Uri.parse("https://t.me/qwstur"))
                                            )
                                        }
                                    },
                                    onPress = {
                                        var unlocked = false
                                        val waitJob = scope.launch {
                                            delay(5000L)
                                            unlocked = true
                                            onToggleSecretSettingsUnlocked(!settings.secretSettingsUnlocked)
                                        }
                                        tryAwaitRelease()
                                        if (!unlocked) waitJob.cancel()
                                    }
                                )
                            }
                            .padding(horizontal = 16.dp, vertical = 10.dp)
                            .testTag("settings_tg_channel")
                    ) {
                        Text(
                            text = "Открыть ТГК",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                    }
                }
            }
        }

        if (settings.secretSettingsUnlocked) {
            item(key = "secret_settings") {
                SettingsSectionCard(title = "Секретные настройки") {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Аэрогрильные треки 🔥",
                                style = MaterialTheme.typography.titleSmall,
                                color = TextPrimary
                            )
                            Text(
                                text = "Добавляет бодрый аэрогрильный вайб и ремиксы в Мою волну",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                        }
                        androidx.compose.material3.Switch(
                            checked = settings.airfryerModeEnabled,
                            onCheckedChange = onToggleAirfryerMode
                        )
                    }
                    Spacer(modifier = Modifier.height(14.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Отключить Madkid / m1kid (Моткид)",
                                style = MaterialTheme.typography.titleSmall,
                                color = TextPrimary
                            )
                            Text(
                                text = "Полностью убирает все треки Madkid / m1kid и любые фиты с ним",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                        }
                        androidx.compose.material3.Switch(
                            checked = settings.blockMadkidEnabled,
                            onCheckedChange = onToggleBlockMadkid
                        )
                    }
                    Spacer(modifier = Modifier.height(14.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Отключить фонки",
                                style = MaterialTheme.typography.titleSmall,
                                color = TextPrimary
                            )
                            Text(
                                text = "Исключает фонк, дрифт-ремиксы и мемфис-треки из Моей волны",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                        }
                        androidx.compose.material3.Switch(
                            checked = settings.blockPhonkEnabled,
                            onCheckedChange = onToggleBlockPhonk
                        )
                    }
                }
            }
        }
    }

    if (showClearCacheDialog) {
        AlertDialog(
            onDismissRequest = { showClearCacheDialog = false },
            containerColor = GraphiteSurfaceElevated,
            title = { Text("Очистить кэш и загрузки?") },
            text = {
                Text(
                    "Будут удалены скачанные аудиофайлы, кэш обложек и текстов песен. Списки плейлистов и «Мне нравится» сохранятся.",
                    color = TextSecondary
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onClearCache()
                        showClearCacheDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ErrorRed, contentColor = Color.Black),
                    modifier = Modifier.testTag("settings_clear_cache_confirm")
                ) {
                    Text("Очистить")
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearCacheDialog = false }) {
                    Text("Отмена")
                }
            }
        )
    }
}

@Composable
private fun SettingsSectionCard(
    title: String,
    content: @Composable () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .qwstursGlassSurface(shape = RoundedCornerShape(18.dp))
            .padding(16.dp)
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = TextPrimary,
            modifier = Modifier.padding(bottom = 12.dp)
        )
        content()
    }
}

@Composable
private fun OptionSelectRow(
    title: String,
    selected: Boolean,
    onClick: () -> Unit,
    testTag: String,
    subtitle: String? = null,
    fontPreview: FontChoice? = null
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(
                if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f)
            )
            .border(
                width = 1.dp,
                color = if (selected) MaterialTheme.colorScheme.primary else HairlineWhite,
                shape = RoundedCornerShape(12.dp)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp)
            .testTag(testTag)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = if (fontPreview != null) {
                    MaterialTheme.typography.titleSmall.copy(fontFamily = fontFamilyFor(fontPreview))
                } else {
                    MaterialTheme.typography.titleSmall
                },
                color = TextPrimary
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
            }
        }
        if (selected) {
            Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = "Выбрано",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
private fun CoverColorEverywhereRow(
    enabled: Boolean,
    onToggle: (Boolean) -> Unit,
    testTag: String
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(
                if (enabled) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
            )
            .border(
                width = 1.dp,
                color = if (enabled) MaterialTheme.colorScheme.primary.copy(alpha = 0.65f) else HairlineWhite,
                shape = RoundedCornerShape(14.dp)
            )
            .clickable { onToggle(!enabled) }
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .testTag(testTag)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "Цвет обложки везде в интерфейсе",
                style = MaterialTheme.typography.titleSmall,
                color = TextPrimary
            )
            Text(
                text = "Красит акценты, кнопки и фон всех экранов в цвет текущего трека",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Switch(
            checked = enabled,
            onCheckedChange = onToggle
        )
    }
}
