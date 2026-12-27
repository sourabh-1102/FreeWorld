/*
 * The Vampire theme's blood (docs/SILVERFY_THEMES.md). One canvas over the
 * whole window: drops form on the red edge along the top, fall, splash, coat
 * whatever they land on, run down it in rivulets that drip off its bottom,
 * pool on the floor, and fill the song's progress line. How fast they come
 * follows the volume and how far into the song it is. Clicks splash too, and
 * bats fly across. Everything here is drawing; nothing in the page changes.
 */

export interface BloodTargets {
  /** Elements that catch blood, as CSS selectors. */
  catchers: string;
  /** Elements whose own alpha is the shape that catches it, by selector, with the image to read that shape from. */
  shaped: { selector: string; src: string }[];
  /** The progress line that fills with blood. */
  track: string;
}

export interface BloodSource {
  /** 0 to 100. */
  progress(): number;
  /** 0 to 100. */
  volume(): number;
  playing(): boolean;
}

interface Mask { img: HTMLImageElement; top: number[]; bot: number[]; w: number }
interface Trail { pts: [number, number][]; head: [number, number]; w: number; a: number; age: number; done: boolean; fast: boolean }
interface Dot { x: number; y: number; r: number; a: number; age: number }
interface Wave { x: number; t: number; a: number }
interface Catcher {
  x: number; y: number; w: number; h: number; rad: number; round: boolean;
  fill: number; idle: number; trails: Trail[]; dots: Dot[]; waves: Wave[];
  maskSrc: string | null; mask: Mask | null; seen: number;
}
interface Drop { x: number; y: number; vx: number; vy: number; r: number }
interface Forming { x: number; t: number; grow: number; r: number }
interface Hang { x: number; y: number; r: number; t: number; grow: number }
interface Part { x: number; y: number; vx: number; vy: number; r: number; sy: number; on: Catcher | null; kind: 'obs' | 'floor' | 'track'; life: number }
interface Ring { x: number; y: number; r: number; t: number }
interface Riv {
  on: Catcher; u: number; y: number; v: number; target: number; next: number; vol: number;
  pts: [number, number][]; trail: Trail; wob: number; freq: number; amp: number; drift: number; split: boolean;
}
interface Puddle { x: number; vol: number; vx: number; age: number; waves: Wave[]; pourT: number; lastStain: number }
interface Stain { x: number; w: number; a: number }
interface Ripple { x: number; a: number; t: number }
interface Tip { x: number; len: number; w: number }
interface Bat {
  dir: number; sprite: number; h: number; x: number; y: number; by: number; sp: number; amp: number; freq: number;
  ph: number; drift: number; fps: number; f: number; t: number; swoop: number; vy: number;
}
interface Rect { x: number; y: number; w: number; h: number }

const G = 1500;
const FRAMES = 16;
const clamp = (v: number, lo: number, hi: number) => Math.max(lo, Math.min(hi, v));

export class BloodEngine {
  private readonly ctx: CanvasRenderingContext2D;
  private W = 0;
  private H = 0;
  private t = 0;
  private raf = 0;
  private last = 0;
  private lastMeasure = 0;
  private acc = 0;
  private boost = 0;
  private pct = 0;
  private vol = 70;
  private isPlaying = false;
  private floorY = 0;
  private track: Rect | null = null;
  private phase = Math.random() * 6;
  private tips: Tip[] = [];
  private drops: Drop[] = [];
  private forming: Forming[] = [];
  private hangs: Hang[] = [];
  private parts: Part[] = [];
  private rings: Ring[] = [];
  private rivs: Riv[] = [];
  private puddles: Puddle[] = [];
  private stains: Stain[] = [];
  private ripples: Ripple[] = [];
  private catchers = new Map<Element, Catcher>();
  private masks = new Map<string, { mask: Mask | null; wait: Catcher[] }>();
  private bats: Bat[] = [];
  private batT = 0.4;
  private batGoal = 2;
  private batGoalT = 6;
  private readonly batImgs: HTMLImageElement[];
  private readonly off = document.createElement('canvas');
  private readonly reduce = window.matchMedia('(prefers-reduced-motion: reduce)').matches;
  private readonly onDown = (e: PointerEvent) => this.splashAt(e.clientX, e.clientY);
  private readonly onScroll = () => { this.lastMeasure = 0; };

  constructor(
    private readonly canvas: HTMLCanvasElement,
    private readonly targets: BloodTargets,
    private readonly source: BloodSource,
    batSprites: string[],
  ) {
    const ctx = canvas.getContext('2d');
    if (!ctx) throw new Error('No 2D canvas');
    this.ctx = ctx;
    this.batImgs = batSprites.map((src) => { const im = new Image(); im.src = src; return im; });
  }

  start(): void {
    window.addEventListener('pointerdown', this.onDown, true);
    window.addEventListener('scroll', this.onScroll, true);
    window.addEventListener('resize', this.onScroll);
    this.last = performance.now();
    const loop = (now: number) => {
      const dt = clamp((now - this.last) / 1000, 0, 0.033);
      this.last = now;
      if (now - this.lastMeasure > 120) { this.lastMeasure = now; this.measure(); }
      this.step(dt);
      this.draw();
      this.raf = requestAnimationFrame(loop);
    };
    this.raf = requestAnimationFrame(loop);
  }

