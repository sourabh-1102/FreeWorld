package com.music.bitchord.ui.theme.winter

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import com.music.bitchord.ui.theme.vampire.CatcherBox
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/*
 * The Winter theme's snow and ice (docs/SILVERFY_THEMES.md), the phone's copy
 * of the web player's web/app/src/lib/winter/snowEngine.ts. Flakes fall at
 * their own terminal speed through gusting wind, settle on whatever they land
 * on, and pile up. A pile is a height per column that slumps to snow's angle
 * of repose, so it mounds, spills off the ends and slides away when it is
 * shaken or grows too heavy. Icicles hang from the top, drip, and shatter when
 * they fall. How hard it snows follows the volume and the song's progress.
 *
 * Everything is in dp on the screen's own axes, as the Vampire theme's blood
 * is, so the numbers are the web's CSS pixels one for one. The caller scales
 * the canvas by the density and offsets it to its window.
 */

private class Flake(
    var x: Float, var y: Float, var vx: Float, var vy: Float, val r: Float, val z: Float,
    val ph: Float, val spin: Float, var rot: Float, val art: Int, val land: Float,
)
private class Clump(var x: Float, var y: Float, var vx: Float, var vy: Float, val r: Float, val from: Pile?, var life: Float = 0f)
private class Shard(
    var x: Float, var y: Float, var vx: Float, var vy: Float, var rot: Float, var spin: Float, val s: Float,
    var bounced: Int = 0, var life: Float = 0f,
)
private class Icicle(val x: Float, var len: Float, val max: Float, val art: Int, var drip: Float)
private class Falling(val x: Float, var y: Float, val len: Float, val art: Int, val spin: Float, var vy: Float = 0f, var rot: Float = 0f)
private class Bloom(val x: Float, val y: Float, val rot: Float, val size: Float, var t: Float = 0f)

private class Pile(var x: Float, var y: Float, val w: Float, var h: Float, val rad: Float, val max: Float) {
    val n = max(2, ceil(w / COL).toInt())
    /** Snow depth per column, and how far the surface under it drops below the top (rounded corners). */
    val snow = FloatArray(n)
    val drop = FloatArray(n) { i ->
        val edge = min((i + 0.5f) * COL, w - (i + 0.5f) * COL)
        if (edge < rad) rad - sqrt(max(0f, rad * rad - (rad - edge) * (rad - edge))) else 0f
    }
    var spillL = 0f
    var spillR = 0f
    var speed = 0f
    var seen = 0
    /** A bar lying over the page: snow on what is under it is hidden there. */
    var cover = false
    var left = 0f
    var right = Float.MAX_VALUE
    var clipTop = -Float.MAX_VALUE
    fun top(i: Int) = y + drop[i] - snow[i]
}

private const val COL = 3f
private const val G = 900f
/** Rise per dp at which snow starts to slump: about 40 degrees. */
private const val REPOSE = 0.84f
private const val MAX_PILES = 48
private const val TAU = (PI * 2).toFloat()

private const val SNOW = 0xF6FBFF
private const val SHADE = 0x9EC4E8
private const val ICE = 0xB0E2FF

private fun rnd(lo: Float, hi: Float) = lo + Random.nextFloat() * (hi - lo)
private fun argb(rgb: Int, a: Float) = ((a.coerceIn(0f, 1f) * 255).roundToInt() shl 24) or rgb

/**
 * The ice along the top, rendered as the Winter app icon's is: [rim] is a bar of
 * ice under snow that joins itself end to end, [icicles] six of them side by side.
 */
class IceArt(val rim: Bitmap, val icicles: Bitmap)

private const val ICICLES = 6
/** How far down the rim the icicles are rooted. */
private const val ROOT = 4f
private const val RIM_HEIGHT = 13f
private fun icicleHalfWidth(len: Float) = 2.6f + len * 0.17f

