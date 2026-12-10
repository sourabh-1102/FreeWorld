import { useEffect, useRef } from 'react';
import logoMark from '@/assets/logo-mark.svg';
import batA from '@/assets/vampire/bat-a.png';
import batB from '@/assets/vampire/bat-b.png';
import { BloodEngine } from '@/lib/vampire/bloodEngine';
import { getAudio, usePlayer } from '@/state/player';

/*
 * What catches blood under the Vampire theme: artwork, the settings groups,
 * the player pill, the key-colour buttons and the sidebar's links, plus
 * anything a page marks with data-blood. The sidebar's logo catches it by
 * its own shape.
 */
const CATCHERS = '[data-blood], .artwork-stroke, .fw-card, .glass-pill, a.bg-key-bg, button.bg-key-bg, nav a';
const SHAPED = [{ selector: 'nav a[aria-label="Silverfy, Home"] svg', src: logoMark }];

/**
 * The Vampire theme's moving parts (docs/SILVERFY_THEMES.md): a moon that
 * bleeds, the fang flash, falling blood with its physics, and bats. Mounted by
 * the app shell only while the theme is picked, so no other theme pays for it.
 */
export function VampireEffects() {
  const canvas = useRef<HTMLCanvasElement>(null);

  useEffect(() => {
    const element = canvas.current;
    if (!element) return;
    const engine = new BloodEngine(
      element,
      { catchers: CATCHERS, shaped: SHAPED, track: '.fw-progress' },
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
      [batA, batB],
    );
    engine.start();
    return () => engine.stop();
  }, []);

  return (
    <>
      <div className="vampire-flash" aria-hidden="true" />
      <div className="vampire-moon" aria-hidden="true">
        <div className="vampire-moon-drop">
          <svg viewBox="0 0 12 16" width="12" height="16">
            <path d="M6 0C6 0 0 8 0 10.5A6 6 0 0 0 12 10.5C12 8 6 0 6 0z" fill="#D11A3F" />
          </svg>
        </div>
        <div className="vampire-moon-body">
          <svg className="vampire-moon-craters" viewBox="0 0 100 100">
            <circle cx="30" cy="62" r="9" fill="#B8862F" />
            <circle cx="66" cy="30" r="6" fill="#B8862F" />
            <circle cx="70" cy="70" r="4" fill="#B8862F" />
          </svg>
          <div className="vampire-moon-blood" />
          <svg className="vampire-moon-teeth" viewBox="0 0 100 100">
            <path d="M14 44Q50 24 86 44Q50 84 14 44Z" fill="#1E0306" />
            <path d="M14 44Q50 24 86 44Q50 34 14 44Z" fill="#6E0A16" />
            <path d="M30 40L35 66L40 38ZM60 38L65 66L70 40ZM40 38L43.5 48L47 37ZM47 37L50 46.5L53 37ZM53 37L56.5 48L60 38Z" fill="#FFF4EE" />
            <path d="M38 62L41 57L44 63ZM56 63L59 57L62 62ZM44 63L47 58L50 64ZM50 64L53 58L56 63Z" fill="#E9DCCB" />
            <path d="M35 66c0 4-2 6-2 9a2 2 0 0 0 4 0c0-3-2-5-2-9zM65 66c0 3-1.6 5-1.6 7.5a1.6 1.6 0 0 0 3.2 0c0-2.5-1.6-4.5-1.6-7.5z" fill="#D11A3F" />
          </svg>
          <div className="vampire-moon-white" />
        </div>
      </div>
      <canvas ref={canvas} className="pointer-events-none fixed top-0 left-0 z-[9940]" aria-hidden="true" />
    </>
  );
}
