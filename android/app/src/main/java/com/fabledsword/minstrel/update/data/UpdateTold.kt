package com.fabledsword.minstrel.update.data

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The build Home last told the listener of, and when: on disk, so an app
 * Android reopened does not say the same news again.
 */
@Singleton
class UpdateTold
    @Inject
    constructor(
        @ApplicationContext context: Context,
    ) {
        private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

        fun build(): String = prefs.getString(BUILD, "").orEmpty()

        fun at(): Long = prefs.getLong(AT, 0L)

        fun told(
            build: String,
            at: Long,
        ) {
            prefs
                .edit()
                .putString(BUILD, build)
                .putLong(AT, at)
                .apply()
        }

        private companion object {
            const val PREFS_NAME = "update_told"
            const val BUILD = "build"
            const val AT = "at"
        }
    }

/**
 * The key a build is told under: its code, or its name from a server that
 * sends no code.
 */
internal fun buildKey(
    code: Long?,
    version: String,
): String = code?.toString() ?: version

/**
 * Whether a build on offer is said again: a build not yet told of is news at
 * once; the same one again a day later, until it is installed. A clock that
 * went backwards says it rather than hiding an update for a day.
 */
internal fun dueToSay(
    build: String,
    toldBuild: String,
    toldAt: Long,
    now: Long,
): Boolean {
    val since = now - toldAt
    return build != toldBuild || since < 0 || since >= SAY_AGAIN_AFTER_MS
}

/** What Home's snackbar says of an offer; its button opens the sheet. */
internal fun toldWords(
    version: String,
    ready: Boolean,
): String =
    if (ready) {
        "Version $version of the app is downloaded and ready."
    } else {
        "Version $version of the app is on your server."
    }

/** The snackbar's button: Install when there is nothing left to download. */
internal fun toldAction(ready: Boolean): String = if (ready) "Install" else "Update"

internal const val SAY_AGAIN_AFTER_MS = 24L * 60 * 60 * 1000
