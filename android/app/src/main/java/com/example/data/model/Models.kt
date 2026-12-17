package com.example.data.model

enum class ThemePreset(
    val label: String,
    val subtitle: String,
    val previewAccentHex: Long,
    val previewBgHex: Long
) {
    YANDEX_AMBER("Яндекс Жёлтый", "Чёрный уголь и жёлтый акцент", 0xFFFED42B, 0xFF0B0B0D),
    DYNAMIC_AMBER("Динамическая", "Цвет обложки + янтарь", 0xFFF2B84B, 0xFF101216),
    LIQUID_GLASS("Жидкое стекло", "Прохладный хрусталь и блики", 0xFF7CC4FA, 0xFF0A0D13),
    AMOLED_PURE("Чистый AMOLED", "Абсолютный чёрный + белый неон", 0xFFF4F6FA, 0xFF000000),
    DEEP_OCEAN("Глубокий океан", "Морской индиго и циан", 0xFF38BDF8, 0xFF07111A),
    MIDNIGHT_EMERALD("Изумрудная ночь", "Хвойный графит и изумруд", 0xFF34D399, 0xFF081410),
    SAKURA_DUSK("Сумеречная сакура", "Тёплый сливовый и розовый кварц", 0xFFF472B6, 0xFF140C12),
    SUNSET_AMBER("Закатный янтарь", "Медный коралл и тёплый уголь", 0xFFFB923C, 0xFF160E0A),
    CRIMSON_VELVET("Бархатный рубин", "Тёмный бордо и алый акцент", 0xFFFB7185, 0xFF150A0E),
    ARCTIC_SLATE("Арктический сланец", "Сдержанный стальной минимализм", 0xFF94A3B8, 0xFF0E1217),
    GRAPHITE_AMBER("Графит и янтарь", "Строгий графит без окраски фона", 0xFFF2B84B, 0xFF111214),
    GRAPHITE_TEAL("Графит и бирюза", "Глубокий графит + холодная бирюза", 0xFF4FD1C5, 0xFF101315)
}

enum class SurfaceStyle(val label: String, val subtitle: String) {
    LIQUID_GLASS("Жидкое стекло", "Полупрозрачные слои и световой блик"),
    GRAPHITE("Графит", "Плотные тактильные поверхности"),
    AMOLED("AMOLED", "Чистый чёрный фон для OLED-экранов")
}

enum class PlayerStyle(val label: String, val subtitle: String) {
    IMMERSIVE_WAVEFORM("Волна во весь экран", "Обложка до краёв и звуковая волна"),
    VINYL_DISC("Виниловая пластинка", "Крутящийся винил с обложкой в центре"),
    LIQUID_GLASS("Жидкое стекло", "Парящие стеклянные панели и свечение"),
    CLASSIC("Классический", "Сбалансированная карточка обложки")
}

enum class CornerStyle(val label: String, val multiplier: Float) {
    SOFT("Мягкие", 1.35f),
    BALANCED("Сбалансированные", 1.0f),
    SHARP("Чёткие", 0.45f)
}

enum class TrackListDensity(val label: String, val verticalDp: Int, val coverDp: Int) {
    COMPACT("Компактный", 5, 40),
    COMFORTABLE("Обычный", 8, 48),
    SPACIOUS("Просторный", 12, 56)
}

enum class UiScalePreset(val label: String, val scaleFactor: Float) {
    COMPACT("90%", 0.90f),
    DEFAULT("100%", 1.00f),
    LARGE("110%", 1.10f),
    XLARGE("118%", 1.18f)
}

enum class ProxyMode(val label: String, val subtitle: String) {
    AUTO("Авто (системный)", "Использовать системный прокси или напрямую"),
    CUSTOM("Свой прокси", "Указать локальный HTTP/SOCKS прокси"),
    DIRECT("Напрямую", "Игнорировать прокси")
}

enum class AnimationStyle(val label: String, val subtitle: String) {
    LIQUID_SPRING("Жидкие пружины", "Плавная физика и мягкий отклик"),
    CRISP_M3("Чёткие M3", "Быстрые и аккуратные переходы"),
    MINIMAL("Минимум анимаций", "Максимум скорости и заряда батареи")
}

enum class FontChoice(val label: String) {
    PLUS_JAKARTA("Plus Jakarta Sans"),
    SPACE_GROTESK("Space Grotesk"),
    MANROPE("Manrope"),
    MINECRAFT("Minecraft"),
    TERRARIA("Terraria")
}

enum class AudioQuality(val label: String, val targetBitrateKbps: Int) {
    HIGH("Высокое (256+ кбит/с)", 256),
    BALANCED("Сбалансированное (128 кбит/с)", 128),
    DATA_SAVER("Экономия трафика (64 кбит/с)", 64)
}

