package com.reau.app.card

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import kotlin.concurrent.thread

/**
 * The number the preview and the gallery watch ([WallpaperChanges]): the screens are drawn again when it moves, so everything that changes what they show has to move it, once at least and
 * never back, from whichever thread it is changed.
 */
class WallpaperChangesTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val imaging = object : WallpaperStore.Imaging {
        override fun keepOriginal(source: File, original: File): WallpaperStore.Imaging.Info {
            original.writeText("original")
            return WallpaperStore.Imaging.Info("image/jpeg", 10, 10, 10, 10)
        }

        override fun drawFrame(original: File, frame: File, params: WallpaperParams) = frame.writeText("frame ${params.serialized()}")
    }

    private fun gallery() = WallpaperGallery(File(tmp.root, "wallpaper"), listOf("x_a")) { dir -> WallpaperStore(dir, imaging) }
    private fun photo(): () -> InputStream? = { ByteArrayInputStream("a".toByteArray()) }

    private fun moves(what: String, change: () -> Unit) {
        val before = WallpaperChanges.version.value
        change()
        assertTrue("$what moves the number", WallpaperChanges.version.value > before)
    }

    @Test
    fun `a picture taken, a mark, the focus, the interval, a removal and the going back to the default each move it`() {
        val gallery = gallery()
        val id = gallery.reserve()
        moves("a picture kept") { assertEquals(WallpaperStore.Outcome.Done, gallery.store(id).import(photo())) }
        moves("a picture taken into the gallery") { gallery.adopt(id) }
        moves("a mark") { gallery.update { it.toggled("x_a") } }
        moves("the focus") { gallery.update { it.focused("x_a") } }
        moves("the interval") { gallery.update { it.withInterval(SlideInterval.ONE_MINUTE) } }
        moves("an edit of the editor") { assertEquals(WallpaperStore.Outcome.Done, gallery.store(id).edit(WallpaperParams(zoom = 2.0))) }
        moves("a removal") { gallery.delete(id) }
        moves("the going back to the default") { gallery.update { it.unmarkedAll() } }
    }

    @Test
    fun `none of them is lost when the changes come from several threads`() {
        val before = WallpaperChanges.version.value
        val workers = List(4) { thread { repeat(500) { WallpaperChanges.bump() } } }
        workers.forEach { it.join() }
        assertEquals(before + 4 * 500, WallpaperChanges.version.value)
    }
}
