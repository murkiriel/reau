package com.reau.app.ui

import com.reau.app.card.WallpaperProblem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class WallpaperProblemTextTest {
    @Test
    fun `each problem has its own words`() {
        val ids = WallpaperProblem.entries.map { WallpaperProblemText.of(it) }
        assertEquals("one text for each, none shared", WallpaperProblem.entries.size, ids.toSet().size)
    }

    @Test
    fun `the words are there in the four languages, and say nothing of an address or a file name`() {
        // The one that is no failure has a name of the cut's screen.
        val names = WallpaperProblem.entries.map { if (it == WallpaperProblem.CUT_SHORTER) "wallpaper_cut_shorter" else "wallpaper_problem_" + it.name.lowercase() }
        for (folder in listOf("values", "values-pt", "values-es", "values-hi", "values-it", "values-th", "values-de", "values-fr", "values-in", "values-ko")) {
            val xml = File("src/main/res/$folder/strings.xml").readText()
            for (name in names + listOf("warn_wallpaper_title", "problem_card_draw", "card_own_name", "card_preview_description", "card_preview_unavailable")) {
                val text = Regex("""<string name="$name">(.*?)</string>""").find(xml)?.groupValues?.get(1)
                assertTrue("$folder: $name", !text.isNullOrBlank())
                assertTrue("$folder: $name is said in words, with no %s", "%" !in text!!)
            }
        }
    }

    @Test
    fun `the main screen warns only while there is a problem with the picture`() {
        assertEquals(emptyList<MainLook.Warning>(), WallpaperProblemText.warnings(null))
        for (problem in WallpaperProblem.entries) assertEquals(listOf(MainLook.Warning.WALLPAPER), WallpaperProblemText.warnings(problem))
    }

    @Test
    fun `the card says the problem once, right under the buttons and before the picture and the gallery`() {
        val screen = File("src/main/java/com/reau/app/ui/WallpaperScreen.kt").readText()
        val rows = screen.substringAfter("val rows = listOfNotNull").substringBefore("SettingsGroup(")
        assertEquals("said once", 1, Regex("\"card_problem\"").findAll(screen).count())
        val order = listOf("tag = \"card_now\"", "tag = \"card_converting\"", "tag = \"card_problem\"", "CardPreview(s.cardImage)", "WallpaperGalleryRow(")
        val at = order.map { rows.indexOf(it) }
        assertTrue("all there: $at", at.all { it >= 0 })
        assertEquals("in this order", at.sorted(), at)
    }

    @Test
    fun `the state carries the problem to the screen`() {
        val state = MainUiState().withWallpaperProblem(WallpaperProblem.MISSING)
        assertEquals(WallpaperProblem.MISSING, state.wallpaperProblem)
        assertEquals(null, state.withWallpaperProblem(null).wallpaperProblem)
    }
}
