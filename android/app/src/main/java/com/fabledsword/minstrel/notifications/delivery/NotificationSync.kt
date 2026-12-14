package com.fabledsword.minstrel.notifications.delivery

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import com.fabledsword.minstrel.cache.db.dao.AuthSessionDao
import com.fabledsword.minstrel.notifications.data.NotificationSettingsRepository
import com.fabledsword.minstrel.notifications.data.NotificationsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Decides what the shade says by asking the server, never by trusting a
 * frame.
 *
 * A `notification.created` frame and a reconnect both mean "go and look", so
 * both run [catchUp]. The frame carries nothing, so nothing can be announced
 * twice: the answer is the server's unread state and this device's
 * high-water mark, which survive a reboot. A notice raised while the phone was
 * unreachable is not lost either: the event bus replays nothing, but the row
 * is still there, unread.
 */
@Singleton
class NotificationSync
    @Inject
    constructor(
        private val notifications: NotificationsRepository,
        private val settings: NotificationSettingsRepository,
        private val prefs: AuthSessionDao,
        private val poster: NotificationPoster,
    ) {
        // One catch-up at a time: a nudge arriving with a reconnect must not
        // read the mark before the other has moved it.
        private val mutex = Mutex()

        /**
         * Announces what is new since the mark, then moves it. Failure is quiet on
         * purpose: this runs on a reconnect, exactly when a request is most likely
         * to lose a race with a network still settling, and the next trigger tries
         * again. While the app is on screen nothing is posted (the bell shows it),
         * but the mark still moves, so it is not announced later either.
         */
        suspend fun catchUp() {
            mutex.withLock { catchUpLocked() }
        }

        private suspend fun catchUpLocked() {
            try {
                notifications.refresh()
            } catch (e: CancellationException) {
                throw e
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Throwable,
            ) {
                Timber.i(e, "notification catch-up: refresh failed; next trigger retries")
                return
            }
            val plan =
                planCatchUp(
                    page = notifications.cachedPage(),
                    mark = prefs.get()?.notifiedUpTo,
                    phoneOn = phoneOnFor(settings.settings.first()),
                )
            if (!appOnScreen()) announcementFor(plan.announce)?.let(poster::post)
            plan.upTo?.let { prefs.setNotifiedUpTo(it) }
        }

        /** On sign-out: the next account starts with no mark, so it announces no backlog. */
        suspend fun forget() {
            mutex.withLock { prefs.setNotifiedUpTo(null) }
        }

        private suspend fun appOnScreen(): Boolean =
            withContext(Dispatchers.Main) {
                ProcessLifecycleOwner
                    .get()
                    .lifecycle.currentState
                    .isAtLeast(Lifecycle.State.STARTED)
            }
    }
