package com.fabledsword.minstrel.notifications.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fabledsword.minstrel.cache.db.entities.CachedNotificationEntity
import com.fabledsword.minstrel.connectivity.NetworkStatusController
import com.fabledsword.minstrel.connectivity.recoveries
import com.fabledsword.minstrel.notifications.data.NotificationsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

private const val SHARE_STOP_TIMEOUT_MS = 5_000L

/**
 * `items` is null until the cache has been read once, so the screen can tell "loading" from "empty".
 * Showing the inbox is reading it: what the screen shows is marked read at once, and stays in
 * [fresh], so it still looks new while the screen is up.
 */
@HiltViewModel
class NotificationsViewModel
    @Inject
    constructor(
        private val repository: NotificationsRepository,
        networkStatus: NetworkStatusController,
    ) : ViewModel() {
        val items: StateFlow<List<CachedNotificationEntity>?> =
            repository.notifications
                .map<List<CachedNotificationEntity>, List<CachedNotificationEntity>?> { it }
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(SHARE_STOP_TIMEOUT_MS), null)

        private val freshIds = MutableStateFlow<Set<String>>(emptySet())

        /** Notices that were unread when the screen showed them. */
        val fresh: StateFlow<Set<String>> = freshIds.asStateFlow()

        init {
            refresh()
            // Back online: the cached page may be stale, so refetch it.
            viewModelScope.launch { networkStatus.recoveries().collect { refresh() } }
        }

        /** Offline, the cached page stands. */
        fun refresh(): Job =
            viewModelScope.launch {
                runCatching { repository.refresh() }
            }

        fun open(item: CachedNotificationEntity) {
            if (item.readAt != null) return
            viewModelScope.launch { repository.markRead(item.id) }
        }

        /** The screen is showing [shown]: any unread among them are now read. */
        fun seen(shown: List<CachedNotificationEntity>) {
            val unread = shown.filter { it.readAt == null && it.id !in freshIds.value }
            if (unread.isEmpty()) return
            freshIds.update { it + unread.map(CachedNotificationEntity::id) }
            viewModelScope.launch { repository.markAllRead() }
        }

        /** The screen has gone: next time, only what arrived since looks new. */
        fun left() {
            freshIds.value = emptySet()
        }
    }
