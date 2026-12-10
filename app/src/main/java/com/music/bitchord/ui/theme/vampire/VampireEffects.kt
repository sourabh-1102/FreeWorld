package com.music.bitchord.ui.theme.vampire

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.RectF
import android.media.AudioManager
import android.provider.Settings
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import com.music.bitchord.ui.theme.BloodCatchers
import com.music.bitchord.ui.theme.LocalSilverfyPalette

/** The theme id the blood belongs to. */
const val VAMPIRE_THEME_ID = "vampire"

/** True while the Vampire theme is the one picked. */
@Composable
fun vampireThemeActive(): Boolean = LocalSilverfyPalette.current?.id == VAMPIRE_THEME_ID

/**
 * One blood simulation for the whole app, drawn by up to two overlays: the
 * window's own, and the player sheet's (a dialog window of its own, which the
 * window's overlay can't draw over).
 */
@Stable
class BloodField internal constructor(
    context: Context,
    private val progress: () -> Float,
    private val playing: () -> Boolean,
    /** True while the player covers the page, so blood skips the page's catchers beneath it. */
    private val covered: () -> Boolean,
) {
    private val appContext = context.applicationContext
    private val audio = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    internal val engine = BloodEngine(loadBatSprites(appContext))

    /** Bumped every frame; reading it in draw is what redraws the overlays. */
    internal var frame by mutableIntStateOf(0)
        private set

    internal var density = 1f
    /** The main overlay's place on screen, in px: what "the screen" means to the simulation. */
    internal var screenRight = 0f
    internal var screenBottom = 0f

    private var lastNanos = 0L
    private var lastVolume = 0L
    private var volume = 70f
    private var lastReduceCheck = 0L
    private val boxes = ArrayList<CatcherBox>()

    internal fun isCovered() = covered()

    internal fun tick(nanos: Long) {
        val dt = if (lastNanos == 0L) 0f else (nanos - lastNanos) / 1e9f
        lastNanos = nanos
        if (nanos - lastReduceCheck > 2_000_000_000L) {
            lastReduceCheck = nanos
            engine.reduce = Settings.Global.getFloat(
                appContext.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f,
            ) == 0f
        }
        if (nanos - lastVolume > 500_000_000L) {
            lastVolume = nanos
            volume = audio?.let { am ->
                val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                am.getStreamVolume(AudioManager.STREAM_MUSIC) * 100f / max
            } ?: 70f
            val fx = VampireEffectsSettings.state.value
            engine.rain = fx.rain
            engine.batsOn = fx.bats
        }
        // Every frame, so blood stays on a card as it scrolls or swipes
        // rather than catching up with it a moment later.
        measure()
        engine.step(dt)
        val level = engine.textLevel
        if (kotlin.math.abs(level - BloodCatchers.textLevel.floatValue) > 0.004f || (level == 0f && BloodCatchers.textLevel.floatValue != 0f)) {
            BloodCatchers.textLevel.floatValue = level
        }
        frame++
    }

    private fun measure() {
        if (screenRight <= 0f || screenBottom <= 0f) return
        val d = density
        // Everything under a raised surface is hidden: the page under a fully
        // open player, or under a menu that marks itself with bloodCover.
        var hideBelow = if (covered()) 1 else 0
        BloodCatchers.forEach { node ->
            if (node.cover && node.coordinates?.isAttached == true) hideBelow = maxOf(hideBelow, node.layer)
        }
        boxes.clear()
        var track: RectF? = null
        var trackLayer = -1
        val screenW = screenRight / d
        val screenH = screenBottom / d
        BloodCatchers.forEach { node ->
            if (node.cover) return@forEach
            val coords = node.coordinates ?: return@forEach
            if (!coords.isAttached) return@forEach
            if (node.layer < hideBelow) return@forEach
            // Clipped away (scrolled under a bar, a page off to the side): not there to land on.
            val visible = coords.boundsInWindow()
            if (visible.width < 4f || visible.height < 4f) return@forEach
            // Both corners, so a scale in a graphics layer (the paused player's
            // shrunken artwork) is where the blood lands, not the laid-out size.
            val a = coords.localToScreen(Offset.Zero)
            val b = coords.localToScreen(Offset(coords.size.width.toFloat(), coords.size.height.toFloat()))
            val x = minOf(a.x, b.x) / d
            val y = minOf(a.y, b.y) / d
            val w = kotlin.math.abs(b.x - a.x) / d
            val h = kotlin.math.abs(b.y - a.y) / d
            if (w < 4f || h < 4f || y + h < 0f || y > screenH || x + w < 0f || x > screenW) return@forEach
            if (node.track) {
                // The topmost surface's line (the open player's), and on it the
                // lowest one: the line along the bottom edge, under the floor.
                val cur = track
                if (node.layer > trackLayer || (node.layer == trackLayer && cur != null && y + h > cur.bottom)) {
                    trackLayer = node.layer; track = RectF(x, y, x + w, y + h)
                }
            } else {
                // The shown part is in its window's coordinates; the player sheet
                // is a window of its own, so move it by that window's place on screen.
                val win = coords.localToWindow(Offset.Zero)
                val ox = a.x - win.x
                val oy = a.y - win.y
                val vis = RectF(
                    (visible.left + ox) / d, (visible.top + oy) / d,
                    (visible.right + ox) / d, (visible.bottom + oy) / d,
                )
                boxes += CatcherBox(node, x, y, w, h, node.cornerRadius.value, node.round, node.text, vis)
            }
        }
        engine.measure(screenW, screenH, boxes, track, progress(), volume, playing())
    }

    /**
     * Takes the catchers' positions again, as late as it can: in the draw, after
     * this frame's layout has moved them. Measured only at the start of the
     * frame, the blood would be drawn where a scrolling card was a frame ago.
     */
    internal fun syncLayout() = measure()

    internal fun tap(screenPx: Offset) {
        if (!VampireEffectsSettings.state.value.splash) return
        engine.splashAt(screenPx.x / density, screenPx.y / density)
    }
}

