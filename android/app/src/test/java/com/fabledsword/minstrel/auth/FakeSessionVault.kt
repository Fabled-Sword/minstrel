package com.fabledsword.minstrel.auth

/**
 * In-memory [SessionVault] for JVM tests: the Android Keystore has no JVM
 * implementation. [available] = false stands in for a device whose Keystore
 * refuses to work, so callers' fallback paths can be exercised.
 */
class FakeSessionVault(
    var stored: String? = null,
    var available: Boolean = true,
) : SessionVault {
    var writes = 0
        private set

    override fun read(): String? = if (available) stored else null

    override fun write(value: String?): Boolean {
        if (!available) return false
        writes++
        stored = value
        return true
    }
}
