/*
 * The Winter theme's snow and ice (docs/SILVERFY_THEMES.md). One canvas over
 * the whole window: flakes fall at their own terminal speed through gusting
 * wind, settle on whatever they land on, and pile up. A pile is a height per
 * column that slumps to snow's angle of repose, so it mounds, spills off the
 * edges and slides away when it is shaken or grows too heavy. Icicles hang
 * from the top of the window, drip, and shatter when they fall. How hard it
 * snows follows the volume and how far into the song it is. Everything here
 * is drawing; nothing in the page changes.
 */

export interface SnowTargets {
  /** Elements snow settles on, as CSS selectors. */
  ledges: string;
  /** Chrome lying over the page: snow on what's under it is hidden there. */
  covers: string;
}

export interface SnowSource {
  /** 0 to 100. */
  progress(): number;
  /** 0 to 100. */
  volume(): number;
  playing(): boolean;
}

/**
 * Pictures of the ice along the top, rendered as the Winter app icon's is: the
 * rim is a bar of ice under snow that joins itself end to end, and the icicles
 * are six side by side.
 */
export interface IceArt { rim: string; icicles: string }

const ICICLES = 6;
/** How far down the rim the icicles are rooted. */
const ROOT = 4;
const RIM_HEIGHT = 13;

/** Colours as "r, g, b". */
export interface SnowPalette {
  snow: string;
  /** The underside of a pile, and flakes far away. */
  shade: string;
  ice: string;
}

export const WINTER_NIGHT: SnowPalette = { snow: '246, 251, 255', shade: '158, 196, 232', ice: '176, 226, 255' };

interface Flake { x: number; y: number; vx: number; vy: number; r: number; z: number; ph: number; spin: number; rot: number; art: number; land: number }
interface Clump { x: number; y: number; vx: number; vy: number; r: number; life: number; from: Pile | null }
interface Shard { x: number; y: number; vx: number; vy: number; rot: number; spin: number; s: number; life: number; bounced: number }
interface Icicle { x: number; len: number; max: number; art: number; drip: number }
interface Falling { x: number; y: number; vy: number; len: number; art: number; rot: number; spin: number }
interface Bloom { x: number; y: number; t: number; rot: number; size: number }
interface Rect { x: number; y: number; w: number; h: number }
interface Pile extends Rect {
  /** Snow depth per column, and how far the surface under it drops below the top (rounded corners). */
  snow: Float32Array;
  drop: Float32Array;
  rad: number;
  outset: number;
  max: number;
  spill: [number, number];
  speed: number;
  seen: number;
  cover: boolean;
  hidden: boolean;
  /** The carousel it scrolls in, and the part of the window that shows. */
  scroller: Element | null;
  left: number;
  right: number;
}

const COL = 3;
const G = 900;
/** Rise per pixel at which snow starts to slump: about 40 degrees. */
const REPOSE = 0.84;
const MAX_PILES = 70;
const clamp = (v: number, lo: number, hi: number) => Math.max(lo, Math.min(hi, v));
const rnd = (lo: number, hi: number) => lo + Math.random() * (hi - lo);

export class SnowEngine {
  private readonly ctx: CanvasRenderingContext2D;
  private W = 0;
  private H = 0;
  private t = 0;
  private raf = 0;
  private last = 0;
  private lastMeasure = 0;
  private wind = 0;
  private gust = 0;
  private gustGoal = 0;
  private gustT = 2;
  /** 0 to 1: how hard it snows. */
  private storm = 0.4;
  private stormGoal = 0.4;
  private flakes: Flake[] = [];
  private clumps: Clump[] = [];
  private shards: Shard[] = [];
  private icicles: Icicle[] = [];
  private readonly rim = new Image();
  private readonly icicleArt = new Image();
  private falling: Falling[] = [];
  private blooms: Bloom[] = [];
  private piles = new Map<Element, Pile>();
  private floor: Pile | null = null;
  private covers: Rect[] = [];
  private art: HTMLCanvasElement[] = [];
  private pointer = { x: -999, y: -999, vx: 0, vy: 0, at: 0 };
  private readonly reduce = window.matchMedia('(prefers-reduced-motion: reduce)').matches;

  constructor(
    private readonly canvas: HTMLCanvasElement,
    /** A still layer for the frost in the window's corners, painted only when the window changes size. */
    private readonly frost: HTMLCanvasElement,
    private readonly targets: SnowTargets,
    private readonly source: SnowSource,
    ice: IceArt,
    private palette: SnowPalette = WINTER_NIGHT,
  ) {
    const ctx = canvas.getContext('2d');
    if (!ctx) throw new Error('No 2D canvas');
    this.ctx = ctx;
    this.rim.src = ice.rim;
    this.icicleArt.src = ice.icicles;
  }

