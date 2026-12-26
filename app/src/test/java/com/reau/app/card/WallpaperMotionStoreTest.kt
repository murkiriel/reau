package com.reau.app.card

import android.graphics.Bitmap
import com.reau.app.card.motion.MotionCut
import com.reau.app.card.motion.MotionDecoder
import com.reau.app.card.motion.MotionInfo
import com.reau.app.card.motion.MotionPack
import com.reau.app.card.motion.MotionProbe
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.util.concurrent.CancellationException

/** A video or a GIF kept by the store, with a decoder that is not the phone's: it waits for its cut, its first picture is the still one, and a failure leaves what was there. */
class WallpaperMotionStoreTest {
    @get:Rule val tmp = TemporaryFolder()

    private val lines: MutableList<String> = java.util.Collections.synchronizedList(mutableListOf())
    private val dir get() = File(tmp.root, "wallpaper")

    private class FakeImaging : WallpaperStore.Imaging {
        var failFrame: Throwable? = null
        val placed = mutableListOf<WallpaperParams>()
        var framed = 0

        override fun keepFramed(packed: ByteArray, to: File) {
            framed++
            to.writeBytes(packed)
        }

        override fun keepOriginal(source: File, original: File): WallpaperStore.Imaging.Info {
            original.writeText("original of ${source.readText()}")
            return WallpaperStore.Imaging.Info("image/jpeg", 40, 30, 40, 30)
        }

        override fun drawFrame(original: File, frame: File, params: WallpaperParams) {
            failFrame?.let { throw it }
            frame.writeText("frame of ${original.readText()} at ${params.zoom}")
        }

        override fun placer(params: WallpaperParams, sample: Bitmap?): (Bitmap) -> Bitmap {
            placed += params
            return { it }
        }
    }

    /** Reads "video:N" as N pictures; anything else is a still picture. */
    private class FakeDecoder : MotionDecoder {
        var probed = 0
        var decoded = 0
        var cut: MotionCut? = null
        var during: (() -> Unit)? = null
        var fail: Throwable? = null
        var sawCancelled = false
        var probing: (() -> Unit)? = null

        private fun pictures(source: File) = source.readText().takeIf { it.startsWith("video:") }?.substringAfter("video:")?.toInt()

        override fun probe(source: File): MotionProbe? {
            probed++
            probing?.invoke()
            return pictures(source)?.let { MotionProbe("video/mp4", 1920, 1080, 90_000L) }
        }

        override fun picture(source: File, atMs: Long, maxSide: Int): Bitmap? = null

        override fun decode(source: File, pack: File, cut: MotionCut, place: (Bitmap) -> Bitmap, cancelled: () -> Boolean, progress: (Int) -> Unit): MotionInfo? {
            decoded++
            this.cut = cut
            fail?.let { throw it }
            during?.invoke()
            if (cancelled()) {
                sawCancelled = true
                throw CancellationException()
            }
            val n = pictures(source) ?: return null
            if (n < 2) return null
            val text = source.readText()
            MotionPack.Writer(pack, 100).use { writer ->
                repeat(n) { writer.add("$text#$it".toByteArray()) }
                writer.finish()
            }
            progress(100)
            return MotionInfo("video/mp4", 1920, 1080, 528, 304, n, false, "fake")
        }
    }

    private val imaging = FakeImaging()
    private val decoder = FakeDecoder()
    private var free = 1L shl 40
    private var clock = 0L
    private fun store(withDecoder: Boolean = true) = WallpaperStore(
        dir, imaging, { lines += it }, { clock.also { clock += 3_000_000L } }, decoder = decoder.takeIf { withDecoder }, freeBytes = { free },
    )

    private fun source(text: String): () -> InputStream? = { ByteArrayInputStream(text.toByteArray(Charsets.ISO_8859_1)) }
    private fun files() = dir.list()!!.sorted()
    private fun pictures(file: File) = MotionPack.Reader(file).use { r -> (0 until r.count).map { String(r.jpeg(it)) } }
    private val moving = listOf("frame.png", "motion.frames", "original.jpg", "source.txt")
    private val cut = MotionCut(2_000L, 5_000L)