enum class VideoCanvasMode(val label: String) {
    ALWAYS("Включено всегда"),
    WIFI_ONLY("Только по Wi-Fi"),
    OFF("Выключено")
}

enum class MotionIntensity(val label: String) {
    FULL("Полные (120fps spring)"),
    REDUCED("Сдержанные"),
    MINIMAL("Минимум движения")
}

enum class StreamSource(val label: String) {
    LOCAL_CACHE("Офлайн-кэш"),
    YANDEX_DIRECT("Яндекс Музыка"),
    HITMO("Hitmo · MP3"),
    SAAVN("Saavn · AAC"),
    INNERTUBE("YouTube Music"),
    SOUNDCLOUD("SoundCloud"),
    PIPED("Piped · YT Music"),
    INVIDIOUS("Invidious · YT"),
    AUDIUS("Audius"),
    UNKNOWN("Онлайн")
}

enum class TrackUnavailableKind(val badgeLabel: String) {
    GEO_BLOCKED("Недоступен в регионе"),
    NOT_FOUND("Не найден"),
    SOURCE_ERROR("Ошибка источника")
}

data class TrackUnavailableInfo(
    val kind: TrackUnavailableKind,
    val detailMessage: String,
    val httpCode: Int? = null
)

class StreamResolutionException(
    val unavailableInfo: TrackUnavailableInfo
) : Exception(unavailableInfo.detailMessage)

enum class RepeatModeState {
    OFF,
    ALL,
    ONE
}

data class Track(
    val id: String,
    val yandexId: String? = null,
    val youtubeVideoId: String? = null,
    val title: String,
    val artist: String,
    val album: String = "",
    val durationMs: Long = 0L,
    val coverUrl: String? = null,
    val isLiked: Boolean = false,
    val localFilePath: String? = null,
    val fileSizeBytes: Long = 0L,
    val source: String = "LOCAL",
    val addedAt: Long = System.currentTimeMillis()
) {
    val isDownloaded: Boolean
        get() = !localFilePath.isNullOrBlank()
}

data class Playlist(
    val id: String,
    val yandexKind: Long? = null,
    val yandexOwnerUid: String? = null,
    val title: String,
    val description: String = "",
    val coverUrl: String? = null,
    val trackCount: Int = 0,
    val isLikedCollection: Boolean = false,
    val isYandex: Boolean = false,
    val updatedAt: Long = System.currentTimeMillis(),
    val customAccentHex: Long? = null,
    val customGradientHex: Long? = null,
    val customIconKey: String? = null,
    val sourceService: String = "LOCAL"
)

data class LrcWord(
    val timeMs: Long,
    val text: String
)

data class LrcLine(
    val timeMs: Long,
    val text: String,
    val words: List<LrcWord> = emptyList()
)

data class LyricsData(
    val trackId: String,
    val syncedLines: List<LrcLine>,
    val plainLyrics: String?,
    val isInstrumental: Boolean = false
) {
    val hasSynced: Boolean get() = syncedLines.isNotEmpty()
    val hasAnyLyrics: Boolean get() = syncedLines.isNotEmpty() || !plainLyrics.isNullOrBlank() || isInstrumental
}

data class ResolvedStream(
    val audioUrl: String,
    val videoCanvasUrl: String? = null,
    val videoCanvasUserAgent: String? = null,
    val audioUserAgent: String? = null,
    val source: StreamSource,
    val youtubeVideoId: String? = null,
    val mimeType: String? = null
)

data class LyricSnippetHit(
    val track: Track,
    val matchedLine: String,
    val source: String
)

data class AlbumSummary(
    val title: String,
    val artist: String,
    val coverUrl: String?,
    val tracks: List<Track>
)

data class ArtistProfile(
    val name: String,
    val avatarUrl: String?,
    val topTracks: List<Track>,
    val albums: List<AlbumSummary>,
    val relatedArtists: List<String>
)

data class UserSession(
    val isYandexConnected: Boolean = false,
    val isGuestMode: Boolean = false,
    val yandexUid: String? = null,
    val displayName: String? = null,
    val login: String? = null
) {
    val hasEnteredApp: Boolean
        get() = isYandexConnected || isGuestMode
}

enum class EqualizerPreset(
    val label: String,
    val bandGainsDb: List<Float>,
    val defaultBassBoost: Float
) {
    FLAT("Ровный", listOf(0f, 0f, 0f, 0f, 0f), 0f),
    ROCK("Рок", listOf(5.0f, 3.0f, -1.5f, 3.5f, 5.5f), 0.25f),
    POP("Поп", listOf(-1.0f, 2.5f, 4.5f, 2.0f, -1.0f), 0.15f),
    CLASSICAL("Классика", listOf(4.5f, 2.0f, -1.0f, 2.5f, 4.0f), 0.0f),
    BASS_BOOST("Бас-буст", listOf(7.5f, 4.5f, 0.0f, 1.0f, 2.0f), 0.75f),
    VOCAL("Вокал", listOf(-2.0f, 1.5f, 5.0f, 3.5f, 0.5f), 0.0f),
    CUSTOM("Свой", listOf(0f, 0f, 0f, 0f, 0f), 0f)
}