  start(): void {
    window.addEventListener('scroll', this.onScroll, true);
    window.addEventListener('resize', this.onScroll);
    if (!this.reduce) {
      window.addEventListener('pointerdown', this.onDown, true);
      window.addEventListener('pointermove', this.onMove, { capture: true, passive: true });
    }
    this.last = performance.now();
    const loop = (now: number) => {
      const dt = clamp((now - this.last) / 1000, 0, 0.033);
      this.last = now;
      const due = now - this.lastMeasure > 120;
      if (due) { this.lastMeasure = now; this.measure(); }
      if (!this.reduce) this.step(dt);
      // Reduced motion keeps the settled snow and drops everything that moves.
      if (!this.reduce || due) this.draw();
      this.raf = requestAnimationFrame(loop);
    };
    this.raf = requestAnimationFrame(loop);
  }

  stop(): void {
    cancelAnimationFrame(this.raf);
    window.removeEventListener('scroll', this.onScroll, true);
    window.removeEventListener('resize', this.onScroll);
    window.removeEventListener('pointerdown', this.onDown, true);
    window.removeEventListener('pointermove', this.onMove, true);
  }

  setPalette(palette: SnowPalette): void {
    this.palette = palette;
    this.art = [];
    this.paintFrost();
  }

  private readonly onScroll = () => { this.lastMeasure = 0; };

  private readonly onMove = (e: PointerEvent) => {
    const p = this.pointer, now = performance.now(), dt = Math.max(8, now - p.at) / 1000;
    if (now - p.at < 120) {
      p.vx = clamp((e.clientX - p.x) / dt, -1400, 1400);
      p.vy = clamp((e.clientY - p.y) / dt, -1400, 1400);
    }
    p.x = e.clientX; p.y = e.clientY; p.at = now;
  };

  private readonly onDown = (e: PointerEvent) => this.knock(e.clientX, e.clientY);

  // ── Measuring ─────────────────────────────────────────────────────────────

  private measure(): void {
    const W = window.innerWidth, H = window.innerHeight;
    if (W !== this.W || H !== this.H) {
      const dpr = Math.min(2, window.devicePixelRatio || 1);
      this.W = W; this.H = H;
      for (const c of [this.canvas, this.frost]) {
        c.width = Math.round(W * dpr); c.height = Math.round(H * dpr);
        c.style.width = `${W}px`; c.style.height = `${H}px`;
      }
      this.ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
      this.floor = this.pile({ x: 0, y: H, w: W, h: 40 }, 0, clamp(H * 0.03, 14, 30));
      this.flakes = [];
      this.hangIcicles();
      this.paintFrost();
    }
    const stamp = performance.now();
    const coverEls = [...document.querySelectorAll(this.targets.covers)];
    this.covers = coverEls.map((el) => el.getBoundingClientRect()).filter((r) => r.width > 4 && r.right > 0 && r.left < W)
      .map((r) => ({ x: r.left, y: r.top, w: r.width, h: r.height }));
    for (const el of document.querySelectorAll(this.targets.ledges)) {
      let r: DOMRect = el.getBoundingClientRect();
      let p = this.piles.get(el);
      if (p?.outset) r = new DOMRect(r.left - p.outset, r.top - p.outset, r.width + p.outset * 2, r.height + p.outset * 2);
      if (r.width < 24 || r.height < 14 || r.bottom < 0 || r.top > H || r.right < 0 || r.left > W) continue;
      if (!p || Math.abs(p.w - r.width) > COL) {
        if (!p && this.piles.size >= MAX_PILES) continue;
        const style = getComputedStyle(el), br = style.getPropertyValue('--snow-radius') || style.borderTopLeftRadius;
        // A pane drawn past its element's box (::before) says how far with --snow-outset.
        const outset = parseFloat(style.getPropertyValue('--snow-outset')) || 0;
        if (!p?.outset && outset) r = new DOMRect(r.left - outset, r.top - outset, r.width + outset * 2, r.height + outset * 2);
        const half = Math.min(r.width, r.height) / 2;
        const rad = Math.min(half, br.includes('%') ? (parseFloat(br) / 50) * half : parseFloat(br) || 0);
        p = this.pile({ x: r.left, y: r.top, w: r.width, h: r.height }, rad, clamp(4 + r.width * 0.035, 5, 15));
        p.cover = coverEls.some((c) => c === el || c.contains(el));
        p.outset = outset;
        p.scroller = this.scrollerOf(el);
        if (this.reduce) p.snow.fill(p.max * 0.45);
        this.piles.set(el, p);
      }
      // A pile that is jerked about by scrolling sheds some of its snow.
      const speed = r.top - p.y;
      if (Math.abs(speed - p.speed) > 34 && p.seen > 0) this.shake(p, 0.22);
      p.speed = speed;
      p.x = r.left; p.y = r.top; p.h = r.height; p.seen = stamp;
      if (p.scroller) {
        const s = p.scroller.getBoundingClientRect();
        p.left = s.left; p.right = s.left + p.scroller.clientWidth;
      }
      p.hidden = this.isHidden(el, r);
    }
    for (const [el, p] of this.piles) {
      if (p.seen === stamp) continue;
      this.piles.delete(el);
      if (!this.reduce && !p.hidden) this.collapse(p);
    }

    const playing = this.source.playing();
    const vol = clamp(this.source.volume(), 0, 100) / 100, pct = clamp(this.source.progress(), 0, 100) / 100;
    this.stormGoal = playing ? 0.35 + 0.35 * vol + 0.3 * pct : 0.22;
  }

