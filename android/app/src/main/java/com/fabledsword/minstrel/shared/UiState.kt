package com.fabledsword.minstrel.shared

import com.fabledsword.minstrel.api.ErrorCopy
import kotlinx.coroutines.CancellationException

/**
 * Shared cache-first UI state for a screen / tab that resolves to a
 * single payload. Mirrors the shape every screen had reinvented:
 *  - [Loading]  cold start, before either the cache or the refresh
 *               has emitted anything
 *  - [Empty]    the cache + refresh both succeeded with no data
 *  - [Success]  the cache (or refresh) has a payload — render it
 *  - [Error]    no cached data + the refresh failed; UI surfaces
 *               [message] from `ErrorCopy.fromThrowable`
 *
 * Each screen / tab parameterizes [T] with whatever it actually
 * renders (`HomeSections`, `List<PlaylistRef>`, etc.), so a single
 * generic replaces the per-screen sealed interface declarations.
 */
sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>

    data object Empty : UiState<Nothing>

    data class Success<T>(
        val data: T,
    ) : UiState<T>

    data class Error(
        val message: String,
    ) : UiState<Nothing>
}

/** This list as a state: [UiState.Empty] when it has nothing in it, else [UiState.Success]. */
fun <T> List<T>.toListState(): UiState<List<T>> = if (isEmpty()) UiState.Empty else UiState.Success(this)

/**
 * Runs [load] and gives its answer as a state, for a screen that loads
 * straight from the server (the admin screens). A failure becomes
 * [UiState.Error] in ErrorCopy's words; cancellation passes through.
 */
suspend fun <T> loadUiState(load: suspend () -> UiState<T>): UiState<T> =
    try {
        load()
    } catch (e: CancellationException) {
        throw e
    } catch (
        @Suppress("TooGenericExceptionCaught") e: Throwable,
    ) {
        UiState.Error(ErrorCopy.fromThrowable(e))
    }
