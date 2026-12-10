package com.music.bitchord.ui.theme.vampire

import android.provider.Settings
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBars
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.max

/*
 * The Vampire theme's moon (docs/SILVERFY_THEMES.md), the phone's copy of the
 * web player's moon cycle (the end of web/app/src/styles/global.css): a warm
 * moon, a drop of blood falls onto it, it bleeds red from the top down, a white
 * flash shows a fanged mouth, and it all fades back, every 12 seconds.
 */

private const val CYCLE_MS = 12_000

private val Gold = Color(0xFFF2C46D)
private val Crater = Color(0xFFB8862F)

private fun path(d: String): Path = PathParser().parsePathString(d).toPath()

private class MoonPaths {
    val mouth = path("M14 44Q50 24 86 44Q50 84 14 44Z")
    val gum = path("M14 44Q50 24 86 44Q50 34 14 44Z")
    val upper = path("M30 40L35 66L40 38ZM60 38L65 66L70 40ZM40 38L43.5 48L47 37ZM47 37L50 46.5L53 37ZM53 37L56.5 48L60 38Z")
    val lower = path("M38 62L41 57L44 63ZM56 63L59 57L62 62ZM44 63L47 58L50 64ZM50 64L53 58L56 63Z")
    val drips = path("M35 66c0 4-2 6-2 9a2 2 0 0 0 4 0c0-3-2-5-2-9zM65 66c0 3-1.6 5-1.6 7.5a1.6 1.6 0 0 0 3.2 0c0-2.5-1.6-4.5-1.6-7.5z")
    val drop = path("M6 0C6 0 0 8 0 10.5A6 6 0 0 0 12 10.5C12 8 6 0 6 0z")

    /** The splash the one drop makes: the same droplets every cycle, so it reads as one event. */
    val splash: List<Splat> = kotlin.random.Random(7).let { rnd ->
        List(16) {
            // Mostly up and out, a few low and fast along the surface.
            val a = (-PI / 2 + (rnd.nextFloat() - 0.5f) * 2.5f).toFloat()
            val sp = 70f + rnd.nextFloat().let { it * it } * 230f
            Splat(cos(a) * sp, sin(a) * sp, 0.9f + rnd.nextFloat() * 2.2f)
        }
    }
}

/** One droplet of the moon's splash: its start velocity in dp/s and radius in dp. */
private class Splat(val vx: Float, val vy: Float, val r: Float)

/** When the drop lands, as a share of the cycle. */
private const val IMPACT = 0.205f
private const val MOON_G = 1500f

private fun ease(t: Float) = t * t * (3 - 2 * t)

/** A CSS-style keyframe track: [keys] are (time, value) pairs in order, eased between. */
private fun keyed(p: Float, vararg keys: Float): Float {
    var i = 0
    while (i + 2 < keys.size && p > keys[i + 2]) i += 2
    if (p <= keys[0]) return keys[1]
    if (i + 2 >= keys.size) return keys[keys.size - 1]
    val t0 = keys[i]; val v0 = keys[i + 1]; val t1 = keys[i + 2]; val v1 = keys[i + 3]
    if (t1 <= t0) return v1
    return v0 + (v1 - v0) * ease(((p - t0) / (t1 - t0)).coerceIn(0f, 1f))
}

/**
 * The moon in the top corner and the page-wide flash, both drawn under the
 * pages (put it first in the root box). Still under reduced motion.
 */
@Composable
fun VampireMoon(
    modifier: Modifier = Modifier,
    /** Where the moon's top sits, as a share of the height; null for the top corner under the status bar. */
    topFraction: Float? = null,
) {
    // Its own piece, shown or not, rather than an early return partway through:
    // turned off and on again, the moon starts afresh instead of staying gone.
    val effects by VampireEffectsSettings.state.collectAsState()
    if (effects.moon) MoonLayer(modifier, topFraction)
}

@Composable
private fun MoonLayer(modifier: Modifier, topFraction: Float?) {
    val context = LocalContext.current
    val reduce = remember {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
    val cycle: State<Float> = if (reduce) {
        remember { mutableFloatStateOf(0f) }
    } else {
        rememberInfiniteTransition(label = "vampireMoon").animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(CYCLE_MS, easing = LinearEasing), RepeatMode.Restart),
            label = "vampireMoonCycle",
        )
    }
    val paths = remember { MoonPaths() }
    val statusTop = WindowInsets.statusBars.getTop(LocalDensity.current).toFloat()
    Spacer(
        modifier
            .fillMaxSize()
            .graphicsLayer()
            .drawBehind {
                val p = cycle.value
                drawPageFlash(p)
                val s = (size.width * 0.13f).coerceIn(110f * density, 190f * density)
                val top = topFraction?.let { size.height * it }
                    ?: (statusTop + (size.width * 0.08f).coerceIn(64f * density, 110f * density))
                val left = size.width * 0.96f - s
                translate(left, top) { drawMoon(p, s, paths) }
            },
    )
}

