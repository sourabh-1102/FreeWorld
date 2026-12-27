# Silverfy themes

The single source of truth for the theme set shared by the Android app, the web player and the browser extension.
Every platform uses the same ids, names and colours. Keep them in sync when one changes.

`classic` is the original look and stays the default, so existing users see no change until they pick a theme.

| Section | id | Name | Mode | bg | surface | surface2 | text | text2 | accent | onAccent | accent2 | divider | Web font |
|---|---|---|---|---|---|---|---|---|---|---|---|---|---|
| — | `classic` | Classic | follows system | (existing tokens) | | | | | | | | | DM Sans |
| Soft & Cute | `kawaii` | Kawaii | light | #FFF4F8 | #FFFFFF | #FFE3EE | #4A2B3A | #8A6676 | #FF5C9D | #FFFFFF | #8FD3FF | #F5CFDD | Quicksand |
| Soft & Cute | `cottagecore` | Cottagecore | light | #F6F1E4 | #FFFBF2 | #ECE3CC | #3B3326 | #6E6450 | #5E8146 | #FFFFFF | #D98E73 | #DDD2B8 | Lora |
| Soft & Cute | `coquette` | Coquette | light | #FFF0F3 | #FFF9FA | #F9D9E0 | #5A1E2E | #9A5B6B | #B5395B | #FFFFFF | #F4B6C2 | #F0CDD5 | Playfair Display |
| Futuristic & Retro | `cyberpunk` | Cyberpunk | dark | #0A0A12 | #131322 | #1D1D33 | #EAF6FF | #8C9BB5 | #FCEE0A | #0A0A12 | #00F0FF | #2A2A44 | Rajdhani |
| Futuristic & Retro | `vaporwave` | Vaporwave | dark | #1B1035 | #261649 | #33205E | #FDF0FF | #C3A8E0 | #FF71CE | #1B1035 | #01CDFE | #3F2A6E | Space Grotesk |
| Futuristic & Retro | `nineties` | 90s Kid | light | #FFF8E7 | #FFFFFF | #E9F3FF | #1E1E3F | #55557A | #7B2FF7 | #FFFFFF | #00B8A0 | #E2DCCB | Fredoka |
| Artistic & Indie | `minimalist` | Minimalist | light | #FAFAFA | #FFFFFF | #F0F0F0 | #111111 | #6B6B6B | #111111 | #FFFFFF | #9A9A9A | #E6E6E6 | Inter |
| Artistic & Indie | `indie` | Indie Kid | light | #FFF6DA | #FFFDF4 | #FCE9B0 | #262017 | #6B5F45 | #F0532F | #FFFFFF | #2FA84F | #EADBA8 | Rubik |
| Artistic & Indie | `boho` | Boho | light | #F5EBDD | #FBF5EC | #EBDCC6 | #3E2A1E | #7A6250 | #B85F37 | #FFFFFF | #7F8F50 | #E0CFB6 | Josefin Sans |
| Mystical & Fantasy | `witchcore` | Witchcore | dark | #14111A | #1E1926 | #2A2234 | #EDE6F2 | #A898B5 | #D4AF37 | #14111A | #9B6BD6 | #352C40 | Cormorant Garamond |
| Mystical & Fantasy | `zodiac` | Zodiac | dark | #0B1026 | #131A3A | #1C2550 | #F1EEDD | #A9AFCF | #E8C872 | #0B1026 | #8FA8FF | #283266 | Marcellus |
| Mystical & Fantasy | `glowwave` | Glowwave | dark | #07141A | #0E2129 | #153039 | #E8FFFB | #8FC1BA | #4DFFC3 | #07141A | #FF4DD8 | #1E3E48 | Exo 2 |
| Mystical & Fantasy | `vampire` | Vampire | dark | #0E0A0C | #1A1215 | #261A1F | #EFE6DD | #B3A39A | #D11A3F | #FFF4EE | #C9A45C | #3A2329 | Crimson Pro (titles: Cinzel) |
| Mystical & Fantasy | `winter` | Winter | dark | #0A1728 | #13263D | #1E3856 | #EEF6FF | #A9C0D8 | #7FD4FF | #06213A | #8FF0D8 | #2B4767 | Outfit |

Roles:

- **bg**: page or app background. **surface**: cards, sheets, player bar. **surface2**: hover, selected and secondary fills.
- **text** / **text2**: primary and secondary text. Tertiary text is `text2` at about 70% opacity.
- **accent**: buttons, active controls, progress, selection. **onAccent**: text and icons on accent. **accent2**: secondary highlights (tags, gradients, focus glow).
- **divider**: hairlines and borders.
- **Mode**: whether the theme is light or dark. A themed choice overrides the system light/dark setting; `classic` keeps following it.

