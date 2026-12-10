package com.music.bitchord.ui.theme.vampire

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/*
 * The Vampire theme's blood (docs/SILVERFY_THEMES.md), the phone's copy of the
 * web player's web/app/src/lib/vampire/bloodEngine.ts. Drops form on the red
 * edge along the top, fall, splash, coat whatever they land on, run down it in
 * rivulets that drip off its bottom, pool on the floor, and fill the song's
 * progress line. How fast they come follows the volume and how far into the
 * song it is. Taps splash too, and bats fly across.
 *
 * Everything is in dp on the screen's own axes, so the numbers (gravity, drop
 * sizes, speeds) are the web's CSS pixels one for one and the two feel alike.
 * The caller scales the canvas by the density and offsets it to its window.
 */

/** A catcher as the overlay measured it this round: screen dp. */
class CatcherBox(
    val key: Any,
    val x: Float,
    val y: Float,
    val w: Float,
    val h: Float,
    val rad: Float,
    val round: Boolean,
    /** Text (the lyrics): blood reddens it rather than painting a coat over it. */
    val text: Boolean = false,
    /**
     * The part of it actually showing, in screen dp: a card half scrolled under
     * a bar, or off the side of a row, is drawn only where it can be seen.
     */
    val visible: RectF? = null,
)

private class Trail(
    val pts: ArrayList<FloatArray>,
    var hx: Float, var hy: Float,
    val w: Float, var a: Float = 1f, var age: Float = 0f, var done: Boolean = false, var fast: Boolean = false,
)
private class Dot(val x: Float, val y: Float, val r: Float, var a: Float = 1f, var age: Float = 0f)
private class Wave(val x: Float, var t: Float, val a: Float)
private class Catcher {
    var x = 0f; var y = 0f; var w = 0f; var h = 0f; var rad = 0f; var round = false
    var fill = 0f; var idle = 99f; var text = false; var lvl = 0f
    val vis = RectF(); var hasVis = false
    val trails = ArrayList<Trail>(); val dots = ArrayList<Dot>(); val waves = ArrayList<Wave>()
    var seen = 0
}
private class Drop(var x: Float, var y: Float, var vx: Float, var vy: Float, val r: Float)
private class Forming(val x: Float, var t: Float, val grow: Float, val r: Float)
private class Hang(val x: Float, val y: Float, val r: Float, var t: Float, val grow: Float)
private enum class Kind { OBS, FLOOR, TRACK }
private class Part(
    var x: Float, var y: Float, var vx: Float, var vy: Float, val r: Float, val sy: Float,
    val on: Catcher?, val kind: Kind, var life: Float = 0f,
)
private class Ring(val x: Float, val y: Float, val r: Float, var t: Float = 0f)
private class Riv(
    val on: Catcher, var u: Float, var y: Float, var v: Float, var target: Float, var next: Float, var vol: Float,
    val pts: ArrayList<FloatArray>, val trail: Trail, val wob: Float, val freq: Float, val amp: Float,
    var drift: Float, var split: Boolean = false,
)
private class Puddle(var x: Float, var vol: Float, var vx: Float = 0f, var age: Float = 0f, val waves: ArrayList<Wave> = ArrayList(), var pourT: Float = 0f, var lastStain: Float = x)
private class Stain(val x: Float, var w: Float, var a: Float)
private class Ripple(val x: Float, val a: Float, var t: Float = 0f)
private class Tip(val x: Float, val len: Float, val w: Float)
private class Bat(
    val dir: Int, val sprite: Int, val h: Float, var x: Float, var y: Float, val by: Float, val sp: Float,
    val amp: Float, val freq: Float, val ph: Float, val drift: Float, val fps: Float, var f: Float, var t: Float,
    val swoop: Float, var vy: Float,
)

private const val G = 1500f
private const val FRAMES = 16
private const val TAU = (PI * 2).toFloat()
private const val PIf = PI.toFloat()

private fun clamp(v: Float, lo: Float, hi: Float) = max(lo, min(hi, v))
private fun rnd() = Random.nextFloat()
private fun argb(a: Float, r: Int, g: Int, b: Int) =
    android.graphics.Color.argb((clamp(a, 0f, 1f) * 255).roundToInt(), r, g, b)

class BloodEngine(private val bats: List<Bitmap>) {
    /** Screen size in dp. */
    var W = 0f; private set
    var H = 0f; private set
    private var t = 0f
    private var acc = 0f
    private var boost = 0f
    private var pct = 0f
    private var vol = 70f
    private var isPlaying = false
    private var floorY = 0f
    private var track: RectF? = null
    private val phase = rnd() * 6f
    private val tips = ArrayList<Tip>()
    private val drops = ArrayList<Drop>()
    private val forming = ArrayList<Forming>()
    private val hangs = ArrayList<Hang>()
    private val parts = ArrayList<Part>()
    private val rings = ArrayList<Ring>()
    private val rivs = ArrayList<Riv>()
    private val puddles = ArrayList<Puddle>()
    private val stains = ArrayList<Stain>()
    private val ripples = ArrayList<Ripple>()
    private val catchers = HashMap<Any, Catcher>()
    private val catcherList = ArrayList<Catcher>()
    private val batList = ArrayList<Bat>()
    private var batT = 0.4f
    private var batGoal = 2
    private var batGoalT = 6f
    private var stamp = 0

