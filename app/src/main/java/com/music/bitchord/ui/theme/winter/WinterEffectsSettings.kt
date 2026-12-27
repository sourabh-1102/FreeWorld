package com.music.bitchord.ui.theme.winter

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Which of the Winter theme's effects are on: the switches under the theme list. */
data class WinterEffectsState(
    /** Falling, settling snow, the icicles and the frost. */
    val snow: Boolean = true,
    /** Whether the aurora moves; off, it stays up as a still picture. */
    val aurora: Boolean = true,
)

/** Keeps [WinterEffectsState] on the phone. Call [init] once, from the Application. */
object WinterEffectsSettings {
    private const val PREFS = "winter_effects"
    private var prefs: SharedPreferences? = null
    private val _state = MutableStateFlow(WinterEffectsState())
    val state: StateFlow<WinterEffectsState> = _state.asStateFlow()

    fun init(context: Context) {
        val p = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs = p
        _state.value = WinterEffectsState(snow = p.getBoolean("snow", true), aurora = p.getBoolean("aurora", true))
    }

    fun update(change: (WinterEffectsState) -> WinterEffectsState) {
        val next = change(_state.value)
        _state.value = next
        prefs?.edit()?.putBoolean("snow", next.snow)?.putBoolean("aurora", next.aurora)?.apply()
    }
}
