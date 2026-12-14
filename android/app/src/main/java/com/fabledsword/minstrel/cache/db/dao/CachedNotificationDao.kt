package com.fabledsword.minstrel.cache.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.fabledsword.minstrel.cache.db.entities.CachedNotificationEntity
import com.fabledsword.minstrel.cache.db.entities.CachedNotificationSettingsEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.datetime.Instant

@Dao
interface CachedNotificationDao {
    @Query("SELECT * FROM cached_notifications ORDER BY createdAt DESC, id DESC")
    fun observeAll(): Flow<List<CachedNotificationEntity>>

    @Query("SELECT COUNT(*) FROM cached_notifications WHERE readAt IS NULL")
    fun observeUnreadCount(): Flow<Int>

    @Query("SELECT * FROM cached_notifications")
    suspend fun getAll(): List<CachedNotificationEntity>

    @Query("DELETE FROM cached_notifications")
    suspend fun clear()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(rows: List<CachedNotificationEntity>)

    /** The newest page replaces the cache whole: a notice gone server-side goes here too. */
    @Transaction
    suspend fun replaceAll(rows: List<CachedNotificationEntity>) {
        clear()
        insertAll(rows)
    }

    @Query("UPDATE cached_notifications SET readAt = :at WHERE id = :id AND readAt IS NULL")
    suspend fun markRead(
        id: String,
        at: Instant,
    )

    @Query("UPDATE cached_notifications SET readAt = :at WHERE readAt IS NULL")
    suspend fun markAllRead(at: Instant)

    @Query("SELECT * FROM cached_notification_settings WHERE id = 1")
    fun observeSettings(): Flow<CachedNotificationSettingsEntity?>

    @Query("SELECT * FROM cached_notification_settings WHERE id = 1")
    suspend fun getSettings(): CachedNotificationSettingsEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSettings(row: CachedNotificationSettingsEntity)

    @Query("DELETE FROM cached_notification_settings")
    suspend fun clearSettings()
}