    /** Chosen and then cut: the whole way of a video. */
    private fun WallpaperStore.keep(text: String, params: WallpaperParams = WallpaperParams.DEFAULT): WallpaperStore.Outcome {
        assertTrue(import(source(text)) is WallpaperStore.Outcome.NeedsCut)
        return convert(cut, params)
    }

    @Test
    fun `a video chosen only waits for its cut, and nothing kept changes`() {
        val store = store()
        store.import(source("\u00FF\u00D8\u00FF photo"))
        val outcome = store.import(source("video:3"))
        assertEquals(WallpaperStore.Outcome.NeedsCut(MotionProbe("video/mp4", 1920, 1080, 90_000L)), outcome)
        assertEquals(listOf("frame.png", "original.jpg", "source.staged"), files())
        assertEquals("video:3", store.stagedFile.readText())
        assertTrue("the photo kept before stays", store.originalFile.readText().endsWith(" photo"))
        assertEquals(0, decoder.decoded)
        assertFalse(store.hasMotion())
    }

    @Test
    fun `cut, it is kept as its pictures and the first of them, and the copy of the video goes`() {
        val store = store()
        assertEquals(WallpaperStore.Outcome.Done, store.keep("video:3", WallpaperParams(zoom = 2.0)))
        assertEquals(moving, files())
        assertEquals(cut, decoder.cut)
        assertEquals(listOf(WallpaperParams(zoom = 2.0)), imaging.placed)
        assertEquals("original of video:3#0", store.originalFile.readText())
        assertEquals("the first picture is cut to the dash's frame before it is kept", 1, imaging.framed)
        assertEquals("the still picture is framed already, not twice", "frame of original of video:3#0 at 1.0", store.frameFile.readText())
        assertTrue(store.hasMotion())
        assertEquals(100 to 300L, store.motionPace())
        assertEquals(listOf("video:3#0", "video:3#1", "video:3#2"), pictures(store.motionFrames()!!))
        assertEquals(
            "wallpaper: kept video/mp4 1920x1080 as a moving picture of 528x304, 3 pictures, 5000 ms from 2000 ms, 0 KiB, read by fake, 3 ms",
            lines.last(),
        )
    }

    @Test
    fun `a moving format that does not move is a photo, with the photo's files and line`() {
        val store = store()
        assertEquals(WallpaperStore.Outcome.Done, store.import(source("GIF89a one picture")))
        assertEquals(1, decoder.probed)
        assertEquals(listOf("frame.png", "original.jpg"), files())
        assertFalse(store.hasMotion())
        assertNull(store.motionPace())
        assertEquals(listOf("wallpaper: kept image/jpeg 40x30 (0 KiB) as 40x30, 3 ms"), lines)
    }

    @Test
    fun `a photo never reaches the decoder`() {
        val store = store()
        assertEquals(WallpaperStore.Outcome.Done, store.import(source("\u00FF\u00D8\u00FF photo")))
        assertEquals(0, decoder.probed)
        assertEquals(listOf("frame.png", "original.jpg"), files())
    }

    @Test
    fun `a photo chosen over a video takes the movement away`() {
        val store = store()
        store.keep("video:2")
        store.import(source("\u00FF\u00D8\u00FF photo"))
        assertEquals(listOf("frame.png", "original.jpg"), files())
        assertNull(store.motionFrames())
    }

    @Test
    fun `a video that cannot be converted leaves what was kept, its movement too`() {
        val store = store()
        store.keep("video:2")
        val kept = moving.associateWith { File(dir, it).readText(Charsets.ISO_8859_1) }
        store.import(source("video:4"))
        for (failure in listOf<() -> Unit>(
            { decoder.fail = WallpaperFailure(WallpaperProblem.UNSUPPORTED) },
            { decoder.fail = null; imaging.failFrame = java.io.IOException("write failed: No space left on device") },
        )) {
            failure()
            assertTrue(store.convert(cut, WallpaperParams.DEFAULT) is WallpaperStore.Outcome.Failed)
            assertEquals(moving + "source.staged", files().let { it - "source.staged" + "source.staged" })
            assertEquals(kept, moving.associateWith { File(dir, it).readText(Charsets.ISO_8859_1) })
        }
    }

