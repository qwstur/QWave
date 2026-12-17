package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.model.AnimationStyle
import com.example.data.model.AppSettings
import com.example.data.model.AudioQuality
import com.example.data.model.AutoDownloadOnLikeMode
import com.example.data.model.CloudSyncSettings
import com.example.data.model.CornerStyle
import com.example.data.model.CrossfadeDuration
import com.example.data.model.EqualizerPreset
import com.example.data.model.EqualizerSettings
import com.example.data.model.FontChoice
import com.example.data.model.MotionIntensity
import com.example.data.model.PlayerStyle
import com.example.data.model.ProxyMode
import com.example.data.model.SurfaceStyle
import com.example.data.model.SyncInterval
import com.example.data.model.ThemePreset
import com.example.data.model.TrackListDensity
import com.example.data.model.VideoCanvasMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "qwsturs_settings"
)

class SettingsStore(private val context: Context) {

    val settingsFlow: Flow<AppSettings> = context.settingsDataStore.data.map { prefs ->
        val preset = prefs[KEY_EQ_PRESET]?.let { runCatching { EqualizerPreset.valueOf(it) }.getOrNull() }
            ?: EqualizerPreset.FLAT
        val bands = prefs[KEY_EQ_BANDS]
            ?.split(",")
            ?.mapNotNull { it.toFloatOrNull()?.coerceIn(-12f, 12f) }
            ?.takeIf { it.size == 5 }
            ?: preset.bandGainsDb

        val syncInterval = prefs[KEY_SYNC_INTERVAL]?.let { runCatching { SyncInterval.valueOf(it) }.getOrNull() }
            ?: SyncInterval.EVERY_6_HOURS

        val customAccent = prefs[KEY_CUSTOM_ACCENT]?.takeIf { it != -1L }

        AppSettings(
            themePreset = prefs[KEY_THEME]?.let { runCatching { ThemePreset.valueOf(it) }.getOrNull() }
                ?: ThemePreset.LIQUID_GLASS,
            surfaceStyle = prefs[KEY_SURFACE_STYLE]?.let { runCatching { SurfaceStyle.valueOf(it) }.getOrNull() }
                ?: SurfaceStyle.LIQUID_GLASS,
            playerStyle = prefs[KEY_PLAYER_STYLE]?.let { runCatching { PlayerStyle.valueOf(it) }.getOrNull() }
                ?: PlayerStyle.IMMERSIVE_WAVEFORM,
            animationStyle = prefs[KEY_ANIMATION_STYLE]?.let { runCatching { AnimationStyle.valueOf(it) }.getOrNull() }
                ?: AnimationStyle.LIQUID_SPRING,
            customAccentHex = customAccent,
            ecoModeEnabled = prefs[KEY_ECO_MODE] ?: false,
            fontChoice = prefs[KEY_FONT]?.let { runCatching { FontChoice.valueOf(it) }.getOrNull() }
                ?: FontChoice.PLUS_JAKARTA,
            audioQuality = prefs[KEY_AUDIO_QUALITY]?.let { runCatching { AudioQuality.valueOf(it) }.getOrNull() }
                ?: AudioQuality.HIGH,
            videoCanvasMode = prefs[KEY_VIDEO_CANVAS]?.let { runCatching { VideoCanvasMode.valueOf(it) }.getOrNull() }
                ?: VideoCanvasMode.WIFI_ONLY,
            motionIntensity = prefs[KEY_MOTION]?.let { runCatching { MotionIntensity.valueOf(it) }.getOrNull() }
                ?: MotionIntensity.FULL,
            crossfadeDuration = prefs[KEY_CROSSFADE]?.let { runCatching { CrossfadeDuration.valueOf(it) }.getOrNull() }
                ?: CrossfadeDuration.FOUR_SEC,
            offlineModeOnly = prefs[KEY_OFFLINE_ONLY] ?: false,
            autoDownloadOnLike = prefs[KEY_AUTO_DOWNLOAD_ON_LIKE]?.let {
                runCatching { AutoDownloadOnLikeMode.valueOf(it) }.getOrNull()
            } ?: AutoDownloadOnLikeMode.OFF,
            uiScale = (prefs[KEY_UI_SCALE] ?: 1.0f).coerceIn(0.85f, 1.25f),
            cornerStyle = prefs[KEY_CORNER_STYLE]?.let { runCatching { CornerStyle.valueOf(it) }.getOrNull() }
                ?: CornerStyle.BALANCED,
            trackListDensity = prefs[KEY_LIST_DENSITY]?.let { runCatching { TrackListDensity.valueOf(it) }.getOrNull() }
                ?: TrackListDensity.COMFORTABLE,
            proxyMode = prefs[KEY_PROXY_MODE]?.let { runCatching { ProxyMode.valueOf(it) }.getOrNull() }
                ?: ProxyMode.AUTO,
            customProxyUrl = prefs[KEY_PROXY_URL] ?: "127.0.0.1:7890",
            promptSystemNotifications = prefs[KEY_PROMPT_NOTIFS] ?: false,
            useCoverColorEverywhere = prefs[KEY_COVER_COLOR_EVERYWHERE] ?: false,
            preferUncensored = prefs[KEY_PREFER_UNCENSORED] ?: true,
            useYandexRotor = prefs[KEY_USE_YANDEX_ROTOR] ?: false,
            youtubeBypassEnabled = prefs[KEY_YT_BYPASS] ?: true,
            secretSettingsUnlocked = prefs[KEY_SECRET_UNLOCKED] ?: false,
            airfryerModeEnabled = prefs[KEY_AIRFRYER_MODE] ?: false,
            blockMadkidEnabled = prefs[KEY_BLOCK_MADKID] ?: false,
            blockPhonkEnabled = prefs[KEY_BLOCK_PHONK] ?: false,
            hiddenPlayerElements = prefs[KEY_HIDDEN_PLAYER_ELEMENTS] ?: emptySet(),
            exportFolderUri = prefs[KEY_EXPORT_FOLDER_URI]?.takeIf { it.isNotBlank() },
            exportFolderLabel = prefs[KEY_EXPORT_FOLDER_LABEL].orEmpty(),
            equalizer = EqualizerSettings(
                enabled = prefs[KEY_EQ_ENABLED] ?: false,
                preset = preset,
                bandGainsDb = bands,
                bassBoostStrength = (prefs[KEY_EQ_BASS] ?: preset.defaultBassBoost).coerceIn(0f, 1f),
                useSystemFx = prefs[KEY_EQ_SYSTEM_FX] ?: false
            ),
            cloudSync = CloudSyncSettings(
                interval = syncInterval,
                wifiOnly = prefs[KEY_SYNC_WIFI_ONLY] ?: true,
                autoVerifyOfflineCache = prefs[KEY_SYNC_AUTO_VERIFY] ?: true,
                lastSyncTimestampMs = prefs[KEY_SYNC_LAST_TS] ?: 0L,
                lastCacheCheckTimestampMs = prefs[KEY_CACHE_CHECK_TS] ?: 0L,
                lastCacheVerificationSummary = prefs[KEY_CACHE_CHECK_SUMMARY] ?: ""
            )
        )
    }