data class EqualizerSettings(
    val enabled: Boolean = false,
    val preset: EqualizerPreset = EqualizerPreset.FLAT,
    val bandGainsDb: List<Float> = listOf(0f, 0f, 0f, 0f, 0f),
    val bassBoostStrength: Float = 0f,
    val useSystemFx: Boolean = false
)

data class StorageStats(
    val audioBytes: Long = 0L,
    val imageCacheBytes: Long = 0L,
    val lyricsCount: Int = 0,
    val downloadedTrackCount: Int = 0,
    val deviceFreeBytes: Long = 0L,
    val deviceTotalBytes: Long = 1L
) {
    val totalAppBytes: Long get() = audioBytes + imageCacheBytes
}

enum class SyncInterval(val label: String, val intervalHours: Long) {
    MANUAL("Только вручную", 0L),
    EVERY_1_HOUR("Каждый час", 1L),
    EVERY_6_HOURS("Каждые 6 часов", 6L),
    EVERY_12_HOURS("Каждые 12 часов", 12L),
    DAILY("Раз в день", 24L)
}

data class CloudSyncSettings(
    val interval: SyncInterval = SyncInterval.EVERY_6_HOURS,
    val wifiOnly: Boolean = true,
    val autoVerifyOfflineCache: Boolean = true,
    val lastSyncTimestampMs: Long = 0L,
    val lastCacheCheckTimestampMs: Long = 0L,
    val lastCacheVerificationSummary: String = ""
)

enum class WaveCharacter(val label: String, val rotorDiversity: String, val searchHint: String) {
    FAVORITE("Любимое", "favorite", "favorite hits"),
    DISCOVER("Незнакомое", "discover", "indie alternative fresh"),
    POPULAR("Популярное", "popular", "top chart hits 2025"),
    SHAKE_UP("Встряхнуть", "default", "eclectic electronic rock hip hop")
}

enum class WaveMood(val label: String, val rotorEnergy: String, val searchHint: String) {
    ENERGETIC("Бодрое", "active", "energetic upbeat electronic pop"),
    HAPPY("Весёлое", "fun", "happy feel good dance pop"),
    CALM("Спокойное", "calm", "chill lo-fi ambient acoustic"),
    SAD("Грустное", "sad", "melancholic indie slow emotional")
}

enum class WaveActivity(val label: String, val rotorStation: String, val searchHint: String) {
    WORK("Для работы", "activity:work", "focus instrumental lo-fi deep study"),
    DRIVE("В дорогу", "activity:driving", "night drive synthwave indie rock"),
    WORKOUT("Тренировка", "activity:workout", "workout phonk energetic bass gym")
}

data class WaveTuning(
    val character: WaveCharacter? = null,
    val mood: WaveMood? = null,
    val activity: WaveActivity? = null,
    val excludeLiked: Boolean = false
) {
    val summaryLabel: String
        get() = listOfNotNull(
            character?.label,
            mood?.label,
            activity?.label,
            if (excludeLiked) "Без лайкнутых" else null
        )
            .joinToString(" · ")
            .ifBlank { "По вашим вкусам" }
}

data class HomeMixCard(
    val id: String,
    val title: String,
    val subtitle: String,
    val queryHint: String,
    val accentHex: Long,
    val coverUrl: String? = null
)

data class ArtistSpotlight(
    val name: String,
    val genreHint: String,
    val avatarUrl: String? = null
)

data class CacheVerificationReport(
    val verifiedCount: Int,
    val repairedRecords: Int,
    val removedOrphanFiles: Int,
    val totalAudioBytes: Long,
    val summary: String
)

enum class CrossfadeDuration(val label: String, val durationMs: Long) {
    OFF("Выключен", 0L),
    TWO_SEC("2 сек · быстрый", 2_000L),
    FOUR_SEC("4 сек · плавный", 4_000L),
    SIX_SEC("6 сек · мягкий", 6_000L),
    EIGHT_SEC("8 сек · глубокий", 8_000L)
}

enum class AutoDownloadOnLikeMode(val label: String, val subtitle: String) {
    OFF("Выключено", "Треки скачиваются только вручную"),
    WIFI_ONLY("Только по Wi-Fi", "Лайкнутые треки и тексты сохраняются по Wi-Fi"),
    ALWAYS("Wi-Fi и мобильная сеть", "Сразу сохранять любой лайкнутый трек офлайн")
}

