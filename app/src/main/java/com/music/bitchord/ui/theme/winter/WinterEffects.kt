package com.music.bitchord.ui.theme.winter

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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.music.bitchord.R
import com.music.bitchord.data.themes.ThemePacks
import com.music.bitchord.ui.theme.BloodCatchers
import com.music.bitchord.ui.theme.LocalSilverfyPalette
import com.music.bitchord.ui.theme.vampire.CatcherBox
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.roundToInt

/** The theme id the snow belongs to. */
const val WINTER_THEME_ID = "winter"

/** True while the Winter theme is the one picked. */
@Composable
fun winterThemeActive(): Boolean = LocalSilverfyPalette.current?.id == WINTER_THEME_ID

/**
 * One winter for the whole app: the snow, drawn by up to two overlays (the
 * window's own and the player sheet's, a dialog window the first can't draw
 * over), and the aurora behind the pages. It lands on the same marked things
 * as the Vampire theme's blood (ui/theme/BloodCatchers in sharedUi).
 */
@Stable
class SnowField internal constructor(
    context: Context,
    private val progress: () -> Float,
    private val playing: () -> Boolean,
    /** True while the player covers the page, so snow skips the page beneath it. */
    private val covered: () -> Boolean,
) {
    private val appContext = context.applicationContext
    private val audio = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    internal val engine = SnowEngine(IceArt(art(R.drawable.winter_rim), art(R.drawable.winter_icicles)))

    private fun art(id: Int): Bitmap = BitmapFactory.decodeResource(
        appContext.resources, id, BitmapFactory.Options().apply { inScaled = false },
    )

    /** Bumped every frame; reading it in draw is what redraws the overlays. */
    internal var frame by mutableIntStateOf(0)
        private set

    internal var density = 1f
    internal var screenRight = 0f
    internal var screenBottom = 0f

    private var lastNanos = 0L
    private var lastSlow = 0L
    private var volume = 70f
    private val boxes = ArrayList<CatcherBox>()

    internal fun isCovered() = covered()

    internal fun tick(nanos: Long) {
        val dt = if (lastNanos == 0L) 0f else (nanos - lastNanos) / 1e9f
        lastNanos = nanos
        if (lastSlow == 0L || nanos - lastSlow > 500_000_000L) {
            lastSlow = nanos
            engine.reduce = animationsOff(appContext)
            engine.snowing = WinterEffectsSettings.state.value.snow
            volume = audio?.let { am ->
                val most = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                am.getStreamVolume(AudioManager.STREAM_MUSIC) * 100f / most
            } ?: 70f
        }
        measure()
        engine.step(dt)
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
        val screenW = screenRight / d
        val screenH = screenBottom / d
        BloodCatchers.forEach { node ->
            if (node.cover || node.track || node.text || node.layer < hideBelow) return@forEach
            val coords = node.coordinates ?: return@forEach
            if (!coords.isAttached) return@forEach
            val visible = coords.boundsInWindow()
            if (visible.width < 4f || visible.height < 4f) return@forEach
            val a = coords.localToScreen(Offset.Zero)
            val b = coords.localToScreen(Offset(coords.size.width.toFloat(), coords.size.height.toFloat()))
            val x = minOf(a.x, b.x) / d
            val y = minOf(a.y, b.y) / d
            val w = kotlin.math.abs(b.x - a.x) / d
            val h = kotlin.math.abs(b.y - a.y) / d
            if (w < 4f || h < 4f || y + h < 0f || y > screenH || x + w < 0f || x > screenW) return@forEach
            // The shown part is in its window's coordinates; the player sheet is
            // a window of its own, so move it by that window's place on screen.
            val win = coords.localToWindow(Offset.Zero)
            val ox = a.x - win.x
            val oy = a.y - win.y
            boxes += CatcherBox(
                node, x, y, w, h, node.cornerRadius.value, node.round,
                visible = RectF((visible.left + ox) / d, (visible.top + oy) / d, (visible.right + ox) / d, (visible.bottom + oy) / d),
            )
        }
        engine.measure(screenW, screenH, boxes, progress(), volume, playing())
    }

    internal fun tap(screenPx: Offset) = engine.knock(screenPx.x / density, screenPx.y / density)

    // ── The aurora ────────────────────────────────────────────────────────────

    private val aurora = AuroraEngine()
    private val pixels = IntArray(AuroraEngine.COLS * AuroraEngine.ROWS)
    // Two, turn about, so the one on screen is never the one being written.
    private val skies = List(2) { Bitmap.createBitmap(AuroraEngine.COLS, AuroraEngine.ROWS, Bitmap.Config.ARGB_8888) }
    private val skyImages = skies.map { it.asImageBitmap() }
    private var turn = 0
    private var skyTime = 20f

    internal var sky by mutableStateOf<ImageBitmap?>(null)
        private set

    /** Paints the aurora about thirty times a second, off the main thread, while it may move. */
    internal suspend fun runAurora() {
        var last = 0L
        while (true) {
            val now = withFrameNanos { it }
            val still = sky != null && (!WinterEffectsSettings.state.value.aurora || engine.reduce)
            if (last != 0L && now - last < 32_000_000L) continue
            val dt = if (last == 0L) 0f else ((now - last) / 1e9f).coerceAtMost(0.1f)
            last = now
            if (still) continue
            skyTime += dt
            withContext(Dispatchers.Default) { aurora.paint(skyTime, pixels) }
            turn = 1 - turn
            skies[turn].setPixels(pixels, 0, AuroraEngine.COLS, 0, 0, AuroraEngine.COLS, AuroraEngine.ROWS)
            sky = skyImages[turn]
        }
    }
}

