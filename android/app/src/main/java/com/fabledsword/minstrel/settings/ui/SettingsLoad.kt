package com.fabledsword.minstrel.settings.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.TriangleAlert
import com.fabledsword.minstrel.theme.SettingRow

/**
 * A settings card's load state, shared by the cards that fetch what they
 * show (Profile, ListenBrainz). While loading it shows a spinner; when the
 * load failed it shows one row saying so, with Try again; only once the
 * data is in does it show [content].
 *
 * The form is held back on a failed load on purpose: its fields would be
 * empty rather than the saved values, and saving them would overwrite the
 * real settings with blanks. The web's settings cards do the same
 * (SettingsLoadStatus).
 */
@Composable
fun SettingsLoad(
    isLoading: Boolean,
    loadError: String?,
    what: String,
    onRetry: () -> Unit,
    content: @Composable () -> Unit,
) {
    when {
        isLoading ->
            Box(
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                contentAlignment = Alignment.Center,
            ) { CircularProgressIndicator() }
        loadError != null ->
            SettingRow(
                title = "Couldn't load $what",
                summary = loadError,
                icon = Lucide.TriangleAlert,
                tone = MaterialTheme.colorScheme.error,
                trailing = { TextButton(onClick = onRetry) { Text("Try again") } },
            )
        else -> content()
    }
}
