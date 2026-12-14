@file:Suppress("TooManyFunctions") // Compose screen + private row composables

package com.fabledsword.minstrel.notifications.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.fabledsword.minstrel.api.endpoints.NotificationKindSettingWire
import com.fabledsword.minstrel.api.endpoints.NotificationSettingsWire
import com.fabledsword.minstrel.nav.NotificationSettings
import com.fabledsword.minstrel.notifications.data.NotificationChannel
import com.fabledsword.minstrel.shared.widgets.LoadingCentered
import com.fabledsword.minstrel.shared.widgets.MinstrelTopAppBar
import com.fabledsword.minstrel.shared.widgets.ShellContentWindowInsets
import com.fabledsword.minstrel.theme.Muted
import com.fabledsword.minstrel.theme.RowChevron
import com.fabledsword.minstrel.theme.Section
import com.fabledsword.minstrel.theme.SectionEdge
import com.fabledsword.minstrel.theme.SectionGap
import com.fabledsword.minstrel.theme.SettingRow
import com.fabledsword.minstrel.theme.SwitchRow

private val CELL_WIDTH = 48.dp

/**
 * Per-user notification settings: what this device does, then a row per
 * kind with a box for each channel.
 */
@Composable
fun NotificationSettingsScreen(
    navController: NavHostController,
    viewModel: NotificationSettingsViewModel = hiltViewModel(),
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val isAdmin by viewModel.isAdmin.collectAsStateWithLifecycle()
    val backgroundDelivery by viewModel.backgroundDelivery.collectAsStateWithLifecycle()
    Scaffold(
        contentWindowInsets = ShellContentWindowInsets,
        modifier = Modifier.fillMaxSize(),
        topBar = {
            MinstrelTopAppBar(
                title = "Notifications",
                navController = navController,
                currentRouteName = NotificationSettings::class.qualifiedName,
                onBack = { navController.popBackStack() },
            )
        },
    ) { inner ->
        val s = settings
        if (s == null) {
            LoadingCentered(modifier = Modifier.padding(inner))
        } else {
            SettingsBody(
                settings = s,
                isAdmin = isAdmin,
                deviceRows = { DeviceRows(backgroundDelivery, viewModel::setBackgroundDelivery) },
                onSet = viewModel::set,
                modifier = Modifier.padding(inner),
            )
        }
    }
}

@Composable
private fun SettingsBody(
    settings: NotificationSettingsWire,
    isAdmin: Boolean,
    deviceRows: @Composable () -> Unit,
    onSet: (String, NotificationChannel, Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier =
            modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = SectionEdge, vertical = SectionEdge),
        verticalArrangement = Arrangement.spacedBy(SectionGap),
    ) {
        Section("This device") { deviceRows() }
        Section("New music", trailing = { ChannelHeaders() }) {
            settings.kinds.filter { !it.adminOnly }.forEach { KindRow(it, settings.emailAvailable, onSet) }
            if (!settings.emailAvailable) {
                Muted(emailUnavailableLine(settings.emailUnavailableReason, isAdmin))
            }
        }
        val adminKinds = settings.kinds.filter { it.adminOnly }
        if (adminKinds.isNotEmpty()) {
            Section("Library health", trailing = { ChannelHeaders() }) {
                adminKinds.forEach { KindRow(it, settings.emailAvailable, onSet) }
            }
        }
    }
}

