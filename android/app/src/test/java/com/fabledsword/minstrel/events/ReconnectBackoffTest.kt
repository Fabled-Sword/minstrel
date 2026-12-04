package com.fabledsword.minstrel.events

import org.junit.jupiter.api.Test
import kotlin.random.Random
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ReconnectBackoffTest {
    @Test
    fun `doubles from two seconds to a five minute cap`() {
        val ladder = generateSequence(ReconnectBackoff.BASE_MS) { ReconnectBackoff.next(it) }.take(10).toList()
        assertEquals(listOf(2_000L, 4_000L, 8_000L, 16_000L, 32_000L, 64_000L, 128_000L, 256_000L), ladder.take(8))
        assertEquals(300_000L, ladder[8])
        assertEquals(300_000L, ladder[9])
    }

    @Test
    fun `jitter stays within a quarter either way and does spread`() {
        val random = Random(42)
        val waits = List(1_000) { ReconnectBackoff.jittered(100_000L, random) }
        assertTrue(waits.all { it in 75_000L..125_000L }, "out of bounds: ${waits.minOrNull()}..${waits.maxOrNull()}")
        assertTrue(waits.toSet().size > 100, "jitter should spread reconnects")
    }
}