  private scrollerOf(el: Element): Element | null {
    for (let e = el.parentElement; e; e = e.parentElement) if (e.scrollWidth > e.clientWidth + 1 && getComputedStyle(e).overflowX !== 'visible') return e;
    return null;
  }

  /** Whether something else (the full-screen player, a dialog) lies over the whole of an element's top edge. */
  private isHidden(el: Element, r: DOMRect): boolean {
    let tested = 0;
    for (const u of [0.15, 0.5, 0.85]) {
      const hit = document.elementFromPoint(r.left + r.width * u, r.top + 6);
      if (!hit) continue;
      tested++;
      if (el.contains(hit) || hit.contains(el) || el.parentElement?.contains(hit)) return false;
    }
    return tested > 0;
  }

  private pile(r: Rect, rad: number, max: number): Pile {
    const n = Math.max(2, Math.ceil(r.w / COL));
    const drop = new Float32Array(n);
    for (let i = 0; i < n; i++) {
      const edge = Math.min((i + 0.5) * COL, r.w - (i + 0.5) * COL);
      if (edge < rad) drop[i] = rad - Math.sqrt(Math.max(0, rad * rad - (rad - edge) ** 2));
    }
    return { ...r, snow: new Float32Array(n), drop, rad, outset: 0, max, spill: [0, 0], speed: 0, seen: 0, cover: false, hidden: false, scroller: null, left: 0, right: this.W };
  }

  // ── Simulation ────────────────────────────────────────────────────────────

  private step(dt: number): void {
    this.t += dt;
    this.storm += (this.stormGoal - this.storm) * Math.min(1, dt * 0.6);
    this.gustT -= dt;
    if (this.gustT <= 0) {
      this.gustT = rnd(2.5, 7);
      this.gustGoal = Math.random() < 0.45 ? 0 : (Math.random() < 0.5 ? -1 : 1) * rnd(40, 90 + 170 * this.storm);
    }
    this.gust += (this.gustGoal - this.gust) * Math.min(1, dt * 0.9);
    this.wind = this.gust + 16 * Math.sin(this.t * 0.31) + 9 * Math.sin(this.t * 0.83 + 2);
    const fade = Math.exp(-dt * 6);
    this.pointer.vx *= fade; this.pointer.vy *= fade;

    const piles = [...this.piles.values()].filter((p) => !p.hidden);
    this.stepFlakes(dt, piles);
    for (const p of piles) this.settle(p, dt);
    if (this.floor) { this.settle(this.floor, dt); this.blow(this.floor, dt); }
    this.clumps = this.clumps.filter((c) => this.stepClump(c, dt, piles));
    this.stepIce(dt, piles);
    for (const b of this.blooms) b.t += dt;
    this.blooms = this.blooms.filter((b) => b.t < 1.5);
  }

  private spawn(anywhere: boolean): Flake {
    // Most flakes are far off: small, slow and faint. Only the near ones settle.
    const z = Math.random() ** 1.5, r = 0.7 + z * 2.7 + (z > 0.8 ? Math.random() * 1.6 : 0);
    const lead = clamp(-this.wind * 2.2, -this.W * 0.5, this.W * 0.5);
    return {
      x: rnd(Math.min(0, lead) - 20, this.W + Math.max(0, lead) + 20), y: anywhere ? rnd(-20, this.H) : rnd(-60, -8),
      vx: this.wind, vy: 30 + z * 60, r, z, ph: rnd(0, 6.28), spin: rnd(-1.4, 1.4), rot: rnd(0, 6.28), art: Math.floor(Math.random() * 3),
      // How far down it starts to settle: without this the first row of artwork would shelter everything below.
      land: Math.random() * this.H * 0.85,
    };
  }

