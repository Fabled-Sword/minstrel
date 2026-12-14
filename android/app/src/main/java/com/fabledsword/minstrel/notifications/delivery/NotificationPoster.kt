package com.fabledsword.minstrel.notifications.delivery

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.fabledsword.minstrel.MainActivity
import com.fabledsword.minstrel.R
import com.fabledsword.minstrel.cache.db.entities.CachedNotificationEntity
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Puts an [Announcement] in the shade. The words are the
 * server's: the same title and body the inbox shows. Tapping one opens what it
 * is about; tapping a pile opens the inbox.
 */
@Singleton
class NotificationPoster
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) {
        // Checked just below: posting is skipped when the user has said no.
        @SuppressLint("MissingPermission")
        internal fun post(announcement: Announcement) {
            val manager = NotificationManagerCompat.from(context)
            // Denied POST_NOTIFICATIONS, or every channel silenced: say nothing.
            // The inbox still has it all.
            if (!manager.areNotificationsEnabled()) return
            ensureChannels()
            when (announcement) {
                is Announcement.Each -> announcement.items.forEach { manager.notify(it.id.hashCode(), single(it)) }
                is Announcement.Pile -> manager.notify(PILE_ID, pile(announcement))
            }
        }

        private fun single(item: CachedNotificationEntity) =
            NotificationCompat
                .Builder(context, shadeChannelFor(item.kind).id)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(item.title)
                .setContentText(item.body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(item.body))
                .setWhen(item.createdAt.toEpochMilliseconds())
                .setShowWhen(true)
                .setAutoCancel(true)
                .setContentIntent(openIntent(item.link, item.id.hashCode()))
                .build()

        /** Collapsed, the count; expanded, the newest titles and how many more. */
        private fun pile(p: Announcement.Pile): Notification {
            val style = NotificationCompat.InboxStyle().setBigContentTitle(pileText(p.count))
            p.lines.forEach { style.addLine(it) }
            pileMore(p)?.let { style.setSummaryText(it) }
            return NotificationCompat
                .Builder(context, p.channel.id)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(pileText(p.count))
                .setContentText(p.lines.joinToString(" · "))
                .setStyle(style)
                .setAutoCancel(true)
                .setContentIntent(openIntent(link = null, requestCode = PILE_ID))
                .build()
        }

        /** Each notice gets its own request code, so their links stay apart. */
        private fun openIntent(
            link: String?,
            requestCode: Int,
        ): PendingIntent =
            PendingIntent.getActivity(
                context,
                requestCode,
                Intent(context, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    .putExtra(MainActivity.EXTRA_NOTIFICATION_LINK, link.orEmpty()),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )

        private fun ensureChannels() {
            val manager = context.getSystemService(NotificationManager::class.java) ?: return
            retiredShadeChannelIds.forEach { manager.deleteNotificationChannel(it) }
            ShadeChannel.entries.forEach { c ->
                manager.createNotificationChannel(
                    NotificationChannel(c.id, c.title, NotificationManager.IMPORTANCE_DEFAULT)
                        .apply { description = c.description },
                )
            }
        }

        private companion object {
            const val PILE_ID = 4802
        }
    }
