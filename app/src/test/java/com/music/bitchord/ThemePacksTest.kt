package com.music.bitchord

import com.music.bitchord.data.themes.ThemePacks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.security.MessageDigest

/**
 * Checks the packs as they are published in the repo's theme-packs/ folder,
 * the same files the app downloads: a broken pack fails here, not on a phone.
 */
class ThemePacksTest {

    private val packs: File = listOf(File("../theme-packs"), File("theme-packs")).first { it.isDirectory }

    @Test
    fun theIndexListsEveryPackAndNothingElse() {
        val index = ThemePacks.parseIndex(File(packs, "index.json").readText())
        val folders = packs.listFiles { f -> f.isDirectory }!!.map { it.name }.toSet()
        assertEquals(folders, index.themes.map { it.id }.toSet())
        assertTrue(index.themes.none { it.id == "classic" })
    }

    @Test
    fun everyPackBecomesATheme() {
        val index = ThemePacks.parseIndex(File(packs, "index.json").readText())
        index.themes.forEach { entry ->
            val pack = ThemePacks.parsePack(File(packs, "${entry.id}/pack.json").readText())
            assertEquals(entry.id, pack.id)
            assertEquals(entry.version, pack.version)
            assertEquals(entry.dark, pack.dark)
            val palette = ThemePacks.toPalette(pack)
            assertEquals(entry.name, palette.name)
            assertEquals(entry.section, palette.section.name)
            assertEquals(3, entry.swatch.size)
            entry.swatch.forEach { ThemePacks.parseColor(it) }
        }
    }

    @Test
    fun packFilesMatchTheirChecksums() {
        val index = ThemePacks.parseIndex(File(packs, "index.json").readText())
        index.themes.forEach { entry ->
            val pack = ThemePacks.parsePack(File(packs, "${entry.id}/pack.json").readText())
            pack.assets.forEach { asset ->
                val file = File(packs, "${entry.id}/${asset.name}")
                assertTrue("${asset.name} missing", file.isFile)
                assertEquals(asset.bytes, file.length())
                val sum = MessageDigest.getInstance("SHA-256").digest(file.readBytes()).joinToString("") { "%02x".format(it) }
                assertEquals(asset.sha256, sum)
            }
        }
    }

    @Test
    fun newThemesAreTheOnesNotSeenBefore() {
        val ids = listOf("kawaii", "vampire", "winter")
        assertEquals(listOf("winter"), ThemePacks.newThemes(ids, setOf("kawaii", "vampire")))
        assertEquals(emptyList<String>(), ThemePacks.newThemes(ids, ids.toSet()))
        // A phone that has never looked gets the newest only, not every theme.
        assertEquals(listOf("winter"), ThemePacks.newThemes(ids, null))
    }

    @Test
    fun aNewThemeGoesOnWithAnUpdateOnly() {
        // First run of this code: only an install that replaced an older version is an update.
        assertTrue(com.music.bitchord.data.themes.ThemeUpdates.isUpdate(0, 31, installedBefore = true))
        assertFalse(com.music.bitchord.data.themes.ThemeUpdates.isUpdate(0, 31, installedBefore = false))
        assertTrue(com.music.bitchord.data.themes.ThemeUpdates.isUpdate(31, 32, installedBefore = true))
        assertFalse(com.music.bitchord.data.themes.ThemeUpdates.isUpdate(31, 31, installedBefore = true))
    }

    @Test
    fun colours() {
        assertEquals(androidx.compose.ui.graphics.Color(0xFFD11A3F), ThemePacks.parseColor("#D11A3F"))
        assertEquals(ThemePacks.parseColor("#80FFFFFF").alpha, 128 / 255f, 0.01f)
    }

    @Test(expected = IllegalArgumentException::class)
    fun aBadColourIsRefused() {
        ThemePacks.parseColor("#12345")
    }
}