    /** Whether drops fall from the top at all (the Blood rain switch). */
    var rain = true
    /** Whether bats fly across (the Flying bats switch). */
    var batsOn = true

    /** How far the blood on the lyrics has risen, 0 to 1: see BloodCatchers.textLevel. */
    var textLevel = 0f; private set

    /** True while the system asks for no animation: nothing moves, nothing is drawn but the edge. */
    var reduce = false

    // Reused drawing objects, so a frame allocates as little as it can.
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    private val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val path = Path()
    private val clip = Path()
    private val oval = RectF()
    private val src = Rect()

    // ── Measuring ─────────────────────────────────────────────────────────────

    /**
     * Takes this round's measurements: the screen in dp, the catchers on it,
     * the progress line if one shows, and the player's state.
     */
    fun measure(
        width: Float, height: Float, boxes: List<CatcherBox>, track: RectF?,
        progress: Float, volume: Float, playing: Boolean,
    ) {
        if (width != W || height != H) { W = width; H = height; seedBand() }
        stamp++
        for (b in boxes) {
            var c = catchers[b.key]
            if (c == null) {
                if (catchers.size > 140) continue
                c = Catcher(); catchers[b.key] = c
            }
            c.x = b.x; c.y = b.y; c.w = b.w; c.h = b.h; c.rad = b.rad; c.seen = stamp; c.text = b.text
            val v = b.visible
            if (v != null) { c.vis.set(v); c.hasVis = true } else c.hasVis = false
            c.round = b.round || (c.rad >= min(c.w, c.h) / 2 - 1 && abs(c.w - c.h) < 4)
        }
        catchers.entries.removeAll { it.value.seen != stamp }
        catcherList.clear(); catcherList.addAll(catchers.values)
        this.track = track
        // A progress line along the bottom edge has the floor just above it,
        // so the blood that pools on the floor runs into it.
        floorY = if (track != null && track.bottom >= H - 8) min(H - 2, track.top - 1) else H - 2
        pct = clamp(progress, 0f, 100f)
        vol = clamp(volume, 0f, 100f)
        isPlaying = playing
    }

    /** The top (or bottom) of a catcher's shape in the column at u, as a share of its height. */
    private fun prof(c: Catcher, u: Float, top: Boolean): Float {
        if (c.round) {
            val q = sqrt(max(0f, 0.25f - (u - 0.5f) * (u - 0.5f)))
            return if (top) 0.5f - q else 0.5f + q
        }
        return if (top) 0f else 1f
    }

    // ── The red edge along the top ────────────────────────────────────────────

    private fun seedBand() {
        tips.clear()
        var x = 8 + rnd() * 30
        while (x < W - 8) { tips += Tip(x, 5 + rnd() * 13, 4 + rnd() * 5); x += 45 + rnd() * 95 }
    }

    private fun base(x: Float) = 12 + 4 * sin(x / 43 + phase) + 2.2f * sin(x / 15 + phase * 2)

    private fun bandY(x: Float): Float {
        var y = base(x)
        for (tp in tips) {
            val d = abs(x - tp.x)
            if (d < tp.w) y = max(y, base(tp.x) + tp.len * sqrt(1 - (d / tp.w) * (d / tp.w)))
        }
        return y
    }

    // ── Simulation ────────────────────────────────────────────────────────────

