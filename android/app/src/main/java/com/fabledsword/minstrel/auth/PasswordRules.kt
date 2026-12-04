package com.fabledsword.minstrel.auth

import com.fabledsword.minstrel.api.ErrorCopy

/**
 * The rules every new-password field shares (Settings › Password, an admin
 * resetting someone's password), worded as the web app words them
 * (web/src/lib/auth/password.ts). The server enforces the same minimum and
 * answers password_too_short; checking here only saves the round trip.
 */
object PasswordRules {
    const val MIN_LENGTH = 8

    /** The hint under a new-password field. */
    const val HINT = "At least $MIN_LENGTH characters."

    /** Said when a new password is shorter than [MIN_LENGTH]: the server's own wording for it. */
    val TOO_SHORT: String get() = ErrorCopy.messageFor("password_too_short")

    /** Said when a password and its confirmation differ. */
    const val DIFFER = "Passwords do not match."

    fun isLongEnough(password: String): Boolean = password.length >= MIN_LENGTH
}
