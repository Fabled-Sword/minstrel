package com.fabledsword.minstrel.admin.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fabledsword.minstrel.admin.data.AdminTagSourcesRepository
import com.fabledsword.minstrel.api.ErrorCopy
import com.fabledsword.minstrel.connectivity.NetworkStatusController
import com.fabledsword.minstrel.connectivity.recoveries
import com.fabledsword.minstrel.models.AdminTagSourceRef
import com.fabledsword.minstrel.models.TagSourceTestResult
import com.fabledsword.minstrel.shared.UiState
import com.fabledsword.minstrel.shared.loadUiState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/** The tag sources and the last Test answer for each, by provider id. */
data class AdminTagSources(
    val providers: List<AdminTagSourceRef>,
    val testResults: Map<String, TagSourceTestResult> = emptyMap(),
)

/** The Tag sources screen, as the shared [UiState]. */
typealias AdminTagSourcesUiState = UiState<AdminTagSources>

@HiltViewModel
class AdminTagSourcesViewModel
    @Inject
    constructor(
        private val repository: AdminTagSourcesRepository,
        networkStatus: NetworkStatusController,
    ) : ViewModel() {
        private val internal = MutableStateFlow<AdminTagSourcesUiState>(UiState.Loading)
        val uiState: StateFlow<AdminTagSourcesUiState> = internal.asStateFlow()

        init {
            refresh()
            // Screen-level auto-recovery: reload a failed list when server
            // health returns instead of waiting for a manual pull.
            viewModelScope.launch {
                networkStatus.recoveries().collect {
                    if (internal.value is UiState.Error) refresh()
                }
            }
        }

        fun refresh(): Job =
            viewModelScope.launch {
                internal.value = UiState.Loading
                internal.value =
                    loadUiState {
                        val providers = repository.list()
                        if (providers.isEmpty()) UiState.Empty else UiState.Success(AdminTagSources(providers))
                    }
            }

        fun setEnabled(
            id: String,
            enabled: Boolean,
        ) {
            val before = (internal.value as? UiState.Success<AdminTagSources>)?.data ?: return
            // Optimistic toggle; reconcile via refresh() if the server rejects.
            internal.value =
                UiState.Success(
                    before.copy(
                        providers =
                            before.providers.map {
                                if (it.id == id) it.copy(enabled = enabled) else it
                            },
                    ),
                )
            viewModelScope.launch {
                try {
                    repository.setEnabled(id, enabled)
                } catch (
                    @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Throwable,
                ) {
                    refresh()
                }
            }
        }

        fun saveApiKey(
            id: String,
            apiKey: String,
        ) {
            viewModelScope.launch {
                try {
                    replaceProvider(repository.setApiKey(id, apiKey))
                } catch (
                    @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Throwable,
                ) {
                    refresh()
                }
            }
        }

        fun test(id: String) {
            viewModelScope.launch {
                val result =
                    try {
                        repository.test(id)
                    } catch (
                        @Suppress("TooGenericExceptionCaught") e: Throwable,
                    ) {
                        TagSourceTestResult(ok = false, error = ErrorCopy.fromThrowable(e))
                    }
                val current = (internal.value as? UiState.Success<AdminTagSources>)?.data ?: return@launch
                internal.value = UiState.Success(current.copy(testResults = current.testResults + (id to result)))
            }
        }

        private fun replaceProvider(updated: AdminTagSourceRef) {
            val current = (internal.value as? UiState.Success<AdminTagSources>)?.data ?: return
            internal.value =
                UiState.Success(
                    current.copy(
                        providers = current.providers.map { if (it.id == updated.id) updated else it },
                    ),
                )
        }
    }