  stop(): void {
    cancelAnimationFrame(this.raf);
    window.removeEventListener('pointerdown', this.onDown, true);
    window.removeEventListener('scroll', this.onScroll, true);
    window.removeEventListener('resize', this.onScroll);
  }

  // ── Measuring ─────────────────────────────────────────────────────────────

  private measure(): void {
    const W = window.innerWidth, H = window.innerHeight;
    if (W !== this.W || H !== this.H) {
      const dpr = Math.min(2, window.devicePixelRatio || 1);
      this.W = W; this.H = H;
      this.canvas.width = Math.round(W * dpr); this.canvas.height = Math.round(H * dpr);
      this.canvas.style.width = `${W}px`; this.canvas.style.height = `${H}px`;
      this.ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
      this.seedBand();
    }
    const stamp = performance.now();
    const visit = (el: Element, maskSrc: string | null) => {
      const r = el.getBoundingClientRect();
      if (r.width < 4 || r.height < 4 || r.bottom < 0 || r.top > H || r.right < 0 || r.left > W) return;
      let c = this.catchers.get(el);
      if (!c) {
        if (this.catchers.size > 140) return;
        c = { x: 0, y: 0, w: 0, h: 0, rad: 0, round: false, fill: 0, idle: 99, trails: [], dots: [], waves: [], maskSrc: null, mask: null, seen: 0 };
        this.catchers.set(el, c);
      }
      c.x = r.left; c.y = r.top; c.w = r.width; c.h = r.height; c.seen = stamp;
      const br = getComputedStyle(el).borderTopLeftRadius;
      c.rad = br.includes('%') ? (parseFloat(br) / 100) * Math.min(c.w, c.h) : parseFloat(br) || 0;
      if (maskSrc && c.maskSrc !== maskSrc) { c.maskSrc = maskSrc; this.loadMask(c); }
      c.round = !c.maskSrc && c.rad >= Math.min(c.w, c.h) / 2 - 1 && Math.abs(c.w - c.h) < 4;
    };
    for (const s of this.targets.shaped) document.querySelectorAll(s.selector).forEach((el) => visit(el, s.src));
    document.querySelectorAll(this.targets.catchers).forEach((el) => { if (!this.catchers.has(el) || !this.catchers.get(el)?.maskSrc) visit(el, null); });
    for (const [el, c] of this.catchers) if (c.seen !== stamp) this.catchers.delete(el);
    const tr = document.querySelector(this.targets.track)?.parentElement?.getBoundingClientRect();
    this.track = tr && tr.width > 4 ? { x: tr.left, y: tr.top, w: tr.width, h: Math.max(3, tr.height) } : null;
    this.floorY = H - 2;
    this.pct = clamp(this.source.progress(), 0, 100);
    this.vol = clamp(this.source.volume(), 0, 100);
    this.isPlaying = this.source.playing();
  }

  private loadMask(c: Catcher): void {
    const src = c.maskSrc;
    if (!src) return;
    const cached = this.masks.get(src);
    if (cached) { if (cached.mask) c.mask = cached.mask; else cached.wait.push(c); return; }
    const entry = { mask: null as Mask | null, wait: [c] };
    this.masks.set(src, entry);
    const img = new Image();
    img.onload = () => {
      const w = 200, h = Math.max(8, Math.round((w * img.naturalHeight) / (img.naturalWidth || 1)));
      const cv = document.createElement('canvas'); cv.width = w; cv.height = h;
      const g = cv.getContext('2d');
      let data: Uint8ClampedArray | null = null;
      if (g) { g.drawImage(img, 0, 0, w, h); try { data = g.getImageData(0, 0, w, h).data; } catch { data = null; } }
      const top: number[] = [], bot: number[] = [];
      for (let x = 0; x < w; x++) {
        let t = -1, b = -1;
        if (data) { for (let y = 0; y < h; y++) if ((data[(y * w + x) * 4 + 3] ?? 0) > 60) { if (t < 0) t = y; b = y; } } else { t = 0; b = h - 1; }
        top.push(t < 0 ? -1 : t / h); bot.push(b < 0 ? -1 : (b + 1) / h);
      }
      entry.mask = { img, top, bot, w };
      for (const waiting of entry.wait) waiting.mask = entry.mask;
      entry.wait = [];
    };
    img.src = src;
  }

  /** The top (or bottom) of a catcher's shape in the column at u, as a share of its height; -1 where the column is empty. */
  private prof(c: Catcher, u: number, k: 'top' | 'bot'): number {
    const m = c.mask;
    if (!m) {
      if (c.round) { const q = Math.sqrt(Math.max(0, 0.25 - (u - 0.5) ** 2)); return k === 'top' ? 0.5 - q : 0.5 + q; }
      return k === 'top' ? 0 : 1;
    }
    const v = m[k][clamp(Math.floor(u * m.w), 0, m.w - 1)] ?? -1;
    return k === 'bot' && v < 0 ? 0 : v;
  }

  // ── The red edge along the top ────────────────────────────────────────────