Decorative touches (web and extension only, all pure CSS, never images):

- `nineties`: thick 2px borders on cards and a subtle confetti/Memphis-pattern page background using `accent`/`accent2` at low opacity.
- `cyberpunk` and `glowwave`: soft neon glow (`box-shadow` in accent) on the primary buttons and the progress bar.
- `vaporwave`: a gradient page background from bg towards #2B1559 and a sunset gradient (accent→accent2) on the primary button.
- `zodiac` and `witchcore`: a faint star-dot background pattern.
- `kawaii` and `coquette`: larger corner radii (pill buttons, cards +6px).
- `minimalist`: no gradients or shadows; radii reduced.
- `vampire`: a moon glow and a crimson haze behind the page with slowly drifting fog, gold hairline frames on artwork and cards, squared gold-edged primary buttons that grow a small blood drop on hover, and a candle-flicker glow on the progress bar. The large titles use Cinzel on the web. All motion stops under `prefers-reduced-motion`; the extension keeps only the static parts.
- `winter`: frosted-glass cards, sidebar and player over an aurora whose curtains fold and ripple (`lib/winter/aurora.ts`) and a realistic Antarctic range and snow plain (`assets/winter/antarctica.webp`, and `antarctica-tall.webp` for phones: a 3D render made for Silverfy, with a transparent sky), ice-cut primary buttons, and frost in the window's corners. On the web, `lib/winter/snowEngine.ts` adds the physics: flakes fall through gusting wind, pile up on artwork, cards and the player, slump, spill and avalanche off them, and drift along the floor; icicles drip, snap and shatter. Snowfall follows the volume and the song's progress; a press knocks snow loose. Under `prefers-reduced-motion` only still, settled snow remains. The phone has the same scene, aurora and snow (`ui/theme/winter/`), with its pictures in the theme's pack and switches for the snow and the aurora under the theme list. The mark is carved in ice too: on the web while the theme is on, and on the phone as the Winter choice under Settings, App icon. The extension has the colours only.

Storage keys: web `silverfy:theme` (localStorage), extension `silverfy.theme` (browser.storage.local), Android the app's own settings store.

## Theme packs (Android)

The Android app ships with Classic only. Every other theme is a pack in this repo's [`theme-packs/`](../theme-packs) folder, downloaded the first time someone picks it in **Settings → Appearance → Theme** and kept on the phone after that (`data/themes/ThemePacks.kt`).

- `theme-packs/index.json` lists the themes: id, name, section, light/dark, three swatch colours, download size and version. The picker shows this list, so a theme added here appears in the app without an app update.
- `theme-packs/<id>/pack.json` holds the theme's colours (the roles in the table above) and any files it draws with, each with its SHA-256 and size. Those files sit next to it in the same folder.
- The app reads the folder from the `main` branch on GitHub (`ThemePacks.BASE_URL`), so a pack change is live once it is merged to `main`.
- To change a theme, edit its `pack.json` (and files), then raise its `version` in both `pack.json` and `index.json`. Phones that already have it fetch the new version the next time the picker opens.
- `ThemePacksTest` checks every pack against the index and its checksums, so run the app's unit tests before merging.

- On every launch the app refreshes the list, updates downloaded themes, and downloads any theme that is new since it last looked (`ThemePacks.syncOnLaunch`). Add new themes at the end of `index.json`: a phone that has never looked fetches the last one. Opening a new version of the app puts the newest theme on, once per theme (`ThemeUpdates`); a fresh install keeps Classic.
- The theme list also opens from the profile picture's menu, with **Use default theme** (Classic) at its top. The menu itself offers the default theme and the one used before.

## App updates (Android)

Releases are published on GitHub Releases with the APKs attached (`Silverfy-vX.Y.apk`, as the release workflow names them).

- On every launch, and every 6 hours in the background (`data/update/UpdateCheckWorker.kt`), the app compares the latest release's tag with its own version.
- A newer version shows a pop-up notification once per version, an exclamation badge on the profile picture, the update sheet, and a **Software update** row at the top of Settings.
- **Update now** downloads the APK inside the app and installs it through a package-installer session (`data/update/SelfInstaller.kt`). The first in-app update shows Android's confirmation. From Android 12 on, later updates install without asking again, because the app becomes its own installer.
- While the app is closed, with nothing playing and on Wi-Fi, a new version installs itself (`AutoUpdater`). Android allows this from version 12, once Silverfy has installed an update itself; until then, and with **Update automatically** off, the notification asks as before.
