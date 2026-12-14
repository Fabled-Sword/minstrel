package com.fabledsword.minstrel.player.output

import com.fabledsword.minstrel.models.TrackRef
import com.fabledsword.minstrel.player.RemoteStallWatchdog
import com.fabledsword.minstrel.player.StreamTokenProvider
import com.fabledsword.minstrel.player.output.upnp.AVTransportClient
import com.fabledsword.minstrel.player.output.upnp.SoapFaultException
import com.fabledsword.minstrel.player.output.upnp.TransportState
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs

/**
 * Drives a UPnP / DLNA renderer that has no queue of its own — anything that
 * isn't a Sonos. [SonosQueueLoader] hands a Sonos the whole queue; the queue
 * verbs it uses are Sonos extensions a generic renderer faults on. Here the
 * app holds the queue and the renderer holds one track at a time:
 *
 *  - SetAVTransportURI + Play starts a track.
 *  - SetNextAVTransportURI hands over the one after it, so a renderer that
 *    supports it moves on by itself, without a gap. The poll sees the
 *    renderer's URI change to that one and arms the next.
 *  - A renderer without SetNext (it faults) or one that accepts it and
 *    ignores it stops at the end of the track; [TrackEndDetector] tells that
 *    from a stop partway, and the app starts the next track itself.
 *
 * The renderer reports Track=1 for whatever it is playing, so the 1-based
 * queue position everything else keys on comes from here ([PollOutcome]).
 *
 * One mutex covers every write, because the poll's auto-advance and the
 * listener's skip both point the renderer somewhere and must not interleave.
 */
