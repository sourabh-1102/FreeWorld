package com.music.bitchord.data.update

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.music.bitchord.MainActivity
import com.music.bitchord.R
import com.music.bitchord.data.AppUpdateChecker

/**
 * The heads-up notice that a newer Silverfy is out. Posted once per version —
 * by the background check or by the launch check, whichever finds it first —
 * so a version that is ignored is not nagged about again; a newer one is.
 * Tapping it, or its Update action, opens the app on the update sheet.
 */
object UpdateNotifications {

    private const val CHANNEL_ID = "app_updates"
    private const val NOTIFICATION_ID = 0x5EF1
    private const val PREFS = "update_notifications"
    private const val KEY_LAST_NOTIFIED = "last_notified_version"

    /** The extra on MainActivity's intent that asks for the update sheet. */
    const val EXTRA_OPEN_UPDATE = "com.music.bitchord.OPEN_UPDATE"

    /** Posts the notice unless this version was already announced; true when it was posted now. */
    fun notifyOnce(context: Context, info: AppUpdateChecker.UpdateInfo): Boolean {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.getString(KEY_LAST_NOTIFIED, null) == info.version) return false
        if (!post(context, info)) return false
        prefs.edit().putString(KEY_LAST_NOTIFIED, info.version).apply()
        return true
    }

    private fun post(context: Context, info: AppUpdateChecker.UpdateInfo): Boolean {
        val manager = NotificationManagerCompat.from(context)
        if (!manager.areNotificationsEnabled()) return false
        ensureChannel(context)
        val open = PendingIntent.getActivity(
            context,
            NOTIFICATION_ID,
            Intent(context, MainActivity::class.java)
                .putExtra(EXTRA_OPEN_UPDATE, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_logo)
            .setContentTitle(context.getString(R.string.update_notification_title, info.version))
            .setContentText(context.getString(R.string.update_notification_text))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_RECOMMENDATION)
            .setAutoCancel(true)
            .setContentIntent(open)
            .addAction(0, context.getString(R.string.update_now), open)
            .build()
        return runCatching { manager.notify(NOTIFICATION_ID, notification) }.isSuccess
    }

    fun dismiss(context: Context) {
        NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID)
    }

    private fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        // High importance is what makes it pop up over whatever is open.
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, context.getString(R.string.update_channel_name), NotificationManager.IMPORTANCE_HIGH).apply {
                description = context.getString(R.string.update_channel_description)
            },
        )
    }
}
