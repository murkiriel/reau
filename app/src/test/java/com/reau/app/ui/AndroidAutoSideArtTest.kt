package com.reau.app.ui

import com.reau.app.R
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Android Auto's side of the bridge has its own drawing (the owner's choice of 15/12/2026, "B": the phone sending its picture), in the family of the approved drawings of the
 * Tripper Dash and the Tripper Pod: two variants chosen by the app's own theme, strokes only, the same 240 square.
 */
class AndroidAutoSideArtTest {
    private fun res(path: String) = File("src/main/res/$path").readText()
    private fun main(path: String) = File("src/main/java/com/reau/app/$path").readText()
    private fun noComments(xml: String) = xml.replace(Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL), "")

    @Test
    fun `the drawing comes in the variant of the theme in force`() {
        assertEquals(R.drawable.side_android_auto_dark, PanelArt.androidAuto(dark = true))
        assertEquals(R.drawable.side_android_auto_light, PanelArt.androidAuto(dark = false))
        assertNotEquals(PanelArt.androidAuto(dark = true), PanelArt.androidAuto(dark = false))
    }

    @Test
    fun `the bridge draws it on Android Auto's side only, and the panel's side keeps the panel's drawing`() {
        val bridge = main("ui/components/Bridge.kt")
        assertTrue(bridge, "StatusSide(aa.label, aa.value, aa.kind, R.drawable.ic_ms_smartphone, Modifier.fillMaxSize(), aa.tag, phoneArt = true)" in bridge)
        assertFalse("the panel's side is not drawn as a phone", Regex("""StatusSide\(panel\.label[^\n]*phoneArt""").containsMatchIn(bridge))
        assertTrue(bridge, "painterResource(PanelArt.androidAuto(dark))" in bridge)
    }

    @Test
    fun `strokes in the panels' colours, the same square, nothing painted behind`() {
        for ((name, ink) in listOf("side_android_auto_dark" to "#ECE7DD", "side_android_auto_light" to "#211D16")) {
            val xml = noComments(res("drawable/$name.xml"))
            assertTrue(name, "android:viewportWidth=\"240\"" in xml && "android:viewportHeight=\"240\"" in xml)
            assertTrue("$name: the phone in the ink of its theme", "android:strokeColor=\"$ink\"" in xml)
            assertTrue("$name: the picture going out in the yellow of the panels' arrows", "android:strokeColor=\"#E1AD01\"" in xml)
            val fills = Regex("""android:fillColor="([^"]+)"""").findAll(xml).map { it.groupValues[1] }.toList()
            assertEquals("$name: only the phone's small home dot is filled, in the ink", listOf(ink), fills)
            assertFalse("$name has a background layer", "android:background" in xml || "<shape" in xml || "<layer-list" in xml)
        }
        assertFalse("the light variant has none of the dark theme's ink", "#ECE7DD" in noComments(res("drawable/side_android_auto_light.xml")))
    }
}