class SnowEngine(private val ice: IceArt) {
    var W = 0f; private set
    var H = 0f; private set
    private var t = 0f
    private var wind = 0f
    private var gust = 0f
    private var gustGoal = 0f
    private var gustT = 2f
    /** 0 to 1: how hard it snows. */
    private var storm = 0.4f
    private var stormGoal = 0.4f
    private var stamp = 0

    private val flakes = ArrayList<Flake>()
    private val clumps = ArrayList<Clump>()
    private val shards = ArrayList<Shard>()
    private val icicles = ArrayList<Icicle>()
    private val falling = ArrayList<Falling>()
    private val blooms = ArrayList<Bloom>()
    private val piles = HashMap<Any, Pile>()
    private val pileList = ArrayList<Pile>()
    private var floor: Pile? = null

    /** Animations are off in the system's settings: only still, settled snow. */
    var reduce = false
    /** The Snowfall switch. Off, everything here goes. */
    var snowing = true

    // ── Measuring ─────────────────────────────────────────────────────────────

    fun measure(width: Float, height: Float, boxes: List<CatcherBox>, progress: Float, volume: Float, playing: Boolean) {
        if (width != W || height != H) {
            W = width; H = height
            floor = Pile(0f, H, W, 40f, 0f, (H * 0.03f).coerceIn(14f, 30f))
            flakes.clear()
            hangIcicles()
            frost = null
        }
        stamp++
        for (b in boxes) {
            if (b.text || b.w < 24f || b.h < 14f) continue
            var p = piles[b.key]
            if (p == null || abs(p.w - b.w) > COL) {
                if (p == null && piles.size >= MAX_PILES) continue
                val half = min(b.w, b.h) / 2
                p = Pile(b.x, b.y, b.w, b.h, if (b.round) half else min(half, b.rad), (4 + b.w * 0.035f).coerceIn(5f, 15f))
                if (reduce) p.snow.fill(p.max * 0.45f)
                piles[b.key] = p
            }
            // A pile that is jerked about by scrolling sheds some of its snow.
            val speed = b.y - p.y
            if (abs(speed - p.speed) > 22f && p.seen > 0) shake(p, 0.12f)
            p.speed = speed
            p.x = b.x; p.y = b.y; p.h = b.h; p.seen = stamp
            // The mini player and the tab bar, by their shape and place.
            p.cover = b.rad >= 24f && b.y > H * 0.6f
            val v = b.visible
            p.left = v?.left ?: 0f
            p.right = v?.right ?: Float.MAX_VALUE
            // Its top edge scrolled away under a bar: nothing to lie on.
            p.clipTop = if (v != null && v.top > b.y + 2f) Float.MAX_VALUE else -Float.MAX_VALUE
        }
        val gone = piles.entries.iterator()
        while (gone.hasNext()) {
            val p = gone.next().value
            if (p.seen == stamp) continue
            gone.remove()
            if (!reduce && snowing) collapse(p)
        }
        pileList.clear()
        piles.values.filterTo(pileList) { it.clipTop < 0f }
        val vol = volume.coerceIn(0f, 100f) / 100
        stormGoal = if (playing) 0.35f + 0.35f * vol + 0.3f * progress.coerceIn(0f, 100f) / 100 else 0.22f
    }

    // ── Simulation ────────────────────────────────────────────────────────────

    fun step(rawDt: Float) {
        val dt = rawDt.coerceIn(0f, 0.033f)
        if (!snowing) {
            flakes.clear(); clumps.clear(); shards.clear(); falling.clear(); blooms.clear()
            pileList.forEach { it.snow.fill(0f) }
            floor?.snow?.fill(0f)
            return
        }
        if (reduce) { flakes.clear(); clumps.clear(); shards.clear(); falling.clear(); blooms.clear(); return }
        t += dt
        storm += (stormGoal - storm) * min(1f, dt * 0.6f)
        gustT -= dt
        if (gustT <= 0) {
            gustT = rnd(2.5f, 7f)
            gustGoal = if (Random.nextFloat() < 0.45f) 0f else (if (Random.nextBoolean()) 1 else -1) * rnd(40f, 90 + 170 * storm)
        }
        gust += (gustGoal - gust) * min(1f, dt * 0.9f)
        wind = gust + 16 * sin(t * 0.31f) + 9 * sin(t * 0.83f + 2)

        stepFlakes(dt)
        for (p in pileList) settle(p, dt)
        floor?.let { settle(it, dt); blow(it, dt) }
        clumps.removeAll { !stepClump(it, dt) }
        stepIce(dt)
        blooms.removeAll { it.t += dt; it.t >= 1.5f }
    }

