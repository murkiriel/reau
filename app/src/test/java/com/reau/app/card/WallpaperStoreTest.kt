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

    // Written by the importing threads of the tests that run two choices at once: a plain list lost a race there (an IndexOutOfBounds in the log call, which the store takes as a failed choice).
    private val lines: MutableList<String> = java.util.Collections.synchronizedList(mutableListOf())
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

        override fun drawFrame(original: File, frame: File, params: WallpaperParams) {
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
        assertEquals(WallpaperStore.Outcome.Failed(WallpaperProblem.NOT_READABLE), store.import({ null }))
        assertEquals(WallpaperStore.Outcome.Failed(WallpaperProblem.NOT_READABLE), store.import({ throw FileNotFoundException("gone") }))
        assertEquals(WallpaperStore.Outcome.Failed(WallpaperProblem.NO_ACCESS), store.import({ throw SecurityException("no permission") }))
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
        assertEquals(WallpaperStore.Outcome.Failed(WallpaperProblem.NOT_READABLE), store.import({ broken }))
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
        assertEquals(WallpaperStore.Outcome.Failed(WallpaperProblem.TOO_BIG), store.import({ endless }))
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
        val drawnBefore = imaging.drawn
        assertTrue("the frame is there: not drawn again", store.rebuildFrame())
        assertEquals("the frame that is there is not drawn again, not even to fail", drawnBefore, imaging.drawn)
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
    fun `a source that blocks holds neither the ride's reading of the frame nor the going back to default`() {
        val store = store()
        store.import(photo("first"))
        val release = java.util.concurrent.CountDownLatch(1)
        val inside = java.util.concurrent.CountDownLatch(1)
        val blocked = object : InputStream() {
            override fun read(): Int = -1
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                inside.countDown()
                release.await()
                return -1
            }
        }
        val importing = Thread { store.import({ blocked }) }.apply { isDaemon = true; start() }
        try {
            assertTrue("the import is in the provider's read", inside.await(2, java.util.concurrent.TimeUnit.SECONDS))
            store.frameFile.delete()
            val ride = BoundedCall.run(1_000, "t") { store.hasFrame() to store.rebuildFrame() }
            assertEquals("not held behind the read", BoundedCall.Result.Value(false to true), ride)
            assertEquals("the frame is back", "frame of original of first", store.frameFile.readText())
            assertEquals(BoundedCall.Result.Value(Unit), BoundedCall.run(1_000, "t") { store.clear() })
            assertFalse(store.hasPicture())
        } finally {
            release.countDown()
            importing.join(2_000)
        }
    }

    @Test
    fun `a frame found damaged is drawn again from the original when it is forced, and not when it is not`() {
        val store = store()
        store.import(photo("photo"))
        store.frameFile.writeText("cut sh")
        assertTrue("a frame is there: not drawn again unless forced", store.rebuildFrame())
        assertEquals("cut sh", store.frameFile.readText())
        assertTrue(store.rebuildFrame(force = true))
        assertEquals("frame of original of photo", store.frameFile.readText())
    }

    @Test
    fun `a forced frame that cannot be drawn leaves the file as it was, and with no original nothing is forced`() {
        val store = store()
        assertFalse(store.rebuildFrame(force = true))
        store.import(photo("photo"))
        imaging.failDraw = IOException("no")
        assertFalse(store.rebuildFrame(force = true))
        assertEquals("frame of original of photo", store.frameFile.readText())
    }

    @Test
    fun `a frame drawn from an original that was replaced meanwhile is thrown away`() {
        val store = store()
        store.import(photo("old"))
        store.frameFile.delete()
        val drawing = java.util.concurrent.CountDownLatch(1)
        val go = java.util.concurrent.CountDownLatch(1)
        val slow = object : WallpaperStore.Imaging {
            override fun keepOriginal(source: File, original: File) = imaging.keepOriginal(source, original)
            override fun drawFrame(original: File, frame: File, params: WallpaperParams) {
                val text = original.readText()
                drawing.countDown()
                go.await()
                frame.writeText("frame of $text")
            }
        }
        val rebuilding = WallpaperStore(dir, slow, { lines += it }, { 0L })
        var result: Boolean? = null
        val thread = Thread { result = rebuilding.rebuildFrame(force = true) }.apply { start() }
        assertTrue(drawing.await(2, java.util.concurrent.TimeUnit.SECONDS))
        // Another choice takes place while the old original is being drawn.
        Thread.sleep(20)
        assertEquals(WallpaperStore.Outcome.Done, store.import(photo("new")))
        go.countDown()
        thread.join(2_000)
        assertEquals("the new choice's frame stands", "frame of original of new", store.frameFile.readText())
        assertEquals(true, result)
    }

    @Test
    fun `a frame that appeared while another was being drawn is not replaced by it`() {
        val store = store()
        store.import(photo("photo"))
        store.frameFile.delete()
        val drawing = java.util.concurrent.CountDownLatch(1)
        val go = java.util.concurrent.CountDownLatch(1)
        val slow = object : WallpaperStore.Imaging {
            override fun keepOriginal(source: File, original: File) = imaging.keepOriginal(source, original)
            override fun drawFrame(original: File, frame: File, params: WallpaperParams) {
                drawing.countDown()
                go.await()
                frame.writeText("late frame")
            }
        }
        val rebuilding = WallpaperStore(dir, slow, { lines += it }, { 0L })
        val thread = Thread { rebuilding.rebuildFrame() }.apply { start() }
        assertTrue(drawing.await(2, java.util.concurrent.TimeUnit.SECONDS))
        store.frameFile.writeText("the frame of another")
        go.countDown()
        thread.join(2_000)
        assertEquals("the frame of another", store.frameFile.readText())
    }

    /** An imaging that reads each source in turn and may hold it, recording the names of the files it is given. */
    private class RecordingImaging(val seen: MutableList<String> = java.util.Collections.synchronizedList(mutableListOf())) : WallpaperStore.Imaging {
        override fun keepOriginal(source: File, original: File): WallpaperStore.Imaging.Info {
            seen += source.name
            seen += original.name
            original.writeText("original of ${source.readText()}")
            return WallpaperStore.Imaging.Info("image/jpeg", 10, 10, 10, 10)
        }

        override fun drawFrame(original: File, frame: File, params: WallpaperParams) {
            seen += frame.name
            frame.writeText("frame of ${original.readText()}")
        }
    }

    /** A source that gives [text] once [release] is counted down. */
    private fun held(text: String, release: java.util.concurrent.CountDownLatch, inside: java.util.concurrent.CountDownLatch = java.util.concurrent.CountDownLatch(1)): () -> InputStream? = {
        object : InputStream() {
            private var rest: InputStream? = null
            override fun read(): Int = -1
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                inside.countDown()
                release.await()
                val stream = rest ?: ByteArrayInputStream(text.toByteArray()).also { rest = it }
                return stream.read(b, off, len)
            }
        }
    }

    private fun importing(store: WallpaperStore, open: () -> InputStream?, choice: Long = store.beginChoice()): Pair<Thread, () -> WallpaperStore.Outcome?> {
        var outcome: WallpaperStore.Outcome? = null
        val thread = Thread { outcome = store.import(open, choice) }.apply { isDaemon = true; start() }
        return thread to { thread.join(3_000); outcome }
    }

    @Test
    fun `two stores of one folder do not share a temporary file, and the later choice keeps its files when the earlier one wakes up`() {
        val imagingA = RecordingImaging()
        val imagingB = RecordingImaging()
        val a = WallpaperStore(dir, imagingA, { lines += it })
        val b = WallpaperStore(dir, imagingB, { lines += it })
        val releaseA = java.util.concurrent.CountDownLatch(1)
        val insideA = java.util.concurrent.CountDownLatch(1)
        val (_, resultA) = importing(a, held("photo A", releaseA, insideA))
        assertTrue(insideA.await(2, java.util.concurrent.TimeUnit.SECONDS))
        val (_, resultB) = importing(b, photo("photo B"))
        try {
            assertEquals("the later choice is not held behind the stalled one", WallpaperStore.Outcome.Done, resultB())
        } finally {
            releaseA.countDown()
        }
        assertEquals("the earlier choice was passed by", WallpaperStore.Outcome.Superseded, resultA())
        assertEquals("frame of original of photo B", a.frameFile.readText())
        assertEquals("original of photo B", a.originalFile.readText())
        val names = (imagingA.seen + imagingB.seen).filter { it.contains(".tmp.") }
        assertEquals("every temporary file has a name of its own: $names", names.size, names.toSet().size)
        assertEquals(listOf("frame.png", "original.jpg"), dir.list()!!.sorted())
    }

    @Test
    fun `of two choices only the latest takes its place, whichever ends first`() {
        val imaging = RecordingImaging()
        val store = WallpaperStore(dir, imaging, { lines += it })
        for (earlierEndsFirst in listOf(true, false)) {
            val releaseA = java.util.concurrent.CountDownLatch(1)
            val releaseB = java.util.concurrent.CountDownLatch(1)
            val insideA = java.util.concurrent.CountDownLatch(1)
            val insideB = java.util.concurrent.CountDownLatch(1)
            val (_, resultA) = importing(store, held("A$earlierEndsFirst", releaseA, insideA))
            assertTrue(insideA.await(2, java.util.concurrent.TimeUnit.SECONDS))
            val (_, resultB) = importing(store, held("B$earlierEndsFirst", releaseB, insideB))
            assertTrue(insideB.await(2, java.util.concurrent.TimeUnit.SECONDS))
            if (earlierEndsFirst) { releaseA.countDown(); resultA(); releaseB.countDown() } else { releaseB.countDown(); resultB(); releaseA.countDown() }
            assertEquals(WallpaperStore.Outcome.Superseded, resultA())
            assertEquals(WallpaperStore.Outcome.Done, resultB())
            assertEquals("original of B$earlierEndsFirst", store.originalFile.readText())
        }
    }

    @Test
    fun `a choice given up because it was slow does not take the place of the picture if it wakes up`() {
        val store = WallpaperStore(dir, RecordingImaging(), { lines += it })
        store.import(photo("kept"))
        val release = java.util.concurrent.CountDownLatch(1)
        val inside = java.util.concurrent.CountDownLatch(1)
        val slow = store.beginChoice()
        val (_, result) = importing(store, held("late", release, inside), slow)
        assertTrue(inside.await(2, java.util.concurrent.TimeUnit.SECONDS))
        store.supersede(slow)
        release.countDown()
        assertEquals(WallpaperStore.Outcome.Superseded, result())
        assertEquals("original of kept", store.originalFile.readText())
    }

    @Test
    fun `the slow choice given up leaves a newer one that is under way to be applied, whether it is still being read or done`() {
        for (newerDone in listOf(false, true)) {
            val store = WallpaperStore(File(dir, "n$newerDone"), RecordingImaging(), { lines += it })
            val slow = store.beginChoice()
            val releaseSlow = java.util.concurrent.CountDownLatch(1)
            val insideSlow = java.util.concurrent.CountDownLatch(1)
            val (_, resultSlow) = importing(store, held("slow", releaseSlow, insideSlow), slow)
            assertTrue(insideSlow.await(2, java.util.concurrent.TimeUnit.SECONDS))
            val releaseNewer = java.util.concurrent.CountDownLatch(1)
            val insideNewer = java.util.concurrent.CountDownLatch(1)
            val (_, resultNewer) = importing(store, held("newer", releaseNewer, insideNewer))
            assertTrue(insideNewer.await(2, java.util.concurrent.TimeUnit.SECONDS))
            if (newerDone) {
                releaseNewer.countDown()
                assertEquals(WallpaperStore.Outcome.Done, resultNewer())
            }
            store.supersede(slow)
            releaseNewer.countDown()
            releaseSlow.countDown()
            assertEquals("the slow one is thrown away", WallpaperStore.Outcome.Superseded, resultSlow())
            assertEquals("the newer one is applied: done first $newerDone", WallpaperStore.Outcome.Done, resultNewer())
            assertEquals("original of newer", store.originalFile.readText())
        }
    }

    @Test
    fun `a frame drawn again is thrown away when the picture went back to default meanwhile`() {
        val store = store()
        store.import(photo("photo"))
        store.frameFile.delete()
        val drawing = java.util.concurrent.CountDownLatch(1)
        val go = java.util.concurrent.CountDownLatch(1)
        val slow = object : WallpaperStore.Imaging {
            override fun keepOriginal(source: File, original: File) = imaging.keepOriginal(source, original)
            override fun drawFrame(original: File, frame: File, params: WallpaperParams) {
                drawing.countDown()
                go.await()
                frame.writeText("late frame")
            }
        }
        var result: Boolean? = null
        val thread = Thread { result = WallpaperStore(dir, slow).rebuildFrame() }.apply { start() }
        assertTrue(drawing.await(2, java.util.concurrent.TimeUnit.SECONDS))
        store.clear()
        go.countDown()
        thread.join(2_000)
        assertFalse(store.hasFrame())
        assertEquals(false, result)
    }

    @Test
    fun `the leftovers of a process that ended midway go when the store is made, and the ones in use are left alone at the clear`() {
        dir.mkdirs()
        listOf("incoming.tmp.9", "original.jpg.tmp.3", "frame.png.tmp.12", "frame.png", "original.jpg").forEach { File(dir, it).writeText("x") }
        val store = store()
        assertEquals(listOf("frame.png", "original.jpg"), dir.list()!!.sorted())

        val release = java.util.concurrent.CountDownLatch(1)
        val inside = java.util.concurrent.CountDownLatch(1)
        val (_, result) = importing(store, held("photo", release, inside))
        assertTrue(inside.await(2, java.util.concurrent.TimeUnit.SECONDS))
        File(dir, "frame.png.tmp.77").writeText("orphan")
        try {
            assertEquals(BoundedCall.Result.Value(Unit), BoundedCall.run(1_000, "t") { store.clear() })
            val left = dir.list()!!.sorted()
            assertFalse("the orphan went: $left", "frame.png.tmp.77" in left)
            assertTrue("the one in use stays: $left", left.any { it.startsWith("incoming.tmp.") })
        } finally {
            release.countDown()
        }
        assertEquals("the choice that clear passed by is thrown away", WallpaperStore.Outcome.Superseded, result())
        assertEquals(emptyList<String>(), dir.list()!!.toList())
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
