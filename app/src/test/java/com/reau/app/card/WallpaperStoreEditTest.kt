package com.reau.app.card

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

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

    // A death in the middle of an edit: an Error that nothing in the store catches, as a process that ends would not be caught either.
    private class Died : Error("the process ended")

    @Test
    fun `of two saves that overlap the later one stays, even when it ends first`() {
        val store = store()
        store.import(photo("a"))
        val older = WallpaperParams(zoom = 2.0)
        val newer = WallpaperParams(zoom = 3.0)
        var inner: WallpaperStore.Outcome? = null
        val overlapping = object : WallpaperStore.Imaging by imaging {
            override fun drawFrame(original: File, frame: File, params: WallpaperParams) {
                // The older save is still being drawn when the later one begins and ends.
                if (params == older && inner == null) inner = store().edit(newer)
                imaging.drawFrame(original, frame, params)
            }
        }
        val outcome = WallpaperStore(dir, overlapping).edit(older)
        assertEquals(WallpaperStore.Outcome.Done, inner)
        assertEquals("the older one that ends last does not take the later one's place, and is not a loss", WallpaperStore.Outcome.Replaced, outcome)
        assertEquals(newer, store.params())
        assertEquals("frame of original of a with ${newer.serialized()}", store.frameFile.readText())
    }

    @Test
    fun `of two saves that overlap the later one stays when the older one ends first`() {
        val store = store()
        store.import(photo("a"))
        val older = WallpaperParams(zoom = 2.0)
        val newer = WallpaperParams(zoom = 3.0)
        val olderDrawing = CountDownLatch(1)
        val olderMayEnd = CountDownLatch(1)
        val newerDrawing = CountDownLatch(1)
        val newerMayEnd = CountDownLatch(1)
        val held = object : WallpaperStore.Imaging by imaging {
            override fun drawFrame(original: File, frame: File, params: WallpaperParams) {
                val (here, go) = if (params == older) olderDrawing to olderMayEnd else newerDrawing to newerMayEnd
                here.countDown()
                assertTrue(go.await(10, TimeUnit.SECONDS))
                imaging.drawFrame(original, frame, params)
            }
        }
        val outcomes = ConcurrentHashMap<String, WallpaperStore.Outcome>()
        val first = thread { outcomes["older"] = WallpaperStore(dir, held).edit(older) }
        assertTrue(olderDrawing.await(10, TimeUnit.SECONDS))
        val second = thread { outcomes["newer"] = WallpaperStore(dir, held).edit(newer) }
        assertTrue(newerDrawing.await(10, TimeUnit.SECONDS))
        // The older one ends first, then the later one, which is the one the rider saved last.
        olderMayEnd.countDown()
        first.join(10_000)
        newerMayEnd.countDown()
        second.join(10_000)
        assertEquals(WallpaperStore.Outcome.Done, outcomes["older"])
        assertEquals(WallpaperStore.Outcome.Done, outcomes["newer"])
        assertEquals(newer, store.params())
        assertEquals("frame of original of a with ${newer.serialized()}", store.frameFile.readText())
    }

    @Test
    fun `a process that dies between the two files of a save leaves a frame that is drawn again from the saved parameters`() {
        val store = store()
        store.import(photo("a"))
        val saved = WallpaperParams(zoom = 2.5, cx = 0.25)
        val dying = WallpaperStore(dir, imaging, midEdit = { throw Died() })
        assertThrows(Died::class.java) { dying.edit(saved) }
        // What is left: the new parameters, the frame of the photo whole, and the marker that says the two do not go together.
        assertEquals(saved, store.params())
        assertEquals("frame of original of a with ${WallpaperParams.DEFAULT.serialized()}", store.frameFile.readText())
        assertTrue(File(dir, "edit.pending").isFile)
        // Whoever reads next (the ride, the thumbnails) has the frame drawn again from the parameters in place.
        val next = store()
        assertTrue(next.rebuildFrame())
        assertEquals("frame of original of a with ${saved.serialized()}", next.frameFile.readText())
        assertFalse("the marker is gone with the repair", File(dir, "edit.pending").exists())
        assertEquals(saved, next.params())
        val drawnBefore = drawnWith.size
        assertTrue(next.rebuildFrame())
        assertEquals("a frame that goes with its parameters is not drawn again", drawnBefore, drawnWith.size)
    }

    @Test
    fun `a new photo or the going back to the default takes the marker of an edit that did not end`() {
        val store = store()
        store.import(photo("a"))
        assertThrows(Died::class.java) { WallpaperStore(dir, imaging, midEdit = { throw Died() }).edit(WallpaperParams(zoom = 2.0)) }
        store.import(photo("b"))
        assertFalse(File(dir, "edit.pending").exists())
        assertThrows(Died::class.java) { WallpaperStore(dir, imaging, midEdit = { throw Died() }).edit(WallpaperParams(zoom = 2.0)) }
        store.clear()
        assertFalse(File(dir, "edit.pending").exists())
    }

    @Test
    fun `a move that fails while the process lives puts the earlier parameters back, takes the marker away, and the save is Failed`() {
        val store = store()
        store.import(photo("a"))
        val kept = WallpaperParams(zoom = 1.5)
        store.edit(kept)
        val frame = store.frameFile.readText()
        // The frame's place cannot take the new frame (a folder that is not empty is there), after the parameters were put in.
        val failing = WallpaperStore(dir, imaging, midEdit = {
            store.frameFile.delete()
            store.frameFile.mkdir()
            File(store.frameFile, "x").writeText("x")
        })
        assertTrue(failing.edit(WallpaperParams(zoom = 3.0)) is WallpaperStore.Outcome.Failed)
        assertEquals("the parameters that were there are back", kept, store.params())
        assertFalse(File(dir, "edit.pending").exists())
        File(store.frameFile, "x").delete()
        store.frameFile.delete()
        store.frameFile.writeText(frame)
        assertEquals("nothing of the refused save is applied later", kept, store.params())
        val drawnBefore = drawnWith.size
        assertTrue(store.rebuildFrame())
        assertEquals(drawnBefore, drawnWith.size)
    }

    @Test
    fun `a move that fails with no parameters before leaves none`() {
        val store = store()
        store.import(photo("a"))
        val failing = WallpaperStore(dir, imaging, midEdit = {
            store.frameFile.delete()
            store.frameFile.mkdir()
            File(store.frameFile, "x").writeText("x")
        })
        assertTrue(failing.edit(WallpaperParams(zoom = 3.0)) is WallpaperStore.Outcome.Failed)
        assertFalse(store.paramsFile.exists())
        assertFalse(File(dir, "edit.pending").exists())
    }

    private fun failsToDraw(): WallpaperStore.Imaging = object : WallpaperStore.Imaging by imaging {
        override fun drawFrame(original: File, frame: File, params: WallpaperParams) = throw IllegalStateException("test")
    }

    @Test
    fun `a repair that fails leaves the frame in place to be read, and is tried once for the marker, not for every reader`() {
        val store = store()
        store.import(photo("a"))
        assertThrows(Died::class.java) { WallpaperStore(dir, imaging, midEdit = { throw Died() }).edit(WallpaperParams(zoom = 2.0)) }
        var tries = 0
        val counting = object : WallpaperStore.Imaging by imaging {
            override fun drawFrame(original: File, frame: File, params: WallpaperParams) {
                tries++
                throw IllegalStateException("test")
            }
        }
        val reader = WallpaperStore(dir, counting, { lines += it })
        assertTrue("the frame in place is there for the ride", reader.rebuildFrame())
        assertTrue(reader.rebuildFrame())
        assertTrue(WallpaperStore(dir, counting).rebuildFrame())
        assertEquals("one try for the marker", 1, tries)
        assertTrue(store.hasFrame())
    }

    @Test
    fun `a repair that runs out of memory leaves the frame in place to be read`() {
        val store = store()
        store.import(photo("a"))
        assertThrows(Died::class.java) { WallpaperStore(dir, imaging, midEdit = { throw Died() }).edit(WallpaperParams(zoom = 2.0)) }
        assertTrue(WallpaperStore(dir, memoryShort()).rebuildFrame())
    }

    @Test
    fun `a new edit that dies again is repaired again`() {
        val store = store()
        store.import(photo("a"))
        assertThrows(Died::class.java) { WallpaperStore(dir, imaging, midEdit = { throw Died() }).edit(WallpaperParams(zoom = 2.0)) }
        assertTrue(WallpaperStore(dir, failsToDraw()).rebuildFrame())
        assertThrows(Died::class.java) { WallpaperStore(dir, imaging, midEdit = { throw Died() }).edit(WallpaperParams(zoom = 3.0)) }
        val saved = WallpaperParams(zoom = 3.0)
        assertTrue(WallpaperStore(dir, imaging).rebuildFrame())
        assertEquals("frame of original of a with ${saved.serialized()}", store.frameFile.readText())
    }

    @Test
    fun `a save while the picture is cleared meanwhile keeps nothing and is not a replaced save`() {
        val store = store()
        store.import(photo("a"))
        val clearing = object : WallpaperStore.Imaging by imaging {
            override fun drawFrame(original: File, frame: File, params: WallpaperParams) {
                // The picture is removed (the gallery's removal clears its store) while the editor's frame is being drawn.
                imaging.drawFrame(original, frame, params)
                store().clear()
            }
        }
        val outcome = WallpaperStore(dir, clearing).edit(WallpaperParams(zoom = 2.0))
        assertEquals(WallpaperStore.Outcome.Superseded, outcome)
        assertFalse(store.paramsFile.exists())
        assertFalse(store.frameFile.exists())
        assertEquals(WallpaperEditing.Result.Failed(WallpaperProblem.MISSING), WallpaperEditing.resultOf(outcome) { WallpaperEditing.Reach.DASH_NOW })
    }

    private fun sabotageFrame(store: WallpaperStore) {
        store.frameFile.delete()
        store.frameFile.mkdir()
        File(store.frameFile, "x").writeText("x")
    }

    @Test
    fun `when the earlier parameters cannot be put back either, the new ones and the marker stay and the frame is drawn again from them`() {
        val store = store()
        store.import(photo("a"))
        store.edit(WallpaperParams(zoom = 1.5))
        val saved = WallpaperParams(zoom = 3.0)
        val failing = WallpaperStore(dir, imaging, midEdit = {
            // The copy the earlier parameters would come back from is gone, and the frame cannot take its place.
            dir.listFiles { file -> file.name.startsWith("params.txt.tmp.") }!!.forEach { it.delete() }
            sabotageFrame(store)
        })
        assertTrue(failing.edit(saved) is WallpaperStore.Outcome.Failed)
        assertEquals("the parameters in place are whole, the new ones", saved, store.params())
        assertTrue("the marker says the frame may not go with them", File(dir, "edit.pending").isFile)
        File(store.frameFile, "x").delete()
        store.frameFile.delete()
        assertTrue(store().rebuildFrame())
        assertEquals("frame of original of a with ${saved.serialized()}", store.frameFile.readText())
        assertFalse(File(dir, "edit.pending").exists())
    }

    @Test
    fun `no copy of the earlier parameters is left behind, whether the save worked or not`() {
        val store = store()
        store.import(photo("a"))
        store.edit(WallpaperParams(zoom = 1.5))
        store.edit(WallpaperParams(zoom = 2.0))
        assertEquals(listOf("frame.png", "original.jpg", "params.txt"), dir.list()!!.sorted())
        WallpaperStore(dir, imaging, midEdit = { sabotageFrame(store) }).edit(WallpaperParams(zoom = 3.0))
        File(store.frameFile, "x").delete()
        store.frameFile.delete()
        assertEquals(listOf("original.jpg", "params.txt"), dir.list()!!.sorted())
    }

    @Test
    fun `a copy of the earlier parameters that fails is gone at once, the save is Failed and everything is as it was`() {
        val store = store()
        store.import(photo("a"))
        val kept = WallpaperParams(zoom = 1.5)
        store.edit(kept)
        // A copy that breaks in the middle (a disk that fills up) leaves part of itself behind.
        val breaking = WallpaperStore(dir, imaging, { lines += it }, copyFile = { _, to ->
            to.writeText("part")
            throw java.io.IOException("the disk is full")
        })
        assertTrue(breaking.edit(WallpaperParams(zoom = 3.0)) is WallpaperStore.Outcome.Failed)
        assertEquals("no temporary file is left for the next process", listOf("frame.png", "original.jpg", "params.txt"), dir.list()!!.sorted())
        assertFalse(File(dir, "edit.pending").exists())
        assertEquals(kept, store.params())
    }

    @Test
    fun `a repair that ran out of memory is tried again at the next read, one try for each read, and another failure only once`() {
        val store = store()
        store.import(photo("a"))
        val saved = WallpaperParams(zoom = 2.0)
        assertThrows(Died::class.java) { WallpaperStore(dir, imaging, midEdit = { throw Died() }).edit(saved) }
        var tries = 0
        val short = object : WallpaperStore.Imaging by imaging {
            override fun drawFrame(original: File, frame: File, params: WallpaperParams) {
                tries++
                throw OutOfMemoryError("test")
            }
        }
        val reader = WallpaperStore(dir, short)
        repeat(3) { assertTrue("the frame in place is read", reader.rebuildFrame()) }
        assertEquals("one try for each read, not a loop inside one", 3, tries)
        assertTrue("the memory is back", WallpaperStore(dir, imaging).rebuildFrame())
        assertEquals("frame of original of a with ${saved.serialized()}", store.frameFile.readText())
        assertFalse(File(dir, "edit.pending").exists())
    }
}
