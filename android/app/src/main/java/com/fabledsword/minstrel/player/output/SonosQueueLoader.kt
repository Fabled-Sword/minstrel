package com.fabledsword.minstrel.player.output

import com.fabledsword.minstrel.di.ApplicationScope
import com.fabledsword.minstrel.models.TrackRef
import com.fabledsword.minstrel.player.RemotePlayerState
import com.fabledsword.minstrel.player.StreamTokenProvider
import com.fabledsword.minstrel.player.gain.AlbumPosition
import com.fabledsword.minstrel.player.gain.GainMath
import com.fabledsword.minstrel.player.output.upnp.AVTransportClient
import com.fabledsword.minstrel.player.output.upnp.SoapFaultException
import com.fabledsword.minstrel.player.output.upnp.bareUdn
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Owns the shape of a Sonos renderer's native queue: loading it, growing it,
 * diffing it against local queue mutations, and confirming the renderer
 * actually took what we sent.
 *
 * Kept apart from [OutputPickerController], which is about *which route is
 * selected*. How many tracks the renderer is holding is a separate concern
 * with its own failure modes: every write here is a SOAP call that can fail
 * individually, so [verifyQueueLength] reads the result back.
 *
 * Every URL sent is a leveled one: the server renders the track
 * at the user's loudness gain, or hands back the plain stream when leveling
 * is off. Renders are slow enough to matter, so the track playing and the
 * one after it are rendered ahead; the rest render when the speaker asks.
 */