    private fun spawn(anywhere: Boolean): Flake {
        // Most flakes are far off: small, slow and faint. Only the near ones settle.
        val q = Random.nextFloat()
        val z = q * sqrt(q)
        val r = 0.7f + z * 2.7f + if (z > 0.8f) Random.nextFloat() * 1.6f else 0f
        val lead = (-wind * 2.2f).coerceIn(-W * 0.5f, W * 0.5f)
        return Flake(
            rnd(min(0f, lead) - 20, W + max(0f, lead) + 20), if (anywhere) rnd(-20f, H) else rnd(-60f, -8f),
            wind, 30 + z * 60, r, z, rnd(0f, TAU), rnd(-1.4f, 1.4f), rnd(0f, TAU), Random.nextInt(3),
            // How far down it starts to settle: without this the first row of artwork would shelter everything below.
            Random.nextFloat() * H * 0.85f,
        )
    }

    private fun stepFlakes(dt: Float) {
        val goal = ((W * H / 3300).coerceIn(90f, 260f) * (0.45f + 0.95f * storm)).roundToInt()
        if (flakes.isEmpty()) while (flakes.size < goal) flakes += spawn(true)
        var add = 0
        while (add++ < 4 && flakes.size < goal) flakes += spawn(false)
        flakes.removeAll { !stepFlake(it, dt) }
    }

    private fun stepFlake(f: Flake, dt: Float): Boolean {
        // Air drags a flake towards the wind's speed and its own terminal fall; light ones follow sooner.
        val swirl = sin(f.y / 170 + t * 0.7f) * 22 + sin(t * (1.1f + f.spin * 0.3f) + f.ph) * 18
        val air = (wind + swirl) * (0.35f + 0.65f * f.z)
        val fall = (26 + 26 * f.r) * (0.85f + 0.3f * storm) + cos(t * 1.7f + f.ph) * 9
        val k = min(1f, dt * (4.2f - f.z * 2.2f))
        f.vx += (air - f.vx) * k
        f.vy += (fall - f.vy) * k
        val py = f.y
        f.x += f.vx * dt; f.y += f.vy * dt; f.rot += f.spin * dt
        if (f.z > 0.32f) for (p in pileList) if (p.y > f.land && landsOn(p, f.x, py, f.y)) { deposit(p, f.x, f.r * f.r * 7); return false }
        val fl = floor
        if (fl != null && f.y > H - 40 && landsOn(fl, f.x, py, f.y)) { deposit(fl, f.x, f.r * f.r * 2.4f); return false }
        return f.y < H + 20 && f.x > -W * 0.6f && f.x < W * 1.6f
    }

    private fun landsOn(p: Pile, x: Float, y0: Float, y1: Float): Boolean {
        if (x < p.x || x >= p.x + p.w || x < p.left || x > p.right) return false
        if (y1 < p.y - p.max * 1.6f || y0 > p.y + p.rad + 4) return false
        if (!p.cover && covered(x, p.y)) return false
        val top = p.top(((x - p.x) / COL).toInt().coerceIn(0, p.n - 1))
        return y0 <= top + 1.5f && y1 >= top
    }

    private fun covered(x: Float, y: Float) = pileList.any { it.cover && x > it.x && x < it.x + it.w && y > it.y && y < it.y + it.h }