  private stepFlakes(dt: number, piles: Pile[]): void {
    const goal = Math.round(clamp((this.W * this.H) / 3300, 110, 440) * (0.45 + 0.95 * this.storm));
    const first = this.flakes.length === 0;
    if (first) while (this.flakes.length < goal) this.flakes.push(this.spawn(true));
    for (let i = 0; i < 4 && this.flakes.length < goal; i++) this.flakes.push(this.spawn(false));
    const p = this.pointer;
    const pushing = Math.abs(p.vx) + Math.abs(p.vy) > 60;
    this.flakes = this.flakes.filter((f) => {
      // Air drags a flake towards the wind's speed and its own terminal fall; light ones follow sooner.
      const swirl = Math.sin(f.y / 170 + this.t * 0.7) * 22 + Math.sin(this.t * (1.1 + f.spin * 0.3) + f.ph) * 18;
      const air = (this.wind + swirl) * (0.35 + 0.65 * f.z);
      const fall = (26 + 26 * f.r) * (0.85 + 0.3 * this.storm) + Math.cos(this.t * 1.7 + f.ph) * 9;
      const k = Math.min(1, dt * (4.2 - f.z * 2.2));
      f.vx += (air - f.vx) * k; f.vy += (fall - f.vy) * k;
      if (pushing) {
        const dx = f.x - p.x, dy = f.y - p.y, d2 = dx * dx + dy * dy;
        if (d2 < 14400) { const q = (1 - d2 / 14400) * dt * 7 * (0.4 + f.z); f.vx += p.vx * q; f.vy += p.vy * q; }
      }
      const py = f.y;
      f.x += f.vx * dt; f.y += f.vy * dt; f.rot += f.spin * dt;
      if (f.z > 0.32) {
        for (const c of piles) if (c.y > f.land && this.landsOn(c, f.x, py, f.y)) { this.deposit(c, f.x, f.r * f.r * 7); return false; }
      }
      if (this.floor && f.y > this.H - 40 && this.landsOn(this.floor, f.x, py, f.y)) { this.deposit(this.floor, f.x, f.r * f.r * 2.4); return false; }
      return f.y < this.H + 20 && f.x > -this.W * 0.6 && f.x < this.W * 1.6;
    });
    if (this.flakes.length > goal + 40) this.flakes.length = goal + 40;
  }

  private top(p: Pile, i: number): number { return p.y + (p.drop[i] ?? 0) - (p.snow[i] ?? 0); }

  private landsOn(p: Pile, x: number, y0: number, y1: number): boolean {
    if (x < p.x || x >= p.x + p.w || x < p.left || x > p.right) return false;
    if (y1 < p.y - p.max * 1.6 || y0 > p.y + p.rad + 4) return false;
    if (!p.cover && this.covered(x, p.y)) return false;
    const top = this.top(p, Math.floor((x - p.x) / COL));
    return y0 <= top + 1.5 && y1 >= top;
  }

  private covered(x: number, y: number): boolean {
    return this.covers.some((c) => x > c.x && x < c.x + c.w && y > c.y && y < c.y + c.h);
  }

  /** Adds [area] square pixels of snow around x. */
  private deposit(p: Pile, x: number, area: number): void {
    const n = p.snow.length, at = Math.floor((x - p.x) / COL), add = area / COL / 11;
    for (let k = -5; k <= 5; k++) {
      const i = at + k;
      if (i < 0 || i >= n) continue;
      const room = clamp(1.25 - (p.snow[i] ?? 0) / p.max, 0, 1);
      p.snow[i] = (p.snow[i] ?? 0) + add * room;
    }
  }

  /** Slumps a pile towards its angle of repose, spills what passes its ends, and lets it go when it's too heavy. */
  private settle(p: Pile, dt: number): void {
    const { snow, drop } = p, n = snow.length, step = REPOSE * COL, rate = Math.min(0.45, dt * 14);
    const flow = (i: number, j: number) => {
      const over = (snow[i]! - drop[i]!) - (snow[j]! - drop[j]!) - step;
      if (over <= 0 || snow[i]! <= 0) return;
      const m = Math.min(snow[i]!, over * rate);
      snow[i]! -= m; snow[j]! += m;
    };
    for (let i = 0; i < n - 1; i++) { flow(i, i + 1); flow(i + 1, i); }
    let sum = 0;
    for (let i = 0; i < n; i++) { snow[i] = Math.max(0, snow[i]! - dt * 0.035); sum += snow[i]!; }
    if (p === this.floor) return;
    for (const side of [0, 1] as const) {
      const i = side ? n - 1 : 0, m = Math.max(0, snow[i]! - step) * rate;
      snow[i]! -= m; p.spill[side] += m * COL;
      if (p.spill[side] > 9) {
        p.spill[side] = 0;
        this.clump(side ? p.x + p.w + 1 : p.x - 1, p.y + p.rad * 0.6, side ? 14 : -14, 0, rnd(1.3, 2.3), p);
      }
    }
    if (sum / n > p.max * 0.9 && Math.random() < dt * 0.35) this.slide(p);
  }

