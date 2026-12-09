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

/** The editor's side of the store: the parameters kept beside the photo, "Salvar" drawing the frame again, and what a new choice does to them. */
class WallpaperStoreEditTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val dir get() = File(tmp.root, "wallpaper")
    private val drawnWith = mutableListOf<WallpaperParams>()
    private val lines = mutableListOf<String>()
    private var failDraw: Throwable? = null

    private val imaging = object : WallpaperStore.Imaging {
        override fun keepOriginal(source: File, original: File): WallpaperStore.Imaging.Info {
            original.writeText("original of ${source.readText()}")
            return WallpaperStore.Imaging.Info("image/jpeg", 10, 10, 10, 10)
        }

        override fun drawFrame(original: File, frame: File, params: WallpaperParams) {
            failDraw?.let { throw it }
            drawnWith += params
            frame.writeText("frame of ${original.readText()} with ${params.serialized()}")
        }
    }

    private fun store() = WallpaperStore(dir, imaging, { lines += it })
    private fun photo(text: String): () -> InputStream? = { ByteArrayInputStream(text.toByteArray()) }

    @Test
    fun `a photo just chosen is placed whole, and has no parameters kept`() {
        val store = store()
        store.import(photo("a"))
        assertEquals(WallpaperParams.DEFAULT, store.params())
        assertEquals(listOf(WallpaperParams.DEFAULT), drawnWith)
        assertFalse(store.paramsFile.exists())
    }

    @Test
    fun `the editor's save draws the frame again with its parameters and keeps both`() {
        val store = store()
        store.import(photo("a"))
        val edited = WallpaperParams(zoom = 2.0, cx = 0.3, cy = 0.6, turns = 1)
        assertEquals(WallpaperStore.Outcome.Done, store.edit(edited))
        assertEquals(edited, drawnWith.last())
        assertEquals(edited, store.params())
        assertEquals("frame of original of a with ${edited.serialized()}", store.frameFile.readText())
        assertEquals("nothing is left of the work", listOf("frame.png", "original.jpg", "params.txt"), dir.list()!!.sorted())
    }

    @Test
    fun `the parameters are kept sanitized`() {
        val store = store()
        store.import(photo("a"))
        store.edit(WallpaperParams(zoom = 0.1, cx = 5.0))
        assertEquals(1.0, store.params().zoom, 0.0)
        assertEquals(1.0, store.params().cx, 0.0)
    }

    @Test
    fun `a save that cannot draw leaves the frame and the parameters as they were`() {
        val store = store()
        store.import(photo("a"))
        val kept = WallpaperParams(zoom = 1.5)
        store.edit(kept)
        val frame = store.frameFile.readText()
        failDraw = WallpaperFailure(WallpaperProblem.DRAW_FAILED)
        assertEquals(WallpaperStore.Outcome.Failed(WallpaperProblem.DRAW_FAILED), store.edit(WallpaperParams(zoom = 3.0)))
        assertEquals(frame, store.frameFile.readText())
        assertEquals(kept, store.params())
        assertEquals("the temporary files are gone", listOf("frame.png", "original.jpg", "params.txt"), dir.list()!!.sorted())
        assertTrue(lines.last(), "could not be drawn" in lines.last())
    }

    @Test
    fun `a save with no kept photo is the picture missing`() {
        assertEquals(WallpaperStore.Outcome.Failed(WallpaperProblem.MISSING), store().edit(WallpaperParams(zoom = 2.0)))
    }

    @Test
    fun `a new photo throws away what the editor kept of the one before`() {
        val store = store()
        store.import(photo("a"))
        store.edit(WallpaperParams(zoom = 2.0, turns = 2))
        store.import(photo("b"))
        assertEquals(WallpaperParams.DEFAULT, store.params())
        assertFalse(store.paramsFile.exists())
        assertEquals(WallpaperParams.DEFAULT, drawnWith.last())
    }

    @Test
    fun `going back to the default takes the parameters with the picture`() {
        val store = store()
        store.import(photo("a"))
        store.edit(WallpaperParams(zoom = 2.0))
        store.clear()
        assertFalse(store.paramsFile.exists())
        assertEquals(WallpaperParams.DEFAULT, store.params())
    }

    @Test
    fun `a frame drawn again from the original follows the parameters the editor kept`() {
        val store = store()
        store.import(photo("a"))
        val kept = WallpaperParams(zoom = 2.5, cx = 0.25)
        store.edit(kept)
        store.frameFile.delete()
        assertTrue(store.rebuildFrame())
        assertEquals(kept, drawnWith.last())
        assertEquals("frame of original of a with ${kept.serialized()}", store.frameFile.readText())
    }

    @Test
    fun `an unreadable parameters file is the whole photo`() {
        val store = store()
        store.import(photo("a"))
        store.paramsFile.writeText("v9;nonsense")
        assertEquals(WallpaperParams.DEFAULT, store.params())
        store.paramsFile.writeText("")
        assertEquals(WallpaperParams.DEFAULT, store.params())
    }

    @Test
    fun `a save while another photo is being chosen is not taken over it`() {
        val store = store()
        store.import(photo("a"))
        val late = object : WallpaperStore.Imaging by imaging {
            override fun drawFrame(original: File, frame: File, params: WallpaperParams) {
                // The rider chooses another photo while the editor's frame is being drawn.
                store().import(photo("b"))
                imaging.drawFrame(original, frame, params)
            }
        }
        val outcome = WallpaperStore(dir, late).edit(WallpaperParams(zoom = 2.0))
        assertEquals(WallpaperStore.Outcome.Superseded, outcome)
        assertEquals("original of b", store.originalFile.readText())
        assertEquals(WallpaperParams.DEFAULT, store.params())
    }

    @Test
    fun `a frame drawn again from older parameters does not take the place of one the editor just saved`() {
        val store = store()
        store.import(photo("a"))
        store.frameFile.delete()
        var saved = false
        val slow = object : WallpaperStore.Imaging by imaging {
            override fun drawFrame(original: File, frame: File, params: WallpaperParams) {
                if (!saved) {
                    saved = true
                    // The editor saves while the lost frame is being drawn again.
                    assertEquals(WallpaperStore.Outcome.Done, store().edit(WallpaperParams(zoom = 3.0)))
                }
                imaging.drawFrame(original, frame, params)
            }
        }
        WallpaperStore(dir, slow).rebuildFrame()
        assertEquals("the editor's frame stands", "frame of original of a with ${WallpaperParams(zoom = 3.0).serialized()}", store.frameFile.readText())
    }

    @Test
    fun `a frame found damaged and drawn again from older parameters does not take the place of one the editor just saved`() {
        val store = store()
        store.import(photo("a"))
        var saved = false
        val slow = object : WallpaperStore.Imaging by imaging {
            override fun drawFrame(original: File, frame: File, params: WallpaperParams) {
                if (!saved) {
                    saved = true
                    assertEquals(WallpaperStore.Outcome.Done, store().edit(WallpaperParams(zoom = 2.0)))
                }
                imaging.drawFrame(original, frame, params)
            }
        }
        // A frame is there (damaged, so it is drawn again by force) and the editor saves its own while that is being done.
        WallpaperStore(dir, slow).rebuildFrame(force = true)
        assertEquals("the editor's frame stands", "frame of original of a with ${WallpaperParams(zoom = 2.0).serialized()}", store.frameFile.readText())
    }

    private fun memoryShort(): WallpaperStore.Imaging = object : WallpaperStore.Imaging by imaging {
        override fun drawFrame(original: File, frame: File, params: WallpaperParams) = throw OutOfMemoryError("test")
    }

    @Test
    fun `a save that runs out of memory is a picture too big, and leaves what was kept`() {
        val store = store()
        store.import(photo("a"))
        val kept = WallpaperParams(zoom = 1.5)
        store.edit(kept)
        val frame = store.frameFile.readText()
        assertEquals(WallpaperStore.Outcome.Failed(WallpaperProblem.TOO_BIG), WallpaperStore(dir, memoryShort(), { lines += it }).edit(WallpaperParams(zoom = 3.0)))
        assertEquals(frame, store.frameFile.readText())
        assertEquals(kept, store.params())
        assertEquals(listOf("frame.png", "original.jpg", "params.txt"), dir.list()!!.sorted())
        assertTrue(lines.last(), "OutOfMemoryError" in lines.last())
    }

    @Test
    fun `a frame drawn again that runs out of memory is not had, and the temporary file is gone`() {
        val store = store()
        store.import(photo("a"))
        store.frameFile.delete()
        assertFalse(WallpaperStore(dir, memoryShort(), { lines += it }).rebuildFrame())
        assertEquals(listOf("original.jpg"), dir.list()!!.sorted())
        assertTrue(lines.last(), "OutOfMemoryError" in lines.last())
    }

    @Test
    fun `a frame drawn again while another photo is chosen does not take the place of the new one's`() {
        val store = store()
        store.import(photo("a"))
        store.frameFile.delete()
        var chosen = false
        val late = object : WallpaperStore.Imaging by imaging {
            override fun drawFrame(original: File, frame: File, params: WallpaperParams) {
                if (!chosen) {
                    chosen = true
                    store().import(photo("b"))
                }
                imaging.drawFrame(original, frame, params)
            }
        }
        WallpaperStore(dir, late).rebuildFrame()
        assertEquals("the new photo's own frame stands", "frame of original of b with ${WallpaperParams.DEFAULT.serialized()}", store.frameFile.readText())
    }

    @Test
    fun `a picture kept, an edit and the going back to the default are each told to whoever watches the wallpaper`() {
        val store = store()
        val first = WallpaperChanges.version.value
        store.import(photo("a"))
        val kept = WallpaperChanges.version.value
        assertTrue("a picture kept", kept > first)
        store.edit(WallpaperParams(zoom = 2.0))
        val edited = WallpaperChanges.version.value
        assertTrue("an edit", edited > kept)
        store.frameFile.delete()
        store.rebuildFrame()
        val drawn = WallpaperChanges.version.value
        assertTrue("a frame drawn again", drawn > edited)
        store.clear()
        assertTrue("the going back to the default", WallpaperChanges.version.value > drawn)
    }
}
