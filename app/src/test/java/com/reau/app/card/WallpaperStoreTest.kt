package com.reau.app.card

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream

/** The copy of the rider's picture: kept whole or not at all, never read from the rider's address after the choice, and a failure leaves what was kept as it was. */
class WallpaperStoreTest {
    @get:Rule val tmp = TemporaryFolder()

    private val lines = mutableListOf<String>()
    private val dir get() = File(tmp.root, "wallpaper")

    /** An imaging that writes what it is told to, and fails when asked to. */
    private class FakeImaging : WallpaperStore.Imaging {
        var failKeep: Throwable? = null
        var failDraw: Throwable? = null
        var keptFrom: String? = null
        var emptyFrame = false
        var drawn = 0

        override fun keepOriginal(source: File, original: File): WallpaperStore.Imaging.Info {
            failKeep?.let { throw it }
            keptFrom = source.readText()
            original.writeText("original of ${source.readText()}")
            return WallpaperStore.Imaging.Info("image/jpeg", 4000, 3000, 2048, 1536)
        }

        override fun drawFrame(original: File, frame: File) {
            drawn++
            failDraw?.let { throw it }
            frame.writeText(if (emptyFrame) "" else "frame of ${original.readText()}")
        }
    }

    private val imaging = FakeImaging()
    private var clock = 0L
    private fun store() = WallpaperStore(dir, imaging, { lines += it }, { clock.also { clock += 3_000_000L } })

    private fun photo(text: String): () -> InputStream? = { ByteArrayInputStream(text.toByteArray()) }

    @Test
    fun `a picture is copied, reduced and drawn, and then it is the one that is kept`() {
        val store = store()
        assertFalse(store.hasFrame())
        assertFalse(store.hasPicture())
        assertEquals(WallpaperStore.Outcome.Done, store.import(photo("photo")))
        assertEquals("photo", imaging.keptFrom)
        assertEquals("frame of original of photo", store.frameFile.readText())
        assertEquals("original of photo", store.originalFile.readText())
        assertTrue(store.hasFrame())
        assertTrue(store.hasPicture())
        assertEquals("nothing is left of the work: only the two files", listOf("frame.png", "original.jpg"), dir.list()!!.sorted())
    }

    @Test
    fun `the ride log gets the format, the sizes and the time, and no address or name`() {
        store().import(photo("photo"))
        assertEquals(listOf("wallpaper: kept image/jpeg 4000x3000 (0 KiB) as 2048x1536, 3 ms"), lines)
    }

    @Test
    fun `a failure leaves the picture that was kept untouched`() {
        val store = store()
        store.import(photo("first"))
        for (failure in listOf<(FakeImaging) -> Unit>(
            { it.failKeep = WallpaperFailure(WallpaperProblem.UNSUPPORTED) },
            { it.failKeep = null; it.failDraw = IOException("disk") },
            { it.failDraw = null; it.emptyFrame = true },
        )) {
            failure(imaging)
            val outcome = store.import(photo("second"))
            assertTrue(outcome.toString(), outcome is WallpaperStore.Outcome.Failed)
            assertEquals("frame of original of first", store.frameFile.readText())
            assertEquals("original of first", store.originalFile.readText())
            assertEquals(listOf("frame.png", "original.jpg"), dir.list()!!.sorted())
        }
    }

    @Test
    fun `the problem is the one the failure says`() {
        val store = store()
        fun problem(): WallpaperProblem = (store.import(photo("x")) as WallpaperStore.Outcome.Failed).problem
        imaging.failKeep = WallpaperFailure(WallpaperProblem.TOO_BIG)
        assertEquals(WallpaperProblem.TOO_BIG, problem())
        imaging.failKeep = SecurityException("revoked")
        assertEquals(WallpaperProblem.NO_ACCESS, problem())
        imaging.failKeep = null
        imaging.failDraw = IOException("No space left on device")
        assertEquals(WallpaperProblem.NO_ROOM, problem())
        imaging.failDraw = OutOfMemoryError()
        assertEquals("an Error that is an out of memory too", WallpaperProblem.TOO_BIG, problem())
        assertTrue(lines.toString(), lines.all { "wallpaper: the picture was not kept" in it })
    }

    @Test
    fun `an address that gives nothing, or fails to open, is a picture that cannot be read`() {
        val store = store()
        assertEquals(WallpaperStore.Outcome.Failed(WallpaperProblem.NOT_READABLE), store.import { null })
        assertEquals(WallpaperStore.Outcome.Failed(WallpaperProblem.NOT_READABLE), store.import { throw FileNotFoundException("gone") })
        assertEquals(WallpaperStore.Outcome.Failed(WallpaperProblem.NO_ACCESS), store.import { throw SecurityException("no permission") })
        assertFalse(store.hasPicture())
    }

    @Test
    fun `a stream that breaks halfway is a failure and leaves nothing`() {
        val store = store()
        val broken = object : InputStream() {
            var sent = false
            override fun read(): Int = throw IOException("provider died")
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (sent) throw IOException("provider died")
                sent = true
                b[off] = 1
                return 1
            }
        }
        assertEquals(WallpaperStore.Outcome.Failed(WallpaperProblem.NOT_READABLE), store.import { broken })
        assertFalse(store.hasPicture())
        assertEquals(emptyList<String>(), dir.list()!!.toList())
    }

    @Test
    fun `a source of more bytes than REau takes is too big and is not read to the end`() {
        val store = store()
        var read = 0L
        val endless = object : InputStream() {
            override fun read(): Int = 1
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                read += len
                return len
            }
        }
        assertEquals(WallpaperStore.Outcome.Failed(WallpaperProblem.TOO_BIG), store.import { endless })
        assertTrue("$read bytes read", read <= WallpaperFrame.MAX_SOURCE_BYTES + 64 * 1024)
        assertEquals(emptyList<String>(), dir.list()!!.toList())
    }

    @Test
    fun `the frame is drawn again from the kept original when it is gone`() {
        val store = store()
        store.import(photo("photo"))
        store.frameFile.delete()
        assertFalse(store.hasFrame())
        assertTrue("the original is there to draw from", store.hasPicture())
        assertTrue(store.rebuildFrame())
        assertEquals("frame of original of photo", store.frameFile.readText())
    }

    @Test
    fun `with a frame there is nothing to draw again, and with no original nothing can be`() {
        val store = store()
        assertFalse(store.rebuildFrame())
        store.import(photo("photo"))
        imaging.failDraw = IOException("would fail")
        assertTrue("the frame is there: not drawn again", store.rebuildFrame())
        store.frameFile.delete()
        assertFalse("a frame that cannot be drawn is no frame", store.rebuildFrame())
        assertFalse(store.hasFrame())
        assertEquals(listOf("original.jpg"), dir.list()!!.sorted())
    }

    @Test
    fun `with no original there is nothing to draw from, and the imaging is not even asked`() {
        val store = store()
        assertFalse(store.rebuildFrame())
        assertEquals(0, imaging.drawn)
        assertFalse(store.hasFrame())
    }

    @Test
    fun `clearing takes both files away`() {
        val store = store()
        store.import(photo("photo"))
        store.clear()
        assertFalse(store.hasPicture())
        assertNull(dir.list()!!.firstOrNull())
    }
}