  /** Strong wind carries the floor's snow along it, which is what builds drifts. */
  private blow(p: Pile, dt: number): void {
    const force = Math.abs(this.wind) - 45;
    if (force <= 0) return;
    const n = p.snow.length, dir = this.wind > 0 ? 1 : -1, k = Math.min(0.3, force * dt * 0.02);
    for (let q = 0; q < n; q++) {
      const i = dir > 0 ? n - 1 - q : q, j = i + dir;
      const lift = k * p.snow[i]! * (0.5 + 0.5 * Math.sin(i * 0.11 + this.t * 0.2));
      p.snow[i]! -= lift;
      if (j >= 0 && j < n) p.snow[j]! += lift;
    }
    if (Math.random() < force * dt * 0.05) {
      const i = Math.floor(Math.random() * n);
      if (p.snow[i]! > 3) this.clump(i * COL, this.top(p, i) - 2, this.wind * 1.1, -rnd(20, 70), rnd(0.6, 1.3), p);
    }
  }

  private clump(x: number, y: number, vx: number, vy: number, r: number, from: Pile | null): void {
    if (this.clumps.length < 420) this.clumps.push({ x, y, vx, vy, r, life: 0, from });
  }

  /** A stretch of the pile breaks loose at once: a small avalanche off its nearer end. */
  private slide(p: Pile): void {
    const n = p.snow.length, len = Math.floor(n * rnd(0.35, 0.65)), left = Math.random() < 0.5, from = left ? 0 : n - len;
    for (let i = from; i < from + len; i++) {
      const h = p.snow[i]!;
      p.snow[i] = h * 0.18;
      if (h > 1.5) this.clump(p.x + i * COL, this.top(p, i) - h * 0.5, (left ? -1 : 1) * rnd(20, 90), rnd(-30, 10), clamp(h * 0.22, 0.9, 3.2), p);
    }
  }

  /** What held the pile is gone (another page opened), so all of it comes down. */
  private collapse(p: Pile): void {
    for (let i = 0; i < p.snow.length; i += 2) {
      const h = p.snow[i]!, x = p.x + i * COL, y = this.top(p, i) + h * 0.5;
      if (h > 1 && y > 0 && y < this.H && x > p.left && x < p.right) this.clump(x, y, rnd(-14, 14), rnd(0, 40), clamp(h * 0.26, 0.8, 3.2), null);
    }
  }

  private shake(p: Pile, share: number): void {
    for (let i = 0; i < p.snow.length; i++) {
      const h = p.snow[i]!;
      if (h < 0.8) continue;
      const lost = h * share * rnd(0.6, 1.3);
      p.snow[i] = Math.max(0, h - lost);
      if (Math.random() < 0.55) this.clump(p.x + i * COL, this.top(p, i) - 2, rnd(-60, 60) + this.wind * 0.3, -rnd(20, 130), clamp(lost * 0.35, 0.6, 2.6), p);
    }
  }

  private stepClump(c: Clump, dt: number, piles: Pile[]): boolean {
    c.life += dt;
    // Powder is light: it falls hard at first, then drag holds it.
    const drag = Math.min(1, dt * (2.6 / c.r + 0.5));
    c.vx += (this.wind * 0.5 - c.vx) * drag; c.vy += G * dt - c.vy * drag;
    const py = c.y;
    c.x += c.vx * dt; c.y += c.vy * dt;
    if (c.vy > 0) {
      for (const p of piles) {
        if (p === c.from && c.life < 0.5) continue;
        if (this.landsOn(p, c.x, py, c.y)) { this.deposit(p, c.x, c.r * c.r * 3.1); return false; }
      }
      if (this.floor && this.landsOn(this.floor, clamp(c.x, 0, this.W - 1), py, c.y)) { this.deposit(this.floor, c.x, c.r * c.r * 3.1); return false; }
    }
    return c.y < this.H + 20 && c.life < 6;
  }

  // ── Ice ───────────────────────────────────────────────────────────────────

  private hangIcicles(): void {
    this.icicles = [];
    // Long at the window's corners, short in the middle, where the page's titles are.
    // On a phone the corners hold the menu and close buttons, so they stay short there too.
    const long = this.W < 484 ? 7 : clamp(this.H * 0.06, 26, 54);
    let x = rnd(4, 14);
    while (x < this.W - 4) {
      const edge = Math.abs(x / this.W - 0.5) * 2, max = 4 + rnd(5, 13) + edge ** 3 * rnd(long * 0.4, long);
      this.icicles.push({ x, len: max * rnd(0.55, 0.95), max, art: Math.floor(Math.random() * ICICLES), drip: rnd(1, 14) });
      // In clusters, as meltwater gathers.
      x += Math.random() < 0.55 ? rnd(8, 13) : rnd(18, 34) + (1 - edge) * rnd(4, 26);
    }
  }

