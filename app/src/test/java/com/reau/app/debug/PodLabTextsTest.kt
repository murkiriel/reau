package com.reau.app.debug

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The texts of the pod's lab screen (debug build only): in `src/debug/res` (a release does not carry them), in pt, en, es and hi with the same names, none typed in the code, and every one
 * the screen asks for there. The lab and its activity are not in a release (the release source set has no stub of them), and the debug package is the one the release audit refuses.
 */
class PodLabTextsTest {
    private val root = File("src")
    private val folders = mapOf("en" to "values", "pt" to "values-pt", "es" to "values-es", "hi" to "values-hi", "it" to "values-it", "th" to "values-th", "de" to "values-de", "fr" to "values-fr", "id" to "values-in", "ko" to "values-ko")

    private fun strings(folder: String): Map<String, String> =
        Regex("""<string name="([^"]+)"[^>]*>(.*?)</string>""", RegexOption.DOT_MATCHES_ALL)
            .findAll(File(root, "debug/res/$folder/pod_lab.xml").readText()).associate { it.groupValues[1] to it.groupValues[2] }

    private val screen = listOf("PodLabScreen.kt", "PodLabActivity.kt", "PodLabModel.kt", "PodLabEnvironment.kt").joinToString("\n") { File(root, "debug/java/com/reau/app/debug/$it").readText() }

    @Test
    fun `every text the screen uses exists in the four languages with the same names, and is not the English one in the other three`() {
        val used = Regex("""R\.string\.(pod_lab_\w+)""").findAll(screen).map { it.groupValues[1] }.toSet()
        assertTrue("the screen uses ${used.size} texts", used.size >= 20)
        val en = strings("values")
        assertEquals(used.sorted(), en.keys.sorted())
        for ((lang, folder) in folders) {
            val texts = strings(folder)
            assertEquals(lang, en.keys, texts.keys)
            for (key in used) {
                assertTrue("$lang/$key is empty", texts.getValue(key).isNotBlank())
                if (lang != "en" && key !in SAME_EVERYWHERE) assertNotEquals("$lang/$key is the English text", en.getValue(key), texts.getValue(key))
            }
        }
    }

    @Test
    fun `no text of the screen is typed in the code, and the main texts do not carry the lab's`() {
        val code = screen.lines().filterNot { it.trimStart().startsWith("*") || it.trimStart().startsWith("/*") || it.trimStart().startsWith("//") }
        assertFalse("a Text with a string literal", code.any { Regex("""\bText\(\s*"""").containsMatchIn(it) })
        for (folder in folders.values) assertFalse(folder, "pod_lab_" in File(root, "main/res/$folder/strings.xml").readText())
    }

    @Test
    fun `the lab and its activity are only in the debug source set, and the release source set has the stubs of the five and the Pod's two`() {
        for (name in listOf("PodLabScreen.kt", "PodLabActivity.kt", "PodLabModel.kt")) {
            assertTrue(File(root, "debug/java/com/reau/app/debug/$name").isFile)
            assertTrue(File(root, "debug/java/com/reau/app/debug/$name").readText().lines().first() == "package com.reau.app.debug")
            assertFalse(File(root, "main/java/com/reau/app/debug/$name").exists())
        }
        assertEquals(
            listOf("ArrowTrial.kt", "BrandFake.kt", "DebugTriggers.kt", "FaultInjection.kt", "FpsCounter.kt", "PodArrowTrial.kt", "PodFaultInjection.kt"),
            File(root, "release/java/com/reau/app/devtools").list()!!.sorted(),
        )
        assertEquals(7, File(root, "release").walkTopDown().count { it.isFile })
        assertFalse(File(root, "main/AndroidManifest.xml").readText().contains("PodLabActivity"))
    }

    private companion object {
        /** Texts that are the same in every language (a technical word with its code). */
        val SAME_EVERYWHERE = setOf<String>()
    }
}
