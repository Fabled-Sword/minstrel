package com.fabledsword.minstrel.update.data

/**
 * Terminal verdict from the platform on a self-update install.
 *
 * A [PackageInstaller][android.content.pm.PackageInstaller] session
 * reports back, unlike an `ACTION_VIEW` handoff, so "declined" and
 * "failed" do not look identical.
 */
sealed interface InstallOutcome {
    /**
     * The platform completed the install.
     *
     * Rarely observed on a self-update: our process is replaced the moment the
     * new APK lands, so the coroutine awaiting this usually dies before it
     * resumes. Modelled anyway — silently relying on being killed would make
     * the success path invisible to anyone reading this.
     */
    data object Installed : InstallOutcome

    /** The user declined the platform's confirm dialog. Not an error. */
    data object Cancelled : InstallOutcome

    /** The platform refused. [reason] is its own message, where it gave one. */
    data class Failed(
        val reason: String?,
    ) : InstallOutcome
}

/**
 * Where an install has got to, for the card that shows it (in Settings and
 * in the sheet Home's update news opens).
 *
 * DOWNLOADING and INSTALLING are deliberately distinct: the install awaits
 * the platform's verdict and can sit on a confirm dialog indefinitely, so
 * one combined state would leave the UI claiming "Downloading…" through it.
 * A failure is not a stage: it returns to IDLE with the reason beside it,
 * and the offer stays so the listener can try again.
 */
enum class InstallStage { IDLE, DOWNLOADING, INSTALLING }

/**
 * User-facing copy for an outcome; null when there is nothing worth saying.
 * Lives beside the outcome rather than in the UI package, the same reasoning
 * that puts [ErrorCopy][com.fabledsword.minstrel.api.ErrorCopy] outside the
 * UI layer.
 */
fun InstallOutcome.message(): String? =
    when (this) {
        InstallOutcome.Installed -> null
        InstallOutcome.Cancelled -> "Update cancelled."
        is InstallOutcome.Failed ->
            reason?.let { "Couldn't install update: $it" }
                ?: "Couldn't install update."
    }
