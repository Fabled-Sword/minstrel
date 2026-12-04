package com.fabledsword.minstrel.update.ui

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.fabledsword.minstrel.update.data.toldAction
import com.fabledsword.minstrel.update.data.toldWords
import kotlinx.coroutines.delay

/** How often a screen on show asks the server about a newer app by itself. */
private const val CHECK_EVERY_MS = 5 * 60 * 1000L

/**
 * A newer app, told on Home (after Librarian's and Gallery's update tray): a
 * snackbar at the foot of the screen, never a dialog, and its button opens a
 * sheet holding the very card Settings shows, so there is one place the app
 * installs from. Each build is told at most once a day. The sheet stays open
 * through a trip to allow installs, which is where the card carries on from.
 */
@Composable
fun BoxScope.UpdateNotices(model: UpdateViewModel) {
    val notices = remember { SnackbarHostState() }
    var updating by rememberSaveable { mutableStateOf(false) }
    CheckWhileShown(model)
    LaunchedEffect(model) {
        model.tellHere()
        model.news.collect { news ->
            val tapped = notices.showSnackbar(
                message = toldWords(news.offer.version, news.ready),
                actionLabel = toldAction(news.ready),
                withDismissAction = true,
                duration = SnackbarDuration.Long,
            )
            if (tapped == SnackbarResult.ActionPerformed) updating = true
        }
    }
    SnackbarHost(notices, Modifier.align(Alignment.BottomCenter).padding(12.dp))
    if (updating) UpdateSheet(model) { updating = false }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun UpdateSheet(model: UpdateViewModel, dismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = dismiss) {
        AppVersionCard(
            model,
            Modifier.navigationBarsPadding().padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
        )
    }
}

/**
 * Asks the server about a newer app when the screen opens, as soon as the
 * app comes back to the front, and every [CHECK_EVERY_MS] while it is on
 * screen. A screen in the background never asks.
 */
@Composable
fun CheckWhileShown(model: UpdateViewModel) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(model, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                model.check()
                delay(CHECK_EVERY_MS)
            }
        }
    }
}
