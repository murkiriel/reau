package com.reau.app.card

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream

/** The gallery in the app's folder: one folder for each picture with its own framing, the file of marks, and what an earlier version's single picture becomes. */
class WallpaperGalleryTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val root get() = File(tmp.root, "wallpaper")
    private val examples = listOf("x_a", "x_b")

    private val imaging = object : WallpaperStore.Imaging {
        override fun keepOriginal(source: File, original: File): WallpaperStore.Imaging.Info {
            original.writeText("original of ${source.readText()}")
            return WallpaperStore.Imaging.Info("image/jpeg", 10, 10, 10, 10)
        }

        override fun drawFrame(original: File, frame: File, params: WallpaperParams) {
            frame.writeText("frame of ${original.readText()} with ${params.serialized()}")
        }
    }

    private fun gallery() = WallpaperGallery(root, examples) { dir -> WallpaperStore(dir, imaging) }
    private fun photo(text: String): () -> InputStream? = { ByteArrayInputStream(text.toByteArray()) }

    private fun take(gallery: WallpaperGallery, text: String): String {
        val id = gallery.reserve()
        assertEquals(WallpaperStore.Outcome.Done, gallery.store(id).import(photo(text)))
        gallery.adopt(id)
        return id
    }

    @Test
    fun `an empty folder is the empty gallery`() {
        assertEquals(WallpaperGalleryState(), gallery().state())
        assertTrue(gallery().playlist().isEmpty())
    }

    @Test
    fun `each picture has a folder of its own and a framing of its own`() {
        val gallery = gallery()
        val one = take(gallery, "one")
        val two = take(gallery, "two")
        assertEquals(listOf("u2", "u1"), listOf(two, one))
        assertEquals("original of one", gallery.store(one).originalFile.readText())
        assertEquals("original of two", gallery.store(two).originalFile.readText())
        gallery.store(one).edit(WallpaperParams(zoom = 2.0))
        assertEquals(2.0, gallery.store(one).params().zoom, 0.0)
        assertEquals("the other keeps the whole photo", 1.0, gallery.store(two).params().zoom, 0.0)
        assertEquals(File(File(root, "img"), "u1"), gallery.dirOf(one))
    }

    @Test
    fun `a picture just taken is the only one marked and the one looked at, and what was marked is not any more`() {
        val gallery = gallery()
        val one = take(gallery, "one")
        gallery.update { it.toggled("x_a") }
        val two = take(gallery, "two")
        val state = gallery.state()
        assertEquals(setOf(two), state.marked)
        assertEquals(two, state.focus)
        assertEquals(listOf(two, one), state.users)
    }

    @Test
    fun `the marks are kept in a file and read again by another gallery of the same folder`() {
        val gallery = gallery()
        take(gallery, "one")
        gallery.update { it.toggled("x_b").withInterval(SlideInterval.FIVE_MINUTES) }
        val again = gallery().state()
        assertEquals(setOf("u1", "x_b"), again.marked)
        assertEquals(SlideInterval.FIVE_MINUTES, again.interval)
        assertEquals(listOf("u1", "x_b"), gallery().playlist())
        assertTrue(File(root, "gallery.txt").isFile)
        assertFalse("nothing is left of the writing", File(root, "gallery.txt.tmp").exists())
    }

    @Test
    fun `a picture that was not taken is not in the gallery and its folder goes`() {
        val gallery = gallery()
        val id = gallery.reserve()
        val failed = gallery.store(id).import(open = { null })
        assertTrue(failed is WallpaperStore.Outcome.Failed)
        gallery.discard(id)
        assertFalse(gallery.dirOf(id).exists())
        assertTrue(gallery.state().users.isEmpty())
        assertEquals("the next one does not take its name", "u2", gallery.reserve())
    }

    @Test
    fun `a picture of the rider's own is removed from the gallery and from the phone, an example is not`() {
        val gallery = gallery()
        val one = take(gallery, "one")
        val two = take(gallery, "two")
        gallery.update { it.toggled(one) }
        val after = gallery.delete(two)
        assertEquals(listOf(one), after.users)
        assertEquals(setOf(one), after.marked)
        assertFalse(gallery.dirOf(two).exists())
        assertTrue(gallery.store(one).originalFile.isFile)
        val failure = runCatching { gallery.delete("x_a") }.exceptionOrNull()
        assertTrue(failure is IllegalArgumentException)
    }

    @Test
    fun `a name that is not a plain word has no folder`() {
        val failure = runCatching { gallery().dirOf("../outside") }.exceptionOrNull()
        assertTrue(failure is IllegalArgumentException)
    }

    @Test
    fun `the single picture of an earlier version becomes the first of the gallery, marked, with its framing and its frame to be drawn again`() {
        root.mkdirs()
        File(root, WallpaperStore.ORIGINAL).writeText("original of old")
        File(root, WallpaperStore.FRAME).writeText("a frame with a tone of the old editor")
        File(root, WallpaperStore.PARAMS).writeText("v1;zoom=2.5;cx=0.4;cy=0.5;turns=1;brightness=0.5;contrast=-0.2;softness=STRONG")
        val gallery = gallery()
        val state = gallery.state()
        assertEquals(listOf("u1"), state.users)
        assertEquals(setOf("u1"), state.marked)
        assertEquals("u1", state.focus)
        assertEquals(SlideInterval.DEFAULT, state.interval)
        val store = gallery.store("u1")
        assertEquals("original of old", store.originalFile.readText())
        assertEquals(WallpaperParams(zoom = 2.5, cx = 0.4, turns = 1), store.params())
        assertFalse("the old frame is drawn again, without the tone", store.frameFile.exists())
        assertTrue(store.rebuildFrame())
        assertEquals("frame of original of old with ${WallpaperParams(zoom = 2.5, cx = 0.4, turns = 1).serialized()}", store.frameFile.readText())
        assertFalse(File(root, WallpaperStore.ORIGINAL).exists())
        assertFalse(File(root, WallpaperStore.PARAMS).exists())
        assertFalse(File(root, WallpaperStore.FRAME).exists())
        assertEquals("a second reading changes nothing", state, gallery().state())
        assertEquals("u2", gallery.reserve())
    }

    @Test
    fun `a folder with a gallery file is not migrated again, and one with no picture is not either`() {
        val gallery = gallery()
        gallery.update { it.toggled("x_a") }
        root.mkdirs()
        File(root, WallpaperStore.ORIGINAL).writeText("stray")
        assertEquals(setOf("x_a"), gallery().state().marked)
        assertTrue("the stray file is left alone", File(root, WallpaperStore.ORIGINAL).isFile)
        val other = WallpaperGallery(File(tmp.root, "empty"), examples) { dir -> WallpaperStore(dir, imaging) }
        assertEquals(WallpaperGalleryState(), other.state())
    }

    @Test
    fun `a gallery file that does not read is the empty gallery`() {
        root.mkdirs()
        File(root, "gallery.txt").writeText("\u0000garbage")
        assertEquals(WallpaperGalleryState(), gallery().state())
    }

    @Test
    fun `every change is told to whoever watches, and the number only goes up`() {
        val before = WallpaperChanges.version.value
        val gallery = gallery()
        gallery.update { it.toggled("x_a") }
        val middle = WallpaperChanges.version.value
        assertTrue(middle > before)
        take(gallery, "one")
        assertTrue(WallpaperChanges.version.value > middle)
    }
}
