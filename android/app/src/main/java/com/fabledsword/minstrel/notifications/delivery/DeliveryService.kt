package com.fabledsword.minstrel.notifications.delivery

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.fabledsword.minstrel.MainActivity
import com.fabledsword.minstrel.R
import timber.log.Timber

/**
 * Keeps Minstrel's process alive so notifications arrive with the app
 * closed.
 *
 * **Why a held connection instead of push.** The APK installs from the
 * Minstrel server itself, not the Play Store, so nothing pushes the app onto
 * Firebase; the alternatives cost more (UnifiedPush's only embedded
 * distributor is Firebase, and ntfy is a second app to install and set up).
 *
 * **This service holds nothing itself.** [com.fabledsword.minstrel.events.EventsStream]
 * stays connected for as long as the process lives and someone is signed in,
 * and [DeliveryLauncher] runs the catch-up on every nudge and reconnect. All
 * this does is keep the process from being reclaimed. While music plays the
 * player's own foreground service does that too; this one still runs, so
 * delivery does not depend on playback.
 *
 * **Typed `specialUse`, and that is not arbitrary.** Android 15 stops a
 * `dataSync` service after six hours, and `shortService` is capped at three
 * minutes. `specialUse` is the only type that may run as long as the user
 * wants it to.
 *
 * The quiet notice in the shade is the honest price of not using Google's
 * push, and the settings screen says so.
 */
class DeliveryService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        if (intent?.action == ACTION_STOP) {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        ensureChannel()
        val type =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            } else {
                0
            }
        ServiceCompat.startForeground(this, NOTIFICATION_ID, ongoing(), type)
        // If the system reclaims the process, bring it back: the point is to
        // be running when nothing else is.
        return START_STICKY
    }

    private fun ongoing(): Notification {
        val open =
            PendingIntent.getActivity(
                this,
                0,
                Intent(this, MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE,
            )
        return NotificationCompat
            .Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Minstrel")
            .setContentText("Listening for notifications")
            .setOngoing(true)
            .setContentIntent(open)
            // MIN: at the bottom of the shade, no sound, no heads-up. It has
            // to exist; it does not have to be loud.
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .build()
    }

    private fun ensureChannel() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Background connection", NotificationManager.IMPORTANCE_MIN)
                .apply { description = "The quiet notice shown while Minstrel listens for notifications" },
        )
    }

    companion object {
        const val ACTION_STOP = "com.fabledsword.minstrel.DELIVERY_STOP"
        private const val CHANNEL_ID = "background_connection"
        private const val NOTIFICATION_ID = 4801

        /**
         * Starting a foreground service from the background is refused on
         * Android 12+ outside the exemptions (boot, an update, the app on
         * screen). A refusal is logged, not thrown: the app's next start, or
         * the next boot, tries again.
         */
        fun start(context: Context) {
            try {
                context.startForegroundService(Intent(context, DeliveryService::class.java))
            } catch (
                @Suppress("TooGenericExceptionCaught") e: RuntimeException,
            ) {
                Timber.w(e, "delivery service: start refused")
            }
        }

        fun stop(context: Context) {
            try {
                context.startService(Intent(context, DeliveryService::class.java).setAction(ACTION_STOP))
            } catch (
                @Suppress("TooGenericExceptionCaught") e: RuntimeException,
            ) {
                // Not running and not startable from here: nothing to stop.
                Timber.i(e, "delivery service: stop not delivered")
            }
        }
    }
}
