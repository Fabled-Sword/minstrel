package com.fabledsword.minstrel.notifications.delivery

import android.content.Context
import com.fabledsword.minstrel.auth.AuthStore
import com.fabledsword.minstrel.di.ApplicationScope
import com.fabledsword.minstrel.events.EventsStream
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Phone notifications. Activated by force-@Inject in
 * MinstrelApplication, and the single owner of [DeliveryService]'s lifetime:
 * it runs exactly while signed in with "Notifications when the app is closed"
 * on. Signing out stops it, so a logged-out device holds no connection.
 *
 * The catch-up runs here, in the process, whether or not the service does:
 * with background delivery off, notifications still reach the shade while the
 * process is alive (the app open, or music playing).
 */
@Singleton
class DeliveryLauncher
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        authStore: AuthStore,
        eventsStream: EventsStream,
        sync: NotificationSync,
        @ApplicationScope scope: CoroutineScope,
    ) {
        init {
            val signedIn = authStore.sessionCookie.map { !it.isNullOrEmpty() }.distinctUntilChanged()

            scope.launch {
                combine(signedIn, authStore.backgroundDelivery, ::deliveryWanted)
                    .distinctUntilChanged()
                    .collect { wanted -> if (wanted) DeliveryService.start(context) else DeliveryService.stop(context) }
            }

            // A nudge and a reconnect mean the same thing: go and look. The
            // stream only runs while signed in, so neither fires signed out.
            scope.launch {
                eventsStream.events
                    .filter { it.kind == NOTIFICATION_CREATED }
                    .collect { sync.catchUp() }
            }
            scope.launch {
                eventsStream.connected.filter { it }.collect { sync.catchUp() }
            }

            // A sign-out, not the signed-out start a cold launch begins with
            // before the session loads: that would wipe the mark on every start.
            scope.launch {
                var wasSignedIn = false
                signedIn.collect { now ->
                    if (wasSignedIn && !now) sync.forget()
                    wasSignedIn = now
                }
            }
        }

        private companion object {
            const val NOTIFICATION_CREATED = "notification.created"
        }
    }