  private seedBand(): void {
    this.tips = [];
    let x = 8 + Math.random() * 30;
    while (x < this.W - 8) { this.tips.push({ x, len: 5 + Math.random() * 13, w: 4 + Math.random() * 5 }); x += 45 + Math.random() * 95; }
  }

  private base(x: number): number { return 12 + 4 * Math.sin(x / 43 + this.phase) + 2.2 * Math.sin(x / 15 + this.phase * 2); }

  private bandY(x: number): number {
    let y = this.base(x);
    for (const t of this.tips) { const d = Math.abs(x - t.x); if (d < t.w) y = Math.max(y, this.base(t.x) + t.len * Math.sqrt(1 - (d / t.w) ** 2)); }
    return y;
  }

  // ── Simulation ────────────────────────────────────────────────────────────

  private step(dt: number): void {
    this.t += dt;
    if (this.reduce) { this.drops = []; this.forming = []; this.parts = []; this.rivs = []; this.hangs = []; this.bats = []; return; }
    const rate = this.isPlaying ? (this.vol / 100) * (0.25 + (3.4 * this.pct) / 100) : 0.04;
    this.acc += rate * dt;
    while (this.acc >= 1) {
      this.acc -= 1;
      if (this.forming.length < 8 && this.drops.length < 80) {
        const tip = this.tips.length && Math.random() < 0.75 ? this.tips[Math.floor(Math.random() * this.tips.length)] : undefined;
        this.forming.push({ x: tip ? tip.x : 6 + Math.random() * (this.W - 12), t: 0, grow: 0.5 + Math.random() * 0.8, r: 2.4 + (this.vol / 100) * 2.4 + Math.random() * 1.3 });
      }
    }
    this.boost = Math.max(0, this.boost - dt * 0.8);
    this.stepBats(dt);
    for (const f of this.forming) f.t += dt;
    this.forming = this.forming.filter((f) => { if (f.t < f.grow + 0.2) return true; this.drops.push({ x: f.x, y: this.bandY(f.x) + f.r * 1.9, vx: 0, vy: 30, r: f.r }); return false; });
    for (const h of this.hangs) h.t += dt;
    this.hangs = this.hangs.filter((h) => { if (h.t < h.grow + 0.2) return true; this.drops.push({ x: h.x, y: h.y + h.r * 1.9, vx: 0, vy: 20, r: h.r }); return false; });
    const all = [...this.catchers.values()];
    this.drops = this.drops.filter((d) => this.stepDrop(d, dt, all));
    this.parts = this.parts.filter((p) => this.stepPart(p, dt));
    const born: Riv[] = [];
    this.rivs = this.rivs.filter((r) => this.stepRiv(r, dt, all, born));
    this.rivs.push(...born);
    for (const c of all) {
      c.idle += dt;
      if (c.idle > 7) c.fill = Math.max(0, c.fill - dt * 0.3);
      c.trails = c.trails.filter((q) => { q.age += dt; if (q.fast) q.a -= dt / 9; else if (q.done && q.age > 22) q.a -= dt / 40; return q.a > 0; });
      c.dots = c.dots.filter((q) => { q.age += dt; if (q.age > 15) q.a -= dt / 35; return q.a > 0; });
      c.waves = c.waves.filter((q) => (q.t += dt) < 1.1);
    }
    for (const q of this.rings) q.t += dt;
    this.rings = this.rings.filter((q) => q.t < 0.35);
    for (const q of this.ripples) q.t += dt;
    this.ripples = this.ripples.filter((q) => q.t < 1.6);
    this.puddles = this.puddles.filter((p) => this.stepPuddle(p, dt));
  }

  private stepDrop(d: Drop, dt: number, all: Catcher[]): boolean {
    const py = d.y;
    d.vy = Math.min(1200, d.vy + G * dt); d.x += d.vx * dt; d.y += d.vy * dt; d.vx *= 0.995;
    for (const c of all) {
      if ((c.maskSrc && !c.mask) || d.x <= c.x + 1 || d.x >= c.x + c.w - 1) continue;
      let ty = c.y;
      if (c.mask || c.round) { const tf = this.prof(c, (d.x - c.x) / c.w, 'top'); if (tf < 0) continue; ty = c.y + tf * c.h; }
      if (py + d.r <= ty + 0.5 && d.y + d.r >= ty) { this.hit(c, d, ty); return false; }
    }
    const tr = this.track;
    if (tr && d.x > tr.x && d.x < tr.x + tr.w && py + d.r <= tr.y + 1 && d.y + d.r >= tr.y) { this.absorb(d.x, d.r, d.vy); return false; }
    if (py + d.r <= this.floorY + 0.5 && d.y + d.r >= this.floorY) { this.floorHit(d); return false; }
    return d.y < this.H + 30;
  }

