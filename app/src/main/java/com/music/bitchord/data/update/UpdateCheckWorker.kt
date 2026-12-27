package com.music.bitchord.data.update

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.music.bitchord.data.AppUpdateChecker
import java.util.concurrent.TimeUnit

/**
 * Looks for a new release every few hours while the app is closed, so a new
 * version installs itself ([AutoUpdater]) or, where it can't, reaches people as a
 * notification instead of waiting for them to open the app. The launch check in MainViewModel still runs on every start.
 */
class UpdateCheckWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val info = AppUpdateChecker.check() ?: return Result.success()
        if (!AutoUpdater.tryInstall(applicationContext, info)) UpdateNotifications.notifyOnce(applicationContext, info)
        return Result.success()
    }

    companion object {
        private const val WORK_NAME = "silverfy_update_check"

        /** Idempotent: keeps the existing schedule if one is already queued. */
        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<UpdateCheckWorker>(6, TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            runCatching {
                WorkManager.getInstance(context)
                    .enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
            }
        }
    }
}
