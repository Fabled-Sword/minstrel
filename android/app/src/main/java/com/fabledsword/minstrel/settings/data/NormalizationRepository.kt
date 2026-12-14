package com.fabledsword.minstrel.settings.data

import com.fabledsword.minstrel.api.endpoints.MeApi
import com.fabledsword.minstrel.auth.AuthStore
import com.fabledsword.minstrel.cache.db.dao.CachedMutationDao
import com.fabledsword.minstrel.cache.mutations.MutationKind
import com.fabledsword.minstrel.cache.mutations.MutationQueue
import com.fabledsword.minstrel.cache.mutations.WriteOutcome
import com.fabledsword.minstrel.cache.mutations.sendOrQueue
import kotlinx.coroutines.flow.StateFlow
import retrofit2.Retrofit
import retrofit2.create
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The user's loudness-normalization preference. The device's
 * copy lives in [AuthStore] so playback reads it offline; the server's copy
 * is what other devices and casts use.
 *
 * Writes are offline-first: the device shows the change at once, the PUT is
 * best effort, and a failed PUT is queued for the MutationReplayer.
 */
@Singleton
class NormalizationRepository
    @Inject
    constructor(
        retrofit: Retrofit,
        private val authStore: AuthStore,
        private val mutationQueue: MutationQueue,
        private val mutationDao: CachedMutationDao,
    ) {
        private val api: MeApi = retrofit.create()

        val prefs: StateFlow<NormalizationPrefs> = authStore.normalization

        /**
         * Takes the server's value, unless a change made here is still queued:
         * the server has not seen it yet, and taking its older value would undo
         * the change on screen until the replay landed. Throws on a network
         * failure; the device's copy then stands.
         */
        suspend fun refresh() {
            val server = api.getNormalization()
            if (mutationDao.hasPending(MutationKind.NORMALIZATION_SET)) return
            authStore.setNormalization(server)
        }

        suspend fun set(next: NormalizationPrefs) {
            authStore.setNormalization(next)
            // An earlier change still queued would be replayed after this PUT
            // and undo it. Queue behind it instead: the replayer sends only the
            // newest queued preference.
            if (mutationDao.hasPending(MutationKind.NORMALIZATION_SET)) {
                mutationQueue.enqueueNormalizationSet(next)
                return
            }
            sendOrQueue(
                send = { api.putNormalization(next) },
                queue = { mutationQueue.enqueueNormalizationSet(next) },
                onRefused = { e ->
                    Timber.i(e, "normalization: PUT refused (%d)", e.code())
                    WriteOutcome.Refused
                },
            )
        }
    }
