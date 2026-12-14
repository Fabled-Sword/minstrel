package com.fabledsword.minstrel.notifications.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fabledsword.minstrel.api.endpoints.NotificationSettingsWire
import com.fabledsword.minstrel.auth.AuthController
import com.fabledsword.minstrel.auth.AuthStore
import com.fabledsword.minstrel.notifications.data.NotificationChannel
import com.fabledsword.minstrel.notifications.data.NotificationSettingsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

private const val SHARE_STOP_TIMEOUT_MS = 5_000L

@HiltViewModel
class NotificationSettingsViewModel
    @Inject
    constructor(
        private val repository: NotificationSettingsRepository,
        authController: AuthController,
        private val authStore: AuthStore,
    ) : ViewModel() {
        /** "Notifications when the app is closed": this device's choice. */
        val backgroundDelivery: StateFlow<Boolean> = authStore.backgroundDelivery

        val settings: StateFlow<NotificationSettingsWire?> =
            repository.settings
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(SHARE_STOP_TIMEOUT_MS), null)

        val isAdmin: StateFlow<Boolean> =
            authController.currentUser
                .map { it?.isAdmin == true }
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(SHARE_STOP_TIMEOUT_MS), false)

        init {
            // Offline, the device's copy stands.
            viewModelScope.launch { runCatching { repository.refresh() } }
        }

        fun set(
            kind: String,
            channel: NotificationChannel,
            value: Boolean,
        ) {
            viewModelScope.launch { repository.set(kind, channel, value) }
        }

        fun setBackgroundDelivery(on: Boolean) {
            authStore.setBackgroundDelivery(on)
        }
    }
