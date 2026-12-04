package com.fabledsword.minstrel.notifications.ui

import com.fabledsword.minstrel.api.endpoints.NotificationKindSettingWire
import com.fabledsword.minstrel.nav.Admin
import com.fabledsword.minstrel.nav.AdminQuarantine
import com.fabledsword.minstrel.nav.AlbumDetail
import com.fabledsword.minstrel.nav.ArtistDetail
import com.fabledsword.minstrel.nav.Home
import com.fabledsword.minstrel.notifications.data.NotificationChannel
import com.fabledsword.minstrel.shared.widgets.badgeLabel
import kotlinx.datetime.Instant
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NotificationUiTest {
    @Test
    fun `server links open the matching screens`() {
        assertEquals(Home, routeForLink("/"))
        // A pile carries no link: it opens the inbox, not Home.
        assertNull(routeForLink(""))
        assertEquals(AlbumDetail("al-1"), routeForLink("/albums/al-1"))
        assertEquals(ArtistDetail("ar-1"), routeForLink("/artists/ar-1"))
        assertEquals(AdminQuarantine, routeForLink("/collection/reports"))
        // Library health pages the app has no screen for open the Admin landing.
        assertEquals(Admin, routeForLink("/collection/duplicates"))
        assertEquals(Admin, routeForLink("/collection/duplicates?view=resolved"))
        assertEquals(Admin, routeForLink("/collection/missing"))
        assertEquals(Admin, routeForLink("/admin"))
        assertNull(routeForLink("/somewhere-new"))
        // A link to a page the app has no screen for and Admin does not hold
        // opens nothing, rather than an empty screen.
        assertNull(routeForLink("/requests"))
    }

    @Test
    fun `the badge counts to nine, then 9+`() {
        assertEquals("", badgeLabel(0))
        assertEquals("1", badgeLabel(1))
        assertEquals("9", badgeLabel(9))
        assertEquals("9+", badgeLabel(10))
    }

    @Test
    fun `ages read in coarse steps`() {
        val now = Instant.parse("2026-10-08T12:00:00Z")
        assertEquals("just now", ago(Instant.parse("2026-10-08T11:59:30Z"), now))
        assertEquals("12m", ago(Instant.parse("2026-10-08T11:48:00Z"), now))
        assertEquals("5h", ago(Instant.parse("2026-10-08T07:00:00Z"), now))
        assertEquals("3d", ago(Instant.parse("2026-10-05T12:00:00Z"), now))
    }

    @Test
    fun `phone and email ride on the inbox, and email needs to be available`() {
        val on = NotificationKindSettingWire("new_music", false, inbox = true, phone = true, email = true)
        val off = on.copy(inbox = false)
        assertTrue(channelEnabled(on, NotificationChannel.PHONE, emailAvailable = true))
        assertFalse(channelEnabled(off, NotificationChannel.PHONE, emailAvailable = true))
        assertFalse(channelEnabled(on, NotificationChannel.EMAIL, emailAvailable = false))
        assertTrue(channelEnabled(off, NotificationChannel.INBOX, emailAvailable = false))
    }

    @Test
    fun `the email line says why it is off`() {
        assertEquals("Email is off: add an email address in your profile", emailUnavailableLine("no_address", false))
        assertEquals("Email is off: SMTP isn't set up on the server", emailUnavailableLine("smtp_not_configured", true))
        assertEquals("Email is off: this server doesn't send email", emailUnavailableLine("smtp_not_configured", false))
    }
}