/** The channel names over the boxes, in the section's title line. */
@Composable
private fun ChannelHeaders() {
    NotificationChannel.entries.forEach { c ->
        Text(
            text = channelLabel(c),
            modifier = Modifier.width(CELL_WIDTH),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun KindRow(
    row: NotificationKindSettingWire,
    emailAvailable: Boolean,
    onSet: (String, NotificationChannel, Boolean) -> Unit,
) {
    val label = kindLabel(row.kind)
    SettingRow(title = label) {
        NotificationChannel.entries.forEach { c ->
            val enabled = channelEnabled(row, c, emailAvailable)
            Box(Modifier.width(CELL_WIDTH), contentAlignment = Alignment.Center) {
                Checkbox(
                    checked = channelValue(row, c) && enabled,
                    onCheckedChange = { onSet(row.kind, c, it) },
                    enabled = enabled,
                    modifier = Modifier.semantics { contentDescription = "$label: ${channelLabel(c)}" },
                )
            }
        }
    }
}

/**
 * What this device does, above the per-kind grid that follows the account:
 * whether notifications arrive with the app closed, and whether
 * the system lets Minstrel post them at all.
 */
@Composable
private fun DeviceRows(
    backgroundDelivery: Boolean,
    onBackgroundDelivery: (Boolean) -> Unit,
) {
    val context = LocalContext.current
    // Re-read on every resume: the user may come back from system settings.
    var phoneAllowed by remember { mutableStateOf(true) }
    LifecycleResumeEffect(Unit) {
        phoneAllowed = NotificationManagerCompat.from(context).areNotificationsEnabled()
        onPauseOrDispose { }
    }
    val askToNotify =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            phoneAllowed = granted
        }
    BackgroundDeliveryRow(
        checked = backgroundDelivery,
        onChange = { on ->
            onBackgroundDelivery(on)
            // Android 13+: turning it on is the moment to ask, if not yet allowed.
            if (on && !phoneAllowed && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                askToNotify.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        },
    )
    if (!phoneAllowed) {
        PhoneBlockedRow(onClick = { openAppNotificationSettings(context) })
    }
}

@Composable
private fun BackgroundDeliveryRow(
    checked: Boolean,
    onChange: (Boolean) -> Unit,
) {
    // The ongoing notice is the price of not using Google's push; said
    // plainly rather than left to be discovered.
    SwitchRow(
        title = "Notifications when the app is closed",
        summary = "Keeps a quiet notice in the shade, in place of Google's push",
        checked = checked,
        onCheckedChange = onChange,
    )
}

@Composable
private fun PhoneBlockedRow(onClick: () -> Unit) {
    SettingRow(
        title = "Phone alerts are off",
        summary = "Allow notifications for Minstrel in system settings",
        tone = MaterialTheme.colorScheme.error,
        onClick = onClick,
    ) { RowChevron() }
}

private fun openAppNotificationSettings(context: Context) {
    val intent =
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(intent) }
}

/** Phone and email ride on the inbox; email also needs an address and SMTP. */
internal fun channelEnabled(
    row: NotificationKindSettingWire,
    channel: NotificationChannel,
    emailAvailable: Boolean,
): Boolean =
    when (channel) {
        NotificationChannel.INBOX -> true
        NotificationChannel.PHONE -> row.inbox
        NotificationChannel.EMAIL -> row.inbox && emailAvailable
    }

internal fun channelValue(
    row: NotificationKindSettingWire,
    channel: NotificationChannel,
): Boolean =
    when (channel) {
        NotificationChannel.INBOX -> row.inbox
        NotificationChannel.PHONE -> row.phone
        NotificationChannel.EMAIL -> row.email
    }

internal fun channelLabel(c: NotificationChannel): String =
    when (c) {
        NotificationChannel.INBOX -> "Inbox"
        NotificationChannel.PHONE -> "Phone"
        NotificationChannel.EMAIL -> "Email"
    }

/** Short row labels, the same as the web's. Unknown kinds show their key. */
internal fun kindLabel(kind: String): String =
    when (kind) {
        "new_music" -> "New music arrived"
        "quarantine_flagged" -> "Tracks flagged"
        "scan_failed" -> "Library scan failed"
        "tracks_missing" -> "Tracks gone missing"
        "duplicates_found" -> "Duplicates to review"
        "duplicates_resolved" -> "Duplicates resolved"
        "playback_errors" -> "Playback errors"
        else -> kind
    }

internal fun emailUnavailableLine(
    reason: String?,
    isAdmin: Boolean,
): String =
    when {
        reason == "no_address" -> "Email is off: add an email address in your profile"
        isAdmin -> "Email is off: SMTP isn't set up on the server"
        else -> "Email is off: this server doesn't send email"
    }
