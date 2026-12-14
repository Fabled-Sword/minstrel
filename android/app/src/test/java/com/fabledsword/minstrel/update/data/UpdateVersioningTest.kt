package com.fabledsword.minstrel.update.data

import org.junit.jupiter.api.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The update channel had no tests at all before this. That is worth saying
 * out loud, because the thing it decides — whether anyone is ever offered an
 * update — fails silently in both directions: an update nobody is offered
 * looks exactly like being up to date, and nobody files a bug about a prompt
 * they never saw.
 */
class UpdateVersioningTest {
    @Test
    fun `decides on the ordering key when the server reports one`() {
        assertTrue(
            isUpdateAvailable(
                serverCode = 3523847,
                serverName = "2026.09.10.1432",
                installedCode = 3519456,
                installedName = "2026.09.09.1828",
            ),
        )
        assertFalse(
            isUpdateAvailable(
                serverCode = 3519456,
                serverName = "2026.09.09.1828",
                installedCode = 3523847,
                installedName = "2026.09.10.1432",
            ),
        )
    }

    @Test
    fun `an equal ordering key is not an update`() {
        assertFalse(
            isUpdateAvailable(
                serverCode = 3523847,
                serverName = "2026.09.10.1432",
                installedCode = 3523847,
                installedName = "2026.09.10.1432",
            ),
        )
    }

    /**
     * The property the whole rework exists for: the offer must agree with what
     * the platform will actually install. Where the two disagree, the ordering
     * key wins, because that is the value Android compares.
     */
    @Test
    fun `the ordering key wins even when the name disagrees`() {
        // Name looks older, key is newer — e.g. an older commit rebuilt later.
        assertTrue(
            isUpdateAvailable(
                serverCode = 9_000_000,
                serverName = "2020.01.01.0000",
                installedCode = 1,
                installedName = "2099.12.31.2359",
            ),
        )
        // Name looks newer, key is not. Offering this would be offering an
        // install the platform then refuses as a downgrade.
        assertFalse(
            isUpdateAvailable(
                serverCode = 1,
                serverName = "2099.12.31.2359",
                installedCode = 9_000_000,
                installedName = "2020.01.01.0000",
            ),
        )
    }

    /**
     * Every server image builds the app again at a later minute, so a CI
     * re-run, or a change outside the shipped set, raises the code while the
     * app is the same one. The name says so, and it is not offered.
     */
    @Test
    fun `the same app built again at a later minute is not offered`() {
        assertFalse(
            isUpdateAvailable(
                serverCode = 3523900,
                serverName = "2026.09.10.1432",
                installedCode = 3523847,
                installedName = "2026.09.10.1432",
            ),
        )
    }

    @Test
    fun `falls back to the name when the server reports no ordering key`() {
        assertTrue(
            isUpdateAvailable(
                serverCode = null,
                serverName = "2026.09.10.1432",
                installedCode = 3519456,
                installedName = "2026.09.09.1828",
            ),
        )
        assertFalse(
            isUpdateAvailable(
                serverCode = null,
                serverName = "2026.09.09.1828",
                installedCode = 3519456,
                installedName = "2026.09.10.1432",
            ),
        )
    }

    /**
     * A null code must never be read as zero. Zero would rank every
     * older server as infinitely behind and offer its build to everyone,
     * forever — so this asserts the fallback runs instead of a comparison
     * against 0 succeeding by accident.
     */
    @Test
    fun `a null ordering key is absent, not zero`() {
        // installedCode is 0 here: if null coerced to 0, "0 > 0" would be
        // false and this would wrongly report no update despite a newer name.
        assertTrue(
            isUpdateAvailable(
                serverCode = null,
                serverName = "2026.09.10.1432",
                installedCode = 0,
                installedName = "2026.09.09.1828",
            ),
        )
    }

    /**
     * The recorded migration constraint, pinned so it cannot be forgotten:
     * the old scheme's fourth segment was a commit count (~1895), the new
     * one is HHMM. Across a day boundary the date decides and all is well.
     */
    @Test
    fun `new-scheme name outranks an old-scheme name on a later day`() {
        assertTrue(isVersionNewer("2026.09.10.1432", "2026.09.09.1895"))
    }

    /**
     * ...but on the SAME day the comparison comes down to HHMM against a
     * commit count, and any build before ~19:00 UTC reads as older. This is
     * why the first new-scheme release had to be cut on a later calendar day.
     * Asserting the trap so nobody "fixes" it by accident.
     */
    @Test
    fun `same-day new-scheme name can read older than an old-scheme name`() {
        assertFalse(isVersionNewer("2026.09.09.1828", "2026.09.09.1895"))
    }

    @Test
    fun `name comparison degrades per segment rather than discarding`() {
        // The string is still compared rather than rejected outright: an
        // earlier segment decides and the unparseable tail never matters.
        assertTrue(isVersionNewer("2026.09.10.1432-dev", "2026.09.09.1828"))

        // A shorter name pads with zeros instead of being refused.
        assertTrue(isVersionNewer("2026.09.10", "2026.09.09.9999"))
        assertFalse(isVersionNewer("2026.09.10", "2026.09.10.0"))
    }

    /**
     * What "costs that segment's precision" actually means, and it is worth
     * pinning because it is a real edge rather than a nicety: when the
     * unparseable segment is the DECIDING one, it reads as 0 and loses. So a
     * `-dev` suffixed build compares as older than an unsuffixed one from the
     * same minute.
     *
     * That is the correct behaviour for a degrading parser — it is bounded
     * loss rather than a discarded string — but it is exactly why the channel
     * belongs in its own field and never in the name.
     */
    @Test
    fun `an unparseable deciding segment reads as zero and loses`() {
        assertFalse(isVersionNewer("2026.09.10.1432-dev", "2026.09.10.1000"))
    }

    /**
     * Both sides unparseable (branch-name builds) falls back to string
     * inequality, so a dev build still surfaces rather than comparing equal
     * and going silent.
     */
    @Test
    fun `two unparseable names fall back to string inequality`() {
        assertTrue(isVersionNewer("main", "dev"))
        assertFalse(isVersionNewer("dev", "dev"))
    }

    @Test
    fun `a leading v is ignored on either side`() {
        assertTrue(isVersionNewer("v2026.09.10.1432", "2026.09.09.1828"))
        assertFalse(isVersionNewer("v2026.09.10.1432", "v2026.09.10.1432"))
    }
}
