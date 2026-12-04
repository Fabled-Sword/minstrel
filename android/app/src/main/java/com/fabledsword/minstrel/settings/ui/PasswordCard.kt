package com.fabledsword.minstrel.settings.ui

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fabledsword.minstrel.auth.PasswordRules
import com.fabledsword.minstrel.theme.Muted
import com.fabledsword.minstrel.theme.Section
import com.fabledsword.minstrel.theme.SwitchRow

@Composable
fun PasswordCard(viewModel: PasswordViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    Section("Password") {
        PasswordField(
            value = state.current,
            label = "Current password",
            onChange = viewModel::setCurrent,
        )
        PasswordField(
            value = state.next,
            label = "New password",
            onChange = viewModel::setNext,
            hint = PasswordRules.HINT,
        )
        PasswordField(
            value = state.confirm,
            label = "Confirm new password",
            onChange = viewModel::setConfirm,
        )
        SwitchRow(
            title = "Sign out Subsonic apps too",
            summary = "Your API token and Subsonic password stop working.",
            checked = state.signOutSubsonic,
            onCheckedChange = viewModel::setSignOutSubsonic,
        )
        Spacer(Modifier.height(4.dp))
        Button(
            onClick = viewModel::change,
            enabled = !state.isChanging,
            modifier = Modifier.fillMaxWidth(),
        ) {
            if (state.isChanging) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.onPrimary,
                )
                Spacer(Modifier.size(8.dp))
            }
            Text(if (state.isChanging) "Changing…" else "Change password")
        }
        state.message?.let { Muted(it) }
    }
}

@Composable
private fun PasswordField(
    value: String,
    label: String,
    onChange: (String) -> Unit,
    hint: String? = null,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        supportingText = hint?.let { { Text(it) } },
        modifier = Modifier.fillMaxWidth(),
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
    )
}
