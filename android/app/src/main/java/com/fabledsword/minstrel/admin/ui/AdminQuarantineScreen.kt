package com.fabledsword.minstrel.admin.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.fabledsword.minstrel.models.AdminQuarantineItemRef
import com.fabledsword.minstrel.nav.AdminQuarantine
import com.fabledsword.minstrel.shared.UiState
import com.fabledsword.minstrel.shared.widgets.ConfirmDestructiveDialog
import com.fabledsword.minstrel.shared.widgets.EmptyState
import com.fabledsword.minstrel.shared.widgets.ErrorRetry
import com.fabledsword.minstrel.shared.widgets.LoadingCentered
import com.fabledsword.minstrel.shared.widgets.MinstrelTopAppBar
import com.fabledsword.minstrel.shared.widgets.PullToRefreshScaffold
import com.fabledsword.minstrel.shared.widgets.ShellContentWindowInsets

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdminQuarantineScreen(
    navController: NavHostController,
    viewModel: AdminQuarantineViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(Unit) {
        viewModel.transientMessages.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }
    Scaffold(
        contentWindowInsets = ShellContentWindowInsets,
        modifier = Modifier.fillMaxSize(),
        topBar = {
            MinstrelTopAppBar(
                title = "Admin · Reports",
                navController = navController,
                currentRouteName = AdminQuarantine::class.qualifiedName,
                onBack = { navController.popBackStack() },
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { inner ->
        PullToRefreshScaffold(
            onRefresh = { viewModel.refresh().join() },
            modifier = Modifier.fillMaxSize().padding(inner),
        ) {
            when (val s = state) {
                UiState.Loading -> LoadingCentered()
                UiState.Empty ->
                    EmptyState(
                        title = "No reports",
                        body =
                            "When listeners flag a track as a bad rip, wrong tags or " +
                                "a duplicate, their reports gather here.",
                    )
                is UiState.Error ->
                    ErrorRetry(
                        title = "Couldn't load queue",
                        message = s.message,
                        onRetry = { viewModel.refresh() },
                    )
                is UiState.Success ->
                    QueueList(
                        rows = s.data,
                        onResolve = viewModel::resolve,
                        onRemoveFile = viewModel::removeFile,
                        onDeleteFile = viewModel::deleteFile,
                    )
            }
        }
    }
}

/** A confirm asked of the admin before a removal: which one, and of which track. */
private enum class Removal { File, Library }

private data class PendingRemoval(
    val row: AdminQuarantineItemRef,
    val kind: Removal,
)

@Composable
private fun QueueList(
    rows: List<AdminQuarantineItemRef>,
    onResolve: (String) -> Unit,
    onRemoveFile: (String) -> Unit,
    onDeleteFile: (String) -> Unit,
) {
    var pending by remember { mutableStateOf<PendingRemoval?>(null) }
    LazyColumn(modifier = Modifier.fillMaxSize()) {
        items(items = rows, key = { it.trackId }) { row ->
            QuarantineRow(
                row = row,
                onResolve = { onResolve(row.trackId) },
                onRemoveFile = { pending = PendingRemoval(row, Removal.File) },
                onDeleteFile = { pending = PendingRemoval(row, Removal.Library) },
            )
            HorizontalDivider()
        }
    }
    pending?.let { p ->
        RemovalConfirm(
            pending = p,
            onConfirm = {
                pending = null
                when (p.kind) {
                    Removal.File -> onRemoveFile(p.row.trackId)
                    Removal.Library -> onDeleteFile(p.row.trackId)
                }
            },
            onDismiss = { pending = null },
        )
    }
}

/**
 * Both removals delete the file, so each asks first. Remove the file keeps the
 * track waiting for a good copy, with its likes and plays; Remove from library
 * takes the track and its history too.
 */
@Composable
private fun RemovalConfirm(
    pending: PendingRemoval,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val title = pending.row.trackTitle
    val (heading, body, action) =
        when (pending.kind) {
            Removal.File ->
                Triple(
                    "Remove the file?",
                    "Delete the file of \u201c$title\u201d and keep the track. It waits, with its likes " +
                        "and plays, and takes over a good copy when one is in the library. Its reports are cleared.",
                    "Remove the file",
                )
            Removal.Library ->
                Triple(
                    "Remove from library?",
                    "Remove \u201c$title\u201d and its file for good, with its likes, plays and playlist " +
                        "places. To keep the track for a good copy, remove the file instead.",
                    "Remove from library",
                )
        }
    ConfirmDestructiveDialog(
        title = heading,
        text = body,
        confirmLabel = action,
        onConfirm = onConfirm,
        onDismiss = onDismiss,
    )
}

@Composable
private fun QuarantineRow(
    row: AdminQuarantineItemRef,
    onResolve: () -> Unit,
    onRemoveFile: () -> Unit,
    onDeleteFile: () -> Unit,
) {
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = row.trackTitle,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = "${row.artistName} · ${row.albumTitle}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            AssistChip(
                onClick = {},
                enabled = false,
                label = {
                    Text(
                        text = "${row.reportCount} reports",
                        style = MaterialTheme.typography.labelSmall,
                    )
                },
            )
            if (row.topReasonSummary.isNotEmpty()) {
                AssistChip(
                    onClick = {},
                    enabled = false,
                    label = {
                        Text(
                            text = row.topReasonSummary,
                            style = MaterialTheme.typography.labelSmall,
                        )
                    },
                )
            }
        }
        ActionButtons(
            onResolve = onResolve,
            onRemoveFile = onRemoveFile,
            onDeleteFile = onDeleteFile,
        )
    }
}

@Composable
private fun ActionButtons(
    onResolve: () -> Unit,
    onRemoveFile: () -> Unit,
    onDeleteFile: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
    ) {
        TextButton(onClick = onResolve) { Text("Resolve") }
        TextButton(onClick = onDeleteFile) { Text("Remove from library") }
        OutlinedButton(onClick = onRemoveFile) { Text("Remove the file") }
    }
}