    fun step(dtIn: Float) {
        val dt = clamp(dtIn, 0f, 0.033f)
        t += dt
        if (reduce) { drops.clear(); forming.clear(); parts.clear(); rivs.clear(); hangs.clear(); batList.clear(); return }
        if (W <= 0f) return
        val rate = if (!rain) 0f else if (isPlaying) (vol / 100) * (0.25f + (3.4f * pct) / 100) else 0.04f
        acc += rate * dt
        while (acc >= 1) {
            acc -= 1
            if (forming.size < 8 && drops.size < 80) {
                val tip = if (tips.isNotEmpty() && rnd() < 0.75f) tips[Random.nextInt(tips.size)] else null
                forming += Forming(tip?.x ?: (6 + rnd() * (W - 12)), 0f, 0.5f + rnd() * 0.8f, 2.4f + (vol / 100) * 2.4f + rnd() * 1.3f)
            }
        }
        boost = max(0f, boost - dt * 0.8f)
        stepBats(dt)
        for (f in forming) f.t += dt
        forming.removeAll { f ->
            if (f.t < f.grow + 0.2f) false
            else { drops += Drop(f.x, bandY(f.x) + f.r * 1.9f, 0f, 30f, f.r); true }
        }
        for (h in hangs) h.t += dt
        hangs.removeAll { h ->
            if (h.t < h.grow + 0.2f) false
            else { drops += Drop(h.x, h.y + h.r * 1.9f, 0f, 20f, h.r); true }
        }
        // Walk by index: a drop's step can add particles, never drops.
        run {
            var i = 0
            while (i < drops.size) { if (stepDrop(drops[i], dt)) i++ else drops.removeAt(i) }
        }
        run {
            val n = parts.size
            val keep = ArrayList<Part>(n)
            // A particle can add a drop; it can't add a particle.
            for (p in parts) if (stepPart(p, dt)) keep += p
            parts.clear(); parts.addAll(keep)
        }
        val born = ArrayList<Riv>()
        rivs.removeAll { !stepRiv(it, dt, born) }
        rivs.addAll(born)
        var level = 0f
        for (c in catcherList) {
            c.idle += dt
            if (c.idle > 7) c.fill = max(0f, c.fill - dt * 0.3f)
            if (c.text) {
                // Rises while blood keeps landing, sinks slowly once it stops.
                c.lvl = if (c.fill > 0.05f && c.idle < 25) min(1f, c.lvl + dt * 0.28f) else max(0f, c.lvl - dt * 0.05f)
                level = max(level, c.lvl)
            }
            c.trails.removeAll { q ->
                q.age += dt
                if (q.fast) q.a -= dt / 9 else if (q.done && q.age > 22) q.a -= dt / 40
                q.a <= 0
            }
            c.dots.removeAll { q -> q.age += dt; if (q.age > 15) q.a -= dt / 35; q.a <= 0 }
            c.waves.removeAll { q -> q.t += dt; q.t >= 1.1f }
        }
        rings.removeAll { q -> q.t += dt; q.t >= 0.35f }
        ripples.removeAll { q -> q.t += dt; q.t >= 1.6f }
        puddles.removeAll { !stepPuddle(it, dt) }
        textLevel = level
    }

    private fun stepDrop(d: Drop, dt: Float): Boolean {
        val py = d.y
        d.vy = min(1200f, d.vy + G * dt); d.x += d.vx * dt; d.y += d.vy * dt; d.vx *= 0.995f
        for (c in catcherList) {
            if (d.x <= c.x + 1 || d.x >= c.x + c.w - 1) continue
            var ty = c.y
            if (c.round) ty = c.y + prof(c, (d.x - c.x) / c.w, true) * c.h
            // A part hidden under a bar or off the side of its row catches nothing.
            if (c.hasVis && (ty < c.vis.top - 0.5f || ty > c.vis.bottom || d.x < c.vis.left || d.x > c.vis.right)) continue
            if (py + d.r <= ty + 0.5f && d.y + d.r >= ty) { hit(c, d, ty); return false }
        }
        val tr = track
        if (tr != null && d.x > tr.left && d.x < tr.right && py + d.r <= tr.top + 1 && d.y + d.r >= tr.top) {
            absorb(d.x, d.r, d.vy); return false
        }
        if (py + d.r <= floorY + 0.5f && d.y + d.r >= floorY) { floorHit(d); return false }
        return d.y < H + 30
    }

    private fun stepPart(p: Part, dt: Float): Boolean {
        p.vy += G * dt; p.x += p.vx * dt; p.y += p.vy * dt; p.life += dt
        if (p.vy > 0 && p.y >= p.sy) {
            val c = p.on
            if (c != null) {
                if (p.x > c.x && p.x < c.x + c.w) {
                    if (c.dots.size < 120) c.dots += Dot((p.x - c.x) / c.w, 1 + rnd() * 5, p.r)
                    return false
                }
                drops += Drop(p.x, p.y, p.vx * 0.3f, p.vy, p.r * 0.9f)
                return false
            }
            if (p.kind == Kind.FLOOR) {
                stain(p.x, 1 + p.r, 0.3f)
                val pd = puddleAt(p.x)
                if (pd != null) { pd.vol += 0.02f; pd.waves += Wave(p.x - pd.x, 0f, 0.4f) } else addPuddle(p.x, 0.02f)
            }
            return false
        }
        return p.life < 2
    }

