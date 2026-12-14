package com.fabledsword.minstrel.settings.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fabledsword.minstrel.settings.data.NormalizationPrefs
import com.fabledsword.minstrel.settings.data.NormalizationRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import timber.log.Timber
import javax.inject.Inject

/**
 * Backs the Volume leveling card. Shows the device's copy straight away and
 * refreshes it from the server on open, so a change made on the web shows
 * here too.
 */
@HiltViewModel
class NormalizationViewModel
    @Inject
    constructor(
        private val repository: NormalizationRepository,
    ) : ViewModel() {
        val prefs: StateFlow<NormalizationPrefs> = repository.prefs

        init {
            viewModelScope.launch {
                try {
                    repository.refresh()
                } catch (e: CancellationException) {
                    throw e
                } catch (
                    @Suppress("TooGenericExceptionCaught") e: Throwable,
                ) {
                    // Offline: the device's copy stands.
                    Timber.i(e, "normalization: refresh failed")
                }
            }
        }

        fun update(next: NormalizationPrefs) {
            viewModelScope.launch { repository.set(next) }
        }
    }
