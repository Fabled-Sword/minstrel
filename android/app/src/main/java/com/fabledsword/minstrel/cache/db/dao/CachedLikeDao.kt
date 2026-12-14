package com.fabledsword.minstrel.cache.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.fabledsword.minstrel.cache.db.entities.CachedLikeEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface CachedLikeDao {
    /**
     * The user's liked track IDs, most recently liked first. The audio
     * cache's Liked budget and the liked-audio downloads read this.
     */
    @Query(
        "SELECT entityId FROM cached_likes " +
            "WHERE userId = :userId AND entityType = 'track' " +
            "ORDER BY likedAt DESC",
    )
    fun observeLikedTrackIdsNewestFirst(userId: String): Flow<List<String>>

    @Query(
        "SELECT entityId FROM cached_likes " +
            "WHERE userId = :userId AND entityType = :entityType",
    )
    fun observeLikedIdsOfType(
        userId: String,
        entityType: String,
    ): Flow<List<String>>

    @Query(
        "SELECT EXISTS(SELECT 1 FROM cached_likes " +
            "WHERE userId = :userId AND entityType = :entityType AND entityId = :entityId)",
    )
    fun observeIsLiked(
        userId: String,
        entityType: String,
        entityId: String,
    ): Flow<Boolean>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(rows: List<CachedLikeEntity>)

    @Query(
        "DELETE FROM cached_likes " +
            "WHERE userId = :userId AND entityType = :entityType AND entityId = :entityId",
    )
    suspend fun delete(
        userId: String,
        entityType: String,
        entityId: String,
    )

    @Query("DELETE FROM cached_likes WHERE userId = :userId")
    suspend fun clearForUser(userId: String)

    /**
     * Atomically replaces the user's entire cached_likes set with
     * [rows]. Used by [com.fabledsword.minstrel.likes.data.LikesRepository.refreshIds]
     * so an unlike made on another device (a row the server no longer
     * surfaces) leaves the local cache too; upserts alone would keep a
     * stale Liked tab entry forever.
     */
    @Transaction
    suspend fun replaceAllForUser(
        userId: String,
        rows: List<CachedLikeEntity>,
    ) {
        clearForUser(userId)
        upsertAll(rows)
    }
}
