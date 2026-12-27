package com.music.bitchord.ui.player

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import com.music.bitchord.ui.haptics.Haptic
import com.music.bitchord.ui.haptics.rememberHaptics
import com.music.bitchord.ui.icons.SilverfyIcons
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

private val Blood = Color(0xFFD11A3F)
private val DriedBlood = Color(0xFF8E0F24)

/** How long a like's burst plays, in seconds: the web player's 3.4. */
private const val BURST_S = 3.4f
private const val HEART_G = 700f

/** One drop of a like's burst, in dp from the heart's centre. */
private class BurstDrop(
    val vx: Float, val vy: Float, val r: Float,
    /** Where it lands, below the heart: it sticks there and fades. */
    val stopY: Float,
)

/** A drip running down from under the heart. */
private class HeartDrip(val x: Float, val y: Float, val r: Float, val speed: Float, val max: Float, val delay: Float)

private class Burst(val drops: List<BurstDrop>, val drips: List<HeartDrip>)

private fun newBurst(): Burst {
    val rnd = Random.Default
    val n = 5 + rnd.nextInt(12)
    val drops = List(n) {
        val a = (-PI / 2 + (rnd.nextFloat() - 0.5f) * PI * 1.7).toFloat()
        val sp = 70f + rnd.nextFloat() * 170f
        BurstDrop(cos(a) * sp, sin(a) * sp, 1f + rnd.nextFloat() * 2.4f, 16f + rnd.nextFloat() * 6f)
    }
    val count = if (rnd.nextFloat() < 0.3f) 1 else if (rnd.nextFloat() < 0.7f) 2 else 3
    val drips = List(count) {
        HeartDrip(
            x = (rnd.nextFloat() - 0.5f) * 12f, y = 4f + rnd.nextFloat() * 3f, r = 1.1f + rnd.nextFloat() * 0.9f,
            speed = 6f + rnd.nextFloat() * 16f, max = 8f + rnd.nextFloat() * 14f, delay = 0.15f + rnd.nextFloat() * 0.4f,
        )
    }
    return Burst(drops, drips)
}

/**
 * The Vampire theme's like button, the web player's heart: a like squashes
 * the heart and springs it back, throws a ring and a burst of blood that falls
 * and sticks below it, runs a drip or two down, and fills the heart with blood
 * from the bottom up. Unliking empties it again. Same size and disc as the
 * [CircleGlyph] it stands in for.
 */
