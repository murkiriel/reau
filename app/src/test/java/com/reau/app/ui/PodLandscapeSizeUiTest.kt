package com.reau.app.ui

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Pod's "Android Auto size" row in the settings, read from the code like the rest of the panel's selector: three buttons under the orientation's, drawn only for the positions on their side, strings in the four languages. */
class PodLandscapeSizeUiTest {
    private val ui = File("src/main/java/com/reau/app/ui/PanelTypeUi.kt").readText()
    private val row = ui.substringAfter("private fun PodLandscapeSizeRow(").substringBefore("/** The test key of the debug build")

    @Test
    fun `the row follows the orientation's, only for the positions on their side, in the Pod's lab section`() {
        assertTrue(
            "if (PanelChoice.labShown(s, debugBuild)) {\n                add { PodOrientationRow(s, change) }" in ui,
        )
        val shown = ui.substringAfter("add { PodOrientationRow(s, change) }").substringBefore("add { PodTouchOffsetRow(s, change) }")
        assertTrue(shown, "if (s.podOrientation.landscape) add { PodLandscapeSizeRow(s, change) }" in shown)
    }

    @Test
    fun `three buttons write the setting, one per size, with their tags and the explanation`() {
        assertTrue("pod_landscape_size_\${it.name.lowercase()}" in row)
        assertTrue("sizes.indexOf(s.podLandscapeSize), { change(s.copy(podLandscapeSize = sizes[it])) }" in row)
        assertTrue("val sizes = PodLandscapeSize.entries" in row)
        assertEquals(3, com.reau.app.video.PodLandscapeSize.entries.size)
        for (name in listOf("title", "info", "normal", "large", "larger", "sub_normal", "sub_large", "sub_larger")) {
            assertTrue(name, "R.string.pod_landscape_size_$name" in row)
        }
        assertFalse("it does not touch the pod's own density number", "podDensity" in row)
    }

    @Test
    fun `every string is in the four languages`() {
        val names = listOf("title", "normal", "large", "larger", "sub_normal", "sub_large", "sub_larger", "info").map { "pod_landscape_size_$it" }
        for (dir in listOf("values", "values-pt", "values-es", "values-hi", "values-it", "values-th", "values-de", "values-fr", "values-in")) {
            val xml = File("src/main/res/$dir/strings.xml").readText()
            for (n in names) assertEquals("$dir $n", 1, Regex("<string name=\"$n\">[^<]+</string>").findAll(xml).count())
        }
    }
}
