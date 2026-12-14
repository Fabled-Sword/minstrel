package com.fabledsword.minstrel.player.gain

import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * The sample arithmetic of [GainAudioProcessor], apart from Media3 so it can
 * be tested on the JVM: a gain that ramps toward its target, then an
 * optional peak limiter, then a clamp to full scale. Interleaved 16-bit or
 * float PCM in, the same format out.
 */
internal class GainStage {
    private var gain = 1f
    private var envelope = 0f
    private var rampCoeff = 1f
    private var releaseCoeff = 0f
    private var frame = FloatArray(2)

    /** Sets the sample rate and channel count, and starts the gain at [startGain]. */
    fun reset(
        sampleRate: Int,
        channels: Int,
        startGain: Float,
    ) {
        val rate = sampleRate.coerceAtLeast(1).toFloat()
        rampCoeff = 1f - exp(-1f / (RAMP_SECONDS * rate))
        releaseCoeff = exp(-1f / (RELEASE_SECONDS * rate))
        if (frame.size < channels) frame = FloatArray(channels)
        gain = startGain
        envelope = 0f
    }

    /** True when processing would copy the input unchanged. */
    fun isUnity(
        target: Float,
        limiting: Boolean,
    ): Boolean = gain == 1f && target == 1f && !limiting

    /**
     * Processes every whole frame of [input] into [out]. A trailing partial
     * frame is dropped, as Media3's own processors do.
     */
    @Suppress("LongParameterList") // the PCM layout is four facts; a holder type would only rename them
    fun process(
        input: ByteBuffer,
        out: ByteBuffer,
        channels: Int,
        isFloat: Boolean,
        target: Float,
        limiting: Boolean,
    ) {
        val bytesPerFrame = channels * if (isFloat) FLOAT_BYTES else PCM16_BYTES
        val frames = input.remaining() / bytesPerFrame
        repeat(frames) {
            gain += (target - gain) * rampCoeff
            var peak = 0f
            for (c in 0 until channels) {
                val s = (if (isFloat) input.float else input.short / PCM16_SCALE) * gain
                frame[c] = s
                peak = max(peak, abs(s))
            }
            var reduce = 1f
            if (limiting) {
                envelope = max(peak, envelope * releaseCoeff)
                if (envelope > LIMIT_CEILING) reduce = LIMIT_CEILING / envelope
            }
            for (c in 0 until channels) {
                val v = (frame[c] * reduce).coerceIn(-1f, 1f)
                if (isFloat) out.putFloat(v) else out.putShort((v * PCM16_MAX).roundToInt().toShort())
            }
        }
        input.position(input.limit())
    }

    companion object {
        /** -1 dBFS, the ceiling the web player's limiter holds too. */
        const val LIMIT_CEILING = 0.8913f

        private const val RAMP_SECONDS = 0.05f
        private const val RELEASE_SECONDS = 0.25f
        private const val PCM16_SCALE = 32768f
        private const val PCM16_MAX = 32767f
        private const val PCM16_BYTES = 2
        private const val FLOAT_BYTES = 4
    }
}
