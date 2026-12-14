package com.fabledsword.minstrel.update.data

import com.fabledsword.minstrel.di.ApplicationScope
import com.fabledsword.minstrel.models.UpdateInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

data class UpdateUiState(
    /** Null when there is nothing newer to offer. */
    val offer: UpdateInfo? = null,
    val stage: InstallStage = InstallStage.IDLE,
    val progress: Float = 0f,
    val problem: String? = null,
    /** Asking the server which app it offers. */
    val checking: Boolean = false,
    /** Why the last ask got no answer, when it did not. */
    val unchecked: String? = null,
    /** The offer is already downloaded and checked: Install is all that is left. */
    val ready: Boolean = false,
)

/** A newer build to tell the listener of, and whether it is already here to install. */
data class UpdateNews(
    val offer: UpdateInfo,
    val ready: Boolean,
)

/**
 * The one record of whether a newer app is on offer and where installing it
 * has got to, shared by Home (which tells of it) and the About card (in
 * Settings, and in the sheet Home's news opens). A singleton because each
 * screen gets its own view model, and an install started from one must
 * show on the other.
 *
 * Only the platform's answer retires an offer: declined, failed or refused,
 * it stays on screen. A newer build is fetched ahead on Wi-Fi
 * ([UpdateScheduler]), so the listener is usually told it is ready and
 * Install is one tap. Home is told at most once a day for each build
 * ([UpdateTold]).
 */
@Singleton
class AppUpdates
    @Inject
    constructor(
        @ApplicationScope private val scope: CoroutineScope,
        private val updates: UpdateRepository,
        private val installer: ApkInstaller,
        private val told: UpdateTold,
        private val fetching: UpdateScheduler,
    ) {
        private val mutable = MutableStateFlow(UpdateUiState())
        val state: StateFlow<UpdateUiState> = mutable.asStateFlow()

        private val telling = Channel<UpdateNews>(Channel.BUFFERED)

        /** A newer build to tell of, once; a screen that shows it calls [tellHere] first. */
        val news: Flow<UpdateNews> = telling.receiveAsFlow()

        private var asking: Job? = null
        private var tells = false

        /**
         * Asks the server which app it offers: when Home or Settings opens, on a
         * pull, and every few minutes while one is up. A newer one being fetched
         * or installed is never taken off the screen by a later answer.
         */
        fun check(): Job {
            asking?.takeIf { it.isActive }?.let { return it }
            return scope.launch { refresh() }.also { asking = it }
        }

        private suspend fun refresh() {
            mutable.update { it.copy(checking = true) }
            val offer = updates.check()
            mutable.update { now ->
                val busy = now.stage != InstallStage.IDLE
                when (offer) {
                    is Offer.Newer -> now.copy(offer = if (busy) now.offer else offer.info, unchecked = null)
                    Offer.Current -> now.copy(offer = if (busy) now.offer else null, unchecked = null)
                    is Offer.Problem -> now.copy(unchecked = offer.message)
                }.copy(checking = false)
            }
            fetchOrTidy(offer)
            lookForReady()
            tellIfDue()
        }

        /** A newer build is fetched ahead; once none is offered, a package kept for one is only space. */
        private suspend fun fetchOrTidy(offer: Offer) {
            if (mutable.value.stage != InstallStage.IDLE) return
            when (offer) {
                is Offer.Newer -> fetching.fetchAhead()
                Offer.Current -> updates.tidy()
                is Offer.Problem -> Unit
            }
        }

        /** Home is up: what is on offer now is told, if it is due. */
        fun tellHere() {
            tells = true
            tellIfDue()
        }

        private fun tellIfDue() {
            val now = mutable.value
            val offer = now.offer
            if (!tells || offer == null || now.stage != InstallStage.IDLE) return
            val key = buildKey(offer.code, offer.version)
            val at = System.currentTimeMillis()
            if (dueToSay(key, told.build(), told.at(), at)) {
                told.told(key, at)
                telling.trySend(UpdateNews(offer, now.ready))
            }
        }

        /** Whether the offer has been downloaded meanwhile, perhaps in the background. */
        fun lookForReady() {
            mutable.update { it.copy(ready = it.offer?.let(updates::ready) != null) }
        }

        fun mayInstall(): Boolean = installer.canInstall()

        /** Sends the listener to allow installs; the update carries on when they come back. */
        fun askToInstall() {
            mutable.update { it.copy(problem = ALLOW) }
            installer.requestInstallPermission()
        }

        /** Came back from allowing installs without allowing them. */
        fun refused() {
            mutable.update { it.copy(problem = REFUSED) }
        }

        /**
         * Downloads the offer (or takes the one already here) and installs it.
         * Runs in the app's scope, so leaving the screen does not stop it.
         */
        fun fetchAndInstall() {
            val offer = mutable.value.offer ?: return
            if (mutable.value.stage != InstallStage.IDLE) return
            mutable.update { it.copy(stage = InstallStage.DOWNLOADING, progress = 0f, problem = null) }
            scope.launch {
                // Follows whichever download is running, not only one this call
                // starts: when the Wi-Fi fetch is already bringing the build
                // down, this waits behind it and its bar should move with it.
                val following =
                    launch {
                        updates.downloadProgress.collect { done -> mutable.update { it.copy(progress = done) } }
                    }
                val download =
                    try {
                        updates.download(offer) {}
                    } finally {
                        following.cancel()
                    }
                when (download) {
                    is Download.Problem ->
                        mutable.update {
                            it.copy(stage = InstallStage.IDLE, problem = download.message)
                        }
                    is Download.Ready -> {
                        mutable.update { it.copy(ready = true) }
                        install(download.apk)
                    }
                }
            }
        }

        private suspend fun install(apk: File) {
            mutable.update { it.copy(stage = InstallStage.INSTALLING) }
            // On a successful silent install this never returns: the process is replaced.
            val outcome = installer.install(apk)
            mutable.update { it.copy(stage = InstallStage.IDLE, problem = outcome.message()) }
        }

        private companion object {
            const val ALLOW = "Allow Minstrel to install apps. The update carries on when you come back."
            const val REFUSED =
                "Minstrel is still not allowed to install apps, so nothing was installed. Tap Update to try again."
        }
    }

/**
 * What coming back to the app does to an update the listener asked for and
 * was sent to allow installs for.
 */
internal enum class AfterAsking {
    /** Allowed now: carry on with the update they already asked for. */
    FETCH,

    /** Came back without allowing it. The offer stays; they are told. */
    REFUSED,

    /** Nothing asked, something already under way, or the offer not known yet. */
    WAIT,
}

internal fun afterAsking(
    asked: Boolean,
    mayInstall: Boolean,
    offered: Boolean,
    busy: Boolean,
): AfterAsking =
    when {
        !asked || busy || !offered -> AfterAsking.WAIT
        mayInstall -> AfterAsking.FETCH
        else -> AfterAsking.REFUSED
    }
