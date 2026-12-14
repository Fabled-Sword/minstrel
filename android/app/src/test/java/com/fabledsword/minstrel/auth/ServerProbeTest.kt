package com.fabledsword.minstrel.auth

import com.fabledsword.minstrel.api.CleartextGuardInterceptor
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * The sign-in screen's address probe: https first, http only when https could
 * not connect, and never past a certificate that fails to verify.
 */
class ServerProbeTest {
    private val servers = mutableListOf<MockWebServer>()

    /** The scheme of every request the probe made, in order. */
    private val schemes = mutableListOf<String>()

    private val ca = HeldCertificate.Builder().certificateAuthority(0).build()
    private val strangerCa = HeldCertificate.Builder().certificateAuthority(0).build()
    private val serverCertificate =
        HeldCertificate
            .Builder()
            .signedBy(ca)
            .addSubjectAlternativeName("localhost")
            .build()

    @AfterEach
    fun teardown() {
        servers.forEach { it.shutdown() }
    }

    private fun server(
        tls: Boolean,
        body: String = SETUP_STATUS,
    ): String {
        val server = MockWebServer()
        server.dispatcher =
            object : Dispatcher() {
                override fun dispatch(request: RecordedRequest) = MockResponse().setBody(body)
            }
        if (tls) {
            val certificates = HandshakeCertificates.Builder().heldCertificate(serverCertificate).build()
            server.useHttps(certificates.sslSocketFactory(), false)
        }
        server.start()
        servers += server
        return "localhost:${server.port}"
    }

    private fun probe(
        trusts: HeldCertificate = ca,
        cleartextAllowed: Boolean = true,
    ): ServerProbe {
        val certificates =
            HandshakeCertificates
                .Builder()
                .addTrustedCertificate(trusts.certificate)
                .build()
        val client =
            OkHttpClient
                .Builder()
                .sslSocketFactory(certificates.sslSocketFactory(), certificates.trustManager)
                .addInterceptor { chain ->
                    schemes += chain.request().url.scheme
                    chain.proceed(chain.request())
                }.addNetworkInterceptor(CleartextGuardInterceptor { cleartextAllowed })
                .build()
        // https aimed at a plain-http port can stall until the call times
        // out; a short timeout keeps those cases quick.
        return ServerProbe(client, callTimeoutMillis = 2_000)
    }

    private fun failure(result: ServerProbe.Result): String = assertIs<ServerProbe.Result.Failed>(result).message

    @Test
    fun `an address without a scheme is saved as https when Minstrel answers there`() {
        val address = server(tls = true)
        val result = runBlocking { probe().find(address) }
        assertEquals(ServerProbe.Result.Found("https://$address"), result)
        assertEquals(listOf("https"), schemes)
    }

    @Test
    fun `when https cannot connect, http is tried and saved`() {
        val address = server(tls = false)
        val result = runBlocking { probe().find("$address/") }
        assertEquals(ServerProbe.Result.Found("http://$address"), result)
        assertEquals(listOf("https", "http"), schemes)
    }

    @Test
    fun `a certificate that fails to verify stops the probe before http is tried`() {
        val address = server(tls = true)
        val message = failure(runBlocking { probe(trusts = strangerCa).find(address) })
        assertTrue("certificate" in message, message)
        assertEquals(listOf("https"), schemes, "fell back to http past a bad certificate")
    }

    @Test
    fun `plain http typed for a public address is refused by the cleartext guard`() {
        val address = server(tls = false)
        val message = failure(runBlocking { probe(cleartextAllowed = false).find("http://$address") })
        assertTrue("home network" in message, message)
    }

    @Test
    fun `a public address with no https says https failed and never suggests http`() {
        val address = server(tls = false)
        val message = failure(runBlocking { probe(cleartextAllowed = false).find(address) })
        assertEquals("Couldn't reach https://$address.", message)
        assertFalse("http://" in message, message)
    }

    @Test
    fun `a server that answers but is not Minstrel is an error, not a fallback`() {
        val address = server(tls = true, body = "<html>It works!</html>")
        val message = failure(runBlocking { probe().find(address) })
        assertTrue("isn't Minstrel" in message, message)
        assertEquals(listOf("https"), schemes)
    }

    @Test
    fun `a typed scheme is used as typed`() {
        val address = server(tls = false)
        val result = runBlocking { probe().find("http://$address") }
        assertEquals(ServerProbe.Result.Found("http://$address"), result)
        assertEquals(listOf("http"), schemes)
    }

    private companion object {
        const val SETUP_STATUS = """{"setup_required":false}"""
    }
}
