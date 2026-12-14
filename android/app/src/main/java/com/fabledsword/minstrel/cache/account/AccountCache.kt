package com.fabledsword.minstrel.cache.account

import com.fabledsword.minstrel.auth.AuthController
import com.fabledsword.minstrel.auth.AuthStore
import com.fabledsword.minstrel.di.ApplicationScope
import com.fabledsword.minstrel.player.PlayerController
import dagger.Lazy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

/** What [AccountCache] does about the signed-in account and the cache's owner. */
internal enum class OwnerStep {
    /** Nobody is signed in, or the stored owner hasn't loaded yet. */
    WAIT,

    /**
     * The cache has no owner yet (a fresh install, or one updated from
     * before owners): adopt the account, keeping the data.
     */
    ADOPT,

    /** Another account's data is cached: clear it, then adopt this account. */
    SWITCH,

    /** The signed-in account owns the cache. */
    OWNED,
}

internal fun ownerStep(
    loaded: Boolean,
    signedInUserId: String?,
    ownerUserId: String?,
): OwnerStep =
    when {
        !loaded || signedInUserId == null -> OwnerStep.WAIT
        ownerUserId == null -> OwnerStep.ADOPT
        ownerUserId != signedInUserId -> OwnerStep.SWITCH
        else -> OwnerStep.OWNED
    }

/**
 * Keeps one account's cached data from reaching another account on a
 * shared device.
 *
 * The device caches data that belongs to whoever is signed in: their
 * queued offline writes (likes, plays, quarantine flags, playlist adds,
 * settings), Home, history, quarantine list, notifications and the queue
 * the player resumes. Likes and playlists carry a user id of their own;
 * these don't. So the cache has an owner, stored with the device's
 * settings. When a different account signs in, that data is cleared and
 * the player emptied before the new account is adopted, however the last
 * one left: by signing out, or by the server refusing its session.
 *
 * The same person signing back in keeps everything, queued writes
 * included, so a session that expires offline loses nothing.
 *
 * [ownedBySignedInUser] gates the offline-write replayer: queued writes
 * are sent only while their owner is the one signed in, so they never go
 * out under another account's session.
 */
@Singleton
class AccountCache
    @Inject
    constructor(
        private val authStore: AuthStore,
        authController: AuthController,
        private val tables: AccountTables,
        private val player: Lazy<PlayerController>,
        @ApplicationScope scope: CoroutineScope,
    ) {
        private val ownedState = MutableStateFlow(false)

        /** True while the signed-in account is the one the cached data belongs to. */
        val ownedBySignedInUser: StateFlow<Boolean> = ownedState.asStateFlow()

        init {
            scope.launch {
                combine(
                    authStore.settingsLoaded,
                    authController.currentUser,
                    authStore.cacheOwnerUserId,
                ) { loaded, user, owner -> Triple(loaded, user?.id, owner) }
                    .distinctUntilChanged()
                    .collect { (loaded, userId, owner) -> step(ownerStep(loaded, userId, owner), userId) }
            }
        }

        private suspend fun step(
            step: OwnerStep,
            userId: String?,
        ) {
            when (step) {
                OwnerStep.WAIT -> ownedState.value = false
                // The stored owner changes next, and that emission reports OWNED.
                OwnerStep.ADOPT -> authStore.setCacheOwnerUserId(userId)
                OwnerStep.SWITCH -> {
                    ownedState.value = false
                    clearAccountData()
                    authStore.setCacheOwnerUserId(userId)
                }
                OwnerStep.OWNED -> ownedState.value = true
            }
        }

        private suspend fun clearAccountData() {
            Timber.i("account cache: another account signed in; clearing the last one's data")
            tables.clear()
            authStore.clearNotifiedUpTo()
            player.get().clearQueue()
        }
    }
