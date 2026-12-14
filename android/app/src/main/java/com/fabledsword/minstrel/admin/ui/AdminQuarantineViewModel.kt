package com.fabledsword.minstrel.admin.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fabledsword.minstrel.admin.data.AdminQuarantineRepository
import com.fabledsword.minstrel.api.ErrorCopy
import com.fabledsword.minstrel.connectivity.NetworkStatusController
import com.fabledsword.minstrel.connectivity.recoveries
import com.fabledsword.minstrel.events.EventsStream
import com.fabledsword.minstrel.models.AdminQuarantineItemRef
import com.fabledsword.minstrel.shared.UiState
import com.fabledsword.minstrel.shared.loadUiState
import com.fabledsword.minstrel.shared.toListState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/** The Reports queue, as the shared [UiState]. */
typealias AdminQuarantineUiState = UiState<List<AdminQuarantineItemRef>>

@HiltViewModel
class AdminQuarantineViewModel
    @Inject
    constructor(
        private val repository: AdminQuarantineRepository,
        private val eventsStream: EventsStream,
        networkStatus: NetworkStatusController,
    ) : ViewModel() {
        private val internal = MutableStateFlow<AdminQuarantineUiState>(UiState.Loading)
        val uiState: StateFlow<AdminQuarantineUiState> = internal.asStateFlow()

        /**
         * One-shot messages for the screen's snackbar. A failed action has to say
         * why: the row quietly reappearing reads as a glitch, and for a removal
         * refused by a read-only library it hides the one thing an admin can fix.
         */
        private val transientMessagesChannel = Channel<String>(Channel.BUFFERED)
        val transientMessages: Flow<String> = transientMessagesChannel.receiveAsFlow()

        init {
            refresh()
            viewModelScope.launch {
                eventsStream.events
                    .filter { it.kind.startsWith("quarantine.") }
                    .collect { refresh() }
            }
            // Screen-level auto-recovery: reload a failed list
            // when server health returns instead of waiting for a manual pull.
            viewModelScope.launch {
                networkStatus.recoveries().collect {
                    if (internal.value is UiState.Error) refresh()
                }
            }
        }

        fun refresh(): Job =
            viewModelScope.launch {
                internal.value = UiState.Loading
                internal.value = loadUiState { repository.list().toListState() }
            }

        fun resolve(trackId: String) = act(trackId) { repository.resolve(it) }

        fun removeFile(trackId: String) = act(trackId) { repository.removeFile(it) }

        fun deleteFile(trackId: String) = act(trackId) { repository.deleteFile(it) }

        private fun act(
            trackId: String,
            action: suspend (String) -> Unit,
        ) {
            val before = internal.value
            if (before is UiState.Success) {
                internal.value = before.data.filterNot { it.trackId == trackId }.toListState()
            }
            viewModelScope.launch {
                try {
                    action(trackId)
                } catch (
                    @Suppress("TooGenericExceptionCaught") e: Throwable,
                ) {
                    transientMessagesChannel.trySend(ErrorCopy.fromThrowable(e))
                    refresh()
                }
            }
        }
    }