    private fun stepRiv(r: Riv, dt: Float, born: ArrayList<Riv>): Boolean {
        val c = r.on
        // Gone from the screen at the last measure: so is anything running down it.
        if (c.seen != stamp) return false
        r.next -= dt
        if (r.next <= 0) {
            r.next = 0.25f + rnd() * 1.1f
            val roll = rnd()
            r.target = (if (roll < 0.18f) rnd() * 6 else if (roll < 0.35f) 70 + rnd() * 70 else 12 + rnd() * 55) * (0.6f + r.vol * 0.12f)
            r.drift = clamp(r.drift + (rnd() - 0.5f) * 14, -16f, 16f)
        }
        r.v += (r.target - r.v) * min(1f, dt * 3.5f)
        r.y += r.v * dt
        val cw = max(20f, c.w)
        r.u += ((sin(r.y / r.freq + r.wob) * r.amp * 0.12f + r.drift * 0.25f) * r.v * dt) / 10 / cw
        if (r.u < 0.04f && r.drift < 0) r.drift = -r.drift * 0.6f
        if (r.u > 0.96f && r.drift > 0) r.drift = -r.drift * 0.6f
        r.u = clamp(r.u, 0.005f, 0.995f)
        r.trail.hx = r.u; r.trail.hy = r.y
        val lp = r.pts.lastOrNull()
        if (lp != null && hypot((r.u - lp[0]) * cw, r.y - lp[1]) > 2.5f) r.pts += floatArrayOf(r.u, r.y)
        if (!r.split && r.vol > 2.6f && r.y > 18 && rnd() < dt * 0.35f) {
            r.split = true; r.vol *= 0.6f
            born += riv(c, r.u * c.w, r.y, r.vol * 0.7f, if (r.drift < 0) 1 else -1)
        }
        val lim = if (c.round) prof(c, r.u, false) * c.h else c.h
        if (r.y >= lim) {
            r.trail.done = true
            hangs += Hang(c.x + r.u * c.w, c.y + max(r.y, lim), min(4.6f, 1.6f + r.vol * 0.45f), 0f, 0.25f + rnd() * 0.7f)
            return false
        }
        return true
    }

    private fun stepPuddle(p: Puddle, dt: Float): Boolean {
        p.age += dt
        p.waves.removeAll { q -> q.t += dt; q.t >= 1.2f }
        val tr = track
        if (tr != null && tr.top >= floorY - 2 && p.vol > 0) {
            val tx = clamp(p.x, tr.left + 8, tr.right - 8)
            val dx = tx - p.x
            if (abs(dx) > 2) {
                p.vx = clamp((p.vx + sign(dx) * 260 * dt) * 0.985f, -230f, 230f)
                p.x = if (abs(dx) <= abs(p.vx * dt)) tx else p.x + p.vx * dt
                if (abs(p.lastStain - p.x) > 3) { p.lastStain = p.x; stain(p.x, 1 + min(2.5f, p.vol), 0.5f) }
            } else if (p.age > 0.3f) {
                p.pourT += dt
                // Poured into the line: it ripples and glows as the blood goes in.
                while (p.pourT > 0.06f && p.vol > 0) {
                    p.pourT -= 0.06f; p.vol -= 0.1f
                    absorb(p.x + (rnd() - 0.5f) * 4, 1.2f + rnd() * 0.9f, 0f)
                }
            }
        }
        return p.vol > 0.01f
    }

    private fun stepBats(dt: Float) {
        if (bats.isEmpty()) return
        if (!batsOn) { batList.clear(); return }
        batGoalT -= dt
        if (batGoalT <= 0) {
            batGoalT = 5 + rnd() * 10
            val r = rnd()
            batGoal = when {
                r < 0.15f -> 0
                r < 0.45f -> 1 + Random.nextInt(2)
                r < 0.85f -> 3 + Random.nextInt(3)
                else -> 6 + Random.nextInt(4)
            }
        }
        batT -= dt
        if (batT <= 0) {
            batT = 0.25f + rnd() * (if (batList.size < batGoal) 1.6f else 5f)
            if (batList.size < batGoal) {
                val flock = if (rnd() < 0.25f) 2 + Random.nextInt(3) else 1
                val dir = if (rnd() < 0.5f) 1 else -1
                val sprite = Random.nextInt(bats.size)
                val by = 40 + rnd() * H * 0.55f
                var i = 0
                while (i < flock && batList.size < 12) {
                    val h = 26 + rnd().pow(1.6f) * 70
                    val gap = i * (30 + rnd() * 50)
                    batList += Bat(
                        dir = dir, sprite = sprite, h = h, x = if (dir > 0) -140 - gap else W + 140 + gap, y = 0f,
                        by = by + if (i > 0) (rnd() - 0.5f) * 80 else 0f,
                        sp = (70 + rnd() * 230) * (0.6f + h / 120), amp = 8 + rnd() * 70, freq = 0.25f + rnd() * 1.2f,
                        ph = rnd() * 6.28f, drift = (rnd() - 0.5f) * 50, fps = 22 + rnd() * 22, f = rnd() * FRAMES, t = 0f,
                        swoop = if (rnd() < 0.35f) 1 + rnd() * 2.5f else 0f, vy = 0f,
                    )
                    i++
                }
            }
        }
        batList.removeAll { b ->
            b.t += dt; b.f = (b.f + b.fps * dt) % FRAMES
            b.x += b.dir * b.sp * (1 + 0.25f * sin(b.t * 1.7f + b.ph)) * dt
            val ny = b.by + b.drift * b.t + sin(b.t * b.freq * 6.283f + b.ph) * b.amp +
                (if (b.swoop > 0) sin(min(1f, b.t / b.swoop) * PIf) * 120 else 0f)
            b.vy = (ny - b.y) / max(dt, 0.001f); b.y = ny
            if (b.dir > 0) b.x >= W + 200 else b.x <= -200
        }
    }