  private stepIce(dt: number, piles: Pile[]): void {
    for (const c of this.icicles) {
      c.len = Math.min(c.max, c.len + dt * 0.55);
      c.drip -= dt;
      if (c.drip <= 0) {
        c.drip = rnd(5, 20);
        if (c.len > 12) this.shards.push({ x: c.x, y: ROOT + c.len + 2, vx: 0, vy: 10, rot: 0, spin: 0, s: 1.3, life: 0, bounced: 9 });
      }
      if (c.len > 26 && c.len >= c.max && Math.random() < dt * 0.012) this.snap(c);
    }
    this.falling = this.falling.filter((f) => {
      f.vy += G * 1.3 * dt; f.y += f.vy * dt; f.rot += f.spin * dt;
      const tip = f.y + f.len;
      for (const p of piles) if (f.x > p.x && f.x < p.x + p.w && f.y < p.y && tip >= p.y && (p.cover || !this.covered(f.x, p.y))) { this.shatter(f, p.y); this.shake(p, 0.35); return false; }
      if (tip >= this.H - 6) { this.shatter(f, this.H - 6); return false; }
      return true;
    });
    this.shards = this.shards.filter((s) => {
      s.life += dt; s.vy += G * dt; s.rot += s.spin * dt;
      const py = s.y;
      s.x += s.vx * dt; s.y += s.vy * dt;
      let ground = this.H - 4;
      for (const p of piles) if (s.x > p.x && s.x < p.x + p.w && py <= p.y && s.y >= p.y) ground = Math.min(ground, p.y);
      if (s.y >= ground) {
        if (s.bounced > 2) return false;
        s.bounced++; s.y = ground - 0.5; s.vy *= -0.38; s.vx *= 0.7; s.spin *= 0.6;
      }
      return s.life < 1.8;
    });
  }

  private snap(c: Icicle): void {
    this.falling.push({ x: c.x, y: ROOT, vy: 0, len: c.len, art: c.art, rot: 0, spin: rnd(-0.25, 0.25) });
    c.len = 2;
  }

  private shatter(f: Falling, y: number): void {
    const n = Math.round(clamp(f.len * 0.5, 7, 24));
    for (let i = 0; i < n && this.shards.length < 160; i++) {
      const a = rnd(-Math.PI * 0.95, -Math.PI * 0.05), v = rnd(60, 300);
      this.shards.push({ x: f.x, y: y - 2, vx: Math.cos(a) * v, vy: Math.sin(a) * v, rot: rnd(0, 6), spin: rnd(-14, 14), s: rnd(1.4, 4.4), life: 0, bounced: 0 });
    }
  }

  /** A press: a frost crystal blooms, powder flies, nearby icicles snap, and the thing under it drops its snow. */
  private knock(x: number, y: number): void {
    this.blooms.push({ x, y, t: 0, rot: rnd(0, 1), size: rnd(26, 40) });
    if (this.blooms.length > 8) this.blooms.shift();
    for (let i = 0; i < 16; i++) { const a = rnd(0, 6.28), v = rnd(40, 210); this.clump(x, y, Math.cos(a) * v, Math.sin(a) * v - 60, rnd(0.6, 1.7), null); }
    for (const f of this.flakes) {
      const dx = f.x - x, dy = f.y - y, d = Math.hypot(dx, dy);
      if (d < 150 && d > 1) { const k = (1 - d / 150) * 340; f.vx += (dx / d) * k; f.vy += (dy / d) * k; }
    }
    for (const c of this.icicles) if (Math.abs(c.x - x) < 34 && y < c.len + 46 && c.len > 5) this.snap(c);
    for (const p of this.piles.values()) if (!p.hidden && x > p.x - 4 && x < p.x + p.w + 4 && y > p.y - p.max - 6 && y < p.y + p.h) this.shake(p, 0.75);
    const fl = this.floor;
    if (fl && y > this.H - fl.max - 24) for (let i = 0; i < fl.snow.length; i++) {
      const d = Math.abs(i * COL - x);
      if (d < 46 && fl.snow[i]! > 1) { const lost = fl.snow[i]! * 0.7 * (1 - d / 46); fl.snow[i]! -= lost; this.clump(i * COL, this.top(fl, i), (i * COL - x) * 3, -rnd(80, 260), clamp(lost * 0.3, 0.6, 2.6), null); }
    }
  }

  // ── Drawing ───────────────────────────────────────────────────────────────

