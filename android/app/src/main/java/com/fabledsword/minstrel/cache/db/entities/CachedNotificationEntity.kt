package com.fabledsword.minstrel.cache.db.entities

import androidx.room.Entity
import androidx.room.PrimaryKey
import kotlinx.datetime.Instant

/**
 * One notice from the user's inbox, kept so the Notifications screen
 * and the bell's badge work offline, and so a read made offline shows at once.
 * The newest page is cached; older notices are the server's to keep.
 */
@Entity(tableName = "cached_notifications")
data class CachedNotificationEntity(
    @PrimaryKey val id: String,
    val kind: String,
    val title: String,
    val body: String,
    val link: String,
    val createdAt: Instant,
    val readAt: Instant?,
)
