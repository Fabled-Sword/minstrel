package com.fabledsword.minstrel.update.ui

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fabledsword.minstrel.update.data.AfterAsking
import com.fabledsword.minstrel.update.data.AppUpdates
import com.fabledsword.minstrel.update.data.InstallStage
import com.fabledsword.minstrel.update.data.UpdateNews
import com.fabledsword.minstrel.update.data.UpdateUiState
import com.fabledsword.minstrel.update.data.afterAsking
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * A screen's handle on [AppUpdates]. What it adds is the one thing that
 * belongs to the screen: that the listener pressed Update and was sent to
 * allow installs. That is kept in [saved], so it outlives the process
 * Android may restart from the settings page, and the update carries on
 * when they come back ([resumed]) instead of asking them to tap again.
 */
@HiltViewModel
class UpdateViewModel
    @Inject
    constructor(
        private val updates: AppUpdates,
        private val saved: SavedStateHandle,
    ) : ViewModel() {
        val state: StateFlow<UpdateUiState> = updates.state
        val news: Flow<UpdateNews> = updates.news

        /** Asks the server again; once the answer is in, an update asked for before a restart carries on. */
        fun check() {
            viewModelScope.launch {
                updates.check().join()
                carryOn()
            }
        }

        fun tellHere() = updates.tellHere()

        /** The app is in front again, perhaps back from allowing installs. */
        fun resumed() {
            updates.lookForReady()
            carryOn()
        }

        fun update() {
            val now = state.value
            when {
                now.offer == null || now.stage != InstallStage.IDLE -> Unit
                !updates.mayInstall() -> {
                    saved[ASKED] = true
                    updates.askToInstall()
                }
                else -> updates.fetchAndInstall()
            }
        }

        private fun carryOn() {
            val now = state.value
            val next =
                afterAsking(
                    asked = saved.get<Boolean>(ASKED) == true,
                    mayInstall = updates.mayInstall(),
                    offered = now.offer != null,
                    busy = now.stage != InstallStage.IDLE,
                )
            when (next) {
                AfterAsking.WAIT -> Unit
                AfterAsking.REFUSED -> {
                    saved[ASKED] = false
                    updates.refused()
                }
                AfterAsking.FETCH -> {
                    saved[ASKED] = false
                    updates.fetchAndInstall()
                }
            }
        }

        private companion object {
            /** The listener asked for the update and was sent to allow installs. */
            const val ASKED = "update.asked_to_allow"
        }
    }