/**
 * The bats' sprite strips (16 frames side by side each). They come with the
 * downloaded Vampire theme pack (theme-packs/vampire), not inside the APK; the
 * theme can only be in use once its pack is on the phone, so they are there.
 */
@Suppress("UNUSED_PARAMETER")
fun loadBatSprites(context: Context): List<Bitmap> {
    val opts = BitmapFactory.Options().apply { inScaled = false }
    return listOf("bat_a.png", "bat_b.png").mapNotNull { name ->
        val file = com.music.bitchord.data.themes.ThemePacks.assetFile(VAMPIRE_THEME_ID, name) ?: return@mapNotNull null
        runCatching { BitmapFactory.decodeFile(file.absolutePath, opts) }.getOrNull()
    }
}

/**
 * The app's blood, fed by the real player: [progress] is 0 to 100 through the
 * song, [playing] whether it is playing. The volume is the phone's own media
 * volume. Remember it only while the Vampire theme is picked.
 */
@Composable
fun rememberBloodField(
    progress: () -> Float,
    playing: () -> Boolean,
    covered: () -> Boolean,
): BloodField {
    val context = LocalContext.current
    val p by rememberUpdatedState(progress)
    val pl by rememberUpdatedState(playing)
    val cv by rememberUpdatedState(covered)
    return remember(context) { BloodField(context, { p() }, { pl() }, { cv() }) }
}

/**
 * A full-size, untouchable layer that draws [field]. The [primary] one (the
 * window's own) also runs the clock and says where the screen is; a secondary
 * one (the player sheet's) just draws the same blood in its own window.
 */
@Composable
fun BloodOverlay(field: BloodField, primary: Boolean, modifier: Modifier = Modifier) {
    val density = LocalDensity.current.density
    val origin = remember { FloatArray(2) }
    if (primary) {
        LaunchedEffect(field) {
            while (true) withFrameNanos { field.tick(it) }
        }
    }
    Spacer(
        modifier
            .fillMaxSize()
            // Its own layer, so a frame of blood redraws only the blood.
            .graphicsLayer()
            .onGloballyPositioned { coords ->
                val pos = coords.positionOnScreen()
                origin[0] = pos.x; origin[1] = pos.y
                if (primary) {
                    field.density = density
                    field.screenRight = pos.x + coords.size.width
                    field.screenBottom = pos.y + coords.size.height
                }
            }
            .drawBehind {
                field.frame // read, so every frame redraws this
                // Under a covering player the window's overlay can't be seen; don't pay for it.
                if (primary && field.isCovered()) return@drawBehind
                field.syncLayout()
                drawIntoCanvas { canvas ->
                    val nc = canvas.nativeCanvas
                    val save = nc.save()
                    nc.translate(-origin[0], -origin[1])
                    nc.scale(density, density)
                    field.engine.draw(nc)
                    nc.restoreToCount(save)
                }
            },
    )
}

/**
 * Watches taps on what it is applied to and splashes blood where they land,
 * without taking them: they still reach whatever was tapped.
 */
fun Modifier.bloodTaps(field: BloodField?): Modifier = if (field == null) this else composed {
    val origin = remember { FloatArray(2) }
    Modifier
        .onGloballyPositioned { val p = it.positionOnScreen(); origin[0] = p.x; origin[1] = p.y }
        .pointerInput(field) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                field.tap(Offset(down.position.x + origin[0], down.position.y + origin[1]))
            }
        }
}
