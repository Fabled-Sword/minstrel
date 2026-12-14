package com.fabledsword.minstrel.cache.audiocache

import com.fabledsword.minstrel.auth.AuthStore
import com.fabledsword.minstrel.di.ApplicationScope
import com.fabledsword.minstrel.likes.data.LikesRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Keeps [TwoBucketCacheEvictor] in step with the signed-in user's liked
 * tracks and the Storage caps. A like moves that track's cached audio into
 * the Liked budget, an unlike moves it out, and a cap change trims at once.
 *
 * The liked set only flows once a user is signed in, and the evictor drops
 * nothing until it has one, so liked audio is never trimmed as Recently
 * played while the session is still loading.
 *
 * Eager-constructed via the construct-the-singleton trick in
 * `MinstrelApplication`.
 */
@Singleton
class CacheBudgetSync
    @Inject
    constructor(
        likes: LikesRepository,
        authStore: AuthStore,
        evictor: TwoBucketCacheEvictor,
        @ApplicationScope scope: CoroutineScope,
    ) {
        init {
            scope.launch(Dispatchers.IO) {
                combine(likes.observeSignedInLikedTrackIds(), authStore.cacheSettings, ::Pair)
                    .collect { (ids, settings) ->
                        evictor.update(ids, settings.likedCapBytes, settings.rollingCapBytes)
                    }
            }
        }
    }
