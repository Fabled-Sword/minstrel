package com.fabledsword.minstrel.notifications.delivery

import com.fabledsword.minstrel.api.endpoints.NotificationSettingsWire
import com.fabledsword.minstrel.cache.db.entities.CachedNotificationEntity
import kotlinx.datetime.Instant

// The decisions behind phone notifications, kept free of Android
// so they can be tested as plain functions.

/** A handful each get a line; more than this become one line with a count. */
internal const val INDIVIDUAL_LIMIT = 3

/** What a catch-up announces, and the high-water mark to keep afterwards. */
internal data class CatchUp(
    val announce: List<CachedNotificationEntity>,
    val upTo: Instant?,
)

/**
 * Picks what to announce from the newest page.
 *
 * - With no mark yet (a fresh sign-in on this device), the mark is set to the
 *   newest notice and nothing is announced: the user is looking at the app,
 *   and a backlog in the shade is noise. An empty inbox sets the mark to the
 *   start of time, so the very first notice is announced.
 * - Otherwise: unread notices newer than the mark, whose kind has the phone
 *   on, oldest first so the newest lands on top of the shade.
 * - The mark moves to the newest notice in the page, announced or not, so a
 *   kind with the phone off is never announced later.
 *
 * A coalesced notice (tracks missing, now 5) keeps the time it arrived when
 * its count grows, so it is announced once: the inbox shows it grown,
 * the phone does not buzz for it again.
 */
internal fun planCatchUp(
    page: List<CachedNotificationEntity>,
    mark: Instant?,
    phoneOn: (String) -> Boolean,
): CatchUp {
    val newest = page.maxOfOrNull { it.createdAt }
    if (mark == null) return CatchUp(emptyList(), newest ?: Instant.DISTANT_PAST)
    val fresh =
        page
            .filter { it.readAt == null && it.createdAt > mark && phoneOn(it.kind) }
            .sortedBy { it.createdAt }
    val upTo = if (newest != null && newest > mark) newest else mark
    return CatchUp(fresh, upTo)
}

/** How a catch-up reaches the shade. */
internal sealed interface Announcement {
    data class Each(
        val items: List<CachedNotificationEntity>,
    ) : Announcement

    /**
     * Coming back from a day offline is one line, not forty buzzes. [lines]
     * are the newest notices' titles, so the pile says what it holds.
     */
    data class Pile(
        val count: Int,
        val channel: ShadeChannel,
        val lines: List<String> = emptyList(),
    ) : Announcement
}

/** How many titles an expanded pile lists, newest first. */
internal const val PILE_LINES = 5

internal fun announcementFor(fresh: List<CachedNotificationEntity>): Announcement? =
    when {
        fresh.isEmpty() -> null
        fresh.size <= INDIVIDUAL_LIMIT -> Announcement.Each(fresh)
        else ->
            Announcement.Pile(
                count = fresh.size,
                // A pile goes where its notices would: library health only when every
                // one of them is, so a listener's own news is never filed under it.
                channel =
                    if (fresh.all { shadeChannelFor(it.kind) == ShadeChannel.LIBRARY_HEALTH }) {
                        ShadeChannel.LIBRARY_HEALTH
                    } else {
                        ShadeChannel.NEW_MUSIC
                    },
                lines = fresh.sortedByDescending { it.createdAt }.take(PILE_LINES).map { it.title },
            )
    }

/** The phone channel per kind, as the user set it. No settings cached: on, the default for every kind. */
internal fun phoneOnFor(settings: NotificationSettingsWire?): (String) -> Boolean {
    val byKind = settings?.kinds?.associateBy { it.kind }.orEmpty()
    return { kind -> byKind[kind]?.let { it.inbox && it.phone } ?: true }
}

/**
 * Android channels, so either audience can be silenced in system settings as
 * well as in Minstrel's. The ids are permanent: renaming one orphans the
 * user's system-level choice for it.
 */
internal enum class ShadeChannel(
    val id: String,
    val title: String,
    val description: String,
) {
    NEW_MUSIC("new_music", "New music", "Albums arriving in the library"),
    LIBRARY_HEALTH("library_health", "Library health", "For admins: flagged tracks and library problems"),
}

/** Channel ids the app does not post to; deleted at startup so system settings lists only live ones. */
internal val retiredShadeChannelIds = listOf("your_requests")

private val listenerKinds = setOf("new_music")

/** Everything a listener can receive is theirs; the rest is admin work. */
internal fun shadeChannelFor(kind: String): ShadeChannel =
    if (kind in listenerKinds) ShadeChannel.NEW_MUSIC else ShadeChannel.LIBRARY_HEALTH

/** The delivery service runs exactly while signed in with background delivery on. */
internal fun deliveryWanted(
    signedIn: Boolean,
    enabled: Boolean,
): Boolean = signedIn && enabled

/** One line for a pile. */
internal fun pileText(count: Int): String = "$count new notifications"

/** Under an expanded pile's titles: how many it holds beyond them, or null. */
internal fun pileMore(p: Announcement.Pile): String? =
    (p.count - p.lines.size).takeIf { it > 0 }?.let { "and $it more" }
