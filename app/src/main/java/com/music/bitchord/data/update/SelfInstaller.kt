package com.music.bitchord.data.update

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import com.music.bitchord.data.AppUpdateChecker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Installs a downloaded update through a [PackageInstaller] session.
 *
 * The point of a session over the plain installer screen: an app that installed
 * itself becomes its own "installer of record", and from Android 12 an installer
 * may update an app it owns without asking the user again
 * ([PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED]). So the first
 * in-app update still shows the system's confirmation, and later ones go
 * straight in. Where the system does want a confirmation it says so through
 * [UpdateInstallReceiver], which shows it.
 */
object SelfInstaller {

    /**
     * True when the session was committed; false when it could not be started, so the caller falls back.
     * [unattended] is for an install nobody asked for: anything short of success becomes the update
     * notification rather than a screen.
     */
    suspend fun install(context: Context, apk: File, unattended: Boolean = false): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val installer = context.packageManager.packageInstaller
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                setAppPackageName(context.packageName)
                setSize(apk.length())
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) setInstallReason(PackageManager.INSTALL_REASON_USER)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
                }
            }
            val sessionId = installer.createSession(params)
            try {
                installer.openSession(sessionId).use { session ->
                    session.openWrite("silverfy.apk", 0, apk.length()).use { out ->
                        apk.inputStream().use { it.copyTo(out, 64 * 1024) }
                        session.fsync(out)
                    }
                    val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                        (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0)
                    val status = PendingIntent.getBroadcast(
                        context,
                        sessionId,
                        Intent(context, UpdateInstallReceiver::class.java)
                            .setPackage(context.packageName)
                            .putExtra(UpdateInstallReceiver.EXTRA_APK, apk.absolutePath)
                            .putExtra(UpdateInstallReceiver.EXTRA_UNATTENDED, unattended),
                        flags,
                    )
                    session.commit(status.intentSender)
                }
            } catch (error: Throwable) {
                runCatching { installer.abandonSession(sessionId) }
                throw error
            }
            true
        }.getOrDefault(false)
    }
}

/**
 * Hears back from the installer session [SelfInstaller] committed: shows the
 * system confirmation when one is needed, and on any failure falls back to the
 * plain installer screen so an update is never stranded.
 */
class UpdateInstallReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        if (intent.getBooleanExtra(EXTRA_UNATTENDED, false)) {
            if (status != PackageInstaller.STATUS_SUCCESS) {
                AppUpdateChecker.available.value?.let { UpdateNotifications.notifyOnce(context, it) }
            }
            return
        }
        AppUpdateChecker.closePermission(context)
        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                } else {
                    intent.getParcelableExtra(Intent.EXTRA_INTENT)
                }
                confirm?.let { runCatching { context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
            }
            PackageInstaller.STATUS_SUCCESS -> Unit // The new build replaces this process.
            PackageInstaller.STATUS_FAILURE_ABORTED -> AppUpdateChecker.resetDownload()
            else -> {
                val apk = intent.getStringExtra(EXTRA_APK)?.let(::File)?.takeIf { it.exists() }
                if (apk != null) runCatching { AppUpdateChecker.legacyInstall(context, apk) }
            }
        }
    }

    companion object {
        const val EXTRA_APK = "com.music.bitchord.update.APK"
        const val EXTRA_UNATTENDED = "com.music.bitchord.update.UNATTENDED"
    }
}
