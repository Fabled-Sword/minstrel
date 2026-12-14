package com.fabledsword.minstrel

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import com.fabledsword.minstrel.auth.AuthStore
import com.fabledsword.minstrel.auth.ui.AuthGateViewModel
import com.fabledsword.minstrel.cache.CachedTrackIds
import com.fabledsword.minstrel.connectivity.LocalServerHealth
import com.fabledsword.minstrel.connectivity.NetworkStatusController
import com.fabledsword.minstrel.connectivity.ServerHealth
import com.fabledsword.minstrel.nav.DetailSeedCache
import com.fabledsword.minstrel.nav.LocalDetailSeedCache
import com.fabledsword.minstrel.nav.Login
import com.fabledsword.minstrel.nav.MinstrelNavGraph
import com.fabledsword.minstrel.nav.Notifications
import com.fabledsword.minstrel.nav.NowPlaying
import com.fabledsword.minstrel.notifications.delivery.deliveryWanted
import com.fabledsword.minstrel.notifications.ui.routeForLink
import com.fabledsword.minstrel.shared.widgets.LocalCachedTrackIds
import com.fabledsword.minstrel.theme.MinstrelTheme
import com.fabledsword.minstrel.theme.ThemePreferenceViewModel
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject lateinit var seedCache: DetailSeedCache

    @Inject lateinit var cachedTrackIds: CachedTrackIds

    @Inject lateinit var serverHealth: NetworkStatusController

    @Inject lateinit var authStore: AuthStore

    // Set when the user taps a notification: the media one asks for the full
    // player, a Minstrel notice for what it is about. The App composable
    // navigates there once the NavHost is ready, then calls back to clear it
    // so the navigation doesn't re-fire on the next recomposition.
    private val pendingRoute = MutableStateFlow<Any?>(null)

    // The answer needs no handling: the system remembers it, and the
    // notification settings screen reads it on every resume.
    private val askToNotify = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        consumeRouteIntent(intent)
        askToNotifyOnceWanted()
        setContent {
            App(
                seedCache = seedCache,
                cachedTrackIds = cachedTrackIds,
                serverHealth = serverHealth,
                pendingRoute = pendingRoute.asStateFlow(),
                onOpenedRoute = { pendingRoute.value = null },
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        consumeRouteIntent(intent)
    }

    private fun consumeRouteIntent(intent: Intent?) {
        if (intent == null) return
        if (intent.getBooleanExtra(EXTRA_OPEN_NOW_PLAYING, false)) {
            pendingRoute.value = NowPlaying
            // Strip the extra so a subsequent config-change recreation
            // doesn't re-trigger the navigation.
            intent.removeExtra(EXTRA_OPEN_NOW_PLAYING)
        }
        intent.getStringExtra(EXTRA_NOTIFICATION_LINK)?.let { link ->
            // A notice the app has no screen for, or a pile of them, opens
            // the inbox.
            pendingRoute.value = routeForLink(link) ?: Notifications
            intent.removeExtra(EXTRA_NOTIFICATION_LINK)
        }
    }

    /**
     * Android 13+ asks before an app may post notifications.
     * Asked once delivery is wanted (signed in, background delivery on),
     * each launch until answered: after a second "no" the system stops
     * showing the prompt by itself, and Settings → Notifications links to
     * the system page.
     */
    private fun askToNotifyOnceWanted() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        lifecycleScope.launch {
            val signedIn = authStore.sessionCookie.map { !it.isNullOrEmpty() }
            combine(signedIn, authStore.backgroundDelivery, ::deliveryWanted).first { it }
            val permission = Manifest.permission.POST_NOTIFICATIONS
            val granted =
                ContextCompat.checkSelfPermission(this@MainActivity, permission) ==
                    PackageManager.PERMISSION_GRANTED
            if (!granted) askToNotify.launch(permission)
        }
    }

    companion object {
        /** PendingIntent extra set by [com.fabledsword.minstrel.player.MinstrelPlayerService]
         *  so a media-notification tap lands on the full NowPlaying screen
         *  instead of whatever shell route MainActivity last rendered. */
        const val EXTRA_OPEN_NOW_PLAYING = "com.fabledsword.minstrel.action.OPEN_NOW_PLAYING"

        /** PendingIntent extra on a Minstrel notice: the web path it links to,
         *  or empty for a pile, which opens the inbox. */
        const val EXTRA_NOTIFICATION_LINK = "com.fabledsword.minstrel.action.NOTIFICATION_LINK"
    }
}

@Composable
private fun App(
    seedCache: DetailSeedCache,
    cachedTrackIds: CachedTrackIds,
    serverHealth: NetworkStatusController,
    pendingRoute: StateFlow<Any?>,
    onOpenedRoute: () -> Unit,
    themeVm: ThemePreferenceViewModel = hiltViewModel(),
    gate: AuthGateViewModel = hiltViewModel(),
) {
    val theme by themeVm.themeMode.collectAsStateWithLifecycle()
    val cached by cachedTrackIds.ids.collectAsStateWithLifecycle()
    val health: ServerHealth by serverHealth.state.collectAsStateWithLifecycle()
    val pending by pendingRoute.collectAsStateWithLifecycle()
    MinstrelTheme(darkOverride = theme.toDarkOverride()) {
        CompositionLocalProvider(
            LocalDetailSeedCache provides seedCache,
            LocalCachedTrackIds provides cached,
            LocalServerHealth provides health,
        ) {
            val startDestination by gate.startDestination.collectAsStateWithLifecycle()
            val resolved = startDestination
            if (resolved == null) {
                BootSplash()
            } else {
                // No bottom nav, no drawer — navigation is per-screen via
                // the AppBar actions row + kebab (`MainAppBarActions`). The
                // MiniPlayer is included by each in-shell route's
                // `ShellScaffold` wrap; full-screen routes (NowPlaying /
                // Queue / unauthenticated) bypass the shell entirely.
                val navController = rememberNavController()
                // Honour a pending notification-tap once the NavHost is
                // mounted. launchSingleTop avoids stacking copies of a
                // screen if the user taps the notification while already
                // on it; the callback clears it so a later recomposition
                // (config change, theme switch) doesn't re-navigate.
                LaunchedEffect(pending, navController) {
                    val route = pending ?: return@LaunchedEffect
                    navController.navigate(route) { launchSingleTop = true }
                    onOpenedRoute()
                }
                SignInWhenSessionRejected(gate, navController)
                MinstrelNavGraph(
                    navController = navController,
                    startDestination = resolved,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }
}

/**
 * When the server ends the session while the app is in use, opens the
 * sign-in screen rather than leaving the user on screens whose every
 * request fails.
 */
@Composable
private fun SignInWhenSessionRejected(
    gate: AuthGateViewModel,
    navController: NavHostController,
) {
    val sessionRejected by gate.sessionRejected.collectAsStateWithLifecycle()
    LaunchedEffect(sessionRejected, navController) {
        if (!sessionRejected) return@LaunchedEffect
        navController.navigate(Login) {
            popUpTo(0) { inclusive = true }
            launchSingleTop = true
        }
        gate.consumeSessionRejected()
    }
}

@Composable
private fun BootSplash() {
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
        }
    }
}