    // ── Impacts ───────────────────────────────────────────────────────────────

    private fun splash(x: Float, y: Float, r: Float, speed: Float, on: Catcher?, kind: Kind, damp: Boolean) {
        val mx = (1.5f + r * 2.2f + speed / 220) * (if (damp) 0.35f else 1f)
        val n = floor(rnd().pow(1.3f) * mx + (if (rnd() < 0.5f) 1 else 0)).toInt()
        var i = 0
        while (i < n && parts.size < 300) {
            val a = -PIf / 2 + (rnd() - 0.5f) * 2.6f
            val sp = (60 + rnd() * 240) * (0.5f + r / 6) * (0.6f + speed / 1200)
            parts += Part(x, y - 1, cos(a) * sp, sin(a) * sp, 0.6f + rnd() * 1.5f, y, on, kind)
            i++
        }
        if (!damp) rings += Ring(x, y, r)
    }

    private fun hit(c: Catcher, d: Drop, hy: Float) {
        if (c.text) {
            // The lyrics only redden: no streams or spots that would run down
            // over the player's controls below them.
            c.fill += d.r / 4; c.idle = 0f
            splash(d.x, hy, d.r, d.vy, null, Kind.TRACK, true)
            return
        }
        val wet = coat(c) > 3
        c.fill += d.r / 4; c.idle = 0f
        if (wet) c.waves += Wave((d.x - c.x) / c.w, 0f, 0.6f + d.r * 0.15f)
        splash(d.x, hy, d.r, d.vy, c, Kind.OBS, wet)
        if (rnd() < 0.55f) rivs += riv(c, d.x - c.x, hy - c.y, d.r, 0)
    }

    private fun riv(c: Catcher, x: Float, y: Float, vol: Float, side: Int): Riv {
        val u = x / max(20f, c.w)
        val pts = arrayListOf(floatArrayOf(u, y))
        val trail = Trail(pts, u, y, 0.9f + vol * (0.25f + rnd() * 0.25f))
        c.trails += trail
        val live = c.trails.filter { !it.fast }
        if (live.size > 16) (live.firstOrNull { it.done } ?: live.first()).fast = true
        val v = 8 + rnd() * 70
        return Riv(
            on = c, u = u, y = y, v = v, target = v, next = rnd() * 0.6f, vol = vol, pts = pts, trail = trail,
            wob = rnd() * 6.28f, freq = 5 + rnd() * 22, amp = 2 + rnd() * 16,
            drift = if (side != 0) side * (6 + rnd() * 8) else (rnd() - 0.5f) * 18,
        )
    }

    private fun puddleAt(x: Float): Puddle? {
        for (p in puddles) if (p.vol > 0 && abs(p.x - x) < 4 + sqrt(p.vol) * 10) return p
        return null
    }

    private fun addPuddle(x: Float, v: Float) {
        val p = puddleAt(x)
        if (p != null) { p.vol += v; return }
        if (puddles.size < 40) { puddles += Puddle(x, v); return }
        puddles.minByOrNull { abs(it.x - x) }?.let { it.vol += v }
    }

    private fun stain(x: Float, w: Float, a: Float) {
        for (q in stains) if (abs(q.x - x) < 2.5f) { q.w = min(5f, max(q.w, w)); q.a = min(0.75f, q.a + a * 0.25f); return }
        stains += Stain(x, w, a)
        if (stains.size > 700) stains.removeAt(0)
    }

    private fun floorHit(d: Drop) {
        val p = puddleAt(d.x)
        if (p != null) {
            p.waves += Wave(d.x - p.x, 0f, 0.7f + d.r * 0.2f); p.vol += d.r / 4
            splash(d.x, floorY, d.r, d.vy, null, Kind.FLOOR, true)
        } else {
            splash(d.x, floorY, d.r, d.vy, null, Kind.FLOOR, false); addPuddle(d.x, d.r / 4)
        }
        stain(d.x, 1.5f + d.r * 0.4f, 0.35f)
    }

    private fun absorb(x: Float, r: Float, vy: Float) {
        ripples += Ripple(x, 0.8f + r * 0.3f)
        if (ripples.size > 24) ripples.removeAt(0)
        boost = min(1f, boost + 0.1f)
        val tr = track
        if (tr != null && vy > 300) splash(x, tr.top, r * 0.6f, vy * 0.5f, null, Kind.TRACK, true)
    }

