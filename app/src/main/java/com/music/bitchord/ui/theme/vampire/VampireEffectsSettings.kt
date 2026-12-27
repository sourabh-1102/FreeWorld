package com.music.bitchord.ui.theme.vampire

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Which of the Vampire theme's effects are on: the switches under the theme list. */
data class VampireEffectsState(
    /** Drops forming on the red edge along the top and falling. */
    val rain: Boolean = true,
    /** Bats crossing the screen now and then. */
    val bats: Boolean = true,
    /** The moon that bleeds and bares its fangs, on the pages and behind the lyrics. */
    val moon: Boolean = true,
    /** A splash of blood wherever the screen is touched. */
    val splash: Boolean = true,
)

/** Keeps [VampireEffectsState] on the phone. Call [init] once, from the Application. */
object VampireEffectsSettings {
    private const val PREFS = "vampire_effects"
    private var prefs: SharedPreferences? = null
    private val _state = MutableStateFlow(VampireEffectsState())
    val state: StateFlow<VampireEffectsState> = _state.asStateFlow()

    fun init(context: Context) {
        val p = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs = p
        _state.value = VampireEffectsState(
            rain = p.getBoolean("rain", true),
            bats = p.getBoolean("bats", true),
            moon = p.getBoolean("moon", true),
            splash = p.getBoolean("splash", true),
        )
    }

    fun update(change: (VampireEffectsState) -> VampireEffectsState) {
        val next = change(_state.value)
        _state.value = next
        prefs?.edit()
            ?.putBoolean("rain", next.rain)
            ?.putBoolean("bats", next.bats)
            ?.putBoolean("moon", next.moon)
            ?.putBoolean("splash", next.splash)
            ?.apply()
    }
}
