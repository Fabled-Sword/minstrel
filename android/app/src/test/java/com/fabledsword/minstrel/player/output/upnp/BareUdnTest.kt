package com.fabledsword.minstrel.player.output.upnp

import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import kotlin.test.assertEquals

/**
 * A Sonos names one speaker several ways: the renderer's route id carries
 * `uuid:` and an `_MR` suffix, a media server `_MS`, and the zone-group
 * topology neither. Bare, they compare equal.
 */
class BareUdnTest {

    @ParameterizedTest(name = "{0}")
    @CsvSource(
        "uuid:RINCON_ABC",
        "RINCON_ABC_MR",
        "RINCON_ABC_MS",
        "uuid:RINCON_ABC_MR",
        "uuid:RINCON_ABC_MS",
        "RINCON_ABC",
    )
    fun `every form of a speaker's id is the same bare id`(udn: String) {
        assertEquals("RINCON_ABC", udn.bareUdn())
    }
}