enum class PlayerCustomItem(val id: String, val label: String) {
    SOURCE_BADGE("source-badge", "Источник"),
    DOWNLOAD("download", "Скачать"),
    EXPORT_MP3("export-mp3", "Скачать MP3"),
    LIKE("like", "Лайк"),
    SHUFFLE("shuffle", "Перемешать"),
    REPEAT("repeat", "Повтор"),
    SPEED("speed", "Скорость"),
    QUEUE("queue", "Очередь"),
    EQUALIZER("equalizer", "Эквалайзер"),
    LYRICS_TOGGLE("lyrics-toggle", "Кнопка Текст"),
    KARAOKE("karaoke", "Караоке"),
    STOP("stop", "Стоп (альбомн.)")
}

data class AppSettings(
    val themePreset: ThemePreset = ThemePreset.LIQUID_GLASS,
    val surfaceStyle: SurfaceStyle = SurfaceStyle.LIQUID_GLASS,
    val playerStyle: PlayerStyle = PlayerStyle.IMMERSIVE_WAVEFORM,
    val animationStyle: AnimationStyle = AnimationStyle.LIQUID_SPRING,
    val customAccentHex: Long? = null,
    val ecoModeEnabled: Boolean = false,
    val fontChoice: FontChoice = FontChoice.PLUS_JAKARTA,
    val audioQuality: AudioQuality = AudioQuality.HIGH,
    val crossfadeDuration: CrossfadeDuration = CrossfadeDuration.FOUR_SEC,
    val videoCanvasMode: VideoCanvasMode = VideoCanvasMode.WIFI_ONLY,
    val motionIntensity: MotionIntensity = MotionIntensity.FULL,
    val offlineModeOnly: Boolean = false,
    val autoDownloadOnLike: AutoDownloadOnLikeMode = AutoDownloadOnLikeMode.OFF,
    val uiScale: Float = 1.0f,
    val cornerStyle: CornerStyle = CornerStyle.BALANCED,
    val trackListDensity: TrackListDensity = TrackListDensity.COMFORTABLE,
    val proxyMode: ProxyMode = ProxyMode.DIRECT,
    val customProxyUrl: String = "127.0.0.1:7890",
    val promptSystemNotifications: Boolean = false,
    val useCoverColorEverywhere: Boolean = false,
    val preferUncensored: Boolean = true,
    val useYandexRotor: Boolean = false,
    val youtubeBypassEnabled: Boolean = true,
    val secretSettingsUnlocked: Boolean = false,
    val airfryerModeEnabled: Boolean = false,
    val blockMadkidEnabled: Boolean = false,
    val blockPhonkEnabled: Boolean = false,
    val hiddenPlayerElements: Set<String> = emptySet(),
    val exportFolderUri: String? = null,
    val exportFolderLabel: String = "",
    val equalizer: EqualizerSettings = EqualizerSettings(),
    val cloudSync: CloudSyncSettings = CloudSyncSettings()
)

data class SyncProgress(
    val isSyncing: Boolean = false,
    val statusMessage: String = "",
    val progress: Float = 0f,
    val error: String? = null
)

data class DownloadTaskState(
    val trackId: String,
    val progress: Float = 0f,
    val isDownloading: Boolean = false,
    val error: String? = null
)

fun upgradeArtworkUrl(rawUrl: String?): String? {
    val trimmed = rawUrl?.trim()?.takeIf { it.isNotBlank() } ?: return null
    if (!trimmed.startsWith("http://", ignoreCase = true) && !trimmed.startsWith("https://", ignoreCase = true)) {
        return trimmed
    }
    var url = trimmed
    if (url.contains("piped", ignoreCase = true) && url.contains("host=")) {
        runCatching {
            val uri = android.net.Uri.parse(url)
            val host = uri.getQueryParameter("host")
            val path = uri.encodedPath ?: ""
            if (!host.isNullOrBlank()) {
                url = "https://$host$path"
            }
        }
    }
    url = when {
        url.contains("googleusercontent.com", ignoreCase = true) || url.contains("ggpht.com", ignoreCase = true) -> {
            url.replace(Regex("""=w\d+-h\d+[^?&#]*""", RegexOption.IGNORE_CASE), "=w1000-h1000-l95-rj")
                .replace(Regex("""=s\d+[^?&#]*""", RegexOption.IGNORE_CASE), "=s1000-rj")
        }
        url.contains("yandex.", ignoreCase = true) -> {
            url.replace(Regex("""/(?:50x50|100x100|150x150|200x200|300x300|400x400|600x600|%%)(?=$|[?/#])"""), "/1000x1000")
        }
        url.contains("sndcdn.com", ignoreCase = true) -> {
            url.replace(Regex("""-(?:small|badge|t67x67|t120x120|t200x200|t300x300|large)(?=\.)""", RegexOption.IGNORE_CASE), "-t500x500")
        }
        else -> url
    }
    return url
}