  private draw(): void {
    const g = this.ctx, { snow, shade } = this.palette;
    g.clearRect(0, 0, this.W, this.H);
    if (!this.art.length) this.art = [0, 1, 2].map((k) => this.flakeArt(k));

    for (const layer of [0, 1]) {
      g.fillStyle = layer ? `rgba(${snow}, 0.8)` : `rgba(${shade}, 0.5)`;
      g.beginPath();
      for (const f of this.flakes) {
        if (f.r > 2.7 || (f.z > 0.3) !== (layer === 1)) continue;
        g.moveTo(f.x + f.r, f.y); g.arc(f.x, f.y, f.r * 0.85, 0, 6.283);
      }
      g.fill();
    }
    for (const f of this.flakes) {
      const art = f.r > 2.7 ? this.art[f.art] : undefined;
      if (!art) continue;
      const s = f.r * 4.2;
      g.save(); g.translate(f.x, f.y); g.rotate(f.rot); g.globalAlpha = 0.92; g.drawImage(art, -s / 2, -s / 2, s, s); g.restore();
    }

    // Snow on the page is hidden where the sidebar or the player lies over it.
    g.save();
    if (this.covers.length) {
      g.beginPath(); g.rect(0, 0, this.W, this.H);
      for (const c of this.covers) g.roundRect(c.x, c.y, c.w, c.h, c.h < 100 ? c.h / 2 : 0);
      g.clip('evenodd');
    }
    for (const p of this.piles.values()) if (!p.cover && !p.hidden) this.drawPile(p);
    g.restore();
    for (const p of this.piles.values()) if (p.cover && !p.hidden) this.drawPile(p);
    if (this.floor) this.drawPile(this.floor);

    g.fillStyle = `rgba(${snow}, 0.92)`;
    g.beginPath();
    for (const c of this.clumps) { g.moveTo(c.x + c.r, c.y); g.arc(c.x, c.y, c.r, 0, 6.283); }
    g.fill();
    this.drawIce();
    for (const b of this.blooms) this.drawBloom(b);
  }

  private drawPile(p: Pile): void {
    const g = this.ctx, n = p.snow.length, { snow, shade } = this.palette;
    const x = (i: number) => p.x + clamp((i + 0.5) * COL, 0, p.w), low = p.y + p.rad;
    const cut = p.x < p.left || p.x + p.w > p.right;
    if (cut) { g.save(); g.beginPath(); g.rect(p.left, 0, p.right - p.left, this.H); g.clip(); }
    // Each unbroken run of snow is a shape of its own, so bare gaps stay bare.
    for (let i = 0; i < n; i++) {
      if (p.snow[i]! < 0.2) continue;
      let j = i, peak = 0;
      while (j < n && p.snow[j]! >= 0.2) { peak = Math.max(peak, p.snow[j]!); j++; }
      const base = (k: number) => p.y + p.drop[k]! + Math.min(1.5, p.snow[k]! * 0.3);
      g.beginPath();
      g.moveTo(x(i) - 1, base(i));
      for (let k = i; k < j; k++) {
        const a = p.snow[Math.max(0, k - 1)]!, b = p.snow[k]!, c = p.snow[Math.min(n - 1, k + 1)]!;
        g.lineTo(x(k), p.y + p.drop[k]! - (a + b * 2 + c) / 4);
      }
      g.lineTo(x(j - 1) + 1, base(j - 1));
      for (let k = j - 1; k >= i; k--) g.lineTo(x(k), base(k));
      g.closePath();
      const fill = g.createLinearGradient(0, p.y - peak, 0, Math.max(p.y + 2, Math.min(low, p.y + 8)));
      fill.addColorStop(0, `rgba(${snow}, 0.98)`); fill.addColorStop(0.55, `rgba(${snow}, 0.94)`); fill.addColorStop(1, `rgba(${shade}, 0.9)`);
      g.fillStyle = fill; g.fill();
      i = j;
    }
    if (cut) g.restore();
  }

  private drawIcicle(art: number, x: number, y: number, len: number): void {
    const img = this.icicleArt, cell = img.naturalWidth / ICICLES, w = 2.6 + len * 0.17;
    if (img.complete && cell) this.ctx.drawImage(img, art * cell, 0, cell, img.naturalHeight, x - w, y, w * 2, len);
  }

  private drawIce(): void {
    const g = this.ctx, { ice } = this.palette, rim = this.rim;
    for (const c of this.icicles) this.drawIcicle(c.art, c.x, ROOT, c.len + 4);
    for (const f of this.falling) {
      g.save(); g.translate(f.x, f.y); g.rotate(f.rot); this.drawIcicle(f.art, 0, 0, f.len); g.restore();
    }
    if (rim.complete && rim.naturalWidth) {
      const w = (RIM_HEIGHT * rim.naturalWidth) / rim.naturalHeight;
      for (let x = 0; x < this.W; x += w) g.drawImage(rim, x, 0, w, RIM_HEIGHT);
    }
    for (const s of this.shards) {
      g.fillStyle = `rgba(${ice}, ${(0.9 * (1 - s.life / 1.8)).toFixed(3)})`;
      if (s.bounced > 8) { g.beginPath(); g.arc(s.x, s.y, s.s, 0, 6.283); g.fill(); continue; }
      g.save(); g.translate(s.x, s.y); g.rotate(s.rot);
      g.beginPath(); g.moveTo(-s.s, s.s * 0.5); g.lineTo(0, -s.s); g.lineTo(s.s * 0.8, s.s * 0.7); g.closePath(); g.fill(); g.restore();
    }
  }