    /** A tap, in screen dp: a burst of drops from the finger, and a splat on the smallest thing under it. */
    fun splashAt(x: Float, y: Float) {
        if (reduce || W <= 0f) return
        rings += Ring(x, y, 3.5f)
        val n = 7 + Random.nextInt(15)
        var i = 0
        while (i < n && drops.size < 140) {
            val a = -PIf / 2 + (rnd() - 0.5f) * PIf * 1.7f
            val sp = 110 + rnd() * 340
            drops += Drop(x, y, cos(a) * sp, sin(a) * sp, 0.9f + rnd() * 2.3f)
            i++
        }
        var c: Catcher? = null
        for (k in catcherList) {
            if (x < k.x || x > k.x + k.w || y < k.y || y > k.y + k.h) continue
            if (k.hasVis && !k.vis.contains(x, y)) continue
            if (k.text) continue
            if (c == null || k.w * k.h < c.w * c.h) c = k
        }
        if (c == null) return
        c.idle = 0f; c.fill += 0.4f
        val cw = max(20f, c.w)
        c.dots += Dot((x - c.x) / cw, y - c.y, 4 + rnd() * 3)
        val m = 6 + Random.nextInt(12)
        repeat(m) {
            val a = rnd() * 6.283f
            val dd = 4 + rnd().pow(0.7f) * 30
            c.dots += Dot((x - c.x + cos(a) * dd) / cw, max(1f, y - c.y + sin(a) * dd * 0.8f), 0.7f + rnd() * 2.2f)
        }
        if (c.dots.size > 140) c.dots.subList(0, c.dots.size - 140).clear()
        val k = 1 + Random.nextInt(3)
        repeat(k) { rivs += riv(c, x - c.x + (rnd() - 0.5f) * 10, y - c.y, 2.4f + rnd() * 2, 0) }
    }

    // ── Drawing ───────────────────────────────────────────────────────────────

    private fun coat(c: Catcher) = c.h * 0.72f * (1 - exp(-c.fill / 14))

    private fun paintCatcher(g: Canvas, c: Catcher) {
        val ch = if (c.text) 0f else coat(c)
        if (ch > 0.5f) {
            val n = max(10, (c.w / 8).roundToInt())
            path.rewind(); path.moveTo(c.x, c.y); path.lineTo(c.x + c.w, c.y)
            for (i in 0..n) {
                val xx = c.x + c.w * (1 - i.toFloat() / n)
                path.lineTo(xx, c.y + ch + sin(xx / 9 + c.x) * min(4f, ch / 6) + sin(xx / 23 + t * 0.7f) * min(3f, ch / 8))
            }
            path.close()
            paint.style = Paint.Style.FILL
            paint.shader = LinearGradient(0f, c.y, 0f, c.y + ch + 4, argb(0.5f, 110, 10, 22), argb(0.2f, 209, 26, 63), Shader.TileMode.CLAMP)
            g.drawPath(path, paint)
            paint.shader = null
            stroke.strokeWidth = 1.2f
            for (q in c.waves) for (k in 0 until 3) {
                val rr = q.t * 70 - k * 9
                if (rr <= 0) continue
                stroke.color = argb(0.5f * q.a * (1 - q.t / 1.1f), 255, 140, 160)
                val cx = c.x + q.x * c.w
                oval.set(cx - rr, c.y + 3 - rr * 0.35f, cx + rr, c.y + 3 + rr * 0.35f)
                g.drawOval(oval, stroke)
            }
        }
        for (tr in c.trails) {
            val dk = min(1f, tr.age / 28)
            val ea = tr.a * tr.a * (3 - 2 * tr.a)
            stroke.color = argb(0.8f * ea, (190 - 98 * dk).roundToInt(), (20 - 6 * dk).roundToInt(), (50 - 28 * dk).roundToInt())
            stroke.strokeWidth = tr.w * (1 - 0.25f * dk)
            path.rewind()
            tr.pts.forEachIndexed { i, p ->
                val px = c.x + p[0] * c.w; val py = c.y + p[1]
                if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
            }
            if (!tr.done) path.lineTo(c.x + tr.hx * c.w, c.y + tr.hy)
            g.drawPath(path, stroke)
            if (!tr.done) {
                paint.style = Paint.Style.FILL; paint.color = 0xFFC8183C.toInt()
                g.drawCircle(c.x + tr.hx * c.w, c.y + tr.hy + tr.w * 0.5f, tr.w * 0.95f, paint)
            }
        }
        paint.style = Paint.Style.FILL
        for (q in c.dots) {
            val dk = min(1f, q.age / 25)
            paint.color = argb(0.85f * q.a, (209 - 115 * dk).roundToInt(), (26 - 12 * dk).roundToInt(), (63 - 40 * dk).roundToInt())
            g.drawCircle(c.x + q.x * c.w, c.y + q.y, q.r, paint)
        }
    }

