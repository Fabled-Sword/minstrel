package com.fabledsword.minstrel.cache.db.entities

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Single-row copy of the user's notification settings, stored as the
 * wire JSON, so the settings screen opens offline and a toggle shows at once.
 */
@Entity(tableName = "cached_notification_settings")
data class CachedNotificationSettingsEntity(
    @PrimaryKey val id: Int = SINGLETON_ID,
    val json: String,
) {
    companion object {
        const val SINGLETON_ID = 1
    }
}