    /** Adds [area] square dp of snow around x. */
    private fun deposit(p: Pile, x: Float, area: Float) {
        val at = ((x - p.x) / COL).toInt()
        val add = area / COL / 11
        for (i in max(0, at - 5)..min(p.n - 1, at + 5)) p.snow[i] += add * (1.25f - p.snow[i] / p.max).coerceIn(0f, 1f)
    }

    private fun flow(p: Pile, i: Int, j: Int, step: Float, rate: Float) {
        val over = (p.snow[i] - p.drop[i]) - (p.snow[j] - p.drop[j]) - step
        if (over <= 0 || p.snow[i] <= 0) return
        val m = min(p.snow[i], over * rate)
        p.snow[i] -= m; p.snow[j] += m
    }

    /** Slumps a pile towards its angle of repose, spills what passes its ends, and lets it go when it's too heavy. */
    private fun settle(p: Pile, dt: Float) {
        val n = p.n
        val step = REPOSE * COL
        val rate = min(0.45f, dt * 14)
        for (i in 0 until n - 1) { flow(p, i, i + 1, step, rate); flow(p, i + 1, i, step, rate) }
        var sum = 0f
        for (i in 0 until n) { p.snow[i] = max(0f, p.snow[i] - dt * 0.035f); sum += p.snow[i] }
        if (p === floor) return
        val l = max(0f, p.snow[0] - step) * rate
        p.snow[0] -= l; p.spillL += l * COL
        if (p.spillL > 9) { p.spillL = 0f; clump(p.x - 1, p.y + p.rad * 0.6f, -14f, 0f, rnd(1.3f, 2.3f), p) }
        val r = max(0f, p.snow[n - 1] - step) * rate
        p.snow[n - 1] -= r; p.spillR += r * COL
        if (p.spillR > 9) { p.spillR = 0f; clump(p.x + p.w + 1, p.y + p.rad * 0.6f, 14f, 0f, rnd(1.3f, 2.3f), p) }
        if (sum / n > p.max * 0.9f && Random.nextFloat() < dt * 0.35f) slide(p)
    }

    /** Strong wind carries the floor's snow along it, which is what builds drifts. */
    private fun blow(p: Pile, dt: Float) {
        val force = abs(wind) - 45
        if (force <= 0) return
        val dir = if (wind > 0) 1 else -1
        val k = min(0.3f, force * dt * 0.02f)
        for (q in 0 until p.n) {
            val i = if (dir > 0) p.n - 1 - q else q
            val j = i + dir
            val lift = k * p.snow[i] * (0.5f + 0.5f * sin(i * 0.11f + t * 0.2f))
            p.snow[i] -= lift
            if (j in 0 until p.n) p.snow[j] += lift
        }
        if (Random.nextFloat() < force * dt * 0.05f) {
            val i = Random.nextInt(p.n)
            if (p.snow[i] > 3) clump(i * COL, p.top(i) - 2, wind * 1.1f, -rnd(20f, 70f), rnd(0.6f, 1.3f), p)
        }
    }

    private fun clump(x: Float, y: Float, vx: Float, vy: Float, r: Float, from: Pile?) {
        if (clumps.size < 320) clumps += Clump(x, y, vx, vy, r, from)
    }

    /** A stretch of the pile breaks loose at once: a small avalanche off its nearer end. */
    private fun slide(p: Pile) {
        val len = (p.n * rnd(0.35f, 0.65f)).toInt()
        val left = Random.nextBoolean()
        val from = if (left) 0 else p.n - len
        for (i in from until from + len) {
            val h = p.snow[i]
            p.snow[i] = h * 0.18f
            if (h > 1.5f) clump(p.x + i * COL, p.top(i) - h * 0.5f, (if (left) -1 else 1) * rnd(20f, 90f), rnd(-30f, 10f), (h * 0.22f).coerceIn(0.9f, 3.2f), p)
        }
    }