    private fun tear(g: Canvas, x: Float, y: Float, r: Float, vx: Float, vy: Float) {
        val l = r * (1.3f + min(1.8f, hypot(vx, vy) / 420))
        g.save(); g.translate(x, y); g.rotate(Math.toDegrees((atan2(vy, vx) - PIf / 2).toDouble()).toFloat())
        path.rewind(); path.moveTo(0f, -l)
        path.cubicTo(r * 0.85f, -l * 0.3f, r, r * 0.35f, 0f, r)
        path.cubicTo(-r, r * 0.35f, -r * 0.85f, -l * 0.3f, 0f, -l)
        paint.style = Paint.Style.FILL
        paint.shader = RadialGradient(-r * 0.3f, 0f, r * 1.4f, 0xFFF0566F.toInt(), 0xFF9E1029.toInt(), Shader.TileMode.CLAMP)
        g.drawPath(path, paint)
        paint.shader = null
        paint.color = argb(0.55f, 255, 220, 225)
        oval.set(-r * 0.35f - r * 0.2f, -r * 0.05f - r * 0.38f, -r * 0.35f + r * 0.2f, -r * 0.05f + r * 0.38f)
        g.drawOval(oval, paint)
        g.restore()
    }

    private fun hang(g: Canvas, x: Float, ay: Float, r: Float, k: Float, color: Int) {
        val nw = max(0.5f, r * 0.85f * (1 - k * 0.8f))
        val cy = ay + r * (0.85f + k * 1.1f)
        paint.style = Paint.Style.FILL; paint.color = color
        path.rewind(); path.moveTo(x - nw - 1.8f, ay - 0.8f)
        path.quadTo(x - nw, cy - r * 0.6f, x - r, cy)
        oval.set(x - r, cy - r, x + r, cy + r)
        path.arcTo(oval, 180f, -180f)
        path.quadTo(x + nw, cy - r * 0.6f, x + nw + 1.8f, ay - 0.8f)
        path.close()
        g.drawPath(path, paint)
        paint.color = argb(0.45f, 255, 200, 210)
        val ex = x - r * 0.35f; val ey = cy - r * 0.1f
        oval.set(ex - r * 0.18f, ey - r * 0.32f, ex + r * 0.18f, ey + r * 0.32f)
        g.drawOval(oval, paint)
    }

    /** Draws a frame onto [g], already scaled to dp and offset to screen space. */
    fun draw(g: Canvas) {
        if (W <= 0f) return
        for (c in catcherList) {
            if (c.text || (c.fill < 0.02f && c.trails.isEmpty() && c.dots.isEmpty())) continue
            g.save()
            if (c.hasVis) g.clipRect(c.vis)
            val rad = min(c.rad, min(c.h / 2, c.w / 2))
            clip.rewind(); oval.set(c.x, c.y, c.x + c.w, c.y + c.h)
            clip.addRoundRect(oval, rad, rad, Path.Direction.CW)
            g.clipPath(clip)
            paintCatcher(g, c)
            g.restore()
        }
        // The red edge, with its drips.
        paint.style = Paint.Style.FILL
        paint.shader = LinearGradient(0f, 0f, 0f, 32f, 0xFF5E0A18.toInt(), 0xFFA3132F.toInt(), Shader.TileMode.CLAMP)
        path.rewind(); path.moveTo(0f, 0f); path.lineTo(W, 0f)
        var x = W
        while (x >= 0) { path.lineTo(x, bandY(x)); x -= 3 }
        path.lineTo(0f, bandY(0f)); path.close()
        g.drawPath(path, paint)
        paint.shader = null
        if (reduce) return
        for (f in forming) {
            val r = f.r * min(1f, f.t / f.grow)
            if (r > 0.3f) hang(g, f.x, bandY(f.x), r, max(0f, f.t - f.grow) / 0.2f, 0xFFA3132F.toInt())
        }
        for (h in hangs) {
            val r = h.r * min(1f, h.t / h.grow)
            if (r > 0.3f) hang(g, h.x, h.y, r, max(0f, h.t - h.grow) / 0.2f, 0xFFB3122E.toInt())
        }
        drawBats(g)
        for (d in drops) tear(g, d.x, d.y, d.r, d.vx, d.vy)
        paint.style = Paint.Style.FILL; paint.color = 0xFFD11A3F.toInt()
        for (p in parts) {
            val ry = p.r * (1 + min(1.2f, abs(p.vy) / 500))
            g.save(); g.translate(p.x, p.y)
            g.rotate(Math.toDegrees((atan2(p.vy, p.vx) - PIf / 2).toDouble()).toFloat())
            oval.set(-p.r, -ry, p.r, ry); g.drawOval(oval, paint)
            g.restore()
        }
        stroke.strokeWidth = 1.3f
        for (q in rings) {
            val k = q.t / 0.35f
            stroke.color = argb(0.8f * (1 - k), 209, 26, 63)
            val rx = q.r * (1.5f + k * 5); val ry = q.r * (0.5f + k * 1.2f)
            oval.set(q.x - rx, q.y - ry, q.x + rx, q.y + ry)
            g.drawArc(oval, 180f, 180f, false, stroke)
        }
        drawFloor(g)
        drawTrack(g)
    }