    @Test
    fun `a cut that gives less than two pictures is said, never kept as a photo of the first one`() {
        val store = store()
        store.import(source("\u00FF\u00D8\u00FF photo"))
        assertEquals(WallpaperStore.Outcome.Failed(WallpaperProblem.UNSUPPORTED), store.keep("video:1"))
        assertTrue(store.originalFile.readText().endsWith(" photo"))
        assertFalse(store.hasMotion())
    }

    @Test
    fun `with nothing waiting there is nothing to convert`() {
        assertEquals(WallpaperStore.Outcome.Failed(WallpaperProblem.MISSING), store().convert(cut, WallpaperParams.DEFAULT))
        assertEquals(0, decoder.decoded)
    }

    @Test
    fun `with the phone nearly full a video is not copied`() {
        free = 1_000L
        assertEquals(WallpaperStore.Outcome.Failed(WallpaperProblem.NO_ROOM), store().import(source("video:2")))
        assertEquals(0, decoder.probed)
        assertEquals(emptyList<String>(), files())
    }

    @Test
    fun `going back to the default takes the movement and what waits`() {
        val store = store()
        store.keep("video:2")
        store.import(source("video:3"))
        store.clear()
        assertEquals(emptyList<String>(), files())
    }

    @Test
    fun `a conversion given up keeps nothing and the video goes on waiting`() {
        val store = store()
        store.import(source("video:2"))
        val ticket = WallpaperConversion.begin()
        decoder.during = { WallpaperConversion.cancel() }
        assertEquals(WallpaperStore.Outcome.Superseded, store.convert(cut, WallpaperParams.DEFAULT, watch = ticket))
        assertTrue(decoder.sawCancelled)
        assertEquals(listOf("source.staged"), files())
    }

    @Test
    fun `a conversion that runs out of its wait stops the decoder`() {
        val store = store()
        store.import(source("video:2"))
        // Not ended by an interrupt, as a codec's work is not: only the choice given up stops it.
        decoder.during = {
            val until = System.nanoTime() + 400_000_000L
            while (System.nanoTime() < until) Thread.onSpinWait()
        }
        val given = WallpaperPick.convertBounded(store, cut, WallpaperParams.DEFAULT, ImportWatch.NONE, timeoutMs = 100)
        assertEquals(WallpaperStore.Outcome.Failed(WallpaperProblem.CHOICE_TOO_SLOW), given)
        Thread.sleep(600)
        assertTrue(decoder.sawCancelled)
        assertEquals(listOf("source.staged"), files())
    }

    @Test
    fun `a moving picture has the longer wait to be taken than a photo`() {
        // Not ended by an interrupt, as a codec's work is not.
        decoder.probing = {
            val until = System.nanoTime() + 400_000_000L
            while (System.nanoTime() < until) Thread.onSpinWait()
        }
        assertTrue(WallpaperPick.importBounded(store(), 100, movingTimeoutMs = 5_000, open = source("video:2")) is WallpaperStore.Outcome.NeedsCut)
        val given = WallpaperPick.importBounded(store(), 50, movingTimeoutMs = 100, open = source("video:3"))
        assertEquals(WallpaperStore.Outcome.Failed(WallpaperProblem.CHOICE_TOO_SLOW), given)
        Thread.sleep(600)
        assertEquals("the one given up as slow does not take the place of the one waiting", "video:2", store().stagedFile.readText())
    }

    @Test
    fun `one moving picture waits at a time, and a turned screen finds it`() {
        val probe = MotionProbe("video/mp4", 1, 1, 1L)
        WallpaperCutting.take()
        assertNull(WallpaperCutting.offer(PendingCut("user_1", probe)))
        assertEquals("user_1", WallpaperCutting.offer(PendingCut("user_2", probe))!!.id)
        assertFalse(WallpaperCutting.close(PendingCut("user_1", probe)))
        assertEquals("user_2", WallpaperCutting.pending.value!!.id)
        assertTrue(WallpaperCutting.close(PendingCut("user_2", probe)))
        assertNull(WallpaperCutting.take())
    }
}
