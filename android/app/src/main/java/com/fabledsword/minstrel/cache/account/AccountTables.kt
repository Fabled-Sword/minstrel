package com.fabledsword.minstrel.cache.account

import androidx.room.withTransaction
import com.fabledsword.minstrel.cache.db.AppDatabase
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The cached tables that hold one account's data and carry no user id of
 * their own, cleared together by [AccountCache] when another account signs
 * in. A new table of that kind belongs in [clear]; one keyed by user id
 * (likes, playlists) or shared by every account (the library) does not.
 */
@Singleton
class AccountTables
    @Inject
    constructor(
        private val db: AppDatabase,
    ) {
        /** Clears them in one transaction, so a crash can't leave half of them. */
        suspend fun clear() {
            db.withTransaction {
                db.cachedMutationDao().clear()
                db.cachedHomeIndexDao().clear()
                db.cachedHistorySnapshotDao().clear()
                db.cachedQuarantineDao().clear()
                db.cachedResumeStateDao().clear()
                db.cachedNotificationDao().clear()
                db.cachedNotificationDao().clearSettings()
            }
        }
    }
