import { useEffect, useRef } from 'react';
import antarctica from '@/assets/winter/antarctica.webp';
import antarcticaTall from '@/assets/winter/antarctica-tall.webp';
import icicles from '@/assets/winter/icicles.webp';
import rim from '@/assets/winter/rim.webp';
import { Aurora } from '@/lib/winter/aurora';
import { SnowEngine } from '@/lib/winter/snowEngine';
import { getAudio, usePlayer } from '@/state/player';

/* What snow settles on under the Winter theme, plus anything a page marks with data-snow. */
const LEDGES = '[data-snow], .fw-lockup, .fw-card, .glass-pill, a.bg-key-bg, button.bg-key-bg';
const COVERS = 'nav.glass-material, aside.glass-material, .glass-pill';

/**
 * The Winter theme's moving parts (docs/SILVERFY_THEMES.md): the aurora and
 * an Antarctic range over its snow plain behind the page, frost in the window's corners, and the snow and
 * ice with their physics. Mounted by the app shell only while the theme is
 * picked, so no other theme pays for it.
 */
export function WinterEffects() {
  const canvas = useRef<HTMLCanvasElement>(null);
  const frost = useRef<HTMLCanvasElement>(null);
  const sky = useRef<HTMLCanvasElement>(null);

  useEffect(() => {
    if (!sky.current) return;
    const aurora = new Aurora(sky.current);
    aurora.start();
    return () => aurora.stop();
  }, []);

  useEffect(() => {
    if (!canvas.current || !frost.current) return;
    const engine = new SnowEngine(
      canvas.current,
      frost.current,
      { ledges: LEDGES, covers: COVERS },
      {
        progress: () => {
          const audio = getAudio();
          return audio && audio.duration ? (audio.currentTime / audio.duration) * 100 : 0;
        },
        volume: () => {
          const { muted, volume } = usePlayer.getState();
          return muted ? 0 : volume * 100;
        },
        playing: () => {
          const { status } = usePlayer.getState();
          return status === 'playing' || status === 'buffering';
        },
      },
      { rim, icicles },
    );
    engine.start();
    return () => engine.stop();
  }, []);

  return (
    <>
      <div className="winter-scene" aria-hidden="true">
        <canvas ref={sky} className="winter-aurora" />
        <picture>
          <source media="(max-aspect-ratio: 1)" srcSet={antarcticaTall} />
          <img className="winter-range" src={antarctica} alt="" />
        </picture>
      </div>
      {/* Over the full-screen player too, but under menus and dialogs (tokens.css, --z-*). */}
      <canvas ref={frost} className="pointer-events-none fixed top-0 left-0 z-[9950]" aria-hidden="true" />
      <canvas ref={canvas} className="pointer-events-none fixed top-0 left-0 z-[9950]" aria-hidden="true" />
    </>
  );
}
