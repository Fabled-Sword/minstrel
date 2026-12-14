package com.fabledsword.minstrel.auth

import com.fabledsword.minstrel.api.CleartextToPublicHostException
import com.fabledsword.minstrel.api.MinstrelServerRequest
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.net.UnknownHostException
import java.security.GeneralSecurityException
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.net.ssl.SSLPeerUnverifiedException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Finds the Minstrel server behind an address the user typed.
 *
 * With no scheme typed it tries `https://` first. It falls back to `http://`
 * only when https could not connect at all (refused, timed out, or no TLS on
 * that port). A certificate that fails to verify stops the probe instead:
 * falling back then would let anyone on the network path force a quiet
 * downgrade. A scheme the user typed is used as typed, and still probed, so a
 * wrong address fails here rather than at sign-in.
 *
 * Plain http still passes through [com.fabledsword.minstrel.api.CleartextGuardInterceptor]
 * on [client], so the fallback can only succeed on a home-network address.
 */
class ServerProbe internal constructor(
    client: OkHttpClient,
    callTimeoutMillis: Long,
) {
    // Each attempt is short: a probe that stalls holds the sign-in screen.
    @Inject
    constructor(client: OkHttpClient) : this(client, CALL_TIMEOUT_MILLIS)

    private val client: OkHttpClient =
        client
            .newBuilder()
            .connectTimeout(callTimeoutMillis, TimeUnit.MILLISECONDS)
            .callTimeout(callTimeoutMillis, TimeUnit.MILLISECONDS)
            .build()

    sealed interface Result {
        /** Minstrel answered at [baseUrl], which includes its scheme. */
        data class Found(
            val baseUrl: String,
        ) : Result

        data class Failed(
            val message: String,
        ) : Result
    }

    suspend fun find(input: String): Result {
        val address = input.trim().trimEnd('/')
        val lower = address.lowercase()
        return when {
            address.isEmpty() -> Result.Failed("Enter your server's address.")
            lower.startsWith("https://") || lower.startsWith("http://") -> probeTyped(address)
            "://" in address -> Result.Failed("Only https:// and http:// addresses are supported.")
            else -> probeBare(address)
        }
    }

    private suspend fun probeTyped(baseUrl: String): Result =
        when (val outcome = attempt(baseUrl)) {
            Outcome.Minstrel -> Result.Found(baseUrl)
            is Outcome.Stop -> Result.Failed(outcome.message)
            is Outcome.Unreachable ->
                if (outcome.publicCleartext) {
                    Result.Failed(
                        "Plain http:// is only allowed to a server on your home network. " +
                            "Use https:// for this address.",
                    )
                } else {
                    Result.Failed("Couldn't reach $baseUrl.")
                }
        }

    private suspend fun probeBare(address: String): Result {
        val https = "https://$address"
        return when (val secure = attempt(https)) {
            Outcome.Minstrel -> Result.Found(https)
            is Outcome.Stop -> Result.Failed(secure.message)
            is Outcome.Unreachable -> {
                val http = "http://$address"
                when (val plain = attempt(http)) {
                    Outcome.Minstrel -> Result.Found(http)
                    is Outcome.Stop -> Result.Failed(plain.message)
                    // A public host over plain http: say only that https
                    // failed, so the message never points the user at http.
                    is Outcome.Unreachable -> Result.Failed("Couldn't reach $https.")
                }
            }
        }
    }

    private sealed interface Outcome {
        data object Minstrel : Outcome

        /** Nothing answered: the next scheme may be tried. */
        data class Unreachable(
            val publicCleartext: Boolean = false,
        ) : Outcome

        /** Something answered, or TLS failed to verify: stop here. */
        data class Stop(
            val message: String,
        ) : Outcome
    }

    private suspend fun attempt(baseUrl: String): Outcome {
        val url =
            "$baseUrl$SETUP_STATUS_PATH".toHttpUrlOrNull()
                ?: return Outcome.Stop("That doesn't look like a server address.")
        val request =
            Request
                .Builder()
                .url(url)
                // Lets CleartextGuardInterceptor treat the probe as a Minstrel
                // server request, as it treats sign-in.
                .tag(MinstrelServerRequest::class.java, MinstrelServerRequest)
                .build()
        return try {
            client.newCall(request).await().use { response ->
                if (isMinstrel(response)) {
                    Outcome.Minstrel
                } else {
                    Outcome.Stop("A server answered at $baseUrl, but it isn't Minstrel.")
                }
            }
        } catch (
            @Suppress("SwallowedException") e: CleartextToPublicHostException,
        ) {
            Outcome.Unreachable(publicCleartext = true)
        } catch (
            @Suppress("SwallowedException") e: UnknownHostException,
        ) {
            Outcome.Stop("Couldn't find a server named ${url.host}.")
        } catch (e: IOException) {
            if (isCertificateFailure(e)) {
                Outcome.Stop(
                    "$baseUrl answered, but its certificate couldn't be verified, " +
                        "so the app won't connect to it.",
                )
            } else {
                Outcome.Unreachable()
            }
        }
    }

    // GET /api/auth/setup-status answers {"setup_required": bool} with no
    // sign-in, and only Minstrel answers it that way.
    private fun isMinstrel(response: Response): Boolean {
        val body = if (response.isSuccessful) response.body?.string() else null
        val json = body?.let { runCatching { Json.parseToJsonElement(it) }.getOrNull() } as? JsonObject
        return (json?.get("setup_required") as? JsonPrimitive)?.booleanOrNull != null
    }

    // An unverifiable certificate surfaces as SSLPeerUnverifiedException
    // (hostname) or as an SSLHandshakeException caused by a
    // CertificateException or CertPathValidatorException (trust). A port
    // with no TLS fails the handshake too, but with no such cause.
    //
    // OkHttp tries a host's addresses in parallel (fast fallback). When
    // all of them fail it throws one failure and attaches the rest as
    // suppressed, so the certificate error can sit behind a refused
    // connection to the host's other address. Both causes and suppressed
    // exceptions are searched.
    private fun isCertificateFailure(e: IOException): Boolean {
        val seen = mutableSetOf<Throwable>()
        val pending = ArrayDeque<Throwable>().apply { add(e) }
        var found = false
        while (!found && pending.isNotEmpty() && seen.size < MAX_EXCEPTIONS_SEARCHED) {
            val t = pending.removeFirst()
            if (seen.add(t)) {
                found = t is SSLPeerUnverifiedException || t is GeneralSecurityException
                t.cause?.let { pending.addLast(it) }
                pending.addAll(t.suppressed)
            }
        }
        return found
    }

    private suspend fun Call.await(): Response =
        suspendCancellableCoroutine { continuation ->
            continuation.invokeOnCancellation { cancel() }
            enqueue(
                object : Callback {
                    override fun onResponse(
                        call: Call,
                        response: Response,
                    ) {
                        if (continuation.isActive) continuation.resume(response) else response.close()
                    }

                    override fun onFailure(
                        call: Call,
                        e: IOException,
                    ) {
                        if (continuation.isActive) continuation.resumeWithException(e)
                    }
                },
            )
        }

    private companion object {
        const val SETUP_STATUS_PATH = "/api/auth/setup-status"
        const val CALL_TIMEOUT_MILLIS = 8_000L
        const val MAX_EXCEPTIONS_SEARCHED = 16
    }
}