private fun DrawScope.drawPageFlash(p: Float) {
    val a = keyed(p, 0f, 0f, 0.59f, 0f, 0.60f, 0.18f, 0.63f, 0f, 0.645f, 0.1f, 0.67f, 0f)
    if (a <= 0.001f) return
    val c = Offset(size.width * 0.8f, size.height * 0.2f)
    val far = hypot(max(c.x, size.width - c.x), max(c.y, size.height - c.y))
    drawRect(
        Brush.radialGradient(0f to Color.White, 0.6f to Color.Transparent, center = c, radius = far),
        alpha = a,
    )
}

private fun DrawScope.drawMoon(p: Float, s: Float, paths: MoonPaths) {
    val center = Offset(s / 2, s / 2)
    val r = s / 2

    // The glow: warm, turning to blood red while the moon bleeds.
    val red = keyed(p, 0f, 0f, 0.18f, 0f, 0.45f, 1f, 0.88f, 1f, 1f, 0f)
    val glowColor = lerp(Gold.copy(alpha = 0.35f), Color(0xFFD11A3F).copy(alpha = 0.6f), red)
    val reach = r + (60f + 80f * red) * density
    drawCircle(
        Brush.radialGradient(
            0f to glowColor, (r / reach) to glowColor, 1f to Color.Transparent,
            center = center, radius = reach,
        ),
        radius = reach, center = center,
    )

    val disc = Path().apply { addOval(androidx.compose.ui.geometry.Rect(0f, 0f, s, s)) }
    clipPath(disc) {
        val hi = Offset(s * 0.38f, s * 0.36f)
        val far = hypot(s - hi.x, s - hi.y)
        drawRect(Brush.radialGradient(0f to Color(0xFFFFF3D6), 0.58f to Gold, 1f to Crater, center = hi, radius = far))
        scale(s / 100f, pivot = Offset.Zero) {
            drawCircle(Crater.copy(alpha = 0.25f), 9f, Offset(30f, 62f))
            drawCircle(Crater.copy(alpha = 0.25f), 6f, Offset(66f, 30f))
            drawCircle(Crater.copy(alpha = 0.25f), 4f, Offset(70f, 70f))
        }
        // The blood, spreading down from where the drop landed.
        val bleed = keyed(p, 0f, 0f, 0.21f, 0f, 0.5f, 1.15f, 1f, 1.15f)
        val bloodA = keyed(p, 0f, 1f, 0.88f, 1f, 0.97f, 0f, 1f, 0f)
        if (bleed > 0f && bloodA > 0f) {
            val bc = Offset(s * 0.5f, s * 0.03f)
            drawCircle(
                Brush.radialGradient(
                    0f to Color(0xFFE8405F), 0.55f to Color(0xFFB3122E), 1f to Color(0xFF5E0A18),
                    center = hi, radius = far,
                ),
                radius = bleed * s, center = bc, alpha = bloodA,
            )
        }
        // The fangs, behind the flash.
        val teethA = keyed(p, 0f, 0f, 0.59f, 0f, 0.61f, 1f, 0.80f, 1f, 0.88f, 0f, 1f, 0f)
        if (teethA > 0f) {
            val k = keyed(p, 0f, 1.25f, 0.59f, 1.25f, 0.61f, 1f, 0.80f, 1f, 0.88f, 0.96f, 1f, 0.96f)
            scale(k, pivot = center) {
                scale(s / 100f, pivot = Offset.Zero) {
                    drawPath(paths.mouth, Color(0xFF1E0306), alpha = teethA)
                    drawPath(paths.gum, Color(0xFF6E0A16), alpha = teethA)
                    drawPath(paths.upper, Color(0xFFFFF4EE), alpha = teethA)
                    drawPath(paths.lower, Color(0xFFE9DCCB), alpha = teethA)
                    drawPath(paths.drips, Color(0xFFD11A3F), alpha = teethA)
                }
            }
        }
        val white = keyed(p, 0f, 0f, 0.58f, 0f, 0.595f, 0.95f, 0.61f, 0f, 0.625f, 0.75f, 0.64f, 0f, 1f, 0f)
        if (white > 0f) drawRect(Color(0xFFFFF8EE), alpha = white)
    }

    drawSplash(p, s, paths)

    // The drop that starts it, falling onto the top of the moon.
    val dropA = keyed(p, 0f, 0f, 0.12f, 0f, 0.14f, 1f, 0.205f, 1f, 0.215f, 0f)
    if (dropA > 0f) {
        val dy = keyed(p, 0f, -60f, 0.12f, -60f, 0.205f, -6f) * density
        val sx = keyed(p, 0f, 0.3f, 0.12f, 0.3f, 0.14f, 1f, 0.205f, 0.8f)
        val sy = keyed(p, 0f, 0.3f, 0.12f, 0.3f, 0.14f, 1f, 0.205f, 1.4f)
        val w = 12f * density
        val h = 16f * density
        translate(s / 2 - w / 2, dy) {
            scale(sx, sy, pivot = Offset(w / 2, h / 2)) {
                scale(density, pivot = Offset.Zero) { drawPath(paths.drop, Color(0xFFD11A3F), alpha = dropA) }
            }
        }
    }
}

