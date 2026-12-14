package com.fabledsword.minstrel.cache.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.fabledsword.minstrel.cache.db.entities.CachedTrackEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface CachedTrackDao {
    @Query(
        "SELECT * FROM cached_tracks " +
            "WHERE albumId = :albumId ORDER BY discNumber ASC, trackNumber ASC",
    )
    fun observeByAlbum(albumId: String): Flow<List<CachedTrackEntity>>

    @Query("SELECT * FROM cached_tracks WHERE id = :id")
    suspend fun getById(id: String): CachedTrackEntity?

    @Query("SELECT * FROM cached_tracks WHERE id = :id")
    fun observeById(id: String): Flow<CachedTrackEntity?>

    @Query("SELECT * FROM cached_tracks WHERE id IN (:ids)")
    suspend fun getByIds(ids: List<String>): List<CachedTrackEntity>

    @Query(
        "SELECT * FROM cached_tracks " +
            "WHERE title LIKE '%' || :q || '%' COLLATE NOCASE ESCAPE '\\' " +
            "ORDER BY title COLLATE NOCASE ASC " +
            "LIMIT :limit",
    )
    suspend fun searchByTitle(
        q: String,
        limit: Int,
    ): List<CachedTrackEntity>

    @Query("SELECT id FROM cached_tracks WHERE fetchedAt < :before LIMIT :limit")
    suspend fun idsStaleBefore(
        before: Long,
        limit: Int,
    ): List<String>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(rows: List<CachedTrackEntity>)

    /**
     * ReplayGain values for [ids]: the track's own from its row,
     * the album's from its album row. A track not in the cache has no row.
     */
    @Query(
        "SELECT t.id AS id, t.trackGain AS trackGain, t.trackPeak AS trackPeak, " +
            "a.albumGain AS albumGain, a.albumPeak AS albumPeak " +
            "FROM cached_tracks t LEFT JOIN cached_albums a ON a.id = t.albumId " +
            "WHERE t.id IN (:ids)",
    )
    suspend fun replayGains(ids: List<String>): List<CachedReplayGain>

    @Query("DELETE FROM cached_tracks WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<String>)
}

/** One row of [CachedTrackDao.replayGains]. */
data class CachedReplayGain(
    val id: String,
    val trackGain: Float?,
    val trackPeak: Float?,
    val albumGain: Float?,
    val albumPeak: Float?,
)
