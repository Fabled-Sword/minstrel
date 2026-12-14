package com.fabledsword.minstrel.auth

import com.fabledsword.minstrel.cache.audiocache.CacheSettings
import com.fabledsword.minstrel.cache.db.dao.AuthSessionDao
import com.fabledsword.minstrel.cache.db.entities.AuthSessionEntity
import com.fabledsword.minstrel.di.ApplicationScope
import com.fabledsword.minstrel.settings.data.NormalizationPrefs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

// AuthStore is the single-row facade over auth_session (de-facto
// app_preferences — see entity comment). It legitimately owns one
// getter + one setter + one persist helper per pref column; the
// function count scales with the pref count, not with feature
// complexity. Splitting into per-pref stores would scatter the
// shared dao + scope + json plumbing for no real gain. Suppress
// the cap rather than fragment.

/**
 * Holds the user's session cookie and configured server base URL.
 *
 * **Hybrid storage**: a `MutableStateFlow` is the primary read source so
 * interceptor-thread reads stay synchronous, and writes are persisted
 * write-through to a Room `auth_session` single-row table for
 * process-death persistence.
 *
 * Reads on init() rehydrate the in-memory state from the DAO, then a
 * collection on `dao.observe()` keeps the in-memory state in sync with
 * any external writes (e.g. multi-process pokes, future). On mutate the
 * in-memory state changes synchronously so the next interceptor read
 * sees the new value immediately; the DAO write coroutine catches up
 * shortly after.
 *
 * **The session cookie is the exception**: it is persisted through
 * [SessionVault] (Keystore-encrypted), not the Room row. A cookie still
 * in the row is moved into the vault on launch and the column cleared,
 * so nobody is signed out by the move. If the Keystore cannot be used
 * on a device, the cookie stays in the row rather than being lost.
 * [awaitSessionHydrated] lets a caller that needs a definitive answer
 * (the auth gate) wait for this.
 */