/**
 * The drop's splash, from the moment it lands: a crown flung up off the top of
 * the moon, droplets arcing out and falling. Those that come down on the moon
 * stick there and bleed with it; the rest fall away past its edge.
 */
private fun DrawScope.drawSplash(p: Float, s: Float, paths: MoonPaths) {
    if (p < IMPACT) return
    val tau = (p - IMPACT) * CYCLE_MS / 1000f
    val stay = keyed(p, 0f, 1f, 0.88f, 1f, 0.97f, 0f, 1f, 0f)
    if (stay <= 0f) return
    val r = s / 2
    val cx = s / 2
    val cy = 2f * density
    val blood = Color(0xFFD11A3F)
    val dark = Color(0xFF8E0F26)

    // The crown: a ring of blood thrown up and out where the drop hit.
    if (tau < 0.22f) {
        val k = tau / 0.22f
        val w = (6f + 26f * k) * density
        val h = (3f + 9f * k) * density
        drawArc(
            color = blood, startAngle = 180f, sweepAngle = 180f, useCenter = false,
            topLeft = Offset(cx - w, cy - h), size = androidx.compose.ui.geometry.Size(w * 2, h * 2),
            alpha = 0.9f * (1 - k), style = Stroke(width = (2.2f - 1.4f * k) * density, cap = StrokeCap.Round),
        )
    }
    // A bead where it struck, spreading a little into the bleed.
    drawCircle(blood, radius = (2.5f + min(1f, tau * 3) * 3.5f) * density, center = Offset(cx, cy + 2f * density), alpha = stay)

    val step = 1f / 90f
    for (d in paths.splash) {
        // Walk it forward to now, to see whether (and where) it has landed back on the moon.
        var x = cx; var y = cy
        var t = 0f
        var landed = false
        var px = x; var py = y
        while (t < tau) {
            val nt = min(tau, t + step)
            px = x; py = y
            x = cx + d.vx * density * nt
            y = cy + d.vy * density * nt + 0.5f * MOON_G * density * nt * nt
            val vyNow = d.vy + MOON_G * nt
            if (vyNow > 0 && nt > 0.05f && hypot(x - r, y - r) < r - 1f) { landed = true; break }
            t = nt
        }
        val rr = d.r * density
        if (landed) {
            // Stuck to the moon: a spot with a short tail where it slid on landing.
            drawCircle(dark, radius = rr * 1.1f, center = Offset(x, y), alpha = stay)
            drawCircle(blood, radius = rr * 0.8f, center = Offset(x, y - rr * 0.2f), alpha = stay)
            drawLine(blood, Offset(x, y), Offset(x, y + rr * 2.6f), strokeWidth = rr * 0.9f, cap = StrokeCap.Round, alpha = stay * 0.8f)
        } else {
            // Still flying, or fallen away: it fades out over a second and a half.
            val a = (1f - tau / 1.5f).coerceIn(0f, 1f)
            if (a <= 0f || y > s * 2.5f) continue
            drawLine(blood, Offset(px, py), Offset(x, y), strokeWidth = rr * 1.4f, cap = StrokeCap.Round, alpha = a)
            drawCircle(blood, radius = rr, center = Offset(x, y), alpha = a)
        }
    }
}
