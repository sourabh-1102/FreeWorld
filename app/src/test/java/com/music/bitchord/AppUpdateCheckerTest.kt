package com.music.bitchord

import com.music.bitchord.data.AppUpdateChecker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdateCheckerTest {

    @Test
    fun newerNumbersWin() {
        assertTrue(AppUpdateChecker.isNewer("1.9", "1.8"))
        assertTrue(AppUpdateChecker.isNewer("1.10", "1.9"))
        assertTrue(AppUpdateChecker.isNewer("2.0", "1.99.9"))
        assertTrue(AppUpdateChecker.isNewer("1.8.1", "1.8"))
    }

    @Test
    fun sameOrOlderIsNotAnUpdate() {
        assertFalse(AppUpdateChecker.isNewer("1.8", "1.8"))
        assertFalse(AppUpdateChecker.isNewer("1.7", "1.8"))
        assertFalse(AppUpdateChecker.isNewer("1.8", "1.8.0"))
    }

    @Test
    fun aBetaIsOlderThanItsRelease() {
        assertTrue(AppUpdateChecker.isNewer("1.8", "1.8-beta2"))
        assertFalse(AppUpdateChecker.isNewer("1.8-beta3", "1.8"))
    }

    @Test
    fun aNewerReleaseIsReported() {
        val body = """
            {"tag_name":"v2.0","html_url":"https://github.com/x/y/releases/tag/v2.0","body":"What's new",
             "assets":[{"name":"Silverfy-v2.0.apk","state":"uploaded","browser_download_url":"https://example.com/a.apk"}]}
        """.trimIndent()
        val info = AppUpdateChecker.parseRelease(body, "1.8")
        assertNotNull(info)
        assertEquals("2.0", info!!.version)
        assertEquals("What's new", info.notes)
    }

    @Test
    fun anOlderOrBrokenReleaseIsIgnored() {
        assertNull(AppUpdateChecker.parseRelease("""{"tag_name":"v1.0","html_url":"u"}""", "1.8"))
        assertNull(AppUpdateChecker.parseRelease("""{"html_url":"u"}""", "1.8"))
        assertNull(AppUpdateChecker.parseRelease("""[]""", "1.8"))
    }
}
