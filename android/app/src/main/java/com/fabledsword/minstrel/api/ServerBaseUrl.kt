package com.fabledsword.minstrel.api

/**
 * Value-class wrapper around the server base URL string. Used for
 * dependency-injection type safety so a raw String isn't ambiguous in
 * the graph.
 */
@JvmInline
value class ServerBaseUrl(
    val value: String,
)
