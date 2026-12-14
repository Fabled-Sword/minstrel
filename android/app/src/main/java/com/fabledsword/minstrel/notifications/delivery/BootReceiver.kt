package com.fabledsword.minstrel.notifications.delivery

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.fabledsword.minstrel.auth.AuthStore
import com.fabledsword.minstrel.di.ApplicationScope
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Starts background delivery after a reboot, and after the app updates itself
 *. Without it, notifications stop until the user next opens the
 * app, which is exactly when they least need telling.
 *
 * Both broadcasts are among the few exemptions allowed to start a foreground
 * service from the background, so the start happens here, inside the
 * receiver's window, rather than whenever [DeliveryLauncher] next observes it.
 */
@AndroidEntryPoint
class BootReceiver : BroadcastReceiver() {
    @Inject lateinit var authStore: AuthStore

    @Inject @ApplicationScope
    lateinit var scope: CoroutineScope

    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val pending = goAsync()
        scope.launch {
            try {
                // Bounded: the session load gives up after its
                // own deadline and answers from what it has.
                authStore.awaitSessionHydrated()
                val signedIn = !authStore.sessionCookie.value.isNullOrEmpty()
                if (deliveryWanted(signedIn, authStore.backgroundDelivery.value)) {
                    DeliveryService.start(context)
                }
            } finally {
                pending.finish()
            }
        }
    }
}
