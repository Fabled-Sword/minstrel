package com.fabledsword.minstrel.models

/**
 * The server-bundled APK, as reported by `GET /api/client/version`.
 *
 * Three values that are deliberately kept apart:
 *
 *  - [version] is a LABEL for people — "YYYY.MM.DD.HHMM", derived from the
 *    build's commit, so two channels carrying the same code read the same.
 *    Display this; never decide on it when [code] is present.
 *  - [code] is the ORDERING KEY, and is the same value Android itself
 *    installs by. It answers "may this be installed over that?", which the
 *    name cannot. Null when the server predates the field.
 *  - [channel] is a SIBLING FIELD, never a suffix inside the name. Reported
 *    verbatim rather than validated, so an unexpected value is shown rather
 *    than dropped.
 *
 * [apkUrl] is server-relative (e.g. `/api/client/apk`). [sha256] is the
 * served file's digest, in hex; empty from a server that predates it, and
 * then a download is judged whole by its size alone.
 */
data class UpdateInfo(
    val version: String,
    val code: Long?,
    val channel: String?,
    val apkUrl: String,
    val sizeBytes: Long,
    val sha256: String,
)
