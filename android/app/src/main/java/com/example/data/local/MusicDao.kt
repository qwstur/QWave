package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

data class PlaylistCoverRow(
    val playlistId: String,
    val coverUrl: String
)

@Dao
interface MusicDao {
    @Query("SELECT * FROM playlists ORDER BY isLikedCollection DESC, updatedAt DESC")
    fun observePlaylists(): Flow<List<PlaylistEntity>>

    @Query("SELECT * FROM playlists WHERE id = :playlistId LIMIT 1")
    fun observePlaylist(playlistId: String): Flow<PlaylistEntity?>

    @Query("SELECT * FROM playlists WHERE id = :playlistId LIMIT 1")
    suspend fun getPlaylist(playlistId: String): PlaylistEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPlaylist(playlist: PlaylistEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPlaylists(playlists: List<PlaylistEntity>)

    @Query("DELETE FROM playlists WHERE id = :playlistId")
    suspend fun deletePlaylist(playlistId: String)

    @Query("DELETE FROM playlists WHERE isYandex = 1")
    suspend fun deleteAllYandexPlaylists()

    @Query(
        """
        SELECT t.* FROM tracks t
        INNER JOIN playlist_tracks pt ON t.id = pt.trackId
        WHERE pt.playlistId = :playlistId
        ORDER BY pt.position ASC
        """
    )
    fun observeTracksInPlaylist(playlistId: String): Flow<List<TrackEntity>>

    @Query(
        """
        SELECT t.* FROM tracks t
        INNER JOIN playlist_tracks pt ON t.id = pt.trackId
        WHERE pt.playlistId = :playlistId
        ORDER BY pt.position ASC
        """
    )
    suspend fun getTracksInPlaylist(playlistId: String): List<TrackEntity>

    @Query(
        """
        SELECT t.* FROM tracks t
        LEFT JOIN playlist_tracks pt ON t.id = pt.trackId AND pt.playlistId = 'liked'
        WHERE t.isLiked = 1
        ORDER BY COALESCE(pt.position, 999999) ASC, t.addedAt DESC
        """
    )
    fun observeLikedTracks(): Flow<List<TrackEntity>>

    @Query("SELECT * FROM tracks WHERE localFilePath IS NOT NULL AND localFilePath != '' ORDER BY addedAt DESC")
    fun observeDownloadedTracks(): Flow<List<TrackEntity>>

    @Query("SELECT * FROM tracks WHERE localFilePath IS NOT NULL AND localFilePath != ''")
    suspend fun getDownloadedTracks(): List<TrackEntity>

    @Query(
        """
        SELECT * FROM tracks
        WHERE localFilePath IS NOT NULL AND localFilePath != ''
          AND lower(title) = lower(:title)
        LIMIT 8
        """
    )
    suspend fun findDownloadedTracksByExactTitle(title: String): List<TrackEntity>

    @Query("SELECT * FROM tracks WHERE id = :trackId LIMIT 1")
    suspend fun getTrackById(trackId: String): TrackEntity?

    @Query("SELECT * FROM tracks WHERE id = :trackId LIMIT 1")
    fun observeTrackById(trackId: String): Flow<TrackEntity?>

    @Query(
        """
        SELECT * FROM tracks
        WHERE title LIKE '%' || :query || '%'
           OR artist LIKE '%' || :query || '%'
           OR album LIKE '%' || :query || '%'
        ORDER BY isLiked DESC, addedAt DESC
        LIMIT 60
        """
    )
    suspend fun searchLocalTracks(query: String): List<TrackEntity>

    @Query("SELECT * FROM tracks ORDER BY addedAt DESC LIMIT 50")
    fun observeRecentTracks(): Flow<List<TrackEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTrack(track: TrackEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTracks(tracks: List<TrackEntity>)

    @Query("UPDATE tracks SET isLiked = :liked WHERE id = :trackId")
    suspend fun updateTrackLiked(trackId: String, liked: Boolean)

    @Query("UPDATE tracks SET youtubeVideoId = :videoId WHERE id = :trackId")
    suspend fun updateTrackYoutubeVideoId(trackId: String, videoId: String)

    @Query("UPDATE tracks SET localFilePath = :filePath, fileSizeBytes = :fileSize WHERE id = :trackId")
    suspend fun updateTrackDownload(trackId: String, filePath: String?, fileSize: Long)

    @Query("UPDATE tracks SET localFilePath = NULL, fileSizeBytes = 0")
    suspend fun clearAllDownloadRecords()

    @Query("DELETE FROM playlist_tracks WHERE playlistId = :playlistId")
    suspend fun clearPlaylistTracks(playlistId: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPlaylistTrackRefs(refs: List<PlaylistTrackCrossRef>)

    @Query("SELECT COALESCE(MAX(position), -1) + 1 FROM playlist_tracks WHERE playlistId = :playlistId")
    suspend fun getNextPosition(playlistId: String): Int

    @Query("SELECT COALESCE(MIN(position), 0) - 1 FROM playlist_tracks WHERE playlistId = :playlistId")
    suspend fun getTopPosition(playlistId: String): Int

    @Query("DELETE FROM playlist_tracks WHERE playlistId = :playlistId AND trackId = :trackId")
    suspend fun removeTrackFromPlaylist(playlistId: String, trackId: String)

    @Query("DELETE FROM playlist_tracks WHERE playlistId = :playlistId AND trackId IN (:trackIds)")
    suspend fun removeTracksFromPlaylistRaw(playlistId: String, trackIds: List<String>)

    @Query(
        """
        UPDATE playlists
        SET title = :title,
            description = :description,
            coverUrl = :coverUrl,
            customAccentHex = :customAccentHex,
            customGradientHex = :customGradientHex,
            customIconKey = :customIconKey,
            updatedAt = :updatedAt
        WHERE id = :playlistId
        """
    )
    suspend fun updatePlaylistAppearance(
        playlistId: String,
        title: String,
        description: String,
        coverUrl: String?,
        customAccentHex: Long?,
        customGradientHex: Long?,
        customIconKey: String?,
        updatedAt: Long
    )

    @Query("SELECT COUNT(*) FROM playlist_tracks WHERE playlistId = :playlistId")
    suspend fun countTracksInPlaylist(playlistId: String): Int

    @Query("UPDATE playlists SET trackCount = :count, updatedAt = :updatedAt WHERE id = :playlistId")
    suspend fun updatePlaylistCount(playlistId: String, count: Int, updatedAt: Long)

    @Transaction
    suspend fun replacePlaylistTracks(playlistId: String, tracks: List<TrackEntity>) {
        // Preserve localFilePath, fileSizeBytes, youtubeVideoId when syncing metadata
        val merged = tracks.map { incoming ->
            val existing = getTrackById(incoming.id)
            if (existing != null) {
                incoming.copy(
                    youtubeVideoId = incoming.youtubeVideoId ?: existing.youtubeVideoId,
                    localFilePath = existing.localFilePath ?: incoming.localFilePath,
                    fileSizeBytes = if (existing.fileSizeBytes > 0) existing.fileSizeBytes else incoming.fileSizeBytes,
                    isLiked = incoming.isLiked || existing.isLiked
                )
            } else {
                incoming
            }
        }
        upsertTracks(merged)
        clearPlaylistTracks(playlistId)
        val refs = merged.mapIndexed { idx, track ->
            PlaylistTrackCrossRef(playlistId = playlistId, trackId = track.id, position = idx)
        }
        insertPlaylistTrackRefs(refs)
        updatePlaylistCount(playlistId, merged.size, System.currentTimeMillis())
    }

    @Transaction
    suspend fun addTrackToPlaylist(playlistId: String, track: TrackEntity) {
        val existing = getTrackById(track.id)
        val merged = if (existing != null) {
            existing.copy(
                coverUrl = existing.coverUrl ?: track.coverUrl,
                youtubeVideoId = existing.youtubeVideoId ?: track.youtubeVideoId,
                yandexId = existing.yandexId ?: track.yandexId
            )
        } else {
            track
        }
        upsertTrack(merged)
        val pos = getNextPosition(playlistId)
        insertPlaylistTrackRefs(listOf(PlaylistTrackCrossRef(playlistId, merged.id, pos)))
        val count = countTracksInPlaylist(playlistId)
        updatePlaylistCount(playlistId, count, System.currentTimeMillis())
    }

    @Transaction
    suspend fun addTrackToPlaylistTop(playlistId: String, track: TrackEntity) {
        val existing = getTrackById(track.id)
        val merged = if (existing != null) {
            existing.copy(
                coverUrl = existing.coverUrl ?: track.coverUrl,
                youtubeVideoId = existing.youtubeVideoId ?: track.youtubeVideoId,
                yandexId = existing.yandexId ?: track.yandexId,
                isLiked = existing.isLiked || track.isLiked
            )
        } else {
            track
        }
        upsertTrack(merged)
        val pos = getTopPosition(playlistId)
        insertPlaylistTrackRefs(listOf(PlaylistTrackCrossRef(playlistId, merged.id, pos)))
        val count = countTracksInPlaylist(playlistId)
        updatePlaylistCount(playlistId, count, System.currentTimeMillis())
    }

    @Transaction
    suspend fun addTracksToPlaylistOrdered(playlistId: String, tracks: List<TrackEntity>) {
        if (tracks.isEmpty()) return
        val merged = tracks.map { track ->
            val existing = getTrackById(track.id)
            if (existing != null) {
                existing.copy(
                    coverUrl = existing.coverUrl ?: track.coverUrl,
                    youtubeVideoId = existing.youtubeVideoId ?: track.youtubeVideoId,
                    yandexId = existing.yandexId ?: track.yandexId
                )
            } else {
                track
            }
        }
        upsertTracks(merged)
        val startPos = getNextPosition(playlistId)
        val refs = merged.mapIndexed { idx, track ->
            PlaylistTrackCrossRef(playlistId = playlistId, trackId = track.id, position = startPos + idx)
        }
        insertPlaylistTrackRefs(refs)
        val count = countTracksInPlaylist(playlistId)
        updatePlaylistCount(playlistId, count, System.currentTimeMillis())
    }

    @Transaction
    suspend fun removeTracksFromPlaylist(playlistId: String, trackIds: List<String>) {
        if (trackIds.isEmpty()) return
        removeTracksFromPlaylistRaw(playlistId, trackIds)
        val count = countTracksInPlaylist(playlistId)
        updatePlaylistCount(playlistId, count, System.currentTimeMillis())
    }

    @Query("SELECT * FROM lyrics_cache WHERE trackId = :trackId LIMIT 1")
    suspend fun getLyricsCache(trackId: String): LyricsCacheEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertLyricsCache(lyrics: LyricsCacheEntity)

    @Query("SELECT COUNT(*) FROM lyrics_cache")
    suspend fun countLyricsCache(): Int

    @Query("DELETE FROM lyrics_cache")
    suspend fun clearLyricsCache()

    @Query(
        """
        SELECT pt.playlistId AS playlistId, t.coverUrl AS coverUrl
        FROM playlist_tracks pt
        INNER JOIN tracks t ON pt.trackId = t.id
        WHERE t.coverUrl IS NOT NULL AND t.coverUrl != ''
        ORDER BY pt.playlistId ASC, pt.position ASC
        """
    )
    fun observePlaylistCoverRows(): Flow<List<PlaylistCoverRow>>
}
