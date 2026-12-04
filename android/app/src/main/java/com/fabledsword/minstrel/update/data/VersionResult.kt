package com.fabledsword.minstrel.update.data

/**
 * Result of the most recent /healthz version-compatibility check.
 * `SKIPPED` means the server didn't include `min_client_version`
 * (partial deploy or older server) and the UI should not gate.
 */
enum class VersionResult { OK, TOO_OLD, SKIPPED }
