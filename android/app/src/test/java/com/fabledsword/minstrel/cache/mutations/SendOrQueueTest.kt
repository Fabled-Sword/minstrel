package com.fabledsword.minstrel.cache.mutations

import kotlinx.coroutines.test.runTest
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.jupiter.api.Test
import retrofit2.HttpException
import retrofit2.Response
import java.io.IOException
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/**
 * The one rule for an offline-first write: queue what a later replay could
 * get through (no answer, 5xx, 408, 429), and never queue what the server
 * refused, since the replayer would only drop it.
 */
class SendOrQueueTest {
    private var queued = 0

    private fun httpError(status: Int) = HttpException(Response.error<Unit>(status, "".toResponseBody()))

    private suspend fun attempt(failure: Throwable?, onRefused: ((HttpException) -> WriteOutcome)? = null) =
        if (onRefused == null) {
            sendOrQueue(send = { failure?.let { throw it } }, queue = { queued++ })
        } else {
            sendOrQueue(send = { failure?.let { throw it } }, queue = { queued++ }, onRefused = onRefused)
        }

    @Test
    fun `a write the server takes is synced and not queued`() = runTest {
        assertEquals(WriteOutcome.Synced, attempt(null))
        assertEquals(0, queued)
    }

    @Test
    fun `no answer, a server error, a timeout and too-many-requests are queued`() = runTest {
        for (failure in listOf(IOException("offline"), httpError(503), httpError(408), httpError(429))) {
            assertEquals(WriteOutcome.Queued, attempt(failure), "for $failure")
        }
        assertEquals(4, queued)
    }

    @Test
    fun `a refusal is not queued, and is thrown by default so the caller can say why`() = runTest {
        assertFailsWith<HttpException> { attempt(httpError(403)) }
        assertEquals(WriteOutcome.Refused, attempt(httpError(404)) { WriteOutcome.Refused })
        assertEquals(0, queued)
    }

    @Test
    fun `the replayer and the live write agree on what is worth retrying`() {
        val statuses = listOf(400, 403, 404, 408, 409, 429, 500, 503)
        assertEquals(listOf(408, 429, 500, 503), statuses.filter(::isRetryableStatus))
    }
}
