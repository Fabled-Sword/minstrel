package com.fabledsword.minstrel.auth.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fabledsword.minstrel.auth.AuthStore
import com.fabledsword.minstrel.cache.db.dao.AuthSessionDao
import com.fabledsword.minstrel.nav.Home
import com.fabledsword.minstrel.nav.Login
import com.fabledsword.minstrel.nav.ServerUrl
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Computes the initial startDestination for the root NavHost based on
 * persisted auth state. Reads the row from AuthSessionDao directly, and
 * the session cookie only after [AuthStore.awaitSessionHydrated]: both
 * StateFlows default to null until their async load lands, and we need a
 * definitive answer before drawing any nav graph. The cookie lives in the
 * Keystore-backed SessionVault, not the row.
 *
 *   - no row at all          → ServerUrl   (first launch)
 *   - row with baseUrl, no cookie → Login   (URL configured, not yet signed in)
 *   - row with cookie        → Home        (signed in)
 *
 * `startDestination` emits null while resolving (UI shows a spinner)
 * and then exactly one resolved value.
 */
@HiltViewModel
class AuthGateViewModel
    @Inject
    constructor(
        private val dao: AuthSessionDao,
        private val authStore: AuthStore,
    ) : ViewModel() {
        private val internal = MutableStateFlow<Any?>(null)
        val startDestination: StateFlow<Any?> = internal.asStateFlow()

        /**
         * True when the server has ended the session while the app was in use;
         * the root NavHost answers by opening the sign-in screen, then calls
         * [consumeSessionRejected].
         */
        val sessionRejected: StateFlow<Boolean> = authStore.sessionRejected

        fun consumeSessionRejected() = authStore.consumeSessionRejected()

        init {
            viewModelScope.launch {
                authStore.awaitSessionHydrated()
                val signedIn = !authStore.sessionCookie.value.isNullOrEmpty()
                val row = dao.get()
                internal.value =
                    when {
                        row == null -> ServerUrl
                        row.baseUrl == AuthStore.DEFAULT_BASE_URL && !signedIn -> ServerUrl
                        !signedIn -> Login
                        else -> Home
                    }
            }
        }
    }