  private stepPart(p: Part, dt: number): boolean {
    p.vy += G * dt; p.x += p.vx * dt; p.y += p.vy * dt; p.life += dt;
    if (p.vy > 0 && p.y >= p.sy) {
      const c = p.on;
      if (c) {
        if (p.x > c.x && p.x < c.x + c.w) { if (c.dots.length < 120) c.dots.push({ x: (p.x - c.x) / c.w, y: 1 + Math.random() * 5, r: p.r, a: 1, age: 0 }); return false; }
        this.drops.push({ x: p.x, y: p.y, vx: p.vx * 0.3, vy: p.vy, r: p.r * 0.9 });
        return false;
      }
      if (p.kind === 'floor') { this.stain(p.x, 1 + p.r, 0.3); const pd = this.puddleAt(p.x); if (pd) { pd.vol += 0.02; pd.waves.push({ x: p.x - pd.x, t: 0, a: 0.4 }); } else this.addPuddle(p.x, 0.02); }
      return false;
    }
    return p.life < 2;
  }

  private stepRiv(r: Riv, dt: number, all: Catcher[], born: Riv[]): boolean {
    const c = r.on;
    if (!all.includes(c)) return false;
    r.next -= dt;
    if (r.next <= 0) {
      r.next = 0.25 + Math.random() * 1.1;
      const roll = Math.random();
      r.target = (roll < 0.18 ? Math.random() * 6 : roll < 0.35 ? 70 + Math.random() * 70 : 12 + Math.random() * 55) * (0.6 + r.vol * 0.12);
      r.drift = clamp(r.drift + (Math.random() - 0.5) * 14, -16, 16);
    }
    r.v += (r.target - r.v) * Math.min(1, dt * 3.5);
    r.y += r.v * dt;
    const cw = Math.max(20, c.w);
    r.u += ((Math.sin(r.y / r.freq + r.wob) * r.amp * 0.12 + r.drift * 0.25) * r.v * dt) / 10 / cw;
    if (r.u < 0.04 && r.drift < 0) r.drift = -r.drift * 0.6;
    if (r.u > 0.96 && r.drift > 0) r.drift = -r.drift * 0.6;
    r.u = clamp(r.u, 0.005, 0.995);
    r.trail.head = [r.u, r.y];
    const lp = r.pts[r.pts.length - 1];
    if (lp && Math.hypot((r.u - lp[0]) * cw, r.y - lp[1]) > 2.5) r.pts.push([r.u, r.y]);
    if (!r.split && r.vol > 2.6 && r.y > 18 && Math.random() < dt * 0.35) { r.split = true; r.vol *= 0.6; born.push(this.riv(c, r.u * c.w, r.y, r.vol * 0.7, r.drift < 0 ? 1 : -1)); }
    const lim = c.mask || c.round ? this.prof(c, r.u, 'bot') * c.h : c.h;
    if (r.y >= lim) {
      r.trail.done = true;
      this.hangs.push({ x: c.x + r.u * c.w, y: c.y + Math.max(r.y, lim), r: Math.min(4.6, 1.6 + r.vol * 0.45), t: 0, grow: 0.25 + Math.random() * 0.7 });
      return false;
    }
    return true;
  }

  private stepPuddle(p: Puddle, dt: number): boolean {
    p.age += dt;
    p.waves = p.waves.filter((q) => (q.t += dt) < 1.2);
    const tr = this.track;
    if (tr && tr.y >= this.floorY - 2 && p.vol > 0) {
      const tx = clamp(p.x, tr.x + 8, tr.x + tr.w - 8), dx = tx - p.x;
      if (Math.abs(dx) > 2) {
        p.vx = clamp((p.vx + Math.sign(dx) * 260 * dt) * 0.985, -230, 230);
        p.x = Math.abs(dx) <= Math.abs(p.vx * dt) ? tx : p.x + p.vx * dt;
        if (Math.abs(p.lastStain - p.x) > 3) { p.lastStain = p.x; this.stain(p.x, 1 + Math.min(2.5, p.vol), 0.5); }
      } else if (p.age > 0.3) {
        p.pourT += dt;
        while (p.pourT > 0.06 && p.vol > 0) { p.pourT -= 0.06; p.vol -= 0.1; this.drops.push({ x: p.x + (Math.random() - 0.5) * 2, y: this.floorY + 3, vx: 0, vy: 40, r: 1.2 + Math.random() * 0.9 }); }
      }
    }
    return p.vol > 0.01;
  }