@Singleton
class SonosQueueLoader
    @Inject
    constructor(
        @ApplicationScope private val scope: CoroutineScope,
        private val streamTokens: StreamTokenProvider,
        private val activeUpnpHolder: ActiveUpnpHolder,
        private val remoteState: RemotePlayerState,
    ) {
        // The queue as last sent to the renderer, for looking up the track after
        // the one it is playing.
        @Volatile private var sent: List<TrackRef> = emptyList()

        // The renderer track the next one was last prerendered for.
        @Volatile private var prerenderedAfter = 0

        suspend fun load(
            transport: AVTransportClient,
            route: OutputRoute,
            queue: List<TrackRef>,
            currentIndex: Int,
        ) {
            Timber.w("UPnP select: clear queue on %s", route.name)
            transport.removeAllTracksFromQueue()
            val initialEnd = (currentIndex + 1).coerceAtMost(queue.size)
            val initialBatch = queue.subList(0, initialEnd)
            Timber.w(
                "UPnP select: add %d initial tracks (currentIndex=%d, totalQueue=%d)",
                initialBatch.size,
                currentIndex,
                queue.size,
            )
            sent = queue
            prerenderedAfter = currentIndex + 1
            initialBatch.indices.forEach { idx ->
                val token = mint(queue, idx, prerender = idx == currentIndex)
                transport.addURIToQueue(
                    uri = token.url,
                    mime = token.mime,
                    title = token.title,
                    enqueuedURIPosition = idx + 1,
                )
            }
            val coordinatorUdn = route.id.bareUdn()
            val queueUri = "x-rincon-queue:$coordinatorUdn#0"
            Timber.w("UPnP select: SetAVTransportURI %s", queueUri)
            transport.setAVTransportURI(queueUri, "")
            Timber.w("UPnP select: Seek to track %d", currentIndex + 1)
            transport.seekToTrack(currentIndex + 1)
            Timber.w("UPnP select: Play")
            transport.play()
            Timber.w("UPnP select: initial done; backgrounding remainder")
            // Verify even when there is no tail to append: the initial batch is
            // sent the same way and can be dropped the same way.
            scope.launch {
                prerender(queue, currentIndex + 1)
                if (initialEnd < queue.size) {
                    extendQueueOnSonos(transport, route, queue, initialEnd)
                }
                verifyQueueLength(transport, route, queue)
            }
        }

        /**
         * Background-append tracks after activation. Runs concurrently with Sonos
         * playback. Cancels if the user disconnects from this route (active.routeId
         * changes or becomes null). Correctness of the result is [verifyQueueLength]'s
         * job, not this function's.
         */
        private suspend fun extendQueueOnSonos(
            transport: AVTransportClient,
            route: OutputRoute,
            queue: List<TrackRef>,
            startPosition: Int,
        ) {
            val count = queue.size - startPosition
            Timber.w(
                "UPnP extend: appending %d tracks starting at position %d",
                count,
                startPosition + 1,
            )
            val succeeded = appendTracksToQueue(transport, route, queue, startPosition)
            Timber.w("UPnP extend: done (%d / %d appended)", succeeded, count)
        }

        /**
         * Confirm the renderer holds as many tracks as we sent, and append the
         * tail it dropped.
         *
         * [appendTracksToQueue] tolerates individual failures and gives up after
         * [EXTEND_ABORT_AFTER_FAILURES] consecutive ones, because Sonos rate-limits
         * burst adds. Some tracks loaded beats none, but it leaves the renderer
         * holding a queue shorter than ours; unchecked, the renderer plays what
         * it has and stops, which looks exactly like playback dying for no
         * reason.
         *
         * Sonos appends sequentially, so a short queue means a missing tail: taking
         * `fullQueue.drop(nrTracks)` is the gap. Bounded at [VERIFY_ROUNDS] passes
         * so a renderer that refuses to grow can't spin here forever.
         */
        @Suppress("ReturnCount") // each bail-out is a distinct reason to stop verifying
        private suspend fun verifyQueueLength(
            transport: AVTransportClient,
            route: OutputRoute,
            fullQueue: List<TrackRef>,
        ) {
            repeat(VERIFY_ROUNDS) { round ->
                if (activeUpnpHolder.active.value?.routeId != route.id) return
                val nrTracks =
                    runCatching { transport.getMediaInfo().nrTracks }
                        .getOrElse { e ->
                            Timber.w(e, "UPnP verify: GetMediaInfo failed on %s", route.name)
                            return
                        }
                // 0 means the renderer told us nothing usable, not that its queue
                // is empty. Guessing "empty" here would re-send the whole queue to
                // a renderer that is playing it perfectly well.
                if (nrTracks <= 0) {
                    Timber.w("UPnP verify: no usable NrTracks from %s; skipping", route.name)
                    return
                }
                if (nrTracks >= fullQueue.size) {
                    Timber.w("UPnP verify: renderer holds %d tracks, queue intact", nrTracks)
                    return
                }
                Timber.w(
                    "UPnP verify: %s holds %d of %d tracks; appending %d missing (round %d)",
                    route.name,
                    nrTracks,
                    fullQueue.size,
                    fullQueue.size - nrTracks,
                    round + 1,
                )
                appendTracksToQueue(transport, route, fullQueue, nrTracks)
            }
            Timber.w("UPnP verify: gave up repairing queue length on %s", route.name)
        }

        /**
         * Append [queue] from [startPosition] (0-based) on, returning how many landed.
         * Tolerates individual AddURIToQueue failures — log and continue so some
         * tracks loaded is better than zero tracks loaded — and stops early after
         * [EXTEND_ABORT_AFTER_FAILURES] consecutive ones.
         */
        private suspend fun appendTracksToQueue(
            transport: AVTransportClient,
            route: OutputRoute,
            queue: List<TrackRef>,
            startPosition: Int,
        ): Int {
            var consecutiveFailures = 0
            var succeeded = 0
            var aborted = false
            for (i in 0 until queue.size - startPosition) {
                if (aborted) break
                if (activeUpnpHolder.active.value?.routeId != route.id) {
                    Timber.w("UPnP extend: cancelled at offset %d (route changed)", i)
                    aborted = true
                } else {
                    val outcome =
                        runCatching {
                            val token = mint(queue, startPosition + i)
                            transport.addURIToQueue(
                                uri = token.url,
                                mime = token.mime,
                                title = token.title,
                                enqueuedURIPosition = startPosition + i + 1,
                            )
                        }
                    if (outcome.isSuccess) {
                        consecutiveFailures = 0
                        succeeded += 1
                        // Throttle the burst so Sonos's burst-add rejection does not
                        // kick in (rapid adds start failing in a run, which looks like a
                        // rate limit). The delay is small enough that extending 100
                        // tracks adds only ~5s to background work that's already async.
                        delay(EXTEND_THROTTLE_MS)
                    } else {
                        consecutiveFailures += 1
                        val e = outcome.exceptionOrNull()
                        val detail =
                            (e as? SoapFaultException)?.let {
                                "code=${it.code} desc=${it.description}"
                            } ?: e?.message
                        Timber.w(e, "UPnP extend: append failed at offset %d -- %s", i, detail)
                        if (consecutiveFailures >= EXTEND_ABORT_AFTER_FAILURES) {
                            Timber.w(
                                "UPnP extend: aborting after %d consecutive failures",
                                consecutiveFailures,
                            )
                            aborted = true
                        }
                    }
                }
            }
            return succeeded
        }

        /**
         * Diff-based incremental Sonos queue sync. Returns true when the new
         * queue can be produced from the old one with a remove-then-insert at
         * the same middle slice -- the common-prefix and common-suffix portions
         * stay untouched, and the current Sonos track must lie in the preserved
         * prefix (otherwise the diff would orphan playback). Returns false to
         * signal the caller to fall back to a full reload.
         */
        suspend fun tryIncrementalResync(
            transport: AVTransportClient,
            oldIds: List<String>,
            newQueue: List<TrackRef>,
        ): Boolean {
            val newIds = newQueue.map { it.id }
            sent = newQueue
            if (oldIds == newIds) return true
            val prefixLen = commonPrefixLength(oldIds, newIds)
            val suffixLen =
                commonSuffixLength(
                    oldIds.subList(prefixLen, oldIds.size),
                    newIds.subList(prefixLen, newIds.size),
                )
            val removedCount = oldIds.size - prefixLen - suffixLen
            val addedCount = newIds.size - prefixLen - suffixLen
            // Sonos's current track number is 1-based; compare against the
            // preserved-prefix range as 0-based. If the current track is in
            // the removed slice, incremental can't preserve playback -- caller
            // falls back to full rebuild.
            val currentSonosIdx0 = remoteState.trackNumber - 1
            val canApply = currentSonosIdx0 in 0 until prefixLen
            if (canApply) {
                applyQueueDiff(transport, newQueue, prefixLen, removedCount, addedCount)
            } else {
                Timber.w(
                    "Sonos incremental: current track %d not in preserved prefix [0,%d); full rebuild",
                    currentSonosIdx0,
                    prefixLen,
                )
            }
            return canApply
        }

        private suspend fun applyQueueDiff(
            transport: AVTransportClient,
            newQueue: List<TrackRef>,
            prefixLen: Int,
            removedCount: Int,
            addedCount: Int,
        ) {
            if (removedCount > 0) {
                Timber.w(
                    "Sonos incremental: RemoveTrackRangeFromQueue start=%d count=%d",
                    prefixLen + 1,
                    removedCount,
                )
                transport.removeTrackRangeFromQueue(
                    startingIndex = prefixLen + 1,
                    numberOfTracks = removedCount,
                )
            }
            if (addedCount == 0) return
            Timber.w(
                "Sonos incremental: AddURIToQueue x%d starting at position %d",
                addedCount,
                prefixLen + 1,
            )
            for (i in 0 until addedCount) {
                val token = mint(newQueue, prefixLen + i)
                transport.addURIToQueue(
                    uri = token.url,
                    mime = token.mime,
                    title = token.title,
                    enqueuedURIPosition = prefixLen + i + 1,
                )
                if (i > 0) delay(EXTEND_THROTTLE_MS)
            }
        }

        /**
         * Called on every poll with the renderer's 1-based track number. When it
         * moves, the track after it is rendered ahead, so the speaker's fetch of
         * it finds the render ready.
         */
        fun onRendererTrack(trackNumber: Int) {
            if (trackNumber <= 0 || trackNumber == prerenderedAfter) return
            prerenderedAfter = trackNumber
            val queue = sent
            scope.launch { prerender(queue, trackNumber) }
        }

        private suspend fun prerender(
            queue: List<TrackRef>,
            index: Int,
        ) {
            if (index !in queue.indices) return
            runCatching { mint(queue, index, prerender = true) }
                .onFailure { Timber.w(it, "UPnP prerender failed for %s", queue[index].id) }
        }

        private suspend fun mint(
            queue: List<TrackRef>,
            index: Int,
            prerender: Boolean = false,
        ) = streamTokens.mint(queue[index].id, asAlbum = playingAsAlbum(queue, index), prerender = prerender)

        private fun commonPrefixLength(
            a: List<String>,
            b: List<String>,
        ): Int {
            val limit = minOf(a.size, b.size)
            for (i in 0 until limit) {
                if (a[i] != b[i]) return i
            }
            return limit
        }

        private fun commonSuffixLength(
            a: List<String>,
            b: List<String>,
        ): Int {
            val limit = minOf(a.size, b.size)
            for (i in 0 until limit) {
                if (a[a.size - 1 - i] != b[b.size - 1 - i]) return i
            }
            return limit
        }

        companion object {
            /**
             * Whether [queue]'s track at [index] plays among its album in order,
             * judged by its neighbours in the renderer's queue, which plays
             * straight through.
             */
            internal fun playingAsAlbum(
                queue: List<TrackRef>,
                index: Int,
            ): Boolean =
                GainMath.playingAsAlbum(
                    prev = queue.getOrNull(index - 1)?.let(::position),
                    cur = position(queue[index]),
                    next = queue.getOrNull(index + 1)?.let(::position),
                )

            private fun position(t: TrackRef) = AlbumPosition(t.albumId.ifEmpty { null }, t.discNumber, t.trackNumber)

            // Abort the append loop after this many consecutive AddURIToQueue
            // failures; Sonos rate-limits burst adds and a wall of failures means
            // it has stopped accepting, not that the next one might land.
            private const val EXTEND_ABORT_AFTER_FAILURES = 3
            private const val EXTEND_THROTTLE_MS = 50L

            // Verify/repair passes after a queue load. Two: one to catch the
            // common case (a rate-limit burst dropped a chunk), one to catch a
            // repair that itself got rate-limited. Beyond that the renderer is
            // refusing for a reason retrying won't fix, and the stall watchdog
            // becomes the backstop.
            private const val VERIFY_ROUNDS = 2
        }
    }
