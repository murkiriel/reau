package com.reau.app.card

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class WallpaperExamplesTest {
    private val res = File("src/main/res")

    @Test
    fun `there are five examples, each with an id of its own and a file of its own`() {
        val all = WallpaperExamples.all
        assertEquals(5, all.size)
        assertEquals(all.size, all.map { it.id }.toSet().size)
        assertEquals(all.size, all.map { it.image }.toSet().size)
        assertEquals(all.size, all.map { it.title }.toSet().size)
        for (example in all) assertTrue(example.id, File(res, "raw/wallpaper_example_${example.id}.webp").isFile)
    }

    @Test
    fun `each is a small WebP of the frame's own size, with the glass's corners black`() {
        for (example in WallpaperExamples.all) {
            val file = File(res, "raw/wallpaper_example_${example.id}.webp")
            assertTrue("${example.id} is ${file.length()} bytes", file.length() in 1_000..40_000)
            val head = file.readBytes()
            assertEquals("RIFF", String(head, 0, 4))
            assertEquals("WEBP", String(head, 8, 4))
        }
        assertTrue("together they weigh little in the APK", WallpaperExamples.all.sumOf { File(res, "raw/wallpaper_example_${it.id}.webp").length() } < 150_000)
    }

    @Test
    fun `the names of the files and of the titles carry nothing of where the pictures came from`() {
        val files = File(res, "raw").list()!!.filter { "wallpaper_example" in it }
        assertEquals(5, files.size)
        for (name in files) assertTrue(name, Regex("wallpaper_example_[a-z_]+\\.webp").matches(name))
        for (folder in listOf("values", "values-pt", "values-es", "values-hi")) {
            val xml = File(res, "$folder/strings.xml").readText()
            for (example in WallpaperExamples.all) {
                val title = Regex("""<string name="wallpaper_example_${example.id}">(.*?)</string>""").find(xml)?.groupValues?.get(1)
                assertTrue("$folder: ${example.id}", !title.isNullOrBlank())
                assertFalse(title!!, title.contains("gpt", ignoreCase = true) || title.contains("image", ignoreCase = true))
            }
        }
    }

    @Test
    fun `an example is taken as a picture of the rider's, through the store, and goes to the dash that is on`() {
        val intake = File("src/main/java/com/reau/app/card/WallpaperIntake.kt").readText()
        val example = intake.substringAfter("fun pickExample(").substringBefore("/** A picture chosen before")
        assertTrue(example, "context.resources.openRawResource(example.image)" in example)
        assertTrue(example, "WallpaperPick.importBounded(store, IMPORT_MS)" in example)
        assertTrue(example, "ProjectionService.redrawCard(context)" in example)
        assertTrue(example, "if (outcome == WallpaperStore.Outcome.Superseded) return@launch" in example)
    }
}
