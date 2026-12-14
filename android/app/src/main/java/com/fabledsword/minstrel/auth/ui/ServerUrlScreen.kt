package com.fabledsword.minstrel.auth.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavHostController
import com.fabledsword.minstrel.auth.AuthStore
import com.fabledsword.minstrel.auth.ServerProbe
import com.fabledsword.minstrel.nav.Login
import com.fabledsword.minstrel.nav.ServerUrl
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

// ─── State + VM ───────────────────────────────────────────────────────

data class ServerUrlFormState(
    val url: String = "",
    val probing: Boolean = false,
    val saved: Boolean = false,
    val errorMessage: String? = null,
)

@HiltViewModel
class ServerUrlViewModel
    @Inject
    constructor(
        private val authStore: AuthStore,
        private val probe: ServerProbe,
    ) : ViewModel() {
        private val internal =
            MutableStateFlow(
                // Pre-fill ONLY if the user has previously saved a real URL —
                // the DEFAULT_BASE_URL placeholder (`http://localhost:8080`) is
                // an internal HTTP-client fallback, not something a user
                // typed. Leaving the field empty lets the OutlinedTextField's
                // placeholder ("minstrel.example.com") show through so the user
                // can just type without first having to clear.
                ServerUrlFormState(
                    url =
                        authStore.baseUrl.value
                            .takeIf { it != AuthStore.DEFAULT_BASE_URL }
                            .orEmpty(),
                ),
            )
        val state: StateFlow<ServerUrlFormState> = internal.asStateFlow()

        private var probeJob: Job? = null

        fun setUrl(value: String) {
            internal.update { it.copy(url = value, errorMessage = null) }
        }

        /**
         * Looks for Minstrel at the typed address ([ServerProbe]) and saves the
         * full URL that answered, scheme included, so every caller of
         * [AuthStore.baseUrl] still receives a complete URL.
         */
        fun submit() {
            if (internal.value.probing) return
            val typed = internal.value.url
            probeJob =
                viewModelScope.launch {
                    internal.update { it.copy(probing = true, errorMessage = null) }
                    when (val result = probe.find(typed)) {
                        is ServerProbe.Result.Found -> {
                            authStore.setBaseUrl(result.baseUrl)
                            internal.update { it.copy(probing = false, saved = true) }
                        }
                        is ServerProbe.Result.Failed ->
                            internal.update { it.copy(probing = false, errorMessage = result.message) }
                    }
                }
        }

        fun cancelProbe() {
            probeJob?.cancel()
            probeJob = null
            internal.update { it.copy(probing = false) }
        }

        fun consumeSaved() {
            internal.update { it.copy(saved = false) }
        }
    }

// ─── Screen ───────────────────────────────────────────────────────────

@Composable
fun ServerUrlScreen(
    navController: NavHostController,
    viewModel: ServerUrlViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    LaunchedEffect(state.saved) {
        if (state.saved) {
            navController.navigate(Login) {
                popUpTo(ServerUrl) { inclusive = true }
            }
            viewModel.consumeSaved()
        }
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
        contentColor = MaterialTheme.colorScheme.onBackground,
    ) {
        ServerUrlForm(
            state = state,
            onUrlChange = viewModel::setUrl,
            onSubmit = viewModel::submit,
            onCancel = viewModel::cancelProbe,
        )
    }
}

@Composable
private fun ServerUrlForm(
    state: ServerUrlFormState,
    onUrlChange: (String) -> Unit,
    onSubmit: () -> Unit,
    onCancel: () -> Unit,
) {
    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = "Connect to your Minstrel",
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onBackground,
        )
        Text(
            text = "Enter the address of your Minstrel server.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedTextField(
            value = state.url,
            onValueChange = onUrlChange,
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Server address") },
            placeholder = { Text("minstrel.example.com") },
            supportingText = {
                Text("No need for https://. The app tries https first, then http on your home network.")
            },
            singleLine = true,
            enabled = !state.probing,
            keyboardOptions =
                KeyboardOptions(
                    keyboardType = KeyboardType.Uri,
                    imeAction = ImeAction.Done,
                ),
            keyboardActions = KeyboardActions(onDone = { onSubmit() }),
        )
        if (state.errorMessage != null) {
            Text(
                text = state.errorMessage,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        ProbeButtons(
            probing = state.probing,
            canSubmit = state.url.isNotBlank(),
            onSubmit = onSubmit,
            onCancel = onCancel,
        )
    }
}

/** Continue, which shows progress while the address is probed, and Cancel beside it. */
@Composable
private fun ProbeButtons(
    probing: Boolean,
    canSubmit: Boolean,
    onSubmit: () -> Unit,
    onCancel: () -> Unit,
) {
    Button(
        onClick = onSubmit,
        enabled = !probing && canSubmit,
        modifier = Modifier.fillMaxWidth(),
    ) {
        if (probing) {
            CircularProgressIndicator(
                modifier = Modifier.size(20.dp),
                color = MaterialTheme.colorScheme.onPrimary,
                strokeWidth = 2.dp,
            )
        } else {
            Text("Continue")
        }
    }
    if (probing) {
        TextButton(onClick = onCancel) { Text("Cancel") }
    }
}
