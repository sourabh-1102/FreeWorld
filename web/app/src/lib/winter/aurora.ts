/*
 * The Winter theme's aurora (docs/SILVERFY_THEMES.md): curtains of light that
 * fold and ripple as real ones do. Each curtain is a wandering lower edge,
 * sharp below and fading upwards, lit by rays that run along it; where the
 * curtain folds towards the viewer it brightens. Colour follows height, as
 * the gases do: pink at the hem, green, then blue and violet.
 *
 * It is worked out on a small grid and stretched over the sky, which softens
 * it as distance does and keeps a frame well under a millisecond or two. The
 * phone's copy is ui/theme/winter/AuroraEngine.kt; keep the two alike.
 */

const COLS = 224;
const ROWS = 88;
const FRAME_MS = 33;

interface Curtain { y: number; h: number; gain: number; speed: number; seed: number }
const CURTAINS: readonly Curtain[] = [
  { y: 0.80, h: 0.52, gain: 1.0, speed: 1.0, seed: 3.1 },
  { y: 0.60, h: 0.44, gain: 0.72, speed: -0.8, seed: 17.7 },
  { y: 0.93, h: 0.34, gain: 0.5, speed: 1.35, seed: 41.3 },
];

const hash = (n: number) => { const s = Math.sin(n * 127.1) * 43758.5453; return s - Math.floor(s); };
/** Smooth 1D noise, 0 to 1. */
function noise(x: number): number {
  const i = Math.floor(x), f = x - i, u = f * f * (3 - 2 * f), a = hash(i);
  return a + (hash(i + 1) - a) * u;
}
const smooth = (a: number, b: number, x: number) => { const t = Math.max(0, Math.min(1, (x - a) / (b - a))); return t * t * (3 - 2 * t); };

export class Aurora {
  private readonly ctx: CanvasRenderingContext2D;
  private readonly image: ImageData;
  private readonly sum = new Float32Array(COLS * ROWS * 3);
  private raf = 0;
  private last = 0;

  constructor(canvas: HTMLCanvasElement) {
    const ctx = canvas.getContext('2d');
    if (!ctx) throw new Error('No 2D canvas');
    canvas.width = COLS; canvas.height = ROWS;
    this.ctx = ctx;
    this.image = ctx.createImageData(COLS, ROWS);
  }

  start(): void {
    const from = performance.now() - 20_000;
    this.paint(20);
    if (window.matchMedia('(prefers-reduced-motion: reduce)').matches) return;
    const loop = (now: number) => {
      this.raf = requestAnimationFrame(loop);
      if (now - this.last < FRAME_MS) return;
      this.last = now;
      this.paint((now - from) / 1000);
    };
    this.raf = requestAnimationFrame(loop);
  }

  stop(): void { cancelAnimationFrame(this.raf); }

  private paint(t: number): void {
    const { sum, image } = this;
    sum.fill(0);
    for (const c of CURTAINS) {
      const s = c.speed, k = c.seed;
      for (let i = 0; i < COLS; i++) {
        const u = i / (COLS - 1);
        // The hem: a slow swing, a travelling wave, and small quick ripples on it.
        const sway = 0.5 * Math.sin(u * 2.6 + t * 0.13 * s + k) + 0.3 * Math.sin(u * 6.4 - t * 0.31 * s + k * 2);
        const ripple = 0.13 * Math.sin(u * 15 + t * 0.9 * s + 2.4 * Math.sin(u * 4 + t * 0.21)) + 0.05 * Math.sin(u * 37 - t * 1.7 * s);
        const hem = c.y + 0.23 * (sway + ripple);
        // Folds: bands that slide along the curtain and bunch together.
        const warp = u + 0.055 * Math.sin(u * 9 + t * 0.42 * s + k) + 0.02 * Math.sin(u * 23 - t * 0.8 * s);
        const fold = 0.35 + 0.95 * (0.5 + 0.5 * Math.sin(warp * 21 + t * 0.55 * s + k)) ** 2.2;
        const ray = 0.45 + 0.55 * noise(warp * 58 + t * 0.7 * s + k) + 0.3 * (noise(warp * 131 - t * 1.3 * s + k) - 0.5);
        // Stretches of it brighten and die away.
        const life = 0.3 + 0.8 * smooth(0.24, 0.72, noise(u * 2.3 - t * 0.06 * s + k) * 0.65 + noise(t * 0.09 + k * 3) * 0.35);
        const light = c.gain * fold * ray * life;
        if (light < 0.01) continue;
        const tall = c.h * (0.55 + 0.75 * noise(warp * 11 + t * 0.35 * s + k * 5));
        for (let j = 0; j < ROWS; j++) {
          const d = (hem - j / (ROWS - 1)) / tall;
          if (d < -0.14 || d > 2) continue;
          const v = light * (d < 0 ? Math.exp(-((d * 17) ** 2)) : Math.exp(-d * 2.5) * (1 - smooth(1.2, 2, d)));
          const hemPink = d < 0.1 ? (1 - smooth(-0.04, 0.1, d)) * Math.min(1, light * 0.9) : 0, high = smooth(0.18, 1.0, d), o = (j * COLS + i) * 3;
          sum[o]! += v * (0.16 + 0.62 * hemPink + 0.40 * high);
          sum[o + 1]! += v * (1.0 - 0.45 * hemPink - 0.62 * high);
          sum[o + 2]! += v * (0.55 + 0.12 * hemPink + 0.42 * high);
        }
      }
    }
    const px = image.data;
    for (let j = 0; j < ROWS; j++) {
      // Nothing may end in a line at the top or bottom of the canvas.
      const edge = smooth(0, 0.12, j / (ROWS - 1)) * (1 - smooth(0.93, 1, j / (ROWS - 1)));
      for (let i = 0; i < COLS; i++) {
        const q = j * COLS + i, r = sum[q * 3]!, g = sum[q * 3 + 1]!, b = sum[q * 3 + 2]!, m = Math.max(r, g, b, 1e-4);
        px[q * 4] = (r / m) * 255; px[q * 4 + 1] = (g / m) * 255; px[q * 4 + 2] = (b / m) * 255;
        px[q * 4 + 3] = (1 - Math.exp(-1.25 * m)) * edge * 235;
      }
    }
    this.ctx.putImageData(image, 0, 0);
  }
}
