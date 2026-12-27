package com.music.bitchord

import android.app.ActivityManager
import android.content.Context
import android.media.AudioManager
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.music.bitchord.data.AppUpdateChecker
import com.music.bitchord.data.settings.AppSettings
import com.music.bitchord.ui.theme.winter.WINTER_THEME_ID

/**
 * Keeps the home-screen icon in step with the theme: a theme with an icon of its
 * own puts it on, and leaving that theme brings the default back. An icon
 * someone picked for themselves is never touched.
 *
 * Switching icons disables the launcher entry the app was opened from, and
 * Android may close the app's task with it. So the switch waits until the app
 * has been left, and is skipped where closing the task would interrupt something;
 * the next time the app is left tries again.
 */
object ThemeIcon {
    private const val PREFS = "theme_icon"
    private const val KEY_PICKED = "picked"
    private const val KEY_AUTO = "auto"

    /** Call once, from Application.onCreate, after AppSettings.init. */
    fun install(context: Context) {
        val app = context.applicationContext
        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStop(owner: LifecycleOwner) {
                runCatching { sync(app) }
            }
        })
    }

    /** The user chose an icon in Settings: from here on it is theirs. */
    fun onPicked(context: Context) {
        prefs(context).edit().putBoolean(KEY_PICKED, true).putBoolean(KEY_AUTO, false).apply()
    }

    private fun sync(context: Context) {
        val prefs = prefs(context)
        val next = next(
            theme = AppSettings.colorTheme.value,
            current = AppIcon.current(context),
            picked = prefs.getBoolean(KEY_PICKED, false),
            auto = prefs.getBoolean(KEY_AUTO, false),
        ) ?: return
        if (wouldInterrupt(context)) return
        prefs.edit().putBoolean(KEY_AUTO, next != AppIcon.Default).commit()
        AppIcon.apply(context, next)
    }

    /** The icon to switch to, or null to leave things as they are. [auto] is whether the current one was put on here. */
    internal fun next(theme: String, current: AppIcon, picked: Boolean, auto: Boolean): AppIcon? {
        if (picked) return null
        val wanted = if (theme == WINTER_THEME_ID) AppIcon.Winter else AppIcon.Default
        // Any other icon on screen was chosen before choices were recorded.
        val ours = auto || current == AppIcon.Default
        return wanted.takeIf { ours && it != current }
    }

    private fun wouldInterrupt(context: Context): Boolean {
        // Away on the "install unknown apps" screen, and coming back.
        if (AppUpdateChecker.permissionStep.value != null) return true
        // Playback set to end when the app is closed.
        val audio = context.getSystemService(AudioManager::class.java)
        if (AppSettings.stopOnTaskRemoved.value && audio?.isMusicActive == true) return true
        // Another app's screen, such as a file picker, open on top of ours.
        val top = context.getSystemService(ActivityManager::class.java)
            ?.appTasks?.firstOrNull()?.taskInfo?.topActivity ?: return false
        return top.packageName != context.packageName
    }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