    /** What held the pile is gone (another page opened), so all of it comes down. */
    private fun collapse(p: Pile) {
        for (i in 0 until p.n step 2) {
            val h = p.snow[i]
            val x = p.x + i * COL
            val y = p.top(i) + h * 0.5f
            if (h > 1 && y > 0 && y < H && x > max(0f, p.left) && x < min(W, p.right)) clump(x, y, rnd(-14f, 14f), rnd(0f, 40f), (h * 0.26f).coerceIn(0.8f, 3.2f), null)
        }
    }

    private fun shake(p: Pile, share: Float) {
        for (i in 0 until p.n) {
            val h = p.snow[i]
            if (h < 0.8f) continue
            val lost = h * share * rnd(0.6f, 1.3f)
            p.snow[i] = max(0f, h - lost)
            if (Random.nextFloat() < 0.55f) clump(p.x + i * COL, p.top(i) - 2, rnd(-60f, 60f) + wind * 0.3f, -rnd(20f, 130f), (lost * 0.35f).coerceIn(0.6f, 2.6f), p)
        }
    }

    private fun stepClump(c: Clump, dt: Float): Boolean {
        c.life += dt
        // Powder is light: it falls hard at first, then drag holds it.
        val drag = min(1f, dt * (2.6f / c.r + 0.5f))
        c.vx += (wind * 0.5f - c.vx) * drag
        c.vy += G * dt - c.vy * drag
        val py = c.y
        c.x += c.vx * dt; c.y += c.vy * dt
        if (c.vy > 0) {
            for (p in pileList) {
                if (p === c.from && c.life < 0.5f) continue
                if (landsOn(p, c.x, py, c.y)) { deposit(p, c.x, c.r * c.r * 3.1f); return false }
            }
            val fl = floor
            if (fl != null && landsOn(fl, c.x.coerceIn(0f, W - 1), py, c.y)) { deposit(fl, c.x, c.r * c.r * 3.1f); return false }
        }
        return c.y < H + 20 && c.life < 6
    }

    // ── Ice ───────────────────────────────────────────────────────────────────

    private fun hangIcicles() {
        icicles.clear()
        // The corners hold the time, the battery and the page's buttons, so on a phone they stay short.
        val long = if (W < 484) 7f else (H * 0.06f).coerceIn(26f, 54f)
        var x = rnd(4f, 14f)
        while (x < W - 4) {
            val edge = abs(x / W - 0.5f) * 2
            val most = 4f + rnd(5f, 13f) + edge * edge * edge * rnd(long * 0.4f, long)
            icicles += Icicle(x, most * rnd(0.55f, 0.95f), most, Random.nextInt(ICICLES), rnd(1f, 14f))
            // In clusters, as meltwater gathers.
            x += if (Random.nextFloat() < 0.55f) rnd(8f, 13f) else rnd(18f, 34f) + (1 - edge) * rnd(4f, 26f)
        }
    }

    private fun stepIce(dt: Float) {
        for (c in icicles) {
            c.len = min(c.max, c.len + dt * 0.55f)
            c.drip -= dt
            if (c.drip <= 0) {
                c.drip = rnd(5f, 20f)
                if (c.len > 12) shards += Shard(c.x, ROOT + c.len + 2, 0f, 10f, 0f, 0f, 1.3f, bounced = 9)
            }
            if (c.len > 14 && c.len >= c.max && Random.nextFloat() < dt * 0.012f) snap(c)
        }
        falling.removeAll { f ->
            f.vy += G * 1.3f * dt; f.y += f.vy * dt; f.rot += f.spin * dt
            val tip = f.y + f.len
            val on = pileList.firstOrNull { f.x > it.x && f.x < it.x + it.w && f.y < it.y && tip >= it.y && (it.cover || !covered(f.x, it.y)) }
            when {
                on != null -> { shatter(f, on.y); shake(on, 0.35f); true }
                tip >= H - 6 -> { shatter(f, H - 6); true }
                else -> false
            }
        }
        shards.removeAll { s ->
            s.life += dt; s.vy += G * dt; s.rot += s.spin * dt
            val py = s.y
            s.x += s.vx * dt; s.y += s.vy * dt
            var ground = H - 4
            for (p in pileList) if (s.x > p.x && s.x < p.x + p.w && py <= p.y && s.y >= p.y) ground = min(ground, p.y)
            if (s.y >= ground) {
                if (s.bounced > 2) return@removeAll true
                s.bounced++; s.y = ground - 0.5f; s.vy *= -0.38f; s.vx *= 0.7f; s.spin *= 0.6f
            }
            s.life >= 1.8f
        }
    }

