import markSvg from '@/assets/logo-mark.svg?raw';
import winterMark from '@/assets/winter/logo.webp';
import { useTheme } from '@/state/theme';

// Silverfy's mark (the silver element tile with headphones and a waveform), the same art as the Android app,
// recoloured to currentColor so it follows the text colour it sits in.
const markup = markSvg.replace(/width="\d+" height="\d+"/, 'width="100%" height="100%"');

export function LogoMark({ size = 20, className }: { size?: number; className?: string }) {
  const winter = useTheme((s) => s.theme === 'winter');
  // The same mark in ice, under snow; a little larger, for the snow around it.
  if (winter) return <img src={winterMark} alt="" width={size * 1.25} height={size * 1.25} className={className} />;
  return (
    <span
      aria-hidden="true"
      className={className}
      style={{ display: 'inline-flex', width: size, height: size }}
      dangerouslySetInnerHTML={{ __html: markup }}
    />
  );
}
