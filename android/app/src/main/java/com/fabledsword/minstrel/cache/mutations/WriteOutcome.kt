package com.fabledsword.minstrel.cache.mutations

import kotlinx.coroutines.CancellationException
import retrofit2.HttpException

/** Whether a write reached the server, waits in the offline queue, or was refused. */
enum class WriteOutcome { Synced, Queued, Refused }

private const val HTTP_CLIENT_ERR_MIN = 400
private const val HTTP_CLIENT_ERR_MAX = 499
private const val HTTP_TIMEOUT = 408
private const val HTTP_TOO_MANY = 429

/**
 * Whether a server's HTTP error is worth trying again later: a 5xx (the
 * server's trouble), 408 (timed out) or 429 (too many requests). Any other
 * 4xx is the server saying no, and asking again gets the same answer.
 * The replayer and [sendOrQueue] both decide by this.
 */
fun isRetryableStatus(code: Int): Boolean =
    code !in HTTP_CLIENT_ERR_MIN..HTTP_CLIENT_ERR_MAX || code == HTTP_TIMEOUT || code == HTTP_TOO_MANY

/**
 * Sends a write now, or queues it for the replayer when the server can't
 * take it yet. The one rule every offline-first repository write follows:
 *
 * - The server took it: [WriteOutcome.Synced].
 * - No answer (offline, a dropped connection), or an error worth retrying
 *   ([isRetryableStatus]): [queue] runs and the result is Queued.
 * - The server refused it (any other 4xx): nothing is queued, since a
 *   replay would be refused too. [onRefused] decides what the caller sees;
 *   by default the refusal is thrown, so the caller can say why.
 *
 * Cancellation passes through.
 */
suspend fun sendOrQueue(
    send: suspend () -> Unit,
    queue: suspend () -> Unit,
    onRefused: (HttpException) -> WriteOutcome = { throw it },
): WriteOutcome =
    try {
        send()
        WriteOutcome.Synced
    } catch (e: CancellationException) {
        throw e
    } catch (e: HttpException) {
        if (isRetryableStatus(e.code())) {
            queue()
            WriteOutcome.Queued
        } else {
            onRefused(e)
        }
    } catch (
        @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Throwable,
    ) {
        queue()
        WriteOutcome.Queued
    }
