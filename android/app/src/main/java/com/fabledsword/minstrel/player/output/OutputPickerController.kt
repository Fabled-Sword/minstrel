@file:Suppress("TooManyFunctions") // 5 MediaRouter.Callback overrides inflate the count

package com.fabledsword.minstrel.player.output

import android.content.Context
import androidx.mediarouter.media.MediaControlIntent
import androidx.mediarouter.media.MediaRouteSelector
import androidx.mediarouter.media.MediaRouter
import com.fabledsword.minstrel.di.ApplicationScope
import com.fabledsword.minstrel.models.TrackRef
import com.fabledsword.minstrel.player.PlayerController
import com.fabledsword.minstrel.player.PlayerFactory
import com.fabledsword.minstrel.player.RemotePlayerState
import com.fabledsword.minstrel.player.output.upnp.AVTransportClient
import com.fabledsword.minstrel.player.output.upnp.RenderingControlClient
import com.fabledsword.minstrel.player.output.upnp.SoapClient
import com.fabledsword.minstrel.player.output.upnp.TransportState
import com.fabledsword.minstrel.player.output.upnp.UpnpDiscoveryController
import com.fabledsword.minstrel.player.output.upnp.UpnpRoute
import com.fabledsword.minstrel.player.output.upnp.bareUdn
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.OkHttpClient
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Snapshot of the audio output route state. [current] is the live
 * route audio is being delivered to. [available] is every route the
 * picker knows about -- MediaRouter system routes merged with
 * UPnP/DLNA renderers discovered on the LAN -- with the BuiltIn
 * "Phone speaker" pinned first, everything else alphabetical.
 */
data class RouteSnapshot(
    val current: OutputRoute,
    val available: List<OutputRoute>,
)

/**
 * Hilt-singleton facade over [MediaRouter] + [UpnpDiscoveryController].
 * Owns the callback lifecycle — default passive behavior at process
 * start (route list updates without forcing Bluetooth scans), upgrades
 * to active discovery while the picker sheet is open so newly-paired
 * devices appear promptly. The [routesState] StateFlow projects the
 * current route + sorted available list as a [RouteSnapshot]; the
 * picker ViewModel collects it.
 *
 * Selection branches on [OutputRoute.Protocol]:
 *  - [OutputRoute.Protocol.SYSTEM] — MediaRouter.selectRoute (built-in,
 *    wired, Bluetooth)
 *  - [OutputRoute.Protocol.UPNP] — pause local playback so audio yields
 *    to the network speaker, then hand the renderer the queue: a Sonos
 *    takes all of it through [SonosQueueLoader]; any other UPnP / DLNA
 *    renderer takes one track at a time through [SingleTrackLoader]
 *    (see [QueueMode])
 *  - [OutputRoute.Protocol.CAST] / [OutputRoute.Protocol.SONOS] —
 *    not implemented; selecting one does nothing.
 */
