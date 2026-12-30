package com.reau.app.ui

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Pod's "Android Auto size" row in the settings, read from the code like the rest of the panel's selector: three buttons under the orientation's, drawn in every position (with the upright words when upright), strings in the nine languages. */
class PodLandscapeSizeUiTest {
    private val ui = File("src/main/java/com/reau/app/ui/PanelTypeUi.kt").readText()
    private val row = ui.substringAfter("private fun PodLandscapeSizeRow(").substringBefore("\n}\n")

    @Test
    fun `the row follows the orientation's, in every position, in the Pod's own rows (every build)`() {
        assertTrue(
            "if (PanelChoice.podRowsShown(s)) {\n                add { PodOrientationRow(s, change, locked = !enabled) }" in ui,
        )
        val shown = ui.substringAfter("add { PodOrientationRow(s, change, locked = !enabled) }").substringBefore("        },\n        tag = \"group_panel_type\"")
        assertTrue(shown, "add { PodLandscapeSizeRow(s, change) }" in shown)
        assertFalse("not only on its side any more: Large counts upright too", "if (s.podOrientation.landscape) add { PodLandscapeSizeRow" in shown)
    }

    @Test
    fun `upright the words under the buttons are the upright ones for Large and Larger, the usual one for Normal`() {
        assertTrue("val upright = !s.podOrientation.landscape" in row)
        assertTrue("PodLandscapeSize.LARGE to R.string.pod_landscape_size_sub_large_upright" in row)
        assertTrue("PodLandscapeSize.LARGER to R.string.pod_landscape_size_sub_larger_upright" in row)
        assertTrue("uprightSubs.takeIf { upright }?.get(s.podLandscapeSize) ?: subs.getValue(s.podLandscapeSize)" in row)
    }

    @Test
    fun `the explanation no longer says that it only counts on its side, in any language`() {
        val old = mapOf(
            "values" to "It only counts on its side", "values-pt" to "Só vale deitado", "values-es" to "Solo vale en horizontal", "values-de" to "Gilt nur quer",
            "values-fr" to "Ne compte que sur le côté", "values-in" to "Hanya berlaku saat miring", "values-it" to "Vale solo di lato", "values-hi" to "केवल लेटे हुए रुख़ में लागू होता है",
            "values-th" to "มีผลเฉพาะในแนวนอน", "values-ko" to "가로에서만 적용",
        )
        for ((dir, text) in old) {
            val info = words("$dir").substringAfter("name=\"pod_landscape_size_info\">").substringBefore("</string>")
            assertFalse("$dir still says it is only for the phone on its side", info.contains(text, ignoreCase = true))
        }
        val en = words("values").substringAfter("name=\"pod_landscape_size_info\">").substringBefore("</string>")
        assertTrue(en, "upright it only counts with a 1080p picture" in en && "Large keeps the whole app bar" in en)
        val pt = words("values-pt").substringAfter("name=\"pod_landscape_size_info\">").substringBefore("</string>")
        assertTrue(pt, "em pé só vale com a imagem em 1080p" in pt && "o Grande mantém a barra de apps inteira" in pt)
    }

    @Test
    fun `three buttons write the setting, one per size, with their tags and the explanation`() {
        assertTrue("pod_landscape_size_\${it.name.lowercase()}" in row)
        assertTrue("sizes.indexOf(s.podLandscapeSize), { change(s.copy(podLandscapeSize = sizes[it])) }" in row)
        assertTrue("val sizes = PodLandscapeSize.entries" in row)
        assertEquals(3, com.reau.app.video.PodLandscapeSize.entries.size)
        for (name in listOf("title", "info", "normal", "large", "larger", "sub_normal", "sub_large", "sub_larger", "sub_large_upright", "sub_larger_upright")) {
            assertTrue(name, "R.string.pod_landscape_size_$name" in row)
        }
        assertFalse("it does not touch the pod's own density number", "podDensity" in row)
    }

    @Test
    fun `the upright words and the explanation say it is only with the 1080p picture, in every language`() {
        for (dir in listOf("values", "values-pt", "values-es", "values-hi", "values-it", "values-th", "values-de", "values-fr", "values-in", "values-ko")) {
            val xml = words("$dir")
            for (name in listOf("pod_landscape_size_info", "pod_landscape_size_sub_large_upright", "pod_landscape_size_sub_larger_upright")) {
                val text = xml.substringAfter("name=\"$name\">").substringBefore("</string>")
                assertTrue("$dir $name: no mention of 1080p: $text", "1080p" in text)
            }
        }
    }

    @Test
    fun `every string is in the nine languages`() {
        val names = listOf("title", "normal", "large", "larger", "sub_normal", "sub_large", "sub_larger", "sub_large_upright", "sub_larger_upright", "info").map { "pod_landscape_size_$it" }
        for (dir in listOf("values", "values-pt", "values-es", "values-hi", "values-it", "values-th", "values-de", "values-fr", "values-in", "values-ko")) {
            val xml = words("$dir")
            for (n in names) assertEquals("$dir $n", 1, Regex("<string name=\"$n\">[^<]+</string>").findAll(xml).count())
        }
    }

    /** The texts of [dir], with no `formatted="false"`, which a text with a percent sign has. */
    private fun words(dir: String) = File("src/main/res/$dir/strings.xml").readText().replace(" formatted=\"false\">", ">")
}
