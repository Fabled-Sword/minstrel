package com.fabledsword.minstrel.api

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import retrofit2.HttpException
import java.io.IOException

/**
 * Maps server error codes (and common transport failures) to
 * friendly, sentence-case copy.
 *
 * Server errors are `{"error":{"code":"...","message":"..."}}`.
 * [fromThrowable] pulls the code out of a Retrofit [HttpException]'s
 * error body and maps it; network failures (no connection / DNS /
 * refused) map to `connection_refused`; anything unrecognised falls
 * back to `unknown`.
 *
 * Replaces the `e.message ?: "unknown error"` pattern scattered
 * across ViewModels with copy a user can actually act on.
 */
object ErrorCopy {
    private val json = Json { ignoreUnknownKeys = true }

    @Serializable
    private data class Envelope(
        val error: Body? = null,
    )

    @Serializable
    private data class Body(
        val code: String = "",
        val message: String = "",
    )

    /** Friendly copy for a known error [code], or the `unknown` fallback. */
    fun messageFor(code: String): String = TABLE[code] ?: TABLE.getValue("unknown")

    /**
     * Friendly copy for any caught throwable. Parses Retrofit
     * HttpException bodies for the server code; treats IOExceptions
     * as connection failures.
     */
    fun fromThrowable(t: Throwable): String =
        when (t) {
            is HttpException -> fromHttp(t)
            is CleartextToPublicHostException -> messageFor("cleartext_public")
            is IOException -> messageFor("connection_refused")
            else -> TABLE.getValue("unknown")
        }

    /**
     * Codes whose server message carries specifics an admin needs in order
     * to act (which directory, which uid) that fixed copy cannot say. For
     * these the message follows the copy. Kept to a named set on purpose:
     * most server messages are internal detail. The set is the web app's
     * error-detail-codes.json.
     */
    private val DETAIL_CODES: Set<String> by lazy {
        json.decodeFromString<List<String>>(sharedResource("error-detail-codes.json")).toSet()
    }

    private fun fromHttp(e: HttpException): String {
        val body = bodyFromHttp(e)
        val copy = messageFor(body.code.ifEmpty { "unknown" })
        return if (body.code in DETAIL_CODES && body.message.isNotBlank()) {
            "$copy ${body.message}"
        } else {
            copy
        }
    }

    private fun bodyFromHttp(e: HttpException): Body {
        val raw =
            runCatching { e.response()?.errorBody()?.string() }.getOrNull()
                ?: return Body()
        return runCatching { json.decodeFromString<Envelope>(raw).error }
            .getOrNull() ?: Body()
    }

    /**
     * The copy for each error code: the web app's error-copy.json, copied
     * into the app's resources at build time (app/build.gradle.kts,
     * copySharedCopy), so both clients word every error the same way.
     */
    private val TABLE: Map<String, String> by lazy {
        json.decodeFromString<Map<String, String>>(sharedResource("error-copy.json"))
    }

    private fun sharedResource(name: String): String =
        checkNotNull(ErrorCopy::class.java.getResourceAsStream("/$name")) {
            "$name is missing from the app's resources (copySharedCopy in app/build.gradle.kts)"
        }.use { it.reader().readText() }
}
