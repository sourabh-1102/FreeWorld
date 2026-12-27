package com.music.bitchord

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ThemeIconTest {
    private fun next(theme: String, current: AppIcon, picked: Boolean = false, auto: Boolean = false) =
        ThemeIcon.next(theme, current, picked, auto)

    @Test
    fun `winter brings its icon and leaving it brings the default back`() {
        assertEquals(AppIcon.Winter, next("winter", AppIcon.Default))
        assertNull(next("winter", AppIcon.Winter, auto = true))
        assertEquals(AppIcon.Default, next("vampire", AppIcon.Winter, auto = true))
        assertNull(next("vampire", AppIcon.Default))
    }

    @Test
    fun `an icon someone chose stays`() {
        assertNull(next("winter", AppIcon.Default, picked = true))
        assertNull(next("vampire", AppIcon.Winter, picked = true))
        // Chosen before choices were recorded.
        assertNull(next("winter", AppIcon.PixelGlass))
        assertNull(next("vampire", AppIcon.Winter))
    }
}
