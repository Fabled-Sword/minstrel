package com.fabledsword.minstrel.settings.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fabledsword.minstrel.shared.widgets.ConfirmDestructiveDialog
import com.fabledsword.minstrel.theme.ChoiceRow
import com.fabledsword.minstrel.theme.RowSpinner
import com.fabledsword.minstrel.theme.Section
import com.fabledsword.minstrel.theme.SettingRow
import com.fabledsword.minstrel.theme.SwitchRow

private const val GIB: Long = 1024L * 1024 * 1024
private const val MIB: Long = 1024L * 1024
private const val KIB: Long = 1024L

private val CAP_OPTIONS: List<Pair<Long, String>> =
    listOf(
        1L * GIB to "1 GB",
        5L * GIB to "5 GB",
        10L * GIB to "10 GB",
        25L * GIB to "25 GB",
        0L to "Unlimited",
    )

@Composable
fun StorageCard(viewModel: StorageViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var showClearConfirm by remember { mutableStateOf(false) }
    Section("Storage") {
        // Two budgets: a liked track that is also recently played counts
        // against Liked songs only. The prefetch window has no control;
        // AudioPrefetcher uses the stored value (default 5).
        CapRow(
            title = "Liked songs",
            used = state.likedBytes,
            value = state.settings.likedCapBytes,
            onSet = viewModel::setLikedCapBytes,
        )
        CapRow(
            title = "Recently played",
            used = state.recentBytes,
            value = state.settings.rollingCapBytes,
            onSet = viewModel::setRollingCapBytes,
        )
        SwitchRow(
            title = "Keep liked songs offline",
            summary = "Downloads on Wi-Fi",
            checked = state.settings.cacheLikedTracks,
            onCheckedChange = viewModel::setCacheLikedTracks,
        )
        SettingRow(
            title = if (state.isSyncing) "Syncing…" else "Sync library now",
            enabled = !state.isSyncing,
            onClick = viewModel::syncNow,
        ) { if (state.isSyncing) RowSpinner() }
        SettingRow(
            title = if (state.isClearing) "Clearing…" else "Clear cached audio",
            tone = MaterialTheme.colorScheme.error,
            enabled = !state.isClearing,
            onClick = { showClearConfirm = true },
        ) { if (state.isClearing) RowSpinner() }
    }
    if (showClearConfirm) {
        ClearCacheConfirmDialog(
            onConfirm = {
                showClearConfirm = false
                viewModel.clearCache()
            },
            onDismiss = { showClearConfirm = false },
        )
    }
}

/** A storage budget: how much it holds now, and the cap it may grow to. */
@Composable
private fun CapRow(
    title: String,
    used: Long,
    value: Long,
    onSet: (Long) -> Unit,
) {
    ChoiceRow(
        title = title,
        summary = "${formatBytes(used)} used",
        options = CAP_OPTIONS,
        selected = value,
        onSelect = onSet,
        selectedLabel = CAP_OPTIONS.firstOrNull { it.first == value }?.second ?: formatBytes(value),
    )
}

@Composable
private fun ClearCacheConfirmDialog(
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    ConfirmDestructiveDialog(
        title = "Clear cache?",
        text =
            "This deletes all cached audio. The next play of any track " +
                "re-downloads from the server.",
        confirmLabel = "Clear",
        onConfirm = onConfirm,
        onDismiss = onDismiss,
    )
}

internal fun formatBytes(n: Long): String {
    if (n <= 0L) return "0 B"
    return when {
        n < KIB -> "$n B"
        n < MIB -> "${"%.1f".format(n.toDouble() / KIB)} KB"
        n < GIB -> "${"%.1f".format(n.toDouble() / MIB)} MB"
        else -> "${"%.2f".format(n.toDouble() / GIB)} GB"
    }
}