    private fun drawBats(g: Canvas) {
        for (b in batList) {
            val im = bats.getOrNull(b.sprite) ?: continue
            val fw = im.width / FRAMES
            val fh = im.height
            val w = (b.h * fw) / fh
            g.save(); g.translate(b.x, b.y); g.scale(b.dir.toFloat(), 1f)
            g.rotate(Math.toDegrees((clamp(atan2(b.vy, b.sp) * 0.6f, -0.5f, 0.5f) * b.dir).toDouble()).toFloat())
            bmpPaint.alpha = ((0.55f + min(0.45f, b.h / 120)) * 255).roundToInt()
            val fi = floor(b.f).toInt().coerceIn(0, FRAMES - 1)
            src.set(fi * fw, 0, fi * fw + fw, fh)
            oval.set(-w / 2, -b.h / 2, w / 2, b.h / 2)
            g.drawBitmap(im, src, oval, bmpPaint)
            g.restore()
        }
    }

    private fun drawFloor(g: Canvas) {
        val fy = floorY
        paint.style = Paint.Style.FILL
        for (q in stains) {
            paint.color = argb(q.a, 122, 12, 30)
            val rx = 3 + q.w; val ry = max(0.8f, q.w * 0.45f)
            oval.set(q.x - rx, fy - 0.3f - ry, q.x + rx, fy - 0.3f + ry)
            g.drawArc(oval, 180f, 180f, true, paint)
        }
        for (p in puddles) {
            if (p.vol <= 0) continue
            val rx = 3 + sqrt(p.vol) * 10; val ry = 1.3f + sqrt(p.vol) * 1.8f
            path.rewind(); path.moveTo(p.x - rx, fy)
            for (i in 0..20) {
                val u = i / 20f
                val xx = p.x - rx + 2 * rx * u
                var yy = fy - ry * sin(PIf * u)
                for (q in p.waves) {
                    val dd = abs(xx - (p.x + q.x))
                    yy -= q.a * exp(-q.t * 3) * cos(dd / 2.6f - q.t * 18) * exp(-dd / 14) * 1.6f
                }
                path.lineTo(xx, min(fy, yy))
            }
            path.close()
            paint.shader = LinearGradient(0f, fy - ry * 2, 0f, fy, 0xFFE0304F.toInt(), 0xFF7A0C1C.toInt(), Shader.TileMode.CLAMP)
            g.drawPath(path, paint)
            paint.shader = null
        }
    }

    private fun drawTrack(g: Canvas) {
        val tr = track ?: return
        val trH = tr.height()
        val w = tr.width() * clamp(pct / 100, 0f, 1f)
        if (w <= 0.5f) return
        g.save()
        clip.rewind(); oval.set(tr.left, tr.top - 3, tr.right, tr.bottom)
        clip.addRoundRect(oval, trH / 2, trH / 2, Path.Direction.CW)
        g.clipPath(clip)
        fun top(xx: Float): Float {
            var y = tr.top + min(1.4f, trH * 0.3f) + sin(xx / 7 - t * 3) * 0.4f
            for (rp in ripples) {
                val dd = abs(xx - rp.x)
                y -= rp.a * exp(-rp.t * 2.4f) * cos(dd / 4.2f - rp.t * 16) * exp(-dd / 30) * 1.8f
            }
            return clamp(y, tr.top - 3, tr.top + trH - 1)
        }
        path.rewind(); path.moveTo(tr.left, tr.bottom)
        var xx = tr.left
        while (xx <= tr.left + w) { path.lineTo(xx, top(xx)); xx += 2 }
        path.lineTo(tr.left + w, top(tr.left + w))
        path.quadTo(tr.left + w + trH * 0.6f, tr.top + trH * 0.5f, tr.left + w, tr.bottom)
        path.close()
        paint.style = Paint.Style.FILL
        paint.shader = LinearGradient(0f, tr.top, 0f, tr.bottom, 0xFFF0405E.toInt(), 0xFF7A0C1C.toInt(), Shader.TileMode.CLAMP)
        g.drawPath(path, paint)
        paint.shader = null
        if (boost > 0.01f) { paint.color = argb(boost * 0.3f, 255, 150, 170); g.drawPath(path, paint) }
        g.restore()
    }
}
