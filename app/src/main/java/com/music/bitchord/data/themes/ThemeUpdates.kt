package com.music.bitchord.data.themes

import android.content.Context
import com.music.bitchord.BuildConfig
import com.music.bitchord.data.settings.AppSettings

/**
 * Puts a new theme on when the app update that brought it is first opened. Each
 * theme is applied this way once only, so going back to another one sticks; the
 * account menu has the way back. A fresh install keeps the default look.
 */
object ThemeUpdates {
    private const val PREFS = "theme_updates"
    private const val KEY_VERSION = "last_version"
    private const val KEY_APPLIED = "last_applied"

    /** Call once per launch, after AppSettings.init. */
    suspend fun onLaunch(context: Context) {
        val refreshed = ThemePacks.syncOnLaunch()
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val updated = isUpdate(prefs.getInt(KEY_VERSION, 0), BuildConfig.VERSION_CODE, installedBefore(context))
        if (updated) {
            // Without the current list there is no telling what is new: left for the next launch.
            if (!refreshed) return
            val newest = ThemePacks.catalog.value.lastOrNull()?.id ?: return
            if (newest != prefs.getString(KEY_APPLIED, null)) {
                if (newest !in ThemePacks.installed.value && !ThemePacks.install(newest)) return
                AppSettings.setColorTheme(newest)
                prefs.edit().putString(KEY_APPLIED, newest).apply()
            }
        }
        prefs.edit().putInt(KEY_VERSION, BuildConfig.VERSION_CODE).apply()
    }

    /** [last] is the version that last ran this, 0 for none: then only an install that replaced an older one counts. */
    internal fun isUpdate(last: Int, current: Int, installedBefore: Boolean): Boolean =
        if (last == 0) installedBefore else last < current

    private fun installedBefore(context: Context): Boolean = runCatching {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        info.lastUpdateTime > info.firstInstallTime
    }.getOrDefault(false)
}
