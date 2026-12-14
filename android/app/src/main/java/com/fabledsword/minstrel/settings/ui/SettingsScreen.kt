@file:Suppress("TooManyFunctions") // Settings screen + per-section composables

package com.fabledsword.minstrel.settings.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.composables.icons.lucide.Bell
import com.composables.icons.lucide.LogOut
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Shield
import com.fabledsword.minstrel.nav.Admin
import com.fabledsword.minstrel.nav.NotificationSettings
import com.fabledsword.minstrel.nav.ServerUrl
import com.fabledsword.minstrel.shared.widgets.ConfirmDestructiveDialog
import com.fabledsword.minstrel.shared.widgets.MinstrelTopAppBar
import com.fabledsword.minstrel.shared.widgets.ShellContentWindowInsets
import com.fabledsword.minstrel.theme.ChoiceRow
import com.fabledsword.minstrel.theme.RowChevron
import com.fabledsword.minstrel.theme.RowSpinner
import com.fabledsword.minstrel.theme.Section
import com.fabledsword.minstrel.theme.SectionEdge
import com.fabledsword.minstrel.theme.SectionGap
import com.fabledsword.minstrel.theme.SettingRow
import com.fabledsword.minstrel.theme.SwitchRow
import com.fabledsword.minstrel.theme.ThemeMode
import com.fabledsword.minstrel.theme.ThemePreferenceViewModel
import com.fabledsword.minstrel.update.ui.AppVersionCard
import com.fabledsword.minstrel.update.ui.CheckWhileShown
import com.fabledsword.minstrel.update.ui.UpdateViewModel
import com.fabledsword.minstrel.nav.Settings as SettingsRoute

@Composable
fun SettingsScreen(
    navController: NavHostController,
    viewModel: SettingsViewModel = hiltViewModel(),
    themeVm: ThemePreferenceViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val themeMode by themeVm.themeMode.collectAsStateWithLifecycle()
    var showSignOutConfirm by remember { mutableStateOf(false) }

    LaunchedEffect(state.signedOut) {
        if (state.signedOut) {
            navController.navigate(ServerUrl) {
                popUpTo(0) { inclusive = true }
            }
            viewModel.consumeSignedOut()
        }
    }

    Scaffold(
        contentWindowInsets = ShellContentWindowInsets,
        modifier = Modifier.fillMaxSize(),
        topBar = {
            MinstrelTopAppBar(
                title = "Settings",
                navController = navController,
                currentRouteName = SettingsRoute::class.qualifiedName,
            )
        },
    ) { inner ->
        SettingsList(
            inner = inner,
            state = state,
            themeMode = themeMode,
            onPickTheme = themeVm::setThemeMode,
            onNavToNotifications = { navController.navigate(NotificationSettings) },
            onNavToAdmin = { navController.navigate(Admin) },
            onToggleDiagnostics = viewModel::setDiagnosticsOptOut,
            onSignOutClick = { showSignOutConfirm = true },
        )
    }
    if (showSignOutConfirm) {
        SignOutConfirmDialog(
            onConfirm = {
                showSignOutConfirm = false
                viewModel.signOut()
            },
            onDismiss = { showSignOutConfirm = false },
        )
    }
}

@Composable
private fun SettingsList(
    inner: PaddingValues,
    state: SettingsState,
    themeMode: ThemeMode,
    onPickTheme: (ThemeMode) -> Unit,
    onNavToNotifications: () -> Unit,
    onNavToAdmin: () -> Unit,
    onToggleDiagnostics: (Boolean) -> Unit,
    onSignOutClick: () -> Unit,
) {
    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .padding(inner)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = SectionEdge, vertical = SectionEdge),
        verticalArrangement = Arrangement.spacedBy(SectionGap),
    ) {
        AccountSection(
            state = state,
            onNavToNotifications = onNavToNotifications,
            onNavToAdmin = onNavToAdmin,
            onSignOutClick = onSignOutClick,
        )
        ProfileCard()
        PasswordCard()
        ListenBrainzCard()
        if (state.diagnosticsEnabledByAdmin) {
            DiagnosticsSection(optOut = state.diagnosticsOptOut, onToggle = onToggleDiagnostics)
        }
        NormalizationCard()
        AppearanceSection(themeMode = themeMode, onPick = onPickTheme)
        StorageCard()
        AboutCard()
    }
}

@Composable
private fun SignOutConfirmDialog(
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    ConfirmDestructiveDialog(
        title = "Sign out?",
        text =
            "Sign out of this server? Your downloaded music and " +
                "settings on this device will be removed.",
        confirmLabel = "Sign out",
        onConfirm = onConfirm,
        onDismiss = onDismiss,
    )
}

/** Who is signed in, where, the screens that belong to the account, and signing out. */
@Composable
private fun AccountSection(
    state: SettingsState,
    onNavToNotifications: () -> Unit,
    onNavToAdmin: () -> Unit,
    onSignOutClick: () -> Unit,
) {
    Section("Account") {
        SettingRow(
            title = state.username.ifEmpty { "Signed in" },
            summary = if (state.isAdmin) "Signed in · admin" else "Signed in",
        )
        SettingRow(title = "Server", summary = state.serverUrl)
        SettingRow(
            title = "Notifications",
            summary = "What reaches you, and where",
            icon = Lucide.Bell,
            onClick = onNavToNotifications,
        ) { RowChevron() }
        if (state.isAdmin) {
            SettingRow(
                title = "Admin",
                summary = "Library health, users and metadata",
                icon = Lucide.Shield,
                onClick = onNavToAdmin,
            ) { RowChevron() }
        }
        SettingRow(
            title = if (state.isSigningOut) "Signing out…" else "Sign out",
            icon = Lucide.LogOut,
            tone = MaterialTheme.colorScheme.error,
            enabled = !state.isSigningOut,
            onClick = onSignOutClick,
        ) { if (state.isSigningOut) RowSpinner() }
    }
}

// Shown only while an admin has enabled debug mode on this account. Lets
// the user turn reporting OFF on this device (battery/privacy) without
// touching the account flag. Checked = reporting on = NOT opted out.
@Composable
private fun DiagnosticsSection(
    optOut: Boolean,
    onToggle: (Boolean) -> Unit,
) {
    Section("Diagnostics") {
        SwitchRow(
            title = "Send diagnostic reports",
            summary = "Your admin turned on debug mode",
            checked = !optOut,
            onCheckedChange = { checked -> onToggle(!checked) },
        )
    }
}

@Composable
private fun AppearanceSection(
    themeMode: ThemeMode,
    onPick: (ThemeMode) -> Unit,
) {
    Section("Appearance") {
        ChoiceRow(
            title = "Theme",
            summary = if (themeMode == ThemeMode.SYSTEM) "Follows your device" else null,
            options = ThemeMode.entries.map { it to displayName(it) },
            selected = themeMode,
            onSelect = onPick,
        )
    }
}

private fun displayName(mode: ThemeMode): String =
    when (mode) {
        ThemeMode.SYSTEM -> "System"
        ThemeMode.LIGHT -> "Light"
        ThemeMode.DARK -> "Dark"
    }

/**
 * The About card is the app-version card Home's update sheet holds too; on
 * Settings it also asks the server again while the screen is up.
 */
@Composable
private fun AboutCard(model: UpdateViewModel = hiltViewModel()) {
    CheckWhileShown(model)
    AppVersionCard(model)
}
