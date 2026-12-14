package com.fabledsword.minstrel.notifications.delivery

import com.fabledsword.minstrel.api.endpoints.NotificationKindSettingWire
import com.fabledsword.minstrel.api.endpoints.NotificationSettingsWire
import com.fabledsword.minstrel.cache.db.entities.CachedNotificationEntity
import kotlinx.datetime.Instant
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DeliveryPlanTest {
    private val t0 = Instant.parse("2026-10-08T12:00:00Z")

    private fun notice(
        id: String,
        minutes: Long,
        kind: String = "new_music",
        read: Boolean = false,
    ) = CachedNotificationEntity(
        id = id,
        kind = kind,
        title = "t-$id",
        body = "b-$id",
        link = "/",
        createdAt = Instant.fromEpochMilliseconds(t0.toEpochMilliseconds() + minutes * 60_000),
        readAt = if (read) t0 else null,
    )

    private val allOn: (String) -> Boolean = { true }

    @Test
    fun `a first look sets the mark to the newest and announces nothing`() {
        val page = listOf(notice("b", 5), notice("a", 1))
        val plan = planCatchUp(page, mark = null, phoneOn = allOn)
        assertTrue(plan.announce.isEmpty())
        assertEquals(page[0].createdAt, plan.upTo)
    }

    @Test
    fun `a first look at an empty inbox still lets the first notice through`() {
        val first = planCatchUp(emptyList(), mark = null, phoneOn = allOn)
        assertEquals(Instant.DISTANT_PAST, first.upTo)
        val next = planCatchUp(listOf(notice("a", 1)), mark = first.upTo, phoneOn = allOn)
        assertEquals(listOf("a"), next.announce.map { it.id })
    }

    @Test
    fun `announces unread notices newer than the mark, oldest first, and moves the mark`() {
        val page = listOf(notice("c", 9), notice("b", 6), notice("old", 2), notice("read", 7, read = true))
        val plan = planCatchUp(page, mark = notice("m", 3).createdAt, phoneOn = allOn)
        assertEquals(listOf("b", "c"), plan.announce.map { it.id })
        assertEquals(page[0].createdAt, plan.upTo)
    }

    @Test
    fun `nothing new leaves the mark where it was`() {
        val mark = notice("m", 10).createdAt
        val plan = planCatchUp(listOf(notice("a", 1)), mark = mark, phoneOn = allOn)
        assertTrue(plan.announce.isEmpty())
        assertEquals(mark, plan.upTo)
    }

    @Test
    fun `a kind with the phone off is passed over, and not announced later either`() {
        val page = listOf(notice("h", 5, kind = "tracks_missing"), notice("r", 4))
        val plan = planCatchUp(page, mark = t0, phoneOn = { it != "tracks_missing" })
        assertEquals(listOf("r"), plan.announce.map { it.id })
        assertEquals(page[0].createdAt, plan.upTo, "the mark passes it")
    }

    @Test
    fun `phone prefs come from the cached settings, with every kind on when none are cached`() {
        val settings =
            NotificationSettingsWire(
                kinds =
                    listOf(
                        NotificationKindSettingWire("new_music", false, inbox = true, phone = false, email = true),
                        NotificationKindSettingWire("tracks_missing", true, inbox = false, phone = true, email = true),
                        NotificationKindSettingWire(
                            "quarantine_flagged",
                            true,
                            inbox = true,
                            phone = true,
                            email = true,
                        ),
                    ),
                emailAvailable = true,
            )
        val phoneOn = phoneOnFor(settings)
        assertFalse(phoneOn("new_music"))
        assertFalse(phoneOn("tracks_missing"), "phone rides on the inbox")
        assertTrue(phoneOn("quarantine_flagged"))
        assertTrue(phoneOnFor(null)("scan_failed"))
    }

    @Test
    fun `three get a line each, more become one line with the count`() {
        assertNull(announcementFor(emptyList()))
        val three = (1..3).map { notice("n$it", it.toLong()) }
        assertEquals(Announcement.Each(three), announcementFor(three))

        val five = (1..5).map { notice("n$it", it.toLong()) }
        val pile = assertIs<Announcement.Pile>(announcementFor(five))
        assertEquals(5, pile.count)
        assertEquals(ShadeChannel.NEW_MUSIC, pile.channel)
        assertEquals("5 new notifications", pileText(pile.count))
        assertEquals(listOf("t-n5", "t-n4", "t-n3", "t-n2", "t-n1"), pile.lines)
        assertNull(pileMore(pile))
    }

    @Test
    fun `a pile names its newest notices and counts the rest`() {
        val many = (1..17).map { notice("n$it", it.toLong()) }
        val pile = assertIs<Announcement.Pile>(announcementFor(many))
        assertEquals(listOf("t-n17", "t-n16", "t-n15", "t-n14", "t-n13"), pile.lines)
        assertEquals("and 12 more", pileMore(pile))
    }

    @Test
    fun `a pile of admin notices goes to library health, a mixed one does not`() {
        val admin = (1..4).map { notice("a$it", it.toLong(), kind = "tracks_missing") }
        assertEquals(ShadeChannel.LIBRARY_HEALTH, assertIs<Announcement.Pile>(announcementFor(admin)).channel)
        val mixed = admin + notice("r", 9)
        assertEquals(ShadeChannel.NEW_MUSIC, assertIs<Announcement.Pile>(announcementFor(mixed)).channel)
    }

    @Test
    fun `new music has its own channel, the rest is library health`() {
        assertEquals(ShadeChannel.NEW_MUSIC, shadeChannelFor("new_music"))
        assertTrue(ShadeChannel.entries.none { it.id in retiredShadeChannelIds }, "a live channel is never deleted")
        listOf("quarantine_flagged", "scan_failed", "tracks_missing").forEach {
            assertEquals(ShadeChannel.LIBRARY_HEALTH, shadeChannelFor(it))
        }
    }

    @Test
    fun `the service runs only signed in with background delivery on`() {
        assertTrue(deliveryWanted(signedIn = true, enabled = true))
        assertFalse(deliveryWanted(signedIn = true, enabled = false))
        assertFalse(deliveryWanted(signedIn = false, enabled = true))
    }
}