  private drawBloom(b: Bloom): void {
    const g = this.ctx, grow = 1 - (1 - Math.min(1, b.t / 0.35)) ** 3;
    g.save(); g.translate(b.x, b.y); g.rotate(b.rot);
    g.strokeStyle = `rgba(${this.palette.ice}, ${(0.95 * (1 - Math.max(0, b.t - 0.5))).toFixed(3)})`; g.lineWidth = 1.3; g.lineCap = 'round';
    this.crystal(g, b.size * grow, 3);
    g.restore();
  }

  /** Six arms with paired side branches, centred on the origin. */
  private crystal(g: CanvasRenderingContext2D, size: number, pairs: number): void {
    g.beginPath();
    for (let a = 0; a < 6; a++) {
      const c = Math.cos((a * Math.PI) / 3), s = Math.sin((a * Math.PI) / 3);
      const pt = (u: number, v: number): [number, number] => [(u * c - v * s) * size, (u * s + v * c) * size];
      g.moveTo(0, 0); g.lineTo(...pt(1, 0));
      for (let k = 1; k <= pairs; k++) {
        const u = k / (pairs + 1), l = 0.34 * (1.15 - u);
        g.moveTo(...pt(u + l * 0.6, l)); g.lineTo(...pt(u, 0)); g.lineTo(...pt(u + l * 0.6, -l));
      }
    }
    g.stroke();
  }

  private flakeArt(k: number): HTMLCanvasElement {
    const c = document.createElement('canvas'); c.width = c.height = 56;
    const g = c.getContext('2d');
    if (!g) return c;
    g.translate(28, 28); g.strokeStyle = `rgb(${this.palette.snow})`; g.lineCap = 'round'; g.lineWidth = 3.4 - k * 0.4;
    this.crystal(g, 25, k + 1);
    return c;
  }

  /** Frost ferns creeping in from the window's corners. */
  private paintFrost(): void {
    const g = this.frost.getContext('2d');
    if (!g || !this.W) return;
    const dpr = this.frost.width / this.W;
    g.setTransform(dpr, 0, 0, dpr, 0, 0); g.clearRect(0, 0, this.W, this.H);
    g.lineCap = 'round'; g.strokeStyle = `rgb(${this.palette.ice})`;
    const reach = clamp(Math.min(this.W, this.H) * 0.24, 70, 200), thin = this.W < 484 ? 0.55 : 1;
    const fern = (x: number, y: number, a: number, len: number, depth: number, fade: number) => {
      const steps = Math.max(3, Math.round(len / 7));
      let px = x, py = y, dir = a;
      const curl = rnd(-0.05, 0.05);
      for (let i = 0; i < steps; i++) {
        const u = i / steps, nx = px + (Math.cos(dir) * len) / steps, ny = py + (Math.sin(dir) * len) / steps;
        g.globalAlpha = fade * (1 - u) * 0.45; g.lineWidth = Math.max(0.4, (depth + 0.4) * 0.55 * (1 - u));
        g.beginPath(); g.moveTo(px, py); g.lineTo(nx, ny); g.stroke();
        if (depth > 0) for (const s of [-1, 1]) fern(nx, ny, dir + s * rnd(0.85, 1.1), len * 0.34 * (1 - u * 0.8), depth - 1, fade * (1 - u * 0.75));
        px = nx; py = ny; dir += curl;
      }
    };
    for (const [cx, cy, a] of [[0, 0, 0.785], [this.W, 0, 2.356], [0, this.H, -0.785], [this.W, this.H, -2.356]] as const) {
      for (let i = 0; i < 6; i++) {
        const off = (i - 2.5) / 2.5;
        fern(cx + (off > 0 ? 0 : Math.sign(this.W / 2 - cx) * -off * reach * 0.5), cy + (off > 0 ? Math.sign(this.H / 2 - cy) * off * reach * 0.5 : 0), a + off * 0.35 * rnd(0.6, 1.2), reach * rnd(0.6, 1) * (1 - Math.abs(off) * 0.25), 2, 0.85 * (cy ? 1 : thin));
      }
    }
    g.globalAlpha = 1;
  }
}
