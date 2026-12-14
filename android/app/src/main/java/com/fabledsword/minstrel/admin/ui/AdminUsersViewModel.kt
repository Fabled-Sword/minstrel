package com.fabledsword.minstrel.admin.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fabledsword.minstrel.admin.data.AdminUsersRepository
import com.fabledsword.minstrel.connectivity.NetworkStatusController
import com.fabledsword.minstrel.connectivity.recoveries
import com.fabledsword.minstrel.models.AdminUserRef
import com.fabledsword.minstrel.shared.UiState
import com.fabledsword.minstrel.shared.loadUiState
import com.fabledsword.minstrel.shared.toListState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/** The Users screen's list, as the shared [UiState]. */
typealias AdminUsersUiState = UiState<List<AdminUserRef>>

@HiltViewModel
class AdminUsersViewModel
    @Inject
    constructor(
        private val repository: AdminUsersRepository,
        networkStatus: NetworkStatusController,
    ) : ViewModel() {
        private val internal = MutableStateFlow<AdminUsersUiState>(UiState.Loading)
        val uiState: StateFlow<AdminUsersUiState> = internal.asStateFlow()

        init {
            refresh()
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

        fun setAdmin(
            id: String,
            isAdmin: Boolean,
        ) = patch(id, { it.copy(isAdmin = isAdmin) }) {
            repository.setAdmin(it, isAdmin)
        }

        fun resetPassword(
            id: String,
            newPassword: String,
        ) {
            viewModelScope.launch {
                runCatching { repository.resetPassword(id, newPassword) }
            }
        }

        fun delete(id: String) {
            val before = internal.value
            if (before is UiState.Success) {
                internal.value = before.data.filterNot { it.id == id }.toListState()
            }
            viewModelScope.launch {
                try {
                    repository.delete(id)
                } catch (
                    @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Throwable,
                ) {
                    refresh()
                }
            }
        }

        private fun patch(
            id: String,
            mutate: (AdminUserRef) -> AdminUserRef,
            action: suspend (String) -> Unit,
        ) {
            val before = internal.value
            if (before is UiState.Success) {
                internal.value =
                    UiState.Success(
                        before.data.map { if (it.id == id) mutate(it) else it },
                    )
            }
            viewModelScope.launch {
                try {
                    action(id)
                } catch (
                    @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Throwable,
                ) {
                    // Server-side guard might have rejected the toggle (e.g.
                    // last-admin protection); refetch reconciles state.
                    refresh()
                }
            }
        }
    }
