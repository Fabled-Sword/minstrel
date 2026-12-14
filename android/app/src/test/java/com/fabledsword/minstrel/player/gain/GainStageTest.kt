package com.fabledsword.minstrel.player.gain

import org.junit.jupiter.api.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class GainStageTest {
    private fun floats(vararg v: Float): ByteBuffer =
        ByteBuffer.allocateDirect(v.size * 4).order(ByteOrder.nativeOrder()).apply {
            v.forEach { putFloat(it) }
            flip()
        }

    private fun shorts(vararg v: Short): ByteBuffer =
        ByteBuffer.allocateDirect(v.size * 2).order(ByteOrder.nativeOrder()).apply {
            v.forEach { putShort(it) }
            flip()
        }

    private fun runFloat(
        stage: GainStage,
        input: ByteBuffer,
        target: Float,
        limiting: Boolean,
    ): FloatArray {
        val out = ByteBuffer.allocateDirect(input.remaining()).order(ByteOrder.nativeOrder())
        stage.process(input, out, channels = 2, isFloat = true, target = target, limiting = limiting)
        out.flip()
        return FloatArray(out.remaining() / 4) { out.float }
    }

    @Test
    fun `a stream that starts at its gain is scaled from the first sample`() {
        val stage = GainStage().apply { reset(sampleRate = 44_100, channels = 2, startGain = 0.5f) }
        val out = runFloat(stage, floats(0.8f, -0.4f), target = 0.5f, limiting = false)
        assertEquals(0.4f, out[0], 1e-6f)
        assertEquals(-0.2f, out[1], 1e-6f)
    }

    @Test
    fun `a changed target ramps rather than steps`() {
        val stage = GainStage().apply { reset(sampleRate = 44_100, channels = 2, startGain = 1f) }
        val n = 44_100 // one second of stereo frames
        val input = floats(*FloatArray(n * 2) { 0.5f })
        val out = runFloat(stage, input, target = 0.5f, limiting = false)
        assertTrue(out[0] > 0.49f, "first frame barely moved: ${out[0]}")
        assertEquals(0.25f, out.last(), 1e-3f)
    }

    @Test
    fun `the limiter holds a boosted peak at -1 dBFS`() {
        val stage = GainStage().apply { reset(sampleRate = 44_100, channels = 2, startGain = 4f) }
        val out = runFloat(stage, floats(0.9f, -0.9f, 0.1f, 0.1f), target = 4f, limiting = true)
        out.forEach { assertTrue(abs(it) <= GainStage.LIMIT_CEILING + 1e-6f, "sample $it over the ceiling") }
    }

    @Test
    fun `without the limiter a boost is clamped to full scale, 16-bit included`() {
        val stage = GainStage().apply { reset(sampleRate = 44_100, channels = 2, startGain = 4f) }
        val input = shorts(20_000, -20_000)
        val out = ByteBuffer.allocateDirect(4).order(ByteOrder.nativeOrder())
        stage.process(input, out, channels = 2, isFloat = false, target = 4f, limiting = false)
        out.flip()
        assertEquals(Short.MAX_VALUE, out.short)
        assertEquals((-Short.MAX_VALUE).toShort(), out.short)
    }

    @Test
    fun `unity is a pass-through`() {
        val stage = GainStage().apply { reset(sampleRate = 44_100, channels = 2, startGain = 1f) }
        assertTrue(stage.isUnity(target = 1f, limiting = false))
        assertTrue(!stage.isUnity(target = 1f, limiting = true))
    }
}
