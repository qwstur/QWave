package com.example.data.local

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.example.data.model.LrcLine
import com.example.data.model.LrcWord
import com.example.data.model.LyricsData
import com.example.data.model.Playlist
import com.example.data.model.Track

@Entity(tableName = "playlists")
data class PlaylistEntity(
    @PrimaryKey val id: String,
    val yandexKind: Long?,
    val yandexOwnerUid: String?,
    val title: String,
    val description: String,
    val coverUrl: String?,
    val trackCount: Int,
    val isLikedCollection: Boolean,
    val isYandex: Boolean,
    val updatedAt: Long,
    val customAccentHex: Long? = null,
    val customGradientHex: Long? = null,
    val customIconKey: String? = null,
    val sourceService: String = "LOCAL"
)

@Entity(
    tableName = "tracks",
    indices = [
        Index(value = ["yandexId"]),
        Index(value = ["youtubeVideoId"]),
        Index(value = ["isLiked"])
    ]
)
data class TrackEntity(
    @PrimaryKey val id: String,
    val yandexId: String?,
    val youtubeVideoId: String?,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val coverUrl: String?,
    val isLiked: Boolean,
    val localFilePath: String?,
    val fileSizeBytes: Long,
    val source: String,
    val addedAt: Long
)

@Entity(
    tableName = "playlist_tracks",
    primaryKeys = ["playlistId", "trackId"],
    foreignKeys = [
        ForeignKey(
            entity = PlaylistEntity::class,
            parentColumns = ["id"],
            childColumns = ["playlistId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = TrackEntity::class,
            parentColumns = ["id"],
            childColumns = ["trackId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["trackId"]), Index(value = ["playlistId", "position"])]
)
data class PlaylistTrackCrossRef(
    val playlistId: String,
    val trackId: String,
    val position: Int
)

@Entity(tableName = "lyrics_cache")
data class LyricsCacheEntity(
    @PrimaryKey val trackId: String,
    val syncedLyricsRaw: String?,
    val plainLyrics: String?,
    val isInstrumental: Boolean,
    val fetchedAt: Long
)

fun PlaylistEntity.toDomain(): Playlist = Playlist(
    id = id,
    yandexKind = yandexKind,
    yandexOwnerUid = yandexOwnerUid,
    title = title,
    description = description,
    coverUrl = coverUrl,
    trackCount = trackCount,
    isLikedCollection = isLikedCollection,
    isYandex = isYandex,
    updatedAt = updatedAt,
    customAccentHex = customAccentHex,
    customGradientHex = customGradientHex,
    customIconKey = customIconKey,
    sourceService = sourceService
)

fun Playlist.toEntity(): PlaylistEntity = PlaylistEntity(
    id = id,
    yandexKind = yandexKind,
    yandexOwnerUid = yandexOwnerUid,
    title = title,
    description = description,
    coverUrl = coverUrl,
    trackCount = trackCount,
    isLikedCollection = isLikedCollection,
    isYandex = isYandex,
    updatedAt = updatedAt,
    customAccentHex = customAccentHex,
    customGradientHex = customGradientHex,
    customIconKey = customIconKey,
    sourceService = sourceService
)

fun TrackEntity.toDomain(): Track = Track(
    id = id,
    yandexId = yandexId,
    youtubeVideoId = youtubeVideoId,
    title = title,
    artist = artist,
    album = album,
    durationMs = durationMs,
    coverUrl = coverUrl,
    isLiked = isLiked,
    localFilePath = localFilePath,
    fileSizeBytes = fileSizeBytes,
    source = source,
    addedAt = addedAt
)

fun Track.toEntity(): TrackEntity = TrackEntity(
    id = id,
    yandexId = yandexId,
    youtubeVideoId = youtubeVideoId,
    title = title,
    artist = artist,
    album = album,
    durationMs = durationMs,
    coverUrl = coverUrl,
    isLiked = isLiked,
    localFilePath = localFilePath,
    fileSizeBytes = fileSizeBytes,
    source = source,
    addedAt = addedAt
)

fun LyricsCacheEntity.toDomain(): LyricsData = LyricsData(
    trackId = trackId,
    syncedLines = parseLrc(syncedLyricsRaw),
    plainLyrics = plainLyrics,
    isInstrumental = isInstrumental
)

private val LRC_TAG_REGEX = Regex("""\[(\d{1,3}):(\d{1,2})(?:[.:](\d{1,3}))?]""")
private val LRC_OFFSET_REGEX = Regex("""\[offset\s*:\s*([+-]?\d+)\s*]""", RegexOption.IGNORE_CASE)
private val LRC_META_TAG_REGEX = Regex("""^\[(?:ar|ti|al|au|by|re|ve|length|id|tool|offset)\s*:.*]$""", RegexOption.IGNORE_CASE)
private val ENHANCED_WORD_TAG_REGEX = Regex("""<(\d{1,3}):(\d{1,2})(?:[.:](\d{1,3}))?>""")

private fun parseLrcTimestampMs(minutesStr: String, secondsStr: String, fractionStr: String, offsetMs: Long): Long {
    val minutes = minutesStr.toLongOrNull() ?: 0L
    val seconds = secondsStr.toLongOrNull() ?: 0L
    val millis = when (fractionStr.length) {
        0 -> 0L
        1 -> (fractionStr.toLongOrNull() ?: 0L) * 100L
        2 -> (fractionStr.toLongOrNull() ?: 0L) * 10L
        else -> (fractionStr.take(3).toLongOrNull() ?: 0L)
    }
    return ((minutes * 60_000L) + (seconds * 1_000L) + millis - offsetMs).coerceAtLeast(0L)
}

fun parseLrc(raw: String?): List<LrcLine> {
    if (raw.isNullOrBlank()) return emptyList()
    val sanitized = raw
        .replace("\uFEFF", "")
        .replace("\u200B", "")
        .replace("\r\n", "\n")
        .replace('\r', '\n')

    // Respect LRC [offset:+/-ms] header tag (positive shifts timestamps earlier, negative shifts later per LRC spec)
    val offsetMs = LRC_OFFSET_REGEX.find(sanitized)?.groupValues?.getOrNull(1)?.toLongOrNull() ?: 0L

    val result = mutableListOf<LrcLine>()
    sanitized.lineSequence().forEach { line ->
        val trimmed = line.trim()
        if (trimmed.isEmpty() || LRC_META_TAG_REGEX.matches(trimmed)) return@forEach

        val matches = LRC_TAG_REGEX.findAll(trimmed).toList()
        if (matches.isEmpty()) return@forEach

        val bodyWithoutLineTags = trimmed.replace(LRC_TAG_REGEX, "").trim()
        val wordMatches = ENHANCED_WORD_TAG_REGEX.findAll(bodyWithoutLineTags).toList()
        val parsedWords = if (wordMatches.isNotEmpty()) {
            buildList {
                for (wIdx in wordMatches.indices) {
                    val m = wordMatches[wIdx]
                    val startPos = m.range.last + 1
                    val endPos = if (wIdx + 1 < wordMatches.size) wordMatches[wIdx + 1].range.first else bodyWithoutLineTags.length
                    val wordText = bodyWithoutLineTags.substring(startPos, endPos).replace(Regex("""\s+"""), " ").trim()
                    if (wordText.isNotEmpty()) {
                        val wTime = parseLrcTimestampMs(m.groupValues[1], m.groupValues[2], m.groupValues[3], offsetMs)
                        add(LrcWord(timeMs = wTime, text = wordText))
                    }
                }
            }
        } else emptyList()

        val text = bodyWithoutLineTags
            .replace(ENHANCED_WORD_TAG_REGEX, "")
            .replace(Regex("""\s+"""), " ")
            .trim()
        if (text.isEmpty()) return@forEach

        for (match in matches) {
            val adjustedTimeMs = parseLrcTimestampMs(match.groupValues[1], match.groupValues[2], match.groupValues[3], offsetMs)
            result.add(LrcLine(timeMs = adjustedTimeMs, text = text, words = parsedWords))
        }
    }
    return result
        .sortedBy { it.timeMs }
        .distinctBy { "${it.timeMs}|${it.text}" }
}
