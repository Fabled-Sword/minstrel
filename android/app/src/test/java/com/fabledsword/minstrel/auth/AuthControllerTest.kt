package com.fabledsword.minstrel.auth

import com.fabledsword.minstrel.cache.db.dao.AuthSessionDao
import com.fabledsword.minstrel.cache.db.entities.AuthSessionEntity
import com.jakewharton.retrofit2.converter.kotlinx.serialization.asConverterFactory
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import retrofit2.Retrofit
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class AuthControllerTest {
    private lateinit var server: MockWebServer
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val json = Json { ignoreUnknownKeys = true }

    @BeforeEach
    fun setup() {
        server = MockWebServer().apply { start() }
    }

    @AfterEach
    fun teardown() {
        scope.cancel()
        server.shutdown()
    }

    // At launch the controller refreshes the profile (it carries account
    // flags such as debug mode). The stored login loads from the Keystore
    // off the main thread, so the refresh has to wait for it rather than
    // read the user as signed out and skip.
    @Test
    fun `the launch profile refresh waits for the stored login`() {
        val slowVault =
            object : SessionVault {
                override fun read(): String? {
                    Thread.sleep(SLOW_VAULT_MS)
                    return "session=stored"
                }

                override fun write(value: String?): Boolean = true
            }
        val row = AuthSessionEntity(baseUrl = server.url("/").toString())
        val dao =
            mockk<AuthSessionDao> {
                every { observe() } returns flowOf(row)
                coEvery { get() } returns row
                coEvery { upsert(any()) } returns Unit
                coEvery { setSessionCookie(any()) } returns Unit
                coEvery { setBaseUrl(any()) } returns Unit
            }
        val store = AuthStore(dao, slowVault, scope)
        val retrofit =
            Retrofit
                .Builder()
                .baseUrl(server.url("/"))
                .client(OkHttpClient.Builder().build())
                .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
                .build()
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"id":"u1","username":"listener"}"""))

        AuthController(store, json, scope, retrofit)

        val request = server.takeRequest(REQUEST_WAIT_SECONDS, TimeUnit.SECONDS)
        assertNotNull(request, "the profile refresh never reached the server")
        assertEquals("/api/me", request.path)
    }

    // Signing out ends the session on the server: the logout call goes out
    // while the cookie is still set, since the cookie is what names the
    // session to drop, and the cookie is cleared once it has.
    @Test
    fun `sign out sends the logout with the session cookie, then clears it`() {
        val vault = FakeSessionVault(stored = "session=stored")
        val row = AuthSessionEntity(baseUrl = server.url("/").toString())
        val dao =
            mockk<AuthSessionDao> {
                every { observe() } returns flowOf(row)
                coEvery { get() } returns row
                coEvery { upsert(any()) } returns Unit
                coEvery { setSessionCookie(any()) } returns Unit
                coEvery { setUserJson(any()) } returns Unit
                coEvery { setBaseUrl(any()) } returns Unit
            }
        val store = AuthStore(dao, vault, scope)
        val retrofit =
            Retrofit
                .Builder()
                .baseUrl(server.url("/"))
                .client(
                    OkHttpClient
                        .Builder()
                        // Attaches the stored cookie, as AuthCookieInterceptor does.
                        .addInterceptor { chain ->
                            val cookie = store.sessionCookieForRequest()
                            chain.proceed(
                                chain
                                    .request()
                                    .newBuilder()
                                    .apply {
                                        if (!cookie.isNullOrEmpty()) header("Cookie", cookie)
                                    }.build(),
                            )
                        }.build(),
                ).addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
                .build()
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"id":"u1","username":"listener"}"""))
        server.enqueue(MockResponse().setResponseCode(204))

        val controller = AuthController(store, json, scope, retrofit)
        val launch = server.takeRequest(REQUEST_WAIT_SECONDS, TimeUnit.SECONDS)
        assertEquals("/api/me", launch?.path)

        runBlocking { controller.signOut() }

        val logout = server.takeRequest(REQUEST_WAIT_SECONDS, TimeUnit.SECONDS)
        assertNotNull(logout, "the logout never reached the server")
        assertEquals("/api/auth/logout", logout.path)
        assertEquals("session=stored", logout.getHeader("Cookie"))
        assertNull(store.sessionCookie.value, "the cookie outlived the sign-out")
    }

    private companion object {
        const val SLOW_VAULT_MS = 300L
        const val REQUEST_WAIT_SECONDS = 5L
    }
}
