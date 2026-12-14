package com.fabledsword.minstrel.settings.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fabledsword.minstrel.auth.AuthStore
import com.fabledsword.minstrel.cache.audiocache.CacheSettings
import com.fabledsword.minstrel.cache.audiocache.TwoBucketCacheEvictor
import com.fabledsword.minstrel.cache.sync.SyncController
import com.fabledsword.minstrel.player.PlayerFactory
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

data class StorageUiState(
    val settings: CacheSettings = CacheSettings.DEFAULT,
    val likedBytes: Long = 0L,
    val recentBytes: Long = 0L,
    val isSyncing: Boolean = false,
    val isClearing: Boolean = false,
)

/**
 * Backs the Storage section of the Settings screen. Exposes the
 * persisted CacheSettings and how much of each audio budget (Liked
 * songs, Recently played) is in use, plus "Sync now" and "Clear cache".
 *
 * Settings changes go through AuthStore.setCacheSettings (write-
 * through to Room), and the evictor applies a new cap at once.
 */
@HiltViewModel
class StorageViewModel
    @Inject
    constructor(
        private val authStore: AuthStore,
        private val playerFactory: PlayerFactory,
        private val cacheEvictor: TwoBucketCacheEvictor,
        private val syncController: SyncController,
    ) : ViewModel() {
        private val internal = MutableStateFlow(StorageUiState())
        val state: StateFlow<StorageUiState> = internal.asStateFlow()

        init {
            viewModelScope.launch {
                authStore.cacheSettings.collect { s ->
                    internal.update { it.copy(settings = s) }
                    // A smaller cap trims the cache, so re-read the usage.
                    refreshUsage()
                }
            }
        }

        fun setLikedCapBytes(bytes: Long) {
            val current = authStore.cacheSettings.value
            authStore.setCacheSettings(current.copy(likedCapBytes = bytes))
        }

        fun setRollingCapBytes(bytes: Long) {
            val current = authStore.cacheSettings.value
            authStore.setCacheSettings(current.copy(rollingCapBytes = bytes))
        }

        fun setPrefetchWindow(n: Int) {
            val clamped = n.coerceIn(1, MAX_PREFETCH_WINDOW)
            val current = authStore.cacheSettings.value
            authStore.setCacheSettings(current.copy(prefetchWindow = clamped))
        }

        fun setCacheLikedTracks(on: Boolean) {
            val current = authStore.cacheSettings.value
            authStore.setCacheSettings(current.copy(cacheLikedTracks = on))
        }

        fun syncNow() {
            if (internal.value.isSyncing) return
            viewModelScope.launch {
                internal.update { it.copy(isSyncing = true) }
                try {
                    syncController.syncSafe()
                } finally {
                    internal.update { it.copy(isSyncing = false) }
                }
            }
        }

        fun clearCache() {
            if (internal.value.isClearing) return
            viewModelScope.launch {
                internal.update { it.copy(isClearing = true) }
                try {
                    withContext(Dispatchers.IO) {
                        // SimpleCache.getKeys() + removeResource is the safe
                        // path — releasing the cache mid-flight would crash
                        // any in-progress playback. Iterating + removing
                        // works while the cache is in use.
                        val cache = playerFactory.simpleCache
                        val keys = cache.keys.toList()
                        for (k in keys) {
                            runCatching { cache.removeResource(k) }
                        }
                    }
                    refreshUsage()
                } finally {
                    internal.update { it.copy(isClearing = false) }
                }
            }
        }

        /** Re-reads each budget's usage from the evictor. Cheap: two longs. */
        private fun refreshUsage() {
            viewModelScope.launch {
                val usage = withContext(Dispatchers.IO) { cacheEvictor.usage() }
                internal.update { it.copy(likedBytes = usage.likedBytes, recentBytes = usage.recentBytes) }
            }
        }

        companion object {
            private const val MAX_PREFETCH_WINDOW = 10
        }
    }