  private stepBats(dt: number): void {
    if (!this.batImgs.length) return;
    this.batGoalT -= dt;
    if (this.batGoalT <= 0) {
      this.batGoalT = 5 + Math.random() * 10;
      const r = Math.random();
      this.batGoal = r < 0.15 ? 0 : r < 0.45 ? 1 + Math.floor(Math.random() * 2) : r < 0.85 ? 3 + Math.floor(Math.random() * 3) : 6 + Math.floor(Math.random() * 4);
    }
    this.batT -= dt;
    if (this.batT <= 0) {
      this.batT = 0.25 + Math.random() * (this.bats.length < this.batGoal ? 1.6 : 5);
      if (this.bats.length < this.batGoal) {
        const flock = Math.random() < 0.25 ? 2 + Math.floor(Math.random() * 3) : 1;
        const dir = Math.random() < 0.5 ? 1 : -1, sprite = Math.floor(Math.random() * this.batImgs.length), by = 40 + Math.random() * this.H * 0.55;
        for (let i = 0; i < flock && this.bats.length < 12; i++) {
          const h = 26 + Math.random() ** 1.6 * 70, gap = i * (30 + Math.random() * 50);
          this.bats.push({
            dir, sprite, h, x: dir > 0 ? -140 - gap : this.W + 140 + gap, y: 0, by: by + (i ? (Math.random() - 0.5) * 80 : 0),
            sp: (70 + Math.random() * 230) * (0.6 + h / 120), amp: 8 + Math.random() * 70, freq: 0.25 + Math.random() * 1.2,
            ph: Math.random() * 6.28, drift: (Math.random() - 0.5) * 50, fps: 22 + Math.random() * 22, f: Math.random() * FRAMES, t: 0,
            swoop: Math.random() < 0.35 ? 1 + Math.random() * 2.5 : 0, vy: 0,
          });
        }
      }
    }
    this.bats = this.bats.filter((b) => {
      b.t += dt; b.f = (b.f + b.fps * dt) % FRAMES;
      b.x += b.dir * b.sp * (1 + 0.25 * Math.sin(b.t * 1.7 + b.ph)) * dt;
      const ny = b.by + b.drift * b.t + Math.sin(b.t * b.freq * 6.283 + b.ph) * b.amp + (b.swoop ? Math.sin(Math.min(1, b.t / b.swoop) * Math.PI) * 120 : 0);
      b.vy = (ny - b.y) / Math.max(dt, 0.001); b.y = ny;
      return b.dir > 0 ? b.x < this.W + 200 : b.x > -200;
    });
  }

  // ── Impacts ───────────────────────────────────────────────────────────────

  private splash(x: number, y: number, r: number, speed: number, on: Catcher | null, kind: Part['kind'], damp: boolean): void {
    const max = (1.5 + r * 2.2 + speed / 220) * (damp ? 0.35 : 1);
    const n = Math.floor(Math.random() ** 1.3 * max + (Math.random() < 0.5 ? 1 : 0));
    for (let i = 0; i < n && this.parts.length < 300; i++) {
      const a = -Math.PI / 2 + (Math.random() - 0.5) * 2.6, sp = (60 + Math.random() * 240) * (0.5 + r / 6) * (0.6 + speed / 1200);
      this.parts.push({ x, y: y - 1, vx: Math.cos(a) * sp, vy: Math.sin(a) * sp, r: 0.6 + Math.random() * 1.5, sy: y, on, kind, life: 0 });
    }
    if (!damp) this.rings.push({ x, y, r, t: 0 });
  }

  private hit(c: Catcher, d: Drop, hy: number): void {
    const wet = this.coat(c) > 3;
    c.fill += d.r / 4; c.idle = 0;
    if (wet) c.waves.push({ x: (d.x - c.x) / c.w, t: 0, a: 0.6 + d.r * 0.15 });
    this.splash(d.x, hy, d.r, d.vy, c, 'obs', wet);
    if (Math.random() < (c.mask ? 0.8 : 0.55)) this.rivs.push(this.riv(c, d.x - c.x, hy - c.y, d.r, 0));
  }

  private riv(c: Catcher, x: number, y: number, vol: number, side: number): Riv {
    const u = x / Math.max(20, c.w);
    const pts: [number, number][] = [[u, y]];
    const trail: Trail = { pts, head: [u, y], w: 0.9 + vol * (0.25 + Math.random() * 0.25), a: 1, age: 0, done: false, fast: false };
    c.trails.push(trail);
    const live = c.trails.filter((q) => !q.fast);
    if (live.length > 16) { const q = live.find((t) => t.done) ?? live[0]; if (q) q.fast = true; }
    const v = 8 + Math.random() * 70;
    return {
      on: c, u, y, v, target: v, next: Math.random() * 0.6, vol, pts, trail, wob: Math.random() * 6.28, freq: 5 + Math.random() * 22,
      amp: 2 + Math.random() * 16, drift: side ? side * (6 + Math.random() * 8) : (Math.random() - 0.5) * 18, split: false,
    };
  }

  private puddleAt(x: number): Puddle | null {
    for (const p of this.puddles) if (p.vol > 0 && Math.abs(p.x - x) < 4 + Math.sqrt(p.vol) * 10) return p;
    return null;
  }

  private addPuddle(x: number, v: number): void {
    const p = this.puddleAt(x);
    if (p) { p.vol += v; return; }
    if (this.puddles.length < 40) { this.puddles.push({ x, vol: v, vx: 0, age: 0, waves: [], pourT: 0, lastStain: x }); return; }
    let best = this.puddles[0];
    for (const q of this.puddles) if (best && Math.abs(q.x - x) < Math.abs(best.x - x)) best = q;
    if (best) best.vol += v;
  }

  private stain(x: number, w: number, a: number): void {
    for (const q of this.stains) if (Math.abs(q.x - x) < 2.5) { q.w = Math.min(5, Math.max(q.w, w)); q.a = Math.min(0.75, q.a + a * 0.25); return; }
    this.stains.push({ x, w, a });
    if (this.stains.length > 700) this.stains.shift();
  }