private fun animationsOff(context: Context) =
    Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f

/**
 * The app's winter, fed by the real player: [progress] is 0 to 100 through the
 * song. Remember it only while the Winter theme is picked.
 */
@Composable
fun rememberSnowField(progress: () -> Float, playing: () -> Boolean, covered: () -> Boolean): SnowField {
    val context = LocalContext.current
    val p by rememberUpdatedState(progress)
    val pl by rememberUpdatedState(playing)
    val cv by rememberUpdatedState(covered)
    return remember(context) { SnowField(context, { p() }, { pl() }, { cv() }) }
}

/**
 * The sky, the aurora, and an Antarctic range over its snow plain, behind the
 * pages. The pictures come with the downloaded pack (theme-packs/winter), and
 * their skies are transparent so the aurora shows behind the peaks.
 */
@Composable
fun WinterScene(field: SnowField, modifier: Modifier = Modifier) {
    val config = LocalConfiguration.current
    val wide = config.screenWidthDp > config.screenHeightDp
    var range by remember { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(wide) {
        range = withContext(Dispatchers.IO) {
            val file = ThemePacks.assetFile(WINTER_THEME_ID, if (wide) "antarctica.webp" else "antarctica_tall.webp")
            file?.let { runCatching { BitmapFactory.decodeFile(it.absolutePath)?.asImageBitmap() }.getOrNull() }
        }
    }
    DisposableEffect(range, wide) {
        WinterFloor.range = range
        WinterFloor.lowered = if (wide) 0.08f else 0.12f
        onDispose { WinterFloor.range = null }
    }
    LaunchedEffect(field) { field.runAurora() }
    Spacer(
        modifier.fillMaxSize().graphicsLayer().drawBehind {
            if (field.isCovered()) return@drawBehind
            drawSky(size)
            drawAurora(field.sky, 0.46f, 1f)
            range?.let { drawRange(it, if (wide) 0.08f else 0.12f, size) }
        },
    )
}

/**
 * The scene as Liquid Glass sees it: the glass samples a recording of the page,
 * which has only the page in it, so this is laid under that. Without the
 * aurora, whose thirty frames a second would have every pane blurring again.
 */
object WinterFloor {
    internal var range by mutableStateOf<ImageBitmap?>(null)
    internal var lowered = 0.12f

    fun draw(scope: DrawScope, page: Size) {
        val image = range ?: return
        with(scope) {
            drawSky(page)
            drawRange(image, lowered, page)
        }
    }
}

private fun DrawScope.drawSky(page: Size) = drawRect(
    Brush.verticalGradient(
        0f to Color(0xFF071223), 0.45f to Color(0xFF0C2340), 1f to Color(0xFF1C4467),
        endY = page.height,
    ),
    size = page,
)

/** The aurora alone, faint, behind the player's lyrics. */
@Composable
fun WinterPlayerSky(field: SnowField) {
    Spacer(Modifier.fillMaxSize().graphicsLayer().drawBehind { drawAurora(field.sky, 0.5f, 0.55f) })
}

private fun DrawScope.drawAurora(sky: ImageBitmap?, share: Float, alpha: Float) {
    if (sky == null) return
    drawImage(
        sky,
        dstSize = IntSize(size.width.roundToInt(), (size.height * share).roundToInt()),
        alpha = alpha,
        filterQuality = FilterQuality.Medium,
    )
}

/** Fills the page as CSS's cover does, 30% down, lowered a little to leave the aurora its sky. */
private fun DrawScope.drawRange(image: ImageBitmap, lowered: Float, page: Size) {
    val scale = max(page.width / image.width, page.height / image.height)
    val w = image.width * scale
    val h = image.height * scale
    drawImage(
        image,
        dstOffset = IntOffset(((page.width - w) / 2).roundToInt(), ((page.height - h) * 0.3f + page.height * lowered).roundToInt()),
        dstSize = IntSize(w.roundToInt(), h.roundToInt()),
        filterQuality = FilterQuality.Medium,
    )
}

/**
 * A full-size, untouchable layer that draws [field]'s snow. The [primary] one
 * (the window's own) also runs the clock and says where the screen is.
 */
@Composable
fun SnowOverlay(field: SnowField, primary: Boolean, modifier: Modifier = Modifier) {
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
            // Its own layer, so a frame of snow redraws only the snow.
            .graphicsLayer()
            .onGloballyPositioned { coords ->
                val pos = coords.positionOnScreen()
                origin[0] = pos.x
                origin[1] = pos.y
                if (primary) {
                    field.density = density
                    field.screenRight = pos.x + coords.size.width
                    field.screenBottom = pos.y + coords.size.height
                }
            }
            .drawBehind {
                field.frame // read, so every frame redraws this
                if (primary && field.isCovered()) return@drawBehind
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

/** Knocks snow loose where a touch lands, without taking the touch. */
fun Modifier.snowTaps(field: SnowField?): Modifier = if (field == null) this else composed {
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
