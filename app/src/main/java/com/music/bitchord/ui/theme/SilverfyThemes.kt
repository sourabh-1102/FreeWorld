package com.music.bitchord.ui.theme

import androidx.annotation.StringRes
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import com.music.bitchord.R
import com.music.bitchord.data.settings.AppSettings

/** The picker's groups, in the order docs/SILVERFY_THEMES.md lists them. */
enum class ThemeSection(@StringRes val label: Int) {
    SOFT_CUTE(R.string.theme_section_soft_cute),
    FUTURISTIC_RETRO(R.string.theme_section_futuristic_retro),
    ARTISTIC_INDIE(R.string.theme_section_artistic_indie),
    MYSTICAL_FANTASY(R.string.theme_section_mystical_fantasy),
}

/**
 * One Silverfy theme, in the spec's own roles rather than Material's.
 *
 * The web player and the extension read the same table, so the fields mirror
 * its columns one for one; [colorScheme] is where they are mapped onto
 * Material 3. Unlike Classic, a theme is either light or dark ([dark]) and
 * ignores the system and in-app light/dark choice.
 */
class SilverfyPalette(
    val id: String,
    /** The theme's own name, as its pack gives it. */
    val name: String,
    val section: ThemeSection,
    val dark: Boolean,
    val bg: Color,
    val surface: Color,
    val surface2: Color,
    val text: Color,
    val text2: Color,
    val accent: Color,
    val onAccent: Color,
    val accent2: Color,
    val divider: Color,
) {
    val colorScheme: ColorScheme by lazy { buildColorScheme() }

    private fun buildColorScheme(): ColorScheme {
        // Containers are the accent washed into the surface, so a filled chip
        // or selected row still reads as the theme's colour without shouting.
        val primaryContainer = accent.copy(alpha = 0.22f).compositeOver(surface)
        val secondaryContainer = accent2.copy(alpha = 0.22f).compositeOver(surface)
        val onAccent2 = contentOn(accent2)
        val between = lerp(surface, surface2, 0.5f)
        val highest = lerp(surface2, text, 0.06f)
        return if (dark) {
            darkColorScheme(
                primary = accent, onPrimary = onAccent,
                primaryContainer = primaryContainer, onPrimaryContainer = text,
                inversePrimary = accent,
                secondary = accent2, onSecondary = onAccent2,
                secondaryContainer = secondaryContainer, onSecondaryContainer = text,
                tertiary = accent2, onTertiary = onAccent2,
                tertiaryContainer = secondaryContainer, onTertiaryContainer = text,
                background = bg, onBackground = text,
                surface = surface, onSurface = text,
                surfaceVariant = surface2, onSurfaceVariant = text2,
                surfaceTint = accent,
                inverseSurface = text, inverseOnSurface = bg,
                outline = divider, outlineVariant = divider,
                surfaceBright = surface2, surfaceDim = bg,
                surfaceContainerLowest = bg, surfaceContainerLow = surface,
                surfaceContainer = between, surfaceContainerHigh = surface2,
                surfaceContainerHighest = highest,
            )
        } else {
            lightColorScheme(
                primary = accent, onPrimary = onAccent,
                primaryContainer = primaryContainer, onPrimaryContainer = text,
                inversePrimary = accent,
                secondary = accent2, onSecondary = onAccent2,
                secondaryContainer = secondaryContainer, onSecondaryContainer = text,
                tertiary = accent2, onTertiary = onAccent2,
                tertiaryContainer = secondaryContainer, onTertiaryContainer = text,
                background = bg, onBackground = text,
                surface = surface, onSurface = text,
                surfaceVariant = surface2, onSurfaceVariant = text2,
                surfaceTint = accent,
                inverseSurface = text, inverseOnSurface = bg,
                outline = divider, outlineVariant = divider,
                surfaceBright = surface, surfaceDim = surface2,
                surfaceContainerLowest = surface, surfaceContainerLow = bg,
                surfaceContainer = between, surfaceContainerHigh = surface2,
                surfaceContainerHighest = highest,
            )
        }
    }
}

/** The spec gives no on-colour for accent2, so it is whichever of black or white reads. */
private fun contentOn(color: Color): Color =
    if (color.luminance() > 0.4f) Color(0xFF111111) else Color.White

/**
 * The theme being painted, or null for Classic. For the few surfaces whose
 * Classic colours are fixed values rather than colour-scheme roles: they keep
 * those values under Classic, so it stays exactly as it was, and take the
 * theme's own role under any other.
 */
val LocalSilverfyPalette = staticCompositionLocalOf<SilverfyPalette?> { null }

/**
 * Classic and the themes on this phone. Only Classic ships in the app; every
 * other theme is a pack downloaded on demand (data/themes/ThemePacks), so the
 * list here is whatever has been downloaded.
 */
object SilverfyThemes {
    const val CLASSIC = AppSettings.DEFAULT_COLOR_THEME

    /** The downloaded themes, ready to apply. */
    val all: List<SilverfyPalette>
        get() = com.music.bitchord.data.themes.ThemePacks.installed.value.values.map { it.palette }

    /** The theme for a stored id, or null for Classic and for any theme that isn't downloaded (yet). */
    fun byId(id: String): SilverfyPalette? = com.music.bitchord.data.themes.ThemePacks.palette(id)
}