  private floorHit(d: Drop): void {
    const p = this.puddleAt(d.x);
    if (p) { p.waves.push({ x: d.x - p.x, t: 0, a: 0.7 + d.r * 0.2 }); p.vol += d.r / 4; this.splash(d.x, this.floorY, d.r, d.vy, null, 'floor', true); }
    else { this.splash(d.x, this.floorY, d.r, d.vy, null, 'floor', false); this.addPuddle(d.x, d.r / 4); }
    this.stain(d.x, 1.5 + d.r * 0.4, 0.35);
  }

  private absorb(x: number, r: number, vy: number): void {
    this.ripples.push({ x, a: 0.8 + r * 0.3, t: 0 });
    if (this.ripples.length > 24) this.ripples.shift();
    this.boost = Math.min(1, this.boost + 0.1);
    if (this.track && vy > 300) this.splash(x, this.track.y, r * 0.6, vy * 0.5, null, 'track', true);
  }

  /** A click: a burst of drops from the pointer, and a splat on the smallest thing under it. */
  private splashAt(x: number, y: number): void {
    if (this.reduce || !this.W) return;
    this.rings.push({ x, y, r: 3.5, t: 0 });
    const n = 7 + Math.floor(Math.random() * 15);
    for (let i = 0; i < n && this.drops.length < 140; i++) {
      const a = -Math.PI / 2 + (Math.random() - 0.5) * Math.PI * 1.7, sp = 110 + Math.random() * 340;
      this.drops.push({ x, y, vx: Math.cos(a) * sp, vy: Math.sin(a) * sp, r: 0.9 + Math.random() * 2.3 });
    }
    let c: Catcher | null = null;
    for (const k of this.catchers.values()) {
      if ((k.maskSrc && !k.mask) || x < k.x || x > k.x + k.w || y < k.y || y > k.y + k.h) continue;
      if (!c || k.w * k.h < c.w * c.h) c = k;
    }
    if (!c) return;
    c.idle = 0; c.fill += 0.4;
    const cw = Math.max(20, c.w);
    c.dots.push({ x: (x - c.x) / cw, y: y - c.y, r: 4 + Math.random() * 3, a: 1, age: 0 });
    const m = 6 + Math.floor(Math.random() * 12);
    for (let i = 0; i < m; i++) { const a = Math.random() * 6.283, dd = 4 + Math.random() ** 0.7 * 30; c.dots.push({ x: (x - c.x + Math.cos(a) * dd) / cw, y: Math.max(1, y - c.y + Math.sin(a) * dd * 0.8), r: 0.7 + Math.random() * 2.2, a: 1, age: 0 }); }
    if (c.dots.length > 140) c.dots.splice(0, c.dots.length - 140);
    const k = 1 + Math.floor(Math.random() * 3);
    for (let i = 0; i < k; i++) this.rivs.push(this.riv(c, x - c.x + (Math.random() - 0.5) * 10, y - c.y, 2.4 + Math.random() * 2, 0));
  }

  // ── Drawing ───────────────────────────────────────────────────────────────

  private coat(c: Catcher): number { return (c.mask ? c.h * 0.88 : c.h * 0.72) * (1 - Math.exp(-c.fill / 14)); }

  private paintCatcher(g: CanvasRenderingContext2D, c: Catcher): void {
    const ch = this.coat(c);
    if (ch > 0.5) {
      const n = Math.max(10, Math.round(c.w / 8));
      const edge = (xx: number) => c.y + ch + Math.sin(xx / 9 + c.x) * Math.min(4, ch / 6) + Math.sin(xx / 23 + this.t * 0.7) * Math.min(3, ch / 8);
      g.beginPath(); g.moveTo(c.x, c.y); g.lineTo(c.x + c.w, c.y);
      for (let i = 0; i <= n; i++) { const xx = c.x + c.w * (1 - i / n); g.lineTo(xx, edge(xx)); }
      g.closePath();
      const gr = g.createLinearGradient(0, c.y, 0, c.y + ch + 4);
      gr.addColorStop(0, c.mask ? 'rgba(120,8,24,0.8)' : 'rgba(110,10,22,0.5)');
      gr.addColorStop(1, c.mask ? 'rgba(209,26,63,0.45)' : 'rgba(209,26,63,0.2)');
      g.fillStyle = gr; g.fill();
      for (const q of c.waves) for (let k = 0; k < 3; k++) {
        const rr = q.t * 70 - k * 9; if (rr <= 0) continue;
        g.strokeStyle = `rgba(255,140,160,${(0.5 * q.a * (1 - q.t / 1.1)).toFixed(3)})`; g.lineWidth = 1.2;
        g.beginPath(); g.ellipse(c.x + q.x * c.w, c.y + 3, rr, rr * 0.35, 0, 0, 6.283); g.stroke();
      }
    }
    for (const tr of c.trails) {
      const dk = Math.min(1, tr.age / 28), ea = tr.a * tr.a * (3 - 2 * tr.a);
      g.strokeStyle = `rgba(${Math.round(190 - 98 * dk)},${Math.round(20 - 6 * dk)},${Math.round(50 - 28 * dk)},${(0.8 * ea).toFixed(3)})`;
      g.lineWidth = tr.w * (1 - 0.25 * dk);
      g.beginPath();
      tr.pts.forEach((p, i) => (i ? g.lineTo(c.x + p[0] * c.w, c.y + p[1]) : g.moveTo(c.x + p[0] * c.w, c.y + p[1])));
      if (!tr.done) g.lineTo(c.x + tr.head[0] * c.w, c.y + tr.head[1]);
      g.stroke();
      if (!tr.done) { g.fillStyle = '#C8183C'; g.beginPath(); g.arc(c.x + tr.head[0] * c.w, c.y + tr.head[1] + tr.w * 0.5, tr.w * 0.95, 0, 6.283); g.fill(); }
    }
    for (const q of c.dots) {
      const dk = Math.min(1, q.age / 25);
      g.fillStyle = `rgba(${Math.round(209 - 115 * dk)},${Math.round(26 - 12 * dk)},${Math.round(63 - 40 * dk)},${(0.85 * q.a).toFixed(3)})`;
      g.beginPath(); g.arc(c.x + q.x * c.w, c.y + q.y, q.r, 0, 6.283); g.fill();
    }
  }