@Singleton
class OutputPickerController
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        @ApplicationScope private val scope: CoroutineScope,
        private val upnpDiscovery: UpnpDiscoveryController,
        private val playerController: PlayerController,
        private val playerFactory: PlayerFactory,
        private val sonosQueue: SonosQueueLoader,
        private val singleTrack: SingleTrackLoader,
        private val activeUpnpHolder: ActiveUpnpHolder,
        private val remoteState: RemotePlayerState,
        private val okHttp: OkHttpClient,
    ) {
        private val mediaRouter = MediaRouter.getInstance(context)

        private val selector =
            MediaRouteSelector
                .Builder()
                .addControlCategory(MediaControlIntent.CATEGORY_LIVE_AUDIO)
                .build()

        /**
         * Internal projection of the live MediaRouter snapshot. Refreshed
         * on every Callback event; combined downstream with UPnP routes
         * into the public [routesState].
         */
        private val systemRoutesInternal = MutableStateFlow(snapshotFromRouter())

        private val selectedUpnpRouteIdInternal = MutableStateFlow<String?>(null)
        private val selectUpnpMutex = Mutex()

        val routesState: StateFlow<RouteSnapshot> =
            combine(
                systemRoutesInternal,
                upnpDiscovery.routes,
                upnpDiscovery.sonosTopology,
                selectedUpnpRouteIdInternal,
            ) { sys, upnp, _, upnpSelected ->
                val suppressed = upnpDiscovery.nonCoordinatorMemberUdns()
                val visibleUpnp =
                    upnp
                        .filter { it.id.bareUdn() !in suppressed } // suppressed set is bare UDNs
                        .map { OutputRoute.fromUpnpRoute(it) }
                val merged = sys.available + visibleUpnp
                val current =
                    if (upnpSelected != null) {
                        merged.firstOrNull { it.id == upnpSelected } ?: sys.current
                    } else {
                        sys.current
                    }
                RouteSnapshot(current = current, available = sortRoutes(merged))
            }.stateIn(scope, SharingStarted.Eagerly, systemRoutesInternal.value)

        private val callback =
            object : MediaRouter.Callback() {
                override fun onRouteAdded(
                    router: MediaRouter,
                    route: MediaRouter.RouteInfo,
                ) = refresh()

                override fun onRouteChanged(
                    router: MediaRouter,
                    route: MediaRouter.RouteInfo,
                ) = refresh()

                override fun onRouteRemoved(
                    router: MediaRouter,
                    route: MediaRouter.RouteInfo,
                ) = refresh()

                override fun onRouteSelected(
                    router: MediaRouter,
                    route: MediaRouter.RouteInfo,
                    reason: Int,
                ) = refresh()

                override fun onRouteUnselected(
                    router: MediaRouter,
                    route: MediaRouter.RouteInfo,
                    reason: Int,
                ) = refresh()
            }

        // Last-synced queue identity. Used by observeQueueChangesForSonosResync
        // to detect when the user has mutated the queue (full replacement,
        // playNext insert, or radio-append) while UPnP is active and apply the
        // minimum-incremental set of Sonos SOAP operations to bring its native
        // queue back in sync. Stored as the full id list (not a join-key) so we
        // can run the longest-common-prefix / common-suffix diff.
        private var lastSyncedQueueIds: List<String>? = null

        // Idle-revert timer. Armed when playback is paused/stopped on a UPnP
        // route; fires revertToPhoneOnIdle after IDLE_REVERT_MS of continuous
        // non-playing. Cancelled on resume, route change, or explicit disconnect.
        // See idleRevertAction for the arm/cancel decision.
        private var idleRevertJob: Job? = null

        init {
            // Two-arg addCallback registers with no discovery flag —
            // androidx.mediarouter 1.7.0's default passive behavior:
            // route-list updates flow through onRouteAdded/Removed/Changed
            // without forcing Bluetooth scans. (There is no
            // CALLBACK_FLAG_PASSIVE_DISCOVERY constant; absent flag = passive.)
            mediaRouter.addCallback(selector, callback)
            // When MinstrelForwardingPlayer reports the active UPnP route has
            // dropped (the poll loop's consecutive-failure threshold tripping --
            // the sole drop arbiter; a failed transport command does not drop),
            // clear the UPnP selection state and fall back to local ExoPlayer at
            // the last-known remote position. This mirrors selectSystem's disconnect
            // path but skips the Stop SOAP since the device is already unreachable.
            scope.launch {
                playerFactory.dropEvents.collect { handleRemoteDrop() }
            }
            scope.launch { observeQueueChangesForSonosResync() }
            scope.launch { observeQueueRepairRequests() }
            scope.launch { observeIdleRevertWhileUpnp() }
            scope.launch { observeSelectedRouteDisappearance() }
        }

        /**
         * Revert the UPnP selection to the phone when the selected renderer leaves
         * discovery (powered off / off the LAN) while we are NOT actively casting
         * to it. Without this the selection could pin to a ghost route, so a later
         * "play" would target a speaker that's gone. An *active* cast is left alone
         * -- its own poll loop arbitrates liveness and won't drop on a mere
         * discovery gap. Routes leave discovery via [UpnpDiscoveryController]'s
         * post-picker-scan prune; this reacts to the resulting routes change.
         */
        private suspend fun observeSelectedRouteDisappearance() {
            upnpDiscovery.routes.collect { routes ->
                val selected = selectedUpnpRouteIdInternal.value
                val present = routes.any { it.id == selected }
                val casting = activeUpnpHolder.active.value?.routeId == selected
                if (selected != null && !present && !casting) {
                    Timber.w(
                        "Output: selected UPnP route %s left discovery; reverting to phone",
                        selected,
                    )
                    selectedUpnpRouteIdInternal.value = null
                }
            }
        }

        /**
         * Arm/cancel the idle-revert timer as playback state changes while a
         * UPnP route is engaged. "Engaged" = active OR target set, so the brief
         * selectUpnp/resync window (active momentarily null, target set) doesn't
         * spuriously fire. The arm/cancel choice is the pure idleRevertAction.
         */
        private suspend fun observeIdleRevertWhileUpnp() {
            playerController.uiState.collect { state ->
                val engaged =
                    activeUpnpHolder.active.value != null ||
                        activeUpnpHolder.target.value != null
                val armed = idleRevertJob?.isActive == true
                when (idleRevertAction(engaged, state.isPlaying, armed)) {
                    IdleRevertAction.ARM ->
                        idleRevertJob =
                            scope.launch {
                                delay(IDLE_REVERT_MS)
                                revertToPhoneOnIdle()
                            }
                    IdleRevertAction.CANCEL -> {
                        idleRevertJob?.cancel()
                        idleRevertJob = null
                    }
                    IdleRevertAction.IGNORE -> Unit
                }
            }
        }

        /**
         * Timer fired: the user paused on a UPnP route and never resumed.
         * Stop the renderer (best-effort -- it's reachable, unlike a drop),
         * clear the UPnP overlay so routesState falls back to the phone, and
         * seek local ExoPlayer to the last remote position. No play(): the
         * user was paused, so we revert routing silently. Guarded by the
         * selectUpnpMutex so it can't race selectUpnp/resync.
         */
        private suspend fun revertToPhoneOnIdle() =
            selectUpnpMutex.withLock {
                if (remoteState.isPlaying) return@withLock // resumed at the boundary
                val active = activeUpnpHolder.active.value
                val capturedPositionMs = remoteState.positionMs
                runCatching { active?.avTransport?.stop() }
                    .onFailure { Timber.w(it, "UPnP Stop failed during idle revert") }
                activeUpnpHolder.set(null)
                activeUpnpHolder.setTarget(null)
                selectedUpnpRouteIdInternal.value = null
                idleRevertJob = null
                playerController.seekTo(capturedPositionMs)
            }

        /**
         * When the user plays a different playlist while Sonos is active,
         * PlayerController.setQueue replaces the local queue but Sonos's
         * native queue still holds the OLD tracks. MinstrelForwardingPlayer's
         * setMediaItems override clears holder.active + sets target so the
         * imminent play() call drops (drops via isLoadingUpnp() = true). Then
         * this collector observes the uiState.queue change and re-runs
         * SonosQueueLoader.load to push the new tracks to Sonos.
         *
         * Discrimination: selectUpnp's initial-load path doesn't change
         * uiState.queue (the queue was already populated before route
         * selection), so this collector doesn't fire during that window. Only
         * a fresh setQueue from PlayerController bumps the joined-ids key.
         */
        private suspend fun observeQueueChangesForSonosResync() {
            playerController.uiState.collect { state ->
                val newIds = state.queue.map { it.id }
                val oldIds = lastSyncedQueueIds
                if (newIds == oldIds) return@collect
                lastSyncedQueueIds = newIds
                // Route can be in target (setMediaItems-induced clearing already
                // ran in ForwardingPlayer) OR in active (queue changed via
                // addMediaItem / removeMediaItems etc. which don't hit the
                // markPending hook).
                val routeId =
                    activeUpnpHolder.target.value
                        ?: activeUpnpHolder.active.value?.routeId
                        ?: return@collect
                if (state.queue.isEmpty()) {
                    Timber.w("Sonos resync skipped: empty queue (clearing target)")
                    activeUpnpHolder.setTarget(null)
                    return@collect
                }
                scope.launch {
                    resyncSonosQueue(routeId, oldIds.orEmpty(), state.queue, state.queueIndex)
                }
            }
        }

        /**
         * Rebuild the renderer's queue when playback stopped because the renderer
         * ran off the end of a queue shorter than ours.
         *
         * [SonosQueueLoader] tolerates individual AddURIToQueue failures and
         * gives up appending after a few consecutive ones
         * -- Sonos rate-limits burst adds. Until this existed that left a short
         * queue on the renderer and nothing to notice it: the renderer played what
         * it had and stopped, and the app went on believing there were forty
         * tracks left. [MinstrelForwardingPlayer] now compares GetMediaInfo's
         * NrTracks against the local queue and asks for this.
         *
         * A full reload, not an incremental diff: the renderer's copy is known to
         * be wrong, and the diff path reasons from what we *think* it holds, which
         * is exactly the assumption that failed. The load re-seeks to the
         * current track and plays, so recovery lands where the listener was.
         */
        private suspend fun observeQueueRepairRequests() {
            playerFactory.queueRepairEvents.collect {
                val routeId =
                    selectedUpnpRouteIdInternal.value
                        ?: activeUpnpHolder.active.value?.routeId
                if (routeId == null) {
                    Timber.w("Sonos queue repair skipped: no UPnP route selected")
                    return@collect
                }
                val state = playerController.uiState.value
                if (state.queue.isEmpty()) {
                    Timber.w("Sonos queue repair skipped: local queue is empty")
                    return@collect
                }
                // Resume on the track AFTER the current one. The renderer stopped
                // because it finished the last track it had; the local cursor is
                // synced to that track, so reloading at it would replay something
                // the listener just heard. The next one is what they never got.
                val resumeAt = (state.queueIndex + 1).coerceAtMost(state.queue.size - 1)
                repairSonosQueue(routeId, state.queue, resumeAt)
            }
        }

        private suspend fun repairSonosQueue(
            routeId: String,
            queue: List<TrackRef>,
            currentIndex: Int,
        ) = selectUpnpMutex.withLock {
            val upnpRoute = upnpDiscovery.routes.value.firstOrNull { it.id == routeId }
            val transport = upnpDiscovery.transportFor(routeId)
            if (upnpRoute == null || transport == null) {
                Timber.w("Sonos queue repair: route or transport gone for %s", routeId)
                return@withLock
            }
            if (!upnpRoute.isSonos) {
                // Only a native queue can be truncated; a one-track renderer
                // never asks for this.
                Timber.w("Sonos queue repair skipped: %s holds no queue", upnpRoute.name)
                return@withLock
            }
            val outputRoute = OutputRoute.fromUpnpRoute(upnpRoute)
            Timber.w(
                "Sonos queue repair: reloading %d tracks on %s (resuming at index %d)",
                queue.size,
                outputRoute.name,
                currentIndex,
            )
            runCatching {
                sonosQueue.load(transport, outputRoute, queue, currentIndex)
            }.onFailure { e ->
                // Leave the route active: the renderer is reachable enough to have
                // told us its queue length, so dropping to local would be a harsher
                // remedy than letting the next stall re-decide.
                Timber.w(e, "Sonos queue repair failed on %s", outputRoute.name)
            }
        }

        /**
         * Bring Sonos's native queue back in sync with the local queue after a
         * mutation. Tries an incremental SOAP diff first (RemoveTrackRangeFromQueue
         * + AddURIToQueue at the insertion point) so playback continues without
         * interruption -- that's what playNext / radio-append want. Falls back to
         * the full removeAllTracks + reload path when the diff implies the current
         * Sonos track was deleted (e.g. user switched playlists), which is what
         * the user-reported "Sonos queue does not update" bug needed.
         */
        private suspend fun resyncSonosQueue(
            routeId: String,
            oldIds: List<String>,
            newQueue: List<TrackRef>,
            newCurrentIndex: Int,
        ) = selectUpnpMutex.withLock {
            val upnpRoute = upnpDiscovery.routes.value.firstOrNull { it.id == routeId }
            val transport = upnpDiscovery.transportFor(routeId)
            if (upnpRoute == null || transport == null) {
                Timber.w(
                    "Sonos resync: route or transport gone for %s, dropping to local",
                    routeId,
                )
                activeUpnpHolder.setTarget(null)
                selectedUpnpRouteIdInternal.value = null
                return@withLock
            }
            if (!upnpRoute.isSonos) {
                resyncSingleTrack(upnpRoute, transport, newQueue, newCurrentIndex)
                return@withLock
            }
            // The incremental diff is for a queue changed under a cast that kept
            // running (play next, an append, a removal): it leaves the playing
            // track alone. A queue REPLACED through setMediaItems has already
            // cleared active, and the listener asked for its start track and for
            // it to play -- both of which the diff would ignore, and with active
            // never restored the app would think it had gone back to the phone
            // while the speaker played on. That case reloads in full below.
            val stillActive = activeUpnpHolder.active.value?.routeId == routeId
            val handledIncrementally =
                stillActive &&
                    runCatching {
                        sonosQueue.tryIncrementalResync(transport, oldIds, newQueue)
                    }.getOrElse { e ->
                        Timber.w(e, "Sonos incremental resync errored; falling back to full reload")
                        false
                    }
            if (handledIncrementally) {
                activeUpnpHolder.setTarget(null)
                return@withLock
            }
            // Full rebuild: ensure active is cleared so transport calls drop
            // (the forwarding player has already done this on the setMediaItems
            // path).
            if (activeUpnpHolder.active.value != null) {
                activeUpnpHolder.set(null)
                activeUpnpHolder.setTarget(routeId)
            }
            val outputRoute = OutputRoute.fromUpnpRoute(upnpRoute)
            val rendering = renderingClientFor(routeId)
            Timber.w("Sonos resync: full reload of %d tracks on %s", newQueue.size, outputRoute.name)
            runCatching {
                sonosQueue.load(transport, outputRoute, newQueue, newCurrentIndex)
                activeUpnpHolder.set(
                    ActiveUpnp(
                        routeId = routeId,
                        routeName = outputRoute.name,
                        avTransport = transport,
                        rendering = rendering,
                        queueMode = QueueMode.NATIVE_QUEUE,
                    ),
                )
                activeUpnpHolder.setTarget(null)
            }.onFailure { e ->
                Timber.w(e, "Sonos resync (full) failed -- dropping to local")
                activeUpnpHolder.setTarget(null)
                selectedUpnpRouteIdInternal.value = null
            }
        }

        /**
         * The one-track counterpart of the Sonos resync. A mutation that left the
         * cast running (play next, radio append, a removal) keeps the current
         * track playing and only re-arms what follows it. A queue replaced
         * through setMediaItems -- the forwarding player has already cleared
         * active, and dropped the play() that came with it -- starts the new
         * queue at its current index, as the listener asked. So does a mutation
         * that removed the playing track.
         */
        private suspend fun resyncSingleTrack(
            upnpRoute: UpnpRoute,
            transport: AVTransportClient,
            newQueue: List<TrackRef>,
            newCurrentIndex: Int,
        ) {
            val stillActive = activeUpnpHolder.active.value?.routeId == upnpRoute.id
            if (stillActive && requeueKeepsTrack(transport, newQueue)) {
                activeUpnpHolder.setTarget(null)
                return
            }
            if (activeUpnpHolder.active.value != null) {
                activeUpnpHolder.set(null)
                activeUpnpHolder.setTarget(upnpRoute.id)
            }
            Timber.w("UPnP single-track resync: starting track %d on %s", newCurrentIndex + 1, upnpRoute.name)
            runCatching {
                singleTrack.load(transport, newQueue, newCurrentIndex)
                activeUpnpHolder.set(
                    ActiveUpnp(
                        routeId = upnpRoute.id,
                        routeName = upnpRoute.name,
                        avTransport = transport,
                        rendering = renderingClientFor(upnpRoute.id),
                        queueMode = QueueMode.SINGLE_TRACK,
                    ),
                )
                activeUpnpHolder.setTarget(null)
                remoteState.setPlayIntent(true)
            }.onFailure { e ->
                Timber.w(e, "UPnP single-track resync failed -- dropping to local")
                activeUpnpHolder.setTarget(null)
                selectedUpnpRouteIdInternal.value = null
            }
        }

        /** True when the playing track survived the change and was kept playing. */
        private suspend fun requeueKeepsTrack(
            transport: AVTransportClient,
            newQueue: List<TrackRef>,
        ): Boolean =
            runCatching { singleTrack.requeue(transport, newQueue) }
                .onFailure { Timber.w(it, "UPnP single-track requeue failed; restarting the queue") }
                .getOrDefault(false)

        /**
         * Called when the active UPnP route drops unexpectedly (the poll loop's
         * consecutive-failure threshold tripping). Captures the last remote
         * position + play state, clears UPnP selection, and resumes local ExoPlayer at
         * the same point. Skips the Stop SOAP (device already unreachable).
         * The snackbar is handled independently by the NowPlaying surface
         * collecting the same [PlayerFactory.dropEvents] via PlayerController.
         */
        private fun handleRemoteDrop() {
            val capturedPositionMs = remoteState.positionMs
            // Resume on the user's last play-intent, not the observed remote
            // state: after a pause, isPlaying is false, but a failed play() that
            // triggered this drop means the user DID ask to play -- honor it.
            val wasPlayingRemote = remoteState.lastPlayIntent
            activeUpnpHolder.set(null)
            activeUpnpHolder.setTarget(null)
            selectedUpnpRouteIdInternal.value = null
            playerController.seekTo(capturedPositionMs)
            if (wasPlayingRemote) playerController.play()
        }

        /**
         * Upgrade callback registration to active discovery — call when
         * the picker sheet opens so newly-paired Bluetooth devices
         * surface within a few seconds, and fire an SSDP M-SEARCH burst
         * for UPnP renderers. Idempotent: re-registering with a
         * new flag set replaces the prior registration in MediaRouter.
         */
        fun upgradeDiscovery() {
            mediaRouter.addCallback(selector, callback, MediaRouter.CALLBACK_FLAG_REQUEST_DISCOVERY)
            upnpDiscovery.upgradeDiscovery()
        }

        /**
         * Downgrade callback registration back to default passive behavior
         * — call when the picker sheet closes so we don't keep Bluetooth
         * scanning on for battery cost. Two-arg overload = no flag =
         * passive. Same idempotent re-registration semantics. The UPnP
         * side has no symmetric downgrade (passive SSDP NOTIFY listen is
         * always on); the call is preserved for API parity.
         */
        fun downgradeDiscovery() {
            mediaRouter.addCallback(selector, callback)
            upnpDiscovery.downgradeDiscovery()
        }

        /**
         * Select [route]. SYSTEM routes hand off to [MediaRouter]; UPNP
         * routes mint a signed stream token + drive AVTransport on the
         * discovered renderer + pause local playback. Other protocols
         * (CAST / SONOS) are not implemented and are silently ignored — the
         * picker doesn't show them.
         */
        fun select(route: OutputRoute) {
            when (route.protocol) {
                OutputRoute.Protocol.SYSTEM -> selectSystem(route)
                OutputRoute.Protocol.UPNP -> scope.launch { selectUpnp(route) }
                OutputRoute.Protocol.CAST, OutputRoute.Protocol.SONOS -> Unit
            }
        }

        private fun selectSystem(route: OutputRoute) {
            val wasUpnp = selectedUpnpRouteIdInternal.value
            if (wasUpnp != null) {
                val active = activeUpnpHolder.active.value
                val capturedPositionMs = remoteState.positionMs
                val wasPlayingRemote = remoteState.isPlaying
                scope.launch {
                    runCatching { active?.avTransport?.stop() }
                        .onFailure { Timber.w(it, "UPnP Stop failed during disconnect") }
                    activeUpnpHolder.set(null)
                    activeUpnpHolder.setTarget(null)
                    selectedUpnpRouteIdInternal.value = null
                    playerController.seekTo(capturedPositionMs)
                    if (wasPlayingRemote) playerController.play()
                }
            }
            val target = mediaRouter.routes.firstOrNull { it.id == route.id } ?: return
            mediaRouter.selectRoute(target)
        }

        /**
         * Hand the renderer the local queue and play it. A Sonos gets its native
         * queue loaded ([SonosQueueLoader]); any other renderer is started on the
         * current track with the next one armed ([SingleTrackLoader]). Wrapped in
         * `runCatching` — SOAP failure abandons the selection cleanly.
         *
         * Order of operations is deliberate:
         *  1. Pause local so the user doesn't keep hearing local audio.
         *  2. Set target early so ForwardingPlayer drops transport taps
         *     while the 17-second queue load is in progress.
         *  3. Wire active LAST (after the queue load) so SOAP commands
         *     are never routed to a half-loaded Sonos queue.
         */
        private suspend fun selectUpnp(route: OutputRoute) =
            selectUpnpMutex.withLock {
                val uiState = playerController.uiState.value
                val currentTrack = uiState.currentTrack
                if (currentTrack == null) {
                    Timber.w("UPnP select skipped: no currentTrack (start playback first)")
                    return@withLock
                }
                // Honor Sonos topology: pick the coordinator's route when the user
                // tapped a group row. Suppression in routesState already keeps the
                // visible row at the coordinator's id, so this is identity in the
                // common case -- defensive for any other caller.
                val effectiveRoute =
                    upnpDiscovery
                        .coordinatorRouteFor(route.id)
                        ?.let { OutputRoute.fromUpnpRoute(it) } ?: route
                val transport = upnpDiscovery.transportFor(effectiveRoute.id)
                if (transport == null) {
                    Timber.w(
                        "UPnP select skipped: no transport for route id=${effectiveRoute.id} " +
                            "(route disappeared or id mismatch with discovery list)",
                    )
                    return@withLock
                }
                val rendering = renderingClientFor(effectiveRoute.id)
                val queueMode = queueModeFor(effectiveRoute.id)
                // Pause local before flipping UI state -- user shouldn't keep hearing
                // local audio while we queue up Sonos.
                playerController.pause()
                selectedUpnpRouteIdInternal.value = effectiveRoute.id
                // If the renderer is already playing this exact queue (a "stray"
                // session we got disconnected from), attach to it in place instead of
                // wiping + reloading -- no jarring restart, and skip/seek land on its
                // live queue. Falls through to the clear+reload path when it isn't ours.
                val adopted =
                    tryAdoptRunningSession(
                        AdoptTarget(transport, rendering, effectiveRoute, queueMode),
                        uiState.queue,
                        uiState.queueIndex,
                    )
                if (adopted) {
                    return@withLock
                }
                // Mark UPnP loading. ForwardingPlayer overrides drop transport commands
                // silently while target is set but active is null -- the user's premature
                // taps don't hit Sonos's stale state from a prior session.
                activeUpnpHolder.setTarget(effectiveRoute.id)
                runCatching {
                    when (queueMode) {
                        QueueMode.NATIVE_QUEUE ->
                            sonosQueue.load(transport, effectiveRoute, uiState.queue, uiState.queueIndex)
                        QueueMode.SINGLE_TRACK ->
                            singleTrack.load(transport, uiState.queue, uiState.queueIndex)
                    }
                    // Wire active LAST -- SOAP path is now safe to use.
                    activeUpnpHolder.set(
                        ActiveUpnp(
                            routeId = effectiveRoute.id,
                            routeName = effectiveRoute.name,
                            avTransport = transport,
                            rendering = rendering,
                            queueMode = queueMode,
                        ),
                    )
                    // Selecting a route loads the queue and Plays on the renderer, so
                    // the standing intent is "play" -- a later drop should resume local.
                    remoteState.setPlayIntent(true)
                }.onFailure { e ->
                    Timber.w(e, "UPnP select failed for route ${effectiveRoute.id}")
                    activeUpnpHolder.set(null)
                    activeUpnpHolder.setTarget(null)
                    selectedUpnpRouteIdInternal.value = null
                }
            }

        /**
         * The renderer's current position + transport state, validated as an
         * adoptable continuation of our local queue. Null means "not ours / not
         * playing" -> caller reloads.
         */
        private data class AdoptPlan(
            val localIndex: Int,
            val positionMs: Long,
            val durationMs: Long,
            val trackUri: String,
            val playing: Boolean,
        )

        /** The renderer a select is about to drive, and how. */
        private data class AdoptTarget(
            val transport: AVTransportClient,
            val rendering: RenderingControlClient?,
            val route: OutputRoute,
            val queueMode: QueueMode,
        )

        /**
         * Attach to a renderer that is *already* playing our queue (a session the
         * phone got disconnected from but the speaker kept streaming) instead of
         * clearing + reloading it. Probes the renderer's live state, and if it's
         * mid-playback on one of our tracks where our queue has it, syncs the
         * local cursor to match and wires [ActiveUpnpHolder] -- the speaker never
         * skips a beat, and skip/seek now drive it. Returns false (and the caller
         * does the full load) when the renderer isn't playing our queue. The
         * local player is already paused by the caller.
         */
        private suspend fun tryAdoptRunningSession(
            target: AdoptTarget,
            localQueue: List<TrackRef>,
            localIndex: Int,
        ): Boolean {
            val route = target.route
            val plan = probeAdoptable(target, localQueue, localIndex) ?: return false
            if (target.queueMode == QueueMode.SINGLE_TRACK) {
                // The renderer holds only this track; arm the one after it.
                singleTrack.adopt(target.transport, localQueue, plan.localIndex, plan.trackUri)
            }
            Timber.w(
                "UPnP adopt: attaching to live session on %s at track %d (%dms)",
                route.name,
                plan.localIndex + 1,
                plan.positionMs,
            )
            // active is still null here, so this aligns the *local* cursor without
            // emitting SOAP; the holder.set below then starts the poll loop, which
            // reconciles to the renderer's advancing position from here.
            playerController.moveCursorTo(plan.localIndex, plan.positionMs)
            remoteState.applyPositionInfo(
                positionMs = plan.positionMs,
                durationMs = plan.durationMs,
                trackUri = plan.trackUri,
                trackNumber = plan.localIndex + 1,
            )
            remoteState.setPlayIntent(plan.playing)
            activeUpnpHolder.set(
                ActiveUpnp(
                    routeId = route.id,
                    routeName = route.name,
                    avTransport = target.transport,
                    rendering = target.rendering,
                    queueMode = target.queueMode,
                ),
            )
            return true
        }

        /**
         * A Sonos must be on our track at the same 1-based index of its native
         * queue, since skips drive that queue. A one-track renderer has no index
         * to agree on: it is ours if it is playing one of our tracks, taken
         * nearest the local cursor.
         */
        private suspend fun probeAdoptable(
            target: AdoptTarget,
            localQueue: List<TrackRef>,
            localIndex: Int,
        ): AdoptPlan? {
            val probe =
                runCatching {
                    target.transport.getTransportInfo() to target.transport.getPositionInfo()
                }.getOrElse {
                    Timber.w(it, "UPnP adopt: probe failed for %s; will reload", target.route.name)
                    return null
                }
            val (info, pos) = probe
            val playingId = streamUriTrackId(pos.trackUri)
            val midPlayback =
                info.state == TransportState.PLAYING || info.state == TransportState.PAUSED
            val idx0 =
                when {
                    playingId == null -> null
                    target.queueMode == QueueMode.SINGLE_TRACK ->
                        nearestIndexOf(localQueue, playingId, localIndex)
                    else -> (pos.track - 1).takeIf { it in localQueue.indices && localQueue[it].id == playingId }
                }
            return if (midPlayback && idx0 != null) {
                AdoptPlan(
                    localIndex = idx0,
                    positionMs = pos.relTimeMs,
                    durationMs = pos.trackDurationMs,
                    trackUri = pos.trackUri,
                    playing = info.state == TransportState.PLAYING,
                )
            } else {
                null
            }
        }

        /** How the route is fed tracks; a route gone from discovery reads as not-Sonos. */
        private fun queueModeFor(routeId: String): QueueMode =
            QueueMode.forRoute(
                upnpDiscovery.routes.value
                    .firstOrNull { it.id == routeId }
                    ?.isSonos == true,
            )

        private fun renderingClientFor(routeId: String): RenderingControlClient? {
            val rcUrl =
                upnpDiscovery.routes.value
                    .firstOrNull { it.id == routeId }
                    ?.renderingControlUrl ?: return null
            return RenderingControlClient(SoapClient(okHttp), rcUrl)
        }

        private fun refresh() {
            systemRoutesInternal.value = snapshotFromRouter()
        }

        private fun snapshotFromRouter(): RouteSnapshot {
            val all =
                mediaRouter.routes
                    .filter { it.matchesSelector(selector) }
                    .map { OutputRoute.fromRouteInfo(it) }
            val current = OutputRoute.fromRouteInfo(mediaRouter.selectedRoute)
            return RouteSnapshot(current = current, available = sortRoutes(all))
        }

        /**
         * BuiltIn "Phone speaker" pinned first; everything else
         * alphabetical. Selection state is conveyed by the radio button
         * indicator in the picker row, not by sort order.
         */
        private fun sortRoutes(all: List<OutputRoute>): List<OutputRoute> {
            val (builtIn, rest) = all.partition { it.kind == OutputRoute.Kind.BuiltIn }
            return builtIn + rest.sortedBy { it.name.lowercase() }
        }

        private companion object {
            // 5 minutes of continuous non-playing on a UPnP route before we
            // revert to the phone speaker, so a stale Sonos selection can't make
            // a later "tap play" do nothing.
            const val IDLE_REVERT_MS = 5 * 60 * 1000L
        }
    }
