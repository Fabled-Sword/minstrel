package com.fabledsword.minstrel.update.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Installs a downloaded APK over ourselves. [UpdateRepository] brings it
 * down; [SelfUpdateSession] streams it from there into a
 * [android.content.pm.PackageInstaller] session.
 *
 * On Android O+ the user must have granted "install unknown apps"
 * for Minstrel; [canInstall] reports it and [requestInstallPermission]
 * opens the relevant settings screen. That grant is still required with
 * the session API — silent *updates* don't imply silent *permission*.
 */
@Singleton
class ApkInstaller
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val session: SelfUpdateSession,
    ) {
        /** True when the system will accept an install intent without a permission detour. */
        fun canInstall(): Boolean =
            Build.VERSION.SDK_INT < Build.VERSION_CODES.O ||
                context.packageManager.canRequestPackageInstalls()

        /**
         * Install [apk] over ourselves, suspending until the platform decides.
         *
         * Note for callers: on a successful silent install this never returns —
         * the process is replaced. Don't treat the absence of a verdict as failure.
         */
        suspend fun install(apk: File): InstallOutcome = session.run(apk)

        /** Open the "install unknown apps" settings page for Minstrel. */
        fun requestInstallPermission() {
            val intent =
                Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${context.packageName}"),
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        }
    }
