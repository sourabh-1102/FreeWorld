package com.music.bitchord.ui.theme.winter

import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/*
 * The Winter theme's aurora (docs/SILVERFY_THEMES.md), the phone's copy of the
 * web player's web/app/src/lib/winter/aurora.ts: curtains of light that fold
 * and ripple as real ones do. Each is a wandering lower edge, sharp below and
 * fading upwards, lit by rays that run along it, brighter where it folds.
 * Colour follows height: pink at the hem, green, then blue and violet.
 *
 * It is worked out on a small grid that is stretched over the sky, which
 * softens it as distance does. Touches no Android class, so it can run on any
 * thread; one instance must only be painted by one at a time.
 */
class AuroraEngine {
    private class Curtain(val y: Float, val h: Float, val gain: Float, val speed: Float, val seed: Float)

    private val curtains = listOf(
        Curtain(0.80f, 0.52f, 1.0f, 1.0f, 3.1f),
        Curtain(0.60f, 0.44f, 0.72f, -0.8f, 17.7f),
        Curtain(0.93f, 0.34f, 0.5f, 1.35f, 41.3f),
    )
    private val sum = FloatArray(COLS * ROWS * 3)

    /** Paints the sky [t] seconds in, as plain ARGB, into [out] (COLS x ROWS). */
    fun paint(t: Float, out: IntArray) {
        sum.fill(0f)
        for (c in curtains) {
            val s = c.speed
            val k = c.seed
            for (i in 0 until COLS) {
                val u = i / (COLS - 1f)
                // The hem: a slow swing, a travelling wave, and small quick ripples on it.
                val sway = 0.5f * sin(u * 2.6f + t * 0.13f * s + k) + 0.3f * sin(u * 6.4f - t * 0.31f * s + k * 2)
                val ripple = 0.13f * sin(u * 15 + t * 0.9f * s + 2.4f * sin(u * 4 + t * 0.21f)) + 0.05f * sin(u * 37 - t * 1.7f * s)
                val hem = c.y + 0.23f * (sway + ripple)
                // Folds: bands that slide along the curtain and bunch together.
                val warp = u + 0.055f * sin(u * 9 + t * 0.42f * s + k) + 0.02f * sin(u * 23 - t * 0.8f * s)
                val fold = 0.35f + 0.95f * (0.5f + 0.5f * sin(warp * 21 + t * 0.55f * s + k)).pow(2.2f)
                val ray = 0.45f + 0.55f * noise(warp * 58 + t * 0.7f * s + k) + 0.3f * (noise(warp * 131 - t * 1.3f * s + k) - 0.5f)
                // Stretches of it brighten and die away.
                val life = 0.3f + 0.8f * smooth(0.24f, 0.72f, noise(u * 2.3f - t * 0.06f * s + k) * 0.65f + noise(t * 0.09f + k * 3) * 0.35f)
                val light = c.gain * fold * ray * life
                if (light < 0.01f) continue
                val tall = c.h * (0.55f + 0.75f * noise(warp * 11 + t * 0.35f * s + k * 5))
                for (j in 0 until ROWS) {
                    val d = (hem - j / (ROWS - 1f)) / tall
                    if (d < -0.14f || d > 2f) continue
                    val v = light * if (d < 0) exp(-(d * 17) * (d * 17)) else exp(-d * 2.5f) * (1 - smooth(1.2f, 2f, d))
                    val pink = if (d < 0.1f) (1 - smooth(-0.04f, 0.1f, d)) * min(1f, light * 0.9f) else 0f
                    val high = smooth(0.18f, 1f, d)
                    val o = (j * COLS + i) * 3
                    sum[o] += v * (0.16f + 0.62f * pink + 0.40f * high)
                    sum[o + 1] += v * (1f - 0.45f * pink - 0.62f * high)
                    sum[o + 2] += v * (0.55f + 0.12f * pink + 0.42f * high)
                }
            }
        }
        for (j in 0 until ROWS) {
            // Nothing may end in a line at the top or bottom of the grid.
            val v = j / (ROWS - 1f)
            val edge = smooth(0f, 0.12f, v) * (1 - smooth(0.93f, 1f, v))
            for (i in 0 until COLS) {
                val q = j * COLS + i
                val r = sum[q * 3]
                val g = sum[q * 3 + 1]
                val b = sum[q * 3 + 2]
                val m = max(max(r, g), max(b, 1e-4f))
                val a = ((1 - exp(-1.25f * m)) * edge * 235).roundToInt().coerceIn(0, 255)
                out[q] = (a shl 24) or (channel(r / m) shl 16) or (channel(g / m) shl 8) or channel(b / m)
            }
        }
    }

    private fun channel(v: Float) = (v * 255).roundToInt().coerceIn(0, 255)

    companion object {
        const val COLS = 224
        const val ROWS = 88

        private fun hash(n: Float): Float {
            val s = sin(n.toDouble() * 127.1) * 43758.5453
            return (s - floor(s)).toFloat()
        }

        /** Smooth noise along a line, 0 to 1. */
        private fun noise(x: Float): Float {
            val i = floor(x)
            val f = x - i
            val u = f * f * (3 - 2 * f)
            val a = hash(i)
            return a + (hash(i + 1) - a) * u
        }

        private fun smooth(a: Float, b: Float, x: Float): Float {
            val t = ((x - a) / (b - a)).coerceIn(0f, 1f)
            return t * t * (3 - 2 * t)
        }
    }
}