    private fun snap(c: Icicle) {
        falling += Falling(c.x, ROOT, c.len, c.art, rnd(-0.25f, 0.25f))
        c.len = 2f
    }

    private fun shatter(f: Falling, y: Float) {
        repeat((f.len * 0.5f).coerceIn(7f, 24f).roundToInt()) {
            if (shards.size >= 140) return
            val a = rnd(-3.0f, -0.15f)
            val v = rnd(60f, 300f)
            shards += Shard(f.x, y - 2, cos(a) * v, sin(a) * v, rnd(0f, 6f), rnd(-14f, 14f), rnd(1.4f, 4.4f))
        }
    }

    /** A touch: a frost crystal blooms, powder flies, nearby icicles snap, and the thing under it drops its snow. */
    fun knock(x: Float, y: Float) {
        if (reduce || !snowing || W <= 0) return
        blooms += Bloom(x, y, rnd(0f, 1f), rnd(26f, 40f))
        if (blooms.size > 8) blooms.removeAt(0)
        repeat(16) { val a = rnd(0f, TAU); val v = rnd(40f, 210f); clump(x, y, cos(a) * v, sin(a) * v - 60, rnd(0.6f, 1.7f), null) }
        for (f in flakes) {
            val dx = f.x - x
            val dy = f.y - y
            val d = hypot(dx, dy)
            if (d < 150 && d > 1) { val k = (1 - d / 150) * 340; f.vx += dx / d * k; f.vy += dy / d * k }
        }
        for (c in icicles) if (abs(c.x - x) < 34 && y < c.len + 46 && c.len > 5) snap(c)
        for (p in pileList) if (x > p.x - 4 && x < p.x + p.w + 4 && y > p.y - p.max - 6 && y < p.y + p.h) shake(p, 0.75f)
        val fl = floor ?: return
        if (y > H - fl.max - 24) for (i in 0 until fl.n) {
            val off = i * COL - x
            val d = abs(off)
            if (d < 46 && fl.snow[i] > 1) {
                val lost = fl.snow[i] * 0.7f * (1 - d / 46)
                fl.snow[i] -= lost
                clump(i * COL, fl.top(i), off * 3, -rnd(80f, 260f), (lost * 0.3f).coerceIn(0.6f, 2.6f), null)
            }
        }
    }

    // ── Drawing ───────────────────────────────────────────────────────────────

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val image = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val path = Path()
    private val dst = RectF()
    private val art: List<Bitmap> by lazy { List(3) { flakeArt(it) } }
    private var frost: Bitmap? = null
    private val src = Rect()

