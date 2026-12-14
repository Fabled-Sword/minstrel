package com.fabledsword.minstrel.settings.ui

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fabledsword.minstrel.models.ListenBrainzStatus
import com.fabledsword.minstrel.theme.Muted
import com.fabledsword.minstrel.theme.Section
import com.fabledsword.minstrel.theme.SwitchRow

@Composable
fun ListenBrainzCard(viewModel: ListenBrainzViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    Section("ListenBrainz") {
        SettingsLoad(
            isLoading = state.isLoading,
            loadError = state.loadError,
            what = "ListenBrainz",
            onRetry = viewModel::refresh,
        ) {
            ListenBrainzForm(
                status = state.status,
                tokenInput = state.tokenInput,
                isSaving = state.isSaving,
                message = state.message,
                onTokenChange = viewModel::setTokenInput,
                onSaveToken = viewModel::saveToken,
                onSetEnabled = viewModel::setEnabled,
            )
        }
    }
}

@Composable
private fun ListenBrainzForm(
    status: ListenBrainzStatus?,
    tokenInput: String,
    isSaving: Boolean,
    message: String?,
    onTokenChange: (String) -> Unit,
    onSaveToken: () -> Unit,
    onSetEnabled: (Boolean) -> Unit,
) {
    val tokenSet = status?.tokenSet == true
    SwitchRow(
        title = "Send my plays to ListenBrainz",
        summary =
            when {
                !tokenSet -> "Save a token first"
                status?.lastScrobbledAt != null -> "Last scrobble: ${status.lastScrobbledAt}"
                else -> null
            },
        checked = status?.enabled == true,
        onCheckedChange = onSetEnabled,
        enabled = !isSaving && tokenSet,
    )
    TokenField(tokenInput = tokenInput, tokenSet = tokenSet, onChange = onTokenChange)
    SaveTokenButton(
        isSaving = isSaving,
        enabled = !isSaving && tokenInput.isNotBlank(),
        onClick = onSaveToken,
    )
    if (message != null) Muted(message)
}

@Composable
private fun TokenField(
    tokenInput: String,
    tokenSet: Boolean,
    onChange: (String) -> Unit,
) {
    OutlinedTextField(
        value = tokenInput,
        onValueChange = onChange,
        label = { Text(if (tokenSet) "Replace token" else "Token") },
        placeholder = { Text(if (tokenSet) "Token saved" else "") },
        supportingText = { Text("From listenbrainz.org/profile; never shown again") },
        modifier = Modifier.fillMaxWidth(),
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
    )
}

@Composable
private fun SaveTokenButton(
    isSaving: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth(),
    ) {
        if (isSaving) {
            CircularProgressIndicator(
                modifier = Modifier.size(16.dp),
                strokeWidth = 2.dp,
                color = MaterialTheme.colorScheme.onPrimary,
            )
            Spacer(Modifier.size(8.dp))
        }
        Text(if (isSaving) "Saving…" else "Save token")
    }
}
