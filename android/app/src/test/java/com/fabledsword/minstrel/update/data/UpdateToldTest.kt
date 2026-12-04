package com.fabledsword.minstrel.update.data

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Home tells of each build at most once a day, and says whether it is ready. */
class UpdateToldTest {
    private val day = SAY_AGAIN_AFTER_MS
    private val t0 = 1_000_000_000L

    @Test
    fun `a build not yet told of is told at once`() {
        assertTrue(dueToSay("3523900", toldBuild = "3523847", toldAt = t0, now = t0 + 1))
        assertTrue(dueToSay("3523900", toldBuild = "", toldAt = 0L, now = t0))
    }

    @Test
    fun `the same build is not told again within a day`() {
        assertFalse(dueToSay("3523900", toldBuild = "3523900", toldAt = t0, now = t0 + day - 1))
    }

    @Test
    fun `the same build is told again the day after`() {
        assertTrue(dueToSay("3523900", toldBuild = "3523900", toldAt = t0, now = t0 + day))
    }

    @Test
    fun `a clock set back tells rather than hiding the update`() {
        assertTrue(dueToSay("3523900", toldBuild = "3523900", toldAt = t0, now = t0 - 1))
    }

    @Test
    fun `a build is keyed by its code, or by its name from a server with none`() {
        assertEquals("3523900", buildKey(3523900L, "2026.09.10.1432"))
        assertEquals("2026.09.10.1432", buildKey(null, "2026.09.10.1432"))
    }

    @Test
    fun `the snackbar says whether the update is already here`() {
        assertEquals(
            "Version 2026.10.26.1200 of the app is on your server.",
            toldWords("2026.10.26.1200", ready = false),
        )
        assertEquals(
            "Version 2026.10.26.1200 of the app is downloaded and ready.",
            toldWords("2026.10.26.1200", ready = true),
        )
        assertEquals("Update", toldAction(ready = false))
        assertEquals("Install", toldAction(ready = true))
    }
}
