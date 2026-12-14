package com.fabledsword.minstrel.api

import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.net.InetAddress
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Plain http:// to the Minstrel server only on a private address. */
class CleartextGuardTest {
    private lateinit var server: MockWebServer

    @BeforeEach
    fun setup() {
        server = MockWebServer().apply { start() }
    }

    @AfterEach
    fun teardown() {
        server.shutdown()
    }

    private fun ip(s: String) = InetAddress.getByName(s)

    @Test
    fun `home network and overlay addresses may use plain http`() {
        for (a in listOf(
            "127.0.0.1",
            "10.1.2.3",
            "172.16.0.9",
            "172.31.255.1",
            "192.168.1.20",
            "169.254.3.4",
            "100.64.0.1",
            "100.127.255.254",
            "::1",
            "fd12:3456::1",
            "fe80::1",
        )) {
            assertTrue(CleartextPolicy.allows(ip(a)), "$a should be allowed")
        }
    }

    @Test
    fun `public addresses may not`() {
        for (a in listOf(
            "8.8.8.8",
            "172.32.0.1",
            "100.128.0.1",
            "100.63.255.255",
            "203.0.113.5",
            "2001:db8::1",
            "2606:4700::1111",
        )) {
            assertFalse(CleartextPolicy.allows(ip(a)), "$a should be refused")
        }
    }

    private fun client(allows: Boolean) =
        OkHttpClient
            .Builder()
            .addNetworkInterceptor(CleartextGuardInterceptor { allows })
            .build()

    private fun serverRequest() =
        Request
            .Builder()
            .url(server.url("/api/auth/login"))
            .tag(MinstrelServerRequest::class.java, MinstrelServerRequest)
            .build()

    @Test
    fun `a refused server request sends nothing`() {
        server.enqueue(MockResponse().setResponseCode(200))
        assertThrows<CleartextToPublicHostException> {
            client(allows = false).newCall(serverRequest()).execute()
        }
        assertEquals(0, server.requestCount, "the request reached the server")
    }

    @Test
    fun `an allowed server request goes through`() {
        server.enqueue(MockResponse().setResponseCode(200))
        client(allows = true).newCall(serverRequest()).execute().use { assertEquals(200, it.code) }
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `requests not bound for the Minstrel server are left alone`() {
        server.enqueue(MockResponse().setResponseCode(200))
        client(allows = false)
            .newCall(Request.Builder().url(server.url("/art.jpg")).build())
            .execute()
            .use { assertEquals(200, it.code) }
    }

    @Test
    fun `the refusal has its own message`() {
        val msg = ErrorCopy.fromThrowable(CleartextToPublicHostException("music.example.com"))
        assertTrue(msg.contains("https://"), msg)
    }
}