  private paintMasked(c: Catcher, mask: Mask): void {
    const dpr = Math.min(2, window.devicePixelRatio || 1), oc = this.off;
    const w = Math.max(1, Math.ceil(c.w * dpr)), h = Math.max(1, Math.ceil(c.h * dpr));
    if (oc.width !== w) oc.width = w;
    if (oc.height !== h) oc.height = h;
    const og = oc.getContext('2d');
    if (!og) return;
    og.setTransform(1, 0, 0, 1, 0, 0); og.globalCompositeOperation = 'source-over'; og.clearRect(0, 0, w, h);
    og.setTransform(dpr, 0, 0, dpr, -c.x * dpr, -c.y * dpr); og.lineCap = 'round'; og.lineJoin = 'round';
    this.paintCatcher(og, c);
    og.setTransform(1, 0, 0, 1, 0, 0); og.globalCompositeOperation = 'destination-in'; og.drawImage(mask.img, 0, 0, w, h); og.globalCompositeOperation = 'source-over';
    this.ctx.drawImage(oc, c.x, c.y, c.w, c.h);
  }

  private tear(x: number, y: number, r: number, vx: number, vy: number): void {
    const g = this.ctx, L = r * (1.3 + Math.min(1.8, Math.hypot(vx, vy) / 420));
    g.save(); g.translate(x, y); g.rotate(Math.atan2(vy, vx) - Math.PI / 2);
    g.beginPath(); g.moveTo(0, -L); g.bezierCurveTo(r * 0.85, -L * 0.3, r, r * 0.35, 0, r); g.bezierCurveTo(-r, r * 0.35, -r * 0.85, -L * 0.3, 0, -L);
    const gr = g.createRadialGradient(-r * 0.3, 0, 0.3, 0, 0, r * 1.4); gr.addColorStop(0, '#F0566F'); gr.addColorStop(1, '#9E1029');
    g.fillStyle = gr; g.fill();
    g.fillStyle = 'rgba(255,220,225,0.55)'; g.beginPath(); g.ellipse(-r * 0.35, -r * 0.05, r * 0.2, r * 0.38, 0, 0, 6.283); g.fill();
    g.restore();
  }

  private hang(x: number, ay: number, r: number, k: number, color: string): void {
    const g = this.ctx, nw = Math.max(0.5, r * 0.85 * (1 - k * 0.8)), cy = ay + r * (0.85 + k * 1.1);
    g.fillStyle = color; g.beginPath(); g.moveTo(x - nw - 1.8, ay - 0.8); g.quadraticCurveTo(x - nw, cy - r * 0.6, x - r, cy);
    g.arc(x, cy, r, Math.PI, 0, true); g.quadraticCurveTo(x + nw, cy - r * 0.6, x + nw + 1.8, ay - 0.8); g.closePath(); g.fill();
    g.fillStyle = 'rgba(255,200,210,0.45)'; g.beginPath(); g.ellipse(x - r * 0.35, cy - r * 0.1, r * 0.18, r * 0.32, 0, 0, 6.283); g.fill();
  }

  private draw(): void {
    const g = this.ctx;
    g.clearRect(0, 0, this.W, this.H);
    g.lineCap = 'round'; g.lineJoin = 'round';
    for (const c of this.catchers.values()) {
      if ((c.fill < 0.02 && !c.trails.length && !c.dots.length) || (c.maskSrc && !c.mask)) continue;
      if (c.mask) { this.paintMasked(c, c.mask); continue; }
      g.save(); g.beginPath(); g.roundRect(c.x, c.y, c.w, c.h, Math.min(c.rad, c.h / 2, c.w / 2)); g.clip();
      this.paintCatcher(g, c);
      g.restore();
    }
    // The red edge, with its drips.
    const bg = g.createLinearGradient(0, 0, 0, 32); bg.addColorStop(0, '#5E0A18'); bg.addColorStop(1, '#A3132F');
    g.fillStyle = bg; g.beginPath(); g.moveTo(0, 0); g.lineTo(this.W, 0);
    for (let x = this.W; x >= 0; x -= 3) g.lineTo(x, this.bandY(x));
    g.lineTo(0, this.bandY(0)); g.closePath(); g.fill();
    for (const f of this.forming) { const r = f.r * Math.min(1, f.t / f.grow); if (r > 0.3) this.hang(f.x, this.bandY(f.x), r, Math.max(0, f.t - f.grow) / 0.2, '#A3132F'); }
    for (const h of this.hangs) { const r = h.r * Math.min(1, h.t / h.grow); if (r > 0.3) this.hang(h.x, h.y, r, Math.max(0, h.t - h.grow) / 0.2, '#B3122E'); }
    this.drawBats();
    for (const d of this.drops) this.tear(d.x, d.y, d.r, d.vx, d.vy);
    g.fillStyle = '#D11A3F';
    for (const p of this.parts) { g.beginPath(); g.ellipse(p.x, p.y, p.r, p.r * (1 + Math.min(1.2, Math.abs(p.vy) / 500)), Math.atan2(p.vy, p.vx) - Math.PI / 2, 0, 6.283); g.fill(); }
    for (const q of this.rings) { const k = q.t / 0.35; g.strokeStyle = `rgba(209,26,63,${(0.8 * (1 - k)).toFixed(3)})`; g.lineWidth = 1.3; g.beginPath(); g.ellipse(q.x, q.y, q.r * (1.5 + k * 5), q.r * (0.5 + k * 1.2), 0, Math.PI, 0); g.stroke(); }
    this.drawFloor();
    this.drawTrack();
  }