    fun draw(g: Canvas) {
        if (W <= 0 || !snowing) return
        val fr = frost ?: paintFrost().also { frost = it }
        dst.set(0f, 0f, W, H)
        g.drawBitmap(fr, null, dst, image)

        for (f in flakes) {
            if (f.r > 2.7f) {
                val s = f.r * 2.1f
                g.save(); g.translate(f.x, f.y); g.rotate(f.rot * 57.29578f)
                dst.set(-s, -s, s, s)
                g.drawBitmap(art[f.art], null, dst, image)
                g.restore()
            } else {
                fill.color = if (f.z > 0.3f) argb(SNOW, 0.8f) else argb(SHADE, 0.5f)
                g.drawCircle(f.x, f.y, f.r * 0.85f, fill)
            }
        }

        // Snow on the page is hidden where the mini player and the tab bar lie over it.
        g.save()
        for (c in pileList) if (c.cover) {
            path.rewind()
            dst.set(c.x, c.y, c.x + c.w, c.y + c.h)
            path.addRoundRect(dst, c.rad, c.rad, Path.Direction.CW)
            g.clipOutPath(path)
        }
        for (p in pileList) if (!p.cover) drawPile(g, p)
        g.restore()
        for (p in pileList) if (p.cover) drawPile(g, p)
        floor?.let { drawPile(g, it) }

        fill.color = argb(SNOW, 0.92f)
        for (c in clumps) g.drawCircle(c.x, c.y, c.r, fill)
        drawIce(g)
        for (b in blooms) {
            val q = 1 - min(1f, b.t / 0.35f)
            g.save(); g.translate(b.x, b.y); g.rotate(b.rot * 57.29578f)
            line.color = argb(ICE, 0.95f * (1 - max(0f, b.t - 0.5f))); line.strokeWidth = 1.3f
            crystal(g, line, b.size * (1 - q * q * q), 3)
            g.restore()
        }
    }

    private fun drawPile(g: Canvas, p: Pile) {
        val n = p.n
        val cut = p.x < p.left || p.x + p.w > p.right
        if (cut) { g.save(); g.clipRect(p.left, 0f, p.right, H) }
        var i = 0
        // Each unbroken run of snow is a shape of its own, so bare gaps stay bare.
        while (i < n) {
            if (p.snow[i] < 0.2f) { i++; continue }
            var j = i
            var peak = 0f
            while (j < n && p.snow[j] >= 0.2f) { peak = max(peak, p.snow[j]); j++ }
            path.rewind()
            path.moveTo(colX(p, i) - 1, base(p, i))
            for (k in i until j) {
                val a = p.snow[max(0, k - 1)]
                val c = p.snow[min(n - 1, k + 1)]
                path.lineTo(colX(p, k), p.y + p.drop[k] - (a + p.snow[k] * 2 + c) / 4)
            }
            path.lineTo(colX(p, j - 1) + 1, base(p, j - 1))
            for (k in j - 1 downTo i) path.lineTo(colX(p, k), base(p, k))
            path.close()
            // Two flat tones rather than a gradient per run, which would mean a new shader every frame.
            fill.color = argb(SNOW, 0.96f)
            g.drawPath(path, fill)
            i = j
        }
        if (cut) g.restore()
    }

    private fun colX(p: Pile, i: Int) = p.x + ((i + 0.5f) * COL).coerceIn(0f, p.w)
    private fun base(p: Pile, k: Int) = p.y + p.drop[k] + min(1.5f, p.snow[k] * 0.3f)

    private fun drawIcicle(g: Canvas, art: Int, x: Float, y: Float, len: Float) {
        val cell = ice.icicles.width / ICICLES
        val w = icicleHalfWidth(len)
        src.set(art * cell, 0, (art + 1) * cell, ice.icicles.height)
        dst.set(x - w, y, x + w, y + len)
        g.drawBitmap(ice.icicles, src, dst, image)
    }

    private fun drawIce(g: Canvas) {
        for (c in icicles) drawIcicle(g, c.art, c.x, ROOT, c.len + 4)
        for (f in falling) {
            g.save(); g.translate(f.x, f.y); g.rotate(f.rot * 57.29578f)
            drawIcicle(g, f.art, 0f, 0f, f.len)
            g.restore()
        }
        val w = RIM_HEIGHT * ice.rim.width / ice.rim.height
        var x = 0f
        while (x < W) {
            dst.set(x, 0f, x + w, RIM_HEIGHT)
            g.drawBitmap(ice.rim, null, dst, image)
            x += w
        }
        for (s in shards) {
            fill.color = argb(ICE, 0.9f * (1 - s.life / 1.8f))
            if (s.bounced > 8) { g.drawCircle(s.x, s.y, s.s, fill); continue }
            g.save(); g.translate(s.x, s.y); g.rotate(s.rot * 57.29578f)
            path.rewind()
            path.moveTo(-s.s, s.s * 0.5f); path.lineTo(0f, -s.s); path.lineTo(s.s * 0.8f, s.s * 0.7f); path.close()
            g.drawPath(path, fill)
            g.restore()
        }
    }

