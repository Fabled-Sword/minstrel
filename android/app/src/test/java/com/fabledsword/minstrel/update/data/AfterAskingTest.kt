package com.fabledsword.minstrel.update.data

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

/** Back from the "install unknown apps" page, an update that was asked for carries on. */
class AfterAskingTest {
    @Test
    fun `allowed now, the update carries on`() {
        assertEquals(AfterAsking.FETCH, afterAsking(asked = true, mayInstall = true, offered = true, busy = false))
    }

    @Test
    fun `back without allowing it, the listener is told and the offer stays`() {
        assertEquals(AfterAsking.REFUSED, afterAsking(asked = true, mayInstall = false, offered = true, busy = false))
    }

    @Test
    fun `nothing asked, nothing happens`() {
        assertEquals(AfterAsking.WAIT, afterAsking(asked = false, mayInstall = true, offered = true, busy = false))
    }

    @Test
    fun `an offer not known yet, or an install under way, waits`() {
        assertEquals(AfterAsking.WAIT, afterAsking(asked = true, mayInstall = true, offered = false, busy = false))
        assertEquals(AfterAsking.WAIT, afterAsking(asked = true, mayInstall = true, offered = true, busy = true))
    }
}