  private drawBats(): void {
    const g = this.ctx;
    for (const b of this.bats) {
      const im = this.batImgs[b.sprite];
      if (!im || !im.complete || !im.naturalWidth) continue;
      const fw = im.naturalWidth / FRAMES, fh = im.naturalHeight, w = (b.h * fw) / fh;
      g.save(); g.translate(b.x, b.y); g.scale(b.dir, 1); g.rotate(clamp(Math.atan2(b.vy, b.sp) * 0.6, -0.5, 0.5) * b.dir);
      g.globalAlpha = 0.55 + Math.min(0.45, b.h / 120);
      g.drawImage(im, Math.floor(b.f) * fw, 0, fw, fh, -w / 2, -b.h / 2, w, b.h);
      g.restore();
    }
  }

  private drawFloor(): void {
    const g = this.ctx, fy = this.floorY;
    for (const q of this.stains) { g.fillStyle = `rgba(122,12,30,${q.a.toFixed(3)})`; g.beginPath(); g.ellipse(q.x, fy - 0.3, 3 + q.w, Math.max(0.8, q.w * 0.45), 0, Math.PI, 0); g.fill(); }
    for (const p of this.puddles) {
      if (p.vol <= 0) continue;
      const rx = 3 + Math.sqrt(p.vol) * 10, ry = 1.3 + Math.sqrt(p.vol) * 1.8;
      g.beginPath(); g.moveTo(p.x - rx, fy);
      for (let i = 0; i <= 20; i++) {
        const u = i / 20, xx = p.x - rx + 2 * rx * u;
        let yy = fy - ry * Math.sin(Math.PI * u);
        for (const q of p.waves) { const dd = Math.abs(xx - (p.x + q.x)); yy -= q.a * Math.exp(-q.t * 3) * Math.cos(dd / 2.6 - q.t * 18) * Math.exp(-dd / 14) * 1.6; }
        g.lineTo(xx, Math.min(fy, yy));
      }
      g.closePath();
      const pg = g.createLinearGradient(0, fy - ry * 2, 0, fy); pg.addColorStop(0, '#E0304F'); pg.addColorStop(1, '#7A0C1C');
      g.fillStyle = pg; g.fill();
    }
  }

  private drawTrack(): void {
    const g = this.ctx, tr = this.track;
    if (!tr) return;
    const w = tr.w * clamp(this.pct / 100, 0, 1);
    if (w <= 0.5) return;
    g.save(); g.beginPath(); g.roundRect(tr.x, tr.y - 3, tr.w, tr.h + 3, tr.h / 2); g.clip();
    const top = (xx: number) => {
      let y = tr.y + Math.min(1.4, tr.h * 0.3) + Math.sin(xx / 7 - this.t * 3) * 0.4;
      for (const rp of this.ripples) { const dd = Math.abs(xx - rp.x); y -= rp.a * Math.exp(-rp.t * 2.4) * Math.cos(dd / 4.2 - rp.t * 16) * Math.exp(-dd / 30) * 1.8; }
      return clamp(y, tr.y - 3, tr.y + tr.h - 1);
    };
    g.beginPath(); g.moveTo(tr.x, tr.y + tr.h);
    for (let xx = tr.x; xx <= tr.x + w; xx += 2) g.lineTo(xx, top(xx));
    g.lineTo(tr.x + w, top(tr.x + w)); g.quadraticCurveTo(tr.x + w + tr.h * 0.6, tr.y + tr.h * 0.5, tr.x + w, tr.y + tr.h); g.closePath();
    const lg = g.createLinearGradient(0, tr.y, 0, tr.y + tr.h); lg.addColorStop(0, '#F0405E'); lg.addColorStop(1, '#7A0C1C');
    g.fillStyle = lg; g.fill();
    if (this.boost > 0.01) { g.fillStyle = `rgba(255,150,170,${(this.boost * 0.3).toFixed(3)})`; g.fill(); }
    g.restore();
  }
}