@Composable
internal fun BloodHeartGlyph(
    liked: Boolean,
    contentDescription: String,
    onClick: () -> Unit,
) {
    val haptics = rememberHaptics()
    val scope = rememberCoroutineScope()
    // Seconds since the last like, or -1 when no burst is playing.
    val clock = remember { Animatable(-1f) }
    var burst by remember { mutableStateOf<Burst?>(null) }
    val fill by animateFloatAsState(
        targetValue = if (liked) 1f else 0f,
        animationSpec = tween(if (liked) 450 else 250),
        label = "heartFill",
    )
    val discAlpha by animateFloatAsState(targetValue = if (liked) 0.34f else 0.18f, label = "heartDisc")
    val tint = LocalPlayerTint.current

    Box(
        modifier = Modifier
            .size(34.dp)
            // The burst flies well past the disc: drawn here, unclipped.
            .drawWithContent {
                drawContent()
                val t = clock.value
                val b = burst
                if (t < 0f || b == null) return@drawWithContent
                val c = Offset(size.width / 2, size.height / 2)
                val d = density
                // The ring.
                val ringK = min(1f, t / 0.4f)
                if (ringK < 1f) {
                    drawCircle(
                        color = Blood.copy(alpha = 0.9f * (1 - ringK)),
                        radius = 5f * d * (1 + ringK * 3.4f),
                        center = c,
                        style = Stroke(width = 2.5f * d * (1 - ringK)),
                    )
                }
                // The drips under the heart.
                for (q in b.drips) {
                    if (t <= q.delay) continue
                    val tt = t - q.delay
                    val len = min(q.max, q.speed * tt * (1 - min(0.6f, tt * 0.3f)))
                    val a = if (t > 1.6f) (1 - (t - 1.6f) * 0.6f).coerceIn(0f, 1f) else 1f
                    if (a <= 0f) continue
                    val top = Offset(c.x + q.x * d, c.y + q.y * d)
                    drawLine(Blood.copy(alpha = a), top, top + Offset(0f, len * d), strokeWidth = q.r * 2 * d, cap = StrokeCap.Round)
                    drawCircle(Blood.copy(alpha = a), radius = q.r * 1.3f * d, center = top + Offset(0f, len * d))
                }
                // The burst: flung up and out, falling, sticking where it lands.
                for (q in b.drops) {
                    // When it reaches its stopping line: -2 + vy t + g t^2 / 2 = stopY.
                    val disc = q.vy * q.vy + 2 * HEART_G * (q.stopY + 2)
                    val tStop = (-q.vy + sqrt(disc)) / HEART_G
                    if (t < tStop) {
                        val x = q.vx * t
                        val y = -2f + q.vy * t + 0.5f * HEART_G * t * t
                        val vy = q.vy + HEART_G * t
                        val st = 1 + min(1.3f, hypot(q.vx, vy) / 260)
                        val at = c + Offset(x * d, y * d)
                        rotate(Math.toDegrees(atan2(vy, q.vx).toDouble()).toFloat() - 90f, pivot = at) {
                            drawOval(
                                Blood,
                                topLeft = at - Offset(q.r * d, q.r * st * d),
                                size = Size(q.r * 2 * d, q.r * 2 * st * d),
                            )
                        }
                    } else {
                        val a = (1 - (t - tStop) * 0.55f).coerceIn(0f, 1f)
                        if (a <= 0f) continue
                        val x = q.vx * tStop
                        val r = q.r * 1.25f * d
                        val at = c + Offset(x * d, q.stopY * d)
                        drawOval(DriedBlood.copy(alpha = a), topLeft = at - Offset(r, r * 0.55f), size = Size(r * 2, r * 1.1f))
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(tint.copy(alpha = discAlpha))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                ) {
                    haptics.play(if (liked) Haptic.ToggleOff else Haptic.ToggleOn)
                    if (!liked) {
                        burst = newBurst()
                        scope.launch {
                            clock.snapTo(0f)
                            clock.animateTo(BURST_S, tween((BURST_S * 1000).toInt(), easing = LinearEasing))
                            clock.snapTo(-1f)
                            burst = null
                        }
                    }
                    onClick()
                },
        )
        // The heart: squashed and sprung back on a like, filled with blood from the bottom up.
        val heartMod = Modifier
            .size(19.dp)
            .graphicsLayer {
                val t = clock.value
                val s = when {
                    t < 0f -> 1f
                    t < 0.08f -> 1 - t * 3.5f
                    else -> {
                        val k = min(1f, t / 0.45f)
                        0.72f + 0.28f * (1 + sin(k * PI.toFloat() * 1.5f) * (1 - k) * 1.6f)
                    }
                }
                scaleX = s; scaleY = s
            }
        Box(heartMod, contentAlignment = Alignment.Center) {
            Icon(
                imageVector = SilverfyIcons.Heart,
                contentDescription = contentDescription,
                tint = if (liked) Blood else tint,
                modifier = Modifier.size(19.dp),
            )
            Icon(
                imageVector = SilverfyIcons.HeartFilled,
                contentDescription = null,
                tint = Blood,
                modifier = Modifier
                    .size(19.dp)
                    .drawWithContent {
                        if (fill <= 0f) return@drawWithContent
                        val top = size.height * (1 - fill)
                        clipRect(top = top) { this@drawWithContent.drawContent() }
                    },
            )
        }
    }
}