@Singleton
class SingleTrackLoader
    @Inject
    constructor(
        private val streamTokens: StreamTokenProvider,
    ) {
        private val mutex = Mutex()

        @Volatile private var queue: List<TrackRef> = emptyList()

        /** 0-based index of the track the renderer was last pointed at; -1 when none. */
        @Volatile var currentIndex: Int = -1
            private set

        private var currentUri: String = ""
        private var armedNextIndex: Int = -1
        private var armedNextUri: String = ""

        // Set when the renderer faults SetNextAVTransportURI: it does not have the
        // action, and asking again per track would only collect the same fault.
        // Cleared on every load, since a load may be a different renderer.
        private var nextUnsupported = false

        // Polls to wait before re-trying a SetNext that failed in transit. Each
        // try mints a URL from the server, so a failure is not retried every
        // second.
        private var armRetryPolls = 0

        // Whether the last poll found the current track played to its end. Read
        // by [queueState] for the stall watchdog.
        private var endedOnLastPoll = false

        private val endDetector = TrackEndDetector()

        /**
         * What a poll learned. [trackNumber] is the 1-based queue position the
         * renderer is playing (0 when nothing is loaded). [advanced] is true when
         * this poll started the next track itself, so the reading it was given is
         * already stale and the caller should not judge a stall from it.
         * [knownDurationMs] is the library's duration for that track, for a
         * renderer that reports none.
         */
        data class PollOutcome(
            val trackNumber: Int,
            val advanced: Boolean,
            val knownDurationMs: Long = 0L,
        )

        /** Take [queue] as the one to play, and start [index] on the renderer. */
        suspend fun load(
            transport: AVTransportClient,
            queue: List<TrackRef>,
            index: Int,
        ) = mutex.withLock {
            this.queue = queue
            nextUnsupported = false
            start(transport, index)
        }

        /**
         * Start [index] of the queue already held — a skip, a previous, or a tap
         * on a queue row. Returns false when [index] is outside the queue.
         */
        suspend fun playIndex(
            transport: AVTransportClient,
            index: Int,
        ): Boolean = mutex.withLock { start(transport, index) }

        /**
         * Attach to a renderer already playing [index] of [queue] at [uri] — a
         * session the phone lost touch with and the renderer carried on with —
         * without restarting it. Only arms the next track.
         */
        suspend fun adopt(
            transport: AVTransportClient,
            queue: List<TrackRef>,
            index: Int,
            uri: String,
        ) = mutex.withLock {
            this.queue = queue
            nextUnsupported = false
            pointedAt(index, uri)
            armNext(transport)
        }

        /**
         * The local queue changed under a playing track (play next, radio
         * append, a removal). Keep playing the current track and re-arm what
         * follows it. Returns false when the current track is gone from
         * [newQueue]; the caller then starts the new queue with [load].
         */
        suspend fun requeue(
            transport: AVTransportClient,
            newQueue: List<TrackRef>,
        ): Boolean =
            mutex.withLock {
                val playingId = queue.getOrNull(currentIndex)?.id
                val idx = playingId?.let { nearestIndexOf(newQueue, it, currentIndex) }
                queue = newQueue
                if (idx == null) return@withLock false
                currentIndex = idx
                // What was armed was chosen from the old queue; SetNext replaces it.
                armedNextIndex = -1
                armedNextUri = ""
                armNext(transport)
                true
            }

        /**
         * One poll's reading of the renderer. Follows a renderer that moved on by
         * itself, re-tries arming the next track, and starts the next track when
         * the current one has played to its end.
         */
        suspend fun onPoll(
            transport: AVTransportClient,
            trackUri: String,
            state: TransportState,
            positionMs: Long,
            durationMs: Long,
            playIntent: Boolean,
        ): PollOutcome =
            mutex.withLock {
                if (currentIndex !in queue.indices) return@withLock PollOutcome(0, advanced = false)
                val moved = followRenderer(trackUri)
                armNext(transport)
                if (moved) {
                    return@withLock PollOutcome(
                        currentIndex + 1,
                        advanced = false,
                        knownDurationMs(queue, currentIndex),
                    )
                }
                endedOnLastPoll =
                    endDetector.onPoll(state, positionMs, durationMs, knownDurationMs(queue, currentIndex))
                val next = currentIndex + 1
                val advance = endedOnLastPoll && playIntent && next in queue.indices
                if (advance) {
                    Timber.w("UPnP single-track: track %d ended; starting %d", currentIndex + 1, next + 1)
                    runCatching { start(transport, next) }
                        .onFailure { Timber.w(it, "UPnP single-track: could not start track %d", next + 1) }
                }
                PollOutcome(currentIndex + 1, advanced = advance, knownDurationMs(queue, currentIndex))
            }

        /**
         * For the stall watchdog: a renderer stopped at the end of the queue's
         * last track has simply finished. Anything else is left for the watchdog
         * to judge, as it would for a renderer that says nothing.
         */
        fun queueState(): RemoteStallWatchdog.QueueState =
            if (endedOnLastPoll && currentIndex == queue.lastIndex) {
                RemoteStallWatchdog.QueueState.COMPLETE
            } else {
                RemoteStallWatchdog.QueueState.UNKNOWN
            }

        private suspend fun start(
            transport: AVTransportClient,
            index: Int,
        ): Boolean {
            if (index !in queue.indices) return false
            val token = mint(index)
            transport.setAVTransportURIWithMetadata(token.url, token.mime, token.title)
            transport.play()
            pointedAt(index, token.url)
            armNext(transport)
            return true
        }

        private fun pointedAt(
            index: Int,
            uri: String,
        ) {
            currentIndex = index
            currentUri = uri
            armedNextIndex = -1
            armedNextUri = ""
            armRetryPolls = 0
            endedOnLastPoll = false
            endDetector.reset()
        }

        /**
         * Update [currentIndex] when the renderer's URI says it is playing
         * something other than the track we started. The armed next URI is the
         * common case (it advanced by itself); otherwise the track id in the URI
         * is looked up, for a renderer that was re-pointed some other way.
         * Returns true when the index moved.
         */
        private fun followRenderer(trackUri: String): Boolean {
            val idx =
                when {
                    trackUri.isEmpty() || trackUri == currentUri -> null
                    trackUri == armedNextUri -> armedNextIndex
                    else -> streamUriTrackId(trackUri)?.let { nearestIndexOf(queue, it, currentIndex + 1) }
                }
            if (idx == null || idx == currentIndex) return false
            Timber.w("UPnP single-track: renderer moved on to track %d", idx + 1)
            pointedAt(idx, trackUri)
            return true
        }

        private suspend fun armNext(transport: AVTransportClient) {
            val next = currentIndex + 1
            if (nextUnsupported || next !in queue.indices || next == armedNextIndex) return
            if (armRetryPolls > 0) {
                armRetryPolls -= 1
                return
            }
            runCatching {
                val token = mint(next)
                transport.setNextAVTransportURI(token.url, token.mime, token.title)
                token.url
            }.onSuccess { url ->
                armedNextIndex = next
                armedNextUri = url
            }.onFailure { e ->
                if (e is SoapFaultException) {
                    // The renderer answered: it has no SetNext. The app advances it.
                    Timber.w("UPnP single-track: SetNext refused (%s); advancing from the app", e.code)
                    nextUnsupported = true
                } else {
                    Timber.w(e, "UPnP single-track: SetNext failed; retrying later")
                    armRetryPolls = ARM_RETRY_POLLS
                }
            }
        }

        // Prerender both: the current track is about to be fetched, and the next
        // one is fetched the moment the renderer moves on.
        private suspend fun mint(index: Int) =
            streamTokens.mint(
                queue[index].id,
                asAlbum = SonosQueueLoader.playingAsAlbum(queue, index),
                prerender = true,
            )

        private companion object {
            const val ARM_RETRY_POLLS = 10
        }
    }

/** The library's duration of [queue]'s track at [index], or 0 when there is none. */
private fun knownDurationMs(
    queue: List<TrackRef>,
    index: Int,
): Long = queue.getOrNull(index)?.durationSec?.times(MILLIS_PER_SECOND) ?: 0L

/**
 * Index in [queue] of the track with [id], taking the occurrence nearest
 * [preferNear] so a track queued twice does not send the cursor across the
 * queue. Null when [id] is not queued.
 */
internal fun nearestIndexOf(
    queue: List<TrackRef>,
    id: String,
    preferNear: Int,
): Int? = queue.indices.filter { queue[it].id == id }.minByOrNull { abs(it - preferNear) }

/** The track id in a `.../api/tracks/{id}/stream...` URL, or null for any other URL. */
internal fun streamUriTrackId(uri: String): String? {
    val start = uri.indexOf(TRACKS_PATH_MARKER)
    if (start < 0) return null
    val idStart = start + TRACKS_PATH_MARKER.length
    val idEnd = uri.indexOf('/', idStart)
    return if (idEnd > idStart) uri.substring(idStart, idEnd) else null
}

private const val TRACKS_PATH_MARKER = "/api/tracks/"
private const val MILLIS_PER_SECOND = 1_000L
