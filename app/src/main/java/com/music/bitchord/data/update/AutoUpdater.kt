package com.music.bitchord.data.update

import android.app.ActivityManager
import android.content.Context
import android.net.ConnectivityManager
import android.os.Build
import com.music.bitchord.data.AppUpdateChecker
import com.music.bitchord.data.settings.AppSettings

/**
 * Installs an update by itself while nobody is using the app. It only does so
 * where Android lets it go in without a question: Android 12 or later, and a
 * Silverfy that has already installed itself once ([SelfInstaller]). Everywhere
 * else the notification and the update sheet do the asking, as before.
 *
 * Installing ends the running app, so it waits for the app to be out of sight
 * with nothing playing or downloading, and for Wi-Fi.
 */
object AutoUpdater {

    /** True when the update was handed to the installer; false when the person should be told instead. */
    suspend fun tryInstall(context: Context, info: AppUpdateChecker.UpdateInfo): Boolean {
        if (!AppSettings.autoUpdate.value || info.apkUrl == null || !canInstallSilently(context)) return false
        if (busy() || onMeteredNetwork(context)) return false
        AppUpdateChecker.downloadApk(context)
        val ready = AppUpdateChecker.download.value as? AppUpdateChecker.DownloadState.Ready ?: return false
        // Opened meanwhile: the sheet offers the finished download.
        if (busy()) return false
        return SelfInstaller.install(context, ready.file, unattended = true)
    }

    private fun canInstallSilently(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return false
        if (!context.packageManager.canRequestPackageInstalls()) return false
        val installer = runCatching {
            context.packageManager.getInstallSourceInfo(context.packageName).installingPackageName
        }.getOrNull()
        return installer == context.packageName
    }

    /** On screen, or running as a foreground service, which is how both playback and downloads run. */
    private fun busy(): Boolean {
        val state = ActivityManager.RunningAppProcessInfo()
        ActivityManager.getMyMemoryState(state)
        return state.importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_PERCEPTIBLE
    }

    private fun onMeteredNetwork(context: Context): Boolean =
        context.getSystemService(ConnectivityManager::class.java)?.isActiveNetworkMetered ?: true
}