    suspend fun setThemePreset(preset: ThemePreset) {
        context.settingsDataStore.edit { it[KEY_THEME] = preset.name }
    }

    suspend fun setSurfaceStyle(style: SurfaceStyle) {
        context.settingsDataStore.edit { it[KEY_SURFACE_STYLE] = style.name }
    }

    suspend fun setPlayerStyle(style: PlayerStyle) {
        context.settingsDataStore.edit { it[KEY_PLAYER_STYLE] = style.name }
    }

    suspend fun setAnimationStyle(style: AnimationStyle) {
        context.settingsDataStore.edit { it[KEY_ANIMATION_STYLE] = style.name }
    }

    suspend fun setCustomAccentHex(accentHex: Long?) {
        context.settingsDataStore.edit { it[KEY_CUSTOM_ACCENT] = accentHex ?: -1L }
    }

    suspend fun setEcoModeEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { it[KEY_ECO_MODE] = enabled }
    }

    suspend fun setFontChoice(font: FontChoice) {
        context.settingsDataStore.edit { it[KEY_FONT] = font.name }
    }

    suspend fun setAudioQuality(quality: AudioQuality) {
        context.settingsDataStore.edit { it[KEY_AUDIO_QUALITY] = quality.name }
    }

    suspend fun setVideoCanvasMode(mode: VideoCanvasMode) {
        context.settingsDataStore.edit { it[KEY_VIDEO_CANVAS] = mode.name }
    }

    suspend fun setMotionIntensity(intensity: MotionIntensity) {
        context.settingsDataStore.edit { it[KEY_MOTION] = intensity.name }
    }

    suspend fun setCrossfadeDuration(duration: CrossfadeDuration) {
        context.settingsDataStore.edit { it[KEY_CROSSFADE] = duration.name }
    }

    suspend fun setOfflineModeOnly(enabled: Boolean) {
        context.settingsDataStore.edit { it[KEY_OFFLINE_ONLY] = enabled }
    }

    suspend fun setAutoDownloadOnLike(mode: AutoDownloadOnLikeMode) {
        context.settingsDataStore.edit { it[KEY_AUTO_DOWNLOAD_ON_LIKE] = mode.name }
    }

    suspend fun setUiScale(scale: Float) {
        context.settingsDataStore.edit { it[KEY_UI_SCALE] = scale.coerceIn(0.85f, 1.25f) }
    }

    suspend fun setCornerStyle(style: CornerStyle) {
        context.settingsDataStore.edit { it[KEY_CORNER_STYLE] = style.name }
    }

    suspend fun setTrackListDensity(density: TrackListDensity) {
        context.settingsDataStore.edit { it[KEY_LIST_DENSITY] = density.name }
    }

    suspend fun setProxyMode(mode: ProxyMode) {
        context.settingsDataStore.edit { it[KEY_PROXY_MODE] = mode.name }
    }

    suspend fun setCustomProxyUrl(url: String) {
        context.settingsDataStore.edit { it[KEY_PROXY_URL] = url.trim() }
    }

    suspend fun setPromptSystemNotifications(enabled: Boolean) {
        context.settingsDataStore.edit { it[KEY_PROMPT_NOTIFS] = enabled }
    }

    suspend fun setUseCoverColorEverywhere(enabled: Boolean) {
        context.settingsDataStore.edit { it[KEY_COVER_COLOR_EVERYWHERE] = enabled }
    }

    suspend fun setPreferUncensored(enabled: Boolean) {
        context.settingsDataStore.edit { it[KEY_PREFER_UNCENSORED] = enabled }
    }

    suspend fun setUseYandexRotor(enabled: Boolean) {
        context.settingsDataStore.edit { it[KEY_USE_YANDEX_ROTOR] = enabled }
    }

    suspend fun setYoutubeBypassEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { it[KEY_YT_BYPASS] = enabled }
    }

    suspend fun setSecretSettingsUnlocked(unlocked: Boolean) {
        context.settingsDataStore.edit { it[KEY_SECRET_UNLOCKED] = unlocked }
    }

    suspend fun setAirfryerModeEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { it[KEY_AIRFRYER_MODE] = enabled }
    }

    suspend fun setBlockMadkidEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { it[KEY_BLOCK_MADKID] = enabled }
    }

    suspend fun setBlockPhonkEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { it[KEY_BLOCK_PHONK] = enabled }
    }

    suspend fun setHiddenPlayerElements(hidden: Set<String>) {
        context.settingsDataStore.edit { it[KEY_HIDDEN_PLAYER_ELEMENTS] = hidden }
    }

    suspend fun togglePlayerElementHidden(id: String) {
        context.settingsDataStore.edit { prefs ->
            val current = prefs[KEY_HIDDEN_PLAYER_ELEMENTS]?.toMutableSet() ?: mutableSetOf()
            if (!current.add(id)) current.remove(id)
            prefs[KEY_HIDDEN_PLAYER_ELEMENTS] = current
        }
    }

    suspend fun setExportFolder(uri: String?, label: String) {
        context.settingsDataStore.edit { prefs ->
            val cleanUri = uri?.trim().orEmpty()
            if (cleanUri.isEmpty()) {
                prefs.remove(KEY_EXPORT_FOLDER_URI)
                prefs.remove(KEY_EXPORT_FOLDER_LABEL)
            } else {
                prefs[KEY_EXPORT_FOLDER_URI] = cleanUri
                prefs[KEY_EXPORT_FOLDER_LABEL] = label.trim()
            }
        }
    }

    suspend fun getWaveFeedbackCooldowns(): Map<String, Long> {
        val raw = context.settingsDataStore.data.map { it[KEY_WAVE_FEEDBACK_JSON] }.first() ?: return emptyMap()
        return runCatching {
            val obj = org.json.JSONObject(raw)
            val now = System.currentTimeMillis()
            buildMap {
                obj.keys().forEach { k ->
                    val entry = obj.optJSONObject(k) ?: return@forEach
                    val until = entry.optLong("nextEligibleAt", 0L)
                    if (until > now) put(k, until)
                }
            }
        }.getOrDefault(emptyMap())
    }

    suspend fun recordWaveFeedback(artist: String, title: String, isFastSkip: Boolean) {
        val key = "${artist.lowercase().trim()}|${title.lowercase().trim()}"
        if (key == "|") return
        context.settingsDataStore.edit { prefs ->
            val obj = runCatching {
                org.json.JSONObject(prefs[KEY_WAVE_FEEDBACK_JSON] ?: "{}")
            }.getOrDefault(org.json.JSONObject())
            val prev = obj.optJSONObject(key) ?: org.json.JSONObject()
            if (isFastSkip) {
                val nextCount = prev.optInt("skipCount", 0) + 1
                // 1st fast skip: 1-2 days cooldown; 2nd+ fast skip: 7 days cooldown (not permanent)
                val cooldownMs = if (nextCount == 1) {
                    ((1.0 + Math.random()) * 86_400_000.0).toLong()
                } else {
                    7L * 86_400_000L
                }
                obj.put(
                    key,
                    org.json.JSONObject().apply {
                        put("skipCount", nextCount)
                        put("nextEligibleAt", System.currentTimeMillis() + cooldownMs)
                    }
                )
            } else {
                obj.put(
                    key,
                    org.json.JSONObject().apply {
                        put("skipCount", 0)
                        put("nextEligibleAt", 0L)
                    }
                )
            }
            prefs[KEY_WAVE_FEEDBACK_JSON] = obj.toString()
        }
    }

    suspend fun updateEqualizer(eq: EqualizerSettings) {
        context.settingsDataStore.edit { prefs ->
            prefs[KEY_EQ_ENABLED] = eq.enabled
            prefs[KEY_EQ_PRESET] = eq.preset.name
            prefs[KEY_EQ_BANDS] = eq.bandGainsDb.take(5).joinToString(",") { "%.2f".format(java.util.Locale.US, it) }
            prefs[KEY_EQ_BASS] = eq.bassBoostStrength.coerceIn(0f, 1f)
            prefs[KEY_EQ_SYSTEM_FX] = eq.useSystemFx
        }
    }

    suspend fun updateCloudSync(sync: CloudSyncSettings) {
        context.settingsDataStore.edit { prefs ->
            prefs[KEY_SYNC_INTERVAL] = sync.interval.name
            prefs[KEY_SYNC_WIFI_ONLY] = sync.wifiOnly
            prefs[KEY_SYNC_AUTO_VERIFY] = sync.autoVerifyOfflineCache
            if (sync.lastSyncTimestampMs > 0L) prefs[KEY_SYNC_LAST_TS] = sync.lastSyncTimestampMs
            if (sync.lastCacheCheckTimestampMs > 0L) prefs[KEY_CACHE_CHECK_TS] = sync.lastCacheCheckTimestampMs
            if (sync.lastCacheVerificationSummary.isNotBlank()) {
                prefs[KEY_CACHE_CHECK_SUMMARY] = sync.lastCacheVerificationSummary
            }
        }
    }

    suspend fun recordSyncCompleted(timestampMs: Long) {
        context.settingsDataStore.edit { it[KEY_SYNC_LAST_TS] = timestampMs }
    }

    suspend fun recordCacheVerification(timestampMs: Long, summary: String) {
        context.settingsDataStore.edit {
            it[KEY_CACHE_CHECK_TS] = timestampMs
            it[KEY_CACHE_CHECK_SUMMARY] = summary
        }
    }

    companion object {
        private val KEY_THEME = stringPreferencesKey("theme_preset")
        private val KEY_SURFACE_STYLE = stringPreferencesKey("surface_style")
        private val KEY_PLAYER_STYLE = stringPreferencesKey("player_style")
        private val KEY_ANIMATION_STYLE = stringPreferencesKey("animation_style")
        private val KEY_CUSTOM_ACCENT = longPreferencesKey("custom_accent_hex")
        private val KEY_ECO_MODE = booleanPreferencesKey("eco_mode_enabled")
        private val KEY_FONT = stringPreferencesKey("font_choice")
        private val KEY_AUDIO_QUALITY = stringPreferencesKey("audio_quality")
        private val KEY_VIDEO_CANVAS = stringPreferencesKey("video_canvas_mode")
        private val KEY_MOTION = stringPreferencesKey("motion_intensity")
        private val KEY_CROSSFADE = stringPreferencesKey("crossfade_duration")
        private val KEY_OFFLINE_ONLY = booleanPreferencesKey("offline_mode_only")
        private val KEY_AUTO_DOWNLOAD_ON_LIKE = stringPreferencesKey("auto_download_on_like")
        private val KEY_UI_SCALE = floatPreferencesKey("ui_scale")
        private val KEY_CORNER_STYLE = stringPreferencesKey("corner_style")
        private val KEY_LIST_DENSITY = stringPreferencesKey("track_list_density")
        private val KEY_PROXY_MODE = stringPreferencesKey("proxy_mode")
        private val KEY_PROXY_URL = stringPreferencesKey("custom_proxy_url")
        private val KEY_PROMPT_NOTIFS = booleanPreferencesKey("prompt_system_notifications")
        private val KEY_COVER_COLOR_EVERYWHERE = booleanPreferencesKey("use_cover_color_everywhere")
        private val KEY_PREFER_UNCENSORED = booleanPreferencesKey("prefer_uncensored")
        private val KEY_USE_YANDEX_ROTOR = booleanPreferencesKey("use_yandex_rotor")
        private val KEY_YT_BYPASS = booleanPreferencesKey("youtube_bypass_enabled")
        private val KEY_SECRET_UNLOCKED = booleanPreferencesKey("secret_settings_unlocked")
        private val KEY_AIRFRYER_MODE = booleanPreferencesKey("airfryer_mode_enabled")
        private val KEY_BLOCK_MADKID = booleanPreferencesKey("block_madkid_enabled")
        private val KEY_BLOCK_PHONK = booleanPreferencesKey("block_phonk_enabled")
        private val KEY_HIDDEN_PLAYER_ELEMENTS = stringSetPreferencesKey("hidden_player_elements")
        private val KEY_EXPORT_FOLDER_URI = stringPreferencesKey("export_folder_uri")
        private val KEY_EXPORT_FOLDER_LABEL = stringPreferencesKey("export_folder_label")
        private val KEY_WAVE_FEEDBACK_JSON = stringPreferencesKey("wave_feedback_json")
        private val KEY_EQ_ENABLED = booleanPreferencesKey("eq_enabled")
        private val KEY_EQ_PRESET = stringPreferencesKey("eq_preset")
        private val KEY_EQ_BANDS = stringPreferencesKey("eq_bands")
        private val KEY_EQ_BASS = floatPreferencesKey("eq_bass_boost")
        private val KEY_EQ_SYSTEM_FX = booleanPreferencesKey("eq_use_system_fx")
        private val KEY_SYNC_INTERVAL = stringPreferencesKey("cloud_sync_interval")
        private val KEY_SYNC_WIFI_ONLY = booleanPreferencesKey("cloud_sync_wifi_only")
        private val KEY_SYNC_AUTO_VERIFY = booleanPreferencesKey("cloud_sync_auto_verify")
        private val KEY_SYNC_LAST_TS = longPreferencesKey("cloud_sync_last_ts")
        private val KEY_CACHE_CHECK_TS = longPreferencesKey("cache_check_last_ts")
        private val KEY_CACHE_CHECK_SUMMARY = stringPreferencesKey("cache_check_summary")
    }
}