    /** Six arms with paired side branches, centred on the origin. */
    private fun crystal(g: Canvas, paint: Paint, size: Float, pairs: Int) {
        for (a in 0 until 6) {
            val c = cos(a * TAU / 6) * size
            val s = sin(a * TAU / 6) * size
            g.drawLine(0f, 0f, c, s, paint)
            for (k in 1..pairs) {
                val u = k / (pairs + 1f)
                val l = 0.34f * (1.15f - u)
                val o = u + l * 0.6f
                g.drawLine(u * c, u * s, o * c - l * s, o * s + l * c, paint)
                g.drawLine(u * c, u * s, o * c + l * s, o * s - l * c, paint)
            }
        }
    }

    private fun flakeArt(k: Int): Bitmap {
        val b = Bitmap.createBitmap(56, 56, Bitmap.Config.ARGB_8888)
        val g = Canvas(b)
        g.translate(28f, 28f)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeWidth = 3.4f - k * 0.4f; color = argb(SNOW, 0.95f) }
        crystal(g, p, 25f, k + 1)
        return b
    }

    /** Frost ferns creeping in from the window's corners, painted once per screen size. */
    private fun paintFrost(): Bitmap {
        val scale = 1.5f
        val b = Bitmap.createBitmap(max(1, (W * scale).toInt()), max(1, (H * scale).toInt()), Bitmap.Config.ARGB_8888)
        val g = Canvas(b)
        g.scale(scale, scale)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
        val reach = (min(W, H) * 0.24f).coerceIn(70f, 200f)
        fun fern(x: Float, y: Float, a: Float, len: Float, depth: Int, fade: Float) {
            val steps = max(3, (len / 7).roundToInt())
            var px = x
            var py = y
            var dir = a
            val curl = rnd(-0.05f, 0.05f)
            for (i in 0 until steps) {
                val u = i.toFloat() / steps
                val nx = px + cos(dir) * len / steps
                val ny = py + sin(dir) * len / steps
                p.color = argb(ICE, fade * (1 - u) * 0.45f)
                p.strokeWidth = max(0.4f, (depth + 0.4f) * 0.55f * (1 - u))
                g.drawLine(px, py, nx, ny, p)
                if (depth > 0) for (s in intArrayOf(-1, 1)) fern(nx, ny, dir + s * rnd(0.85f, 1.1f), len * 0.34f * (1 - u * 0.8f), depth - 1, fade * (1 - u * 0.75f))
                px = nx; py = ny; dir += curl
            }
        }
        for (corner in 0 until 4) {
            val right = corner % 2 == 1
            val bottom = corner >= 2
            val sx = if (right) -1 else 1
            val sy = if (bottom) -1 else 1
            val a = kotlin.math.atan2(sy.toFloat(), sx.toFloat())
            // Thin along the top of a phone, over the clock and the page's buttons.
            val fade = 0.85f * if (!bottom && W < 484) 0.5f else 1f
            for (i in 0 until 6) {
                val off = (i - 2.5f) / 2.5f
                fern(
                    (if (right) W else 0f) + if (off > 0) 0f else sx * -off * reach * 0.5f,
                    (if (bottom) H else 0f) + if (off > 0) sy * off * reach * 0.5f else 0f,
                    a + off * 0.35f * rnd(0.6f, 1.2f), reach * rnd(0.6f, 1f) * (1 - abs(off) * 0.25f), 2, fade,
                )
            }
        }
        return b
    }
}
