package com.fabledsword.minstrel.update.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fabledsword.minstrel.BuildConfig
import com.fabledsword.minstrel.models.UpdateInfo
import com.fabledsword.minstrel.settings.ui.formatBytes
import com.fabledsword.minstrel.theme.Muted
import com.fabledsword.minstrel.theme.RowSpinner
import com.fabledsword.minstrel.theme.RowValue
import com.fabledsword.minstrel.theme.Section
import com.fabledsword.minstrel.theme.SettingRow
import com.fabledsword.minstrel.update.data.InstallStage
import com.fabledsword.minstrel.update.data.UpdateUiState

/**
 * The app's own version, the newer one when the server has it, and a check
 * that is always there. Settings shows it as its About card, and the sheet
 * Home's update news opens holds the very same card, so there is one place
 * the app installs from. Back from allowing installs, the update the
 * listener asked for carries on.
 */
@Composable
fun AppVersionCard(
    model: UpdateViewModel,
    modifier: Modifier = Modifier,
) {
    LifecycleResumeEffect(model) {
        model.resumed()
        onPauseOrDispose {}
    }
    val state by model.state.collectAsStateWithLifecycle()
    Section("About", modifier) {
        SettingRow(title = "Version") {
            RowValue("${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
        }
        val offer = state.offer
        if (offer != null) {
            Offered(offer, state, model::update)
        } else {
            val canCheck = !BuildConfig.DEBUG && !state.checking && state.stage == InstallStage.IDLE
            SettingRow(
                title = "Check for updates",
                summary = versionWords(state, selfUpdates = !BuildConfig.DEBUG),
                enabled = canCheck || state.checking,
                onClick = if (canCheck) model::check else null,
            ) { if (state.checking) RowSpinner() }
        }
        state.problem?.let { Muted(it, tone = MaterialTheme.colorScheme.error) }
    }
}

/** The newer build, and the one button that fetches and installs it. */
@Composable
private fun Offered(
    offer: UpdateInfo,
    state: UpdateUiState,
    update: () -> Unit,
) {
    SettingRow(
        title = if (state.ready) "Ready to install" else "New version on your server",
        summary = describe(offer),
    ) {
        when (state.stage) {
            InstallStage.IDLE -> Button(onClick = update) { Text(if (state.ready) "Install" else "Update") }
            InstallStage.DOWNLOADING -> RowSpinner()
            InstallStage.INSTALLING -> RowValue("Installing…")
        }
    }
    if (state.stage == InstallStage.DOWNLOADING) {
        LinearProgressIndicator(progress = { state.progress }, modifier = Modifier.fillMaxWidth())
    }
}

/** Whether this app is the newest, as far as the server has said. */
internal fun versionWords(
    state: UpdateUiState,
    selfUpdates: Boolean = true,
): String =
    when {
        // Its own package and the debug key: the server's app would install beside it, never over it.
        !selfUpdates -> "Debug build: updates install from Android Studio."
        state.checking -> "Checking for a newer version…"
        state.unchecked != null -> "Couldn't check for a newer version: ${state.unchecked}"
        else -> "This is the newest version."
    }

/** The name, the channel when it is the test line, and the size. */
internal fun describe(offer: UpdateInfo): String {
    val channel = if (offer.channel == "dev") " (test build)" else ""
    return "${offer.version}$channel · ${formatBytes(offer.sizeBytes)}"
}
