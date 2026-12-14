package com.fabledsword.minstrel.events

import kotlin.random.Random

/**
 * How long [EventsStream] waits before reconnecting.
 *
 * The stream is wanted around the clock once notifications arrive with the app
 * closed, so a server that is down overnight must not cost a radio wakeup
 * every few seconds: a flat 2s retry is 1,800 wakeups an hour. The wait
 * doubles from [BASE_MS] to [MAX_MS]. The jitter spreads the moment every
 * phone on the server reconnects, which is when the server has just come
 * back and can least take a spike.
 *
 * A network coming up (a hint, never a gate) or the app coming to the
 * foreground reconnects at once and starts the ladder over.
 */
internal object ReconnectBackoff {
    const val BASE_MS = 2_000L
    const val MAX_MS = 300_000L
    private const val JITTER = 0.25

    /** The wait after [currentMs], before jitter. */
    fun next(currentMs: Long): Long = (currentMs * 2).coerceAtMost(MAX_MS)

    /** [ms] moved by up to a quarter either way. */
    fun jittered(
        ms: Long,
        random: Random = Random.Default,
    ): Long {
        val spread = ms * JITTER
        return (ms + random.nextDouble(-spread, spread)).toLong()
    }
}
