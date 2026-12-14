package com.fabledsword.minstrel.player.output

import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import kotlin.test.assertEquals

/**
 * The idle timer arms when a speaker sits paused, and is cancelled by
 * playing again or leaving the speaker; anything else leaves it as it is.
 */
class IdleRevertDecisionTest {
    @ParameterizedTest(name = "engaged={0} playing={1} armed={2} -> {3}")
    @CsvSource(
        "true, false, false, ARM",
        "true, false, true, IGNORE",
        "true, true, true, CANCEL",
        "true, true, false, IGNORE",
        "false, false, true, CANCEL",
        "false, true, false, IGNORE",
    )
    fun `the idle timer`(
        engaged: Boolean,
        playing: Boolean,
        armed: Boolean,
        want: String,
    ) {
        assertEquals(want, idleRevertAction(upnpEngaged = engaged, isPlaying = playing, armed = armed).name)
    }
}