@Suppress("TooManyFunctions")
@Singleton
class AuthStore
    @Inject
    constructor(
        private val dao: AuthSessionDao,
        private val vault: SessionVault,
        @ApplicationScope private val scope: CoroutineScope,
    ) {
        private val sessionCookieState = MutableStateFlow<String?>(null)
        val sessionCookie: StateFlow<String?> = sessionCookieState.asStateFlow()

        private val baseUrlState = MutableStateFlow(DEFAULT_BASE_URL)
        val baseUrl: StateFlow<String> = baseUrlState.asStateFlow()

        private val userJsonState = MutableStateFlow<String?>(null)
        val userJson: StateFlow<String?> = userJsonState.asStateFlow()

        private val themeModeState = MutableStateFlow<String?>(null)
        val themeMode: StateFlow<String?> = themeModeState.asStateFlow()

        private val clientIdState = MutableStateFlow<String?>(null)
        val clientId: StateFlow<String?> = clientIdState.asStateFlow()

        private val cacheSettingsState = MutableStateFlow(CacheSettings.DEFAULT)
        val cacheSettings: StateFlow<CacheSettings> = cacheSettingsState.asStateFlow()

        private val diagnosticsOptOutState = MutableStateFlow(false)
        val diagnosticsOptOut: StateFlow<Boolean> = diagnosticsOptOutState.asStateFlow()

        private val normalizationState = MutableStateFlow(NormalizationPrefs.DEFAULT)
        val normalization: StateFlow<NormalizationPrefs> = normalizationState.asStateFlow()

        // Background delivery: the device's choice, on by default.
        // The shade's high-water mark lives in the same row but is read and
        // written through the DAO by NotificationSync, awaited, never cached here.
        private val backgroundDeliveryState = MutableStateFlow(true)
        val backgroundDelivery: StateFlow<Boolean> = backgroundDeliveryState.asStateFlow()

        // The account the cached data belongs to (AuthSessionEntity.cacheOwnerUserId).
        // Null while the stored row is still loading, and before any account
        // has been adopted; [settingsLoaded] tells the two apart.
        private val cacheOwnerState = MutableStateFlow<String?>(null)
        val cacheOwnerUserId: StateFlow<String?> = cacheOwnerState.asStateFlow()

        private val settingsLoadedState = MutableStateFlow(false)

        /** True once the stored settings row has been read at least once. */
        val settingsLoaded: StateFlow<Boolean> = settingsLoadedState.asStateFlow()

        private val json = Json { ignoreUnknownKeys = true }

        // Serialises every cookie persist with the one-time hydration, so a
        // sign-in or a 401 that lands while hydration runs is never overwritten
        // by the stale value hydration read.
        private val cookieLock = Mutex()

        // Set by setSessionCookie. Once something has written the cookie this
        // process, that value wins over whatever hydration finds on disk.
        @Volatile private var cookieTouched = false

        private val cookieHydration: Deferred<Unit> = scope.async { hydrateSessionCookie() }

        init {
            scope.launch {
                dao.observe().collect { row ->
                    baseUrlState.value = row?.baseUrl ?: DEFAULT_BASE_URL
                    userJsonState.value = row?.userJson
                    themeModeState.value = row?.themeMode
                    clientIdState.value = row?.clientId
                    cacheSettingsState.value = decodeCacheSettings(row?.cacheSettingsJson)
                    diagnosticsOptOutState.value = row?.diagnosticsOptOut ?: false
                    normalizationState.value = decodeNormalization(row?.normalizationJson)
                    backgroundDeliveryState.value = row?.backgroundDelivery ?: true
                    cacheOwnerState.value = row?.cacheOwnerUserId
                    settingsLoadedState.value = true
                }
            }
        }

        private fun decodeCacheSettings(raw: String?): CacheSettings {
            if (raw.isNullOrEmpty()) return CacheSettings.DEFAULT
            return runCatching {
                json.decodeFromString(CacheSettings.serializer(), raw)
            }.getOrDefault(CacheSettings.DEFAULT)
        }

        private fun decodeNormalization(raw: String?): NormalizationPrefs {
            if (raw.isNullOrEmpty()) return NormalizationPrefs.DEFAULT
            return runCatching {
                json.decodeFromString(NormalizationPrefs.serializer(), raw)
            }.getOrDefault(NormalizationPrefs.DEFAULT)
        }

        /**
         * Suspends until the stored session cookie has been loaded into
         * [sessionCookie], or [HYDRATION_DEADLINE_MS] passes, so a wedged
         * Keystore cannot leave the start screen spinning. Returns false on
         * the deadline; the caller then decides from whatever has loaded, and a
         * late hydration still lands in [sessionCookie].
         */
        suspend fun awaitSessionHydrated(): Boolean {
            val done = withTimeoutOrNull(HYDRATION_DEADLINE_MS) { cookieHydration.await() } != null
            if (!done) Timber.w("auth store: session hydration passed its deadline; deciding without it")
            return done
        }

        fun setSessionCookie(value: String?) {
            cookieTouched = true
            sessionCookieState.value = value
            scope.launch { cookieLock.withLock { storeCookie(value) } }
        }

        /**
         * The cookie to attach to an outgoing request. Blocks the calling
         * (OkHttp) thread until the stored cookie has loaded, up to
         * [HYDRATION_DEADLINE_MS], so a request made in the first moment after
         * launch carries the login instead of going out without it. Once
         * hydration has finished this is a plain read.
         */
        fun sessionCookieForRequest(): String? {
            if (!cookieHydration.isCompleted) {
                runBlocking { withTimeoutOrNull(HYDRATION_DEADLINE_MS) { cookieHydration.await() } }
            }
            return sessionCookieState.value
        }

        /**
         * True once the server has refused the current session (see
         * [dropRejectedSessionCookie]) and the UI has not yet sent the user to
         * sign in. Held rather than fired, so a refusal that lands while the app
         * is in the background is still acted on when it comes back. A sign-out
         * the user asked for does not set it.
         */
        private val sessionRejectedState = MutableStateFlow(false)
        val sessionRejected: StateFlow<Boolean> = sessionRejectedState.asStateFlow()

        /** The UI has opened the sign-in screen for a refused session. */
        fun consumeSessionRejected() {
            sessionRejectedState.value = false
        }

        /**
         * Signs out because the server answered 401 to a request that carried
         * [rejected]. Does nothing when the store has since moved on to another
         * cookie (a sign-in landed meanwhile), so a refusal of an old session
         * never discards a new one. What is persisted is read inside the lock,
         * so a sign-in racing this call is the value that ends up stored.
         */
        fun dropRejectedSessionCookie(rejected: String) {
            if (!sessionCookieState.compareAndSet(rejected, null)) return
            cookieTouched = true
            scope.launch { cookieLock.withLock { storeCookie(sessionCookieState.value) } }
            sessionRejectedState.value = true
        }

        private suspend fun hydrateSessionCookie() =
            cookieLock.withLock {
                val legacy = runCatching { dao.get()?.sessionCookie }.getOrNull()
                if (cookieTouched) return@withLock
                // A cookie in the row is the newer one when both exist: the row is
                // only written when the vault failed, and an install upgrading from
                // before the vault has nothing in the vault yet.
                val cookie = legacy ?: vault.read()
                // Best-effort: if moving it fails, the session still loads this time
                // and the move is retried on the next launch. Hydration must never
                // throw, or awaitSessionHydrated would leave the auth gate stuck.
                if (legacy != null) {
                    runCatching { storeCookie(legacy) }
                        .onFailure { Timber.w(it, "auth store: could not move the session cookie into the vault") }
                }
                sessionCookieState.value = cookie
            }

        // Vault first; the Room row only when the Keystore is unusable, so a
        // broken Keystore degrades to the old storage rather than a sign-out.
        private suspend fun storeCookie(value: String?) {
            if (vault.write(value)) {
                if (dao.get()?.sessionCookie != null) dao.setSessionCookie(null)
            } else {
                persistLegacyCookie(value)
            }
        }

        fun setBaseUrl(value: String) {
            baseUrlState.value = value
            scope.launch { persistBaseUrl(value) }
        }

        fun setUserJson(value: String?) {
            userJsonState.value = value
            scope.launch { persistUserJson(value) }
        }

        fun setThemeMode(value: String?) {
            themeModeState.value = value
            scope.launch { persistThemeMode(value) }
        }

        fun setClientId(value: String?) {
            clientIdState.value = value
            scope.launch { persistClientId(value) }
        }

        fun setCacheSettings(value: CacheSettings) {
            cacheSettingsState.value = value
            val encoded = json.encodeToString(CacheSettings.serializer(), value)
            scope.launch { persistCacheSettings(encoded) }
        }

        fun setDiagnosticsOptOut(value: Boolean) {
            diagnosticsOptOutState.value = value
            scope.launch { persistDiagnosticsOptOut(value) }
        }

        fun setNormalization(value: NormalizationPrefs) {
            normalizationState.value = value
            val encoded = json.encodeToString(NormalizationPrefs.serializer(), value)
            scope.launch { persistNormalization(encoded) }
        }

        fun setBackgroundDelivery(value: Boolean) {
            backgroundDeliveryState.value = value
            scope.launch {
                if (dao.get() == null) {
                    dao.upsert(currentEntity().copy(backgroundDelivery = value))
                } else {
                    dao.setBackgroundDelivery(value)
                }
            }
        }

        /**
         * Records which account the cached data now belongs to. Suspends until
         * it is stored, so a caller that has just cleared the old account's
         * data can't have the adoption lost to a crash in between.
         */
        suspend fun setCacheOwnerUserId(value: String?) {
            cacheOwnerState.value = value
            if (dao.get() == null) {
                dao.upsert(currentEntity().copy(cacheOwnerUserId = value))
            } else {
                dao.setCacheOwnerUserId(value)
            }
        }

        /** Forgets the newest notice announced, so the next account starts fresh. */
        suspend fun clearNotifiedUpTo() {
            if (dao.get() != null) dao.setNotifiedUpTo(null)
        }

        private suspend fun persistLegacyCookie(value: String?) {
            if (dao.get() == null) {
                dao.upsert(currentEntity().copy(sessionCookie = value))
            } else {
                dao.setSessionCookie(value)
            }
        }

        private suspend fun persistBaseUrl(value: String) {
            if (dao.get() == null) {
                dao.upsert(currentEntity().copy(baseUrl = value))
            } else {
                dao.setBaseUrl(value)
            }
        }

        private suspend fun persistUserJson(value: String?) {
            if (dao.get() == null) {
                dao.upsert(currentEntity().copy(userJson = value))
            } else {
                dao.setUserJson(value)
            }
        }

        private suspend fun persistThemeMode(value: String?) {
            if (dao.get() == null) {
                dao.upsert(currentEntity().copy(themeMode = value))
            } else {
                dao.setThemeMode(value)
            }
        }

        private suspend fun persistClientId(value: String?) {
            if (dao.get() == null) {
                dao.upsert(currentEntity().copy(clientId = value))
            } else {
                dao.setClientId(value)
            }
        }

        private suspend fun persistCacheSettings(json: String) {
            if (dao.get() == null) {
                dao.upsert(currentEntity().copy(cacheSettingsJson = json))
            } else {
                dao.setCacheSettingsJson(json)
            }
        }

        private suspend fun persistDiagnosticsOptOut(value: Boolean) {
            if (dao.get() == null) {
                dao.upsert(currentEntity().copy(diagnosticsOptOut = value))
            } else {
                dao.setDiagnosticsOptOut(value)
            }
        }

        private suspend fun persistNormalization(json: String) {
            if (dao.get() == null) {
                dao.upsert(currentEntity().copy(normalizationJson = json))
            } else {
                dao.setNormalizationJson(json)
            }
        }

        private fun currentEntity(): AuthSessionEntity =
            AuthSessionEntity(
                id = ROW_ID,
                // Never copied into the row: the cookie lives in the vault, and
                // persistLegacyCookie sets it explicitly on the fallback path.
                sessionCookie = null,
                baseUrl = baseUrlState.value,
                userJson = userJsonState.value,
                themeMode = themeModeState.value,
                clientId = clientIdState.value,
                cacheSettingsJson =
                    json.encodeToString(
                        CacheSettings.serializer(),
                        cacheSettingsState.value,
                    ),
                diagnosticsOptOut = diagnosticsOptOutState.value,
                normalizationJson =
                    json.encodeToString(
                        NormalizationPrefs.serializer(),
                        normalizationState.value,
                    ),
                backgroundDelivery = backgroundDeliveryState.value,
                cacheOwnerUserId = cacheOwnerState.value,
            )

        companion object {
            const val DEFAULT_BASE_URL: String = "http://localhost:8080"

            // Generous on purpose: hydration is one local row read and one
            // Keystore decrypt, normally milliseconds. This only bounds "never".
            const val HYDRATION_DEADLINE_MS: Long = 10_000
            private const val ROW_ID = 0
        }
    }
