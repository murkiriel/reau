package com.reau.app.card

import com.reau.app.card.motion.MotionDecoder
import com.reau.app.card.motion.MotionInfo
import com.reau.app.card.motion.MotionPack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.util.concurrent.CancellationException

/** A video or a GIF kept by the store, with a decoder that is not the phone's: its first picture is the still one, its pictures are drawn as the editor says, and a failure leaves what was there. */
class WallpaperMotionStoreTest {
    @get:Rule val tmp = TemporaryFolder()

    private val lines: MutableList<String> = java.util.Collections.synchronizedList(mutableListOf())
    private val dir get() = File(tmp.root, "wallpaper")

    private class FakeImaging : WallpaperStore.Imaging {
        var failMotion: Throwable? = null
        val blurs = mutableListOf<Double?>()
        var motionDrawn = 0

        override fun keepOriginal(source: File, original: File): WallpaperStore.Imaging.Info {
            original.writeText("original of ${source.readText()}")
            return WallpaperStore.Imaging.Info("image/jpeg", 40, 30, 40, 30)
        }

        override fun drawFrame(original: File, frame: File, params: WallpaperParams) = frame.writeText("frame of ${original.readText()} at ${params.zoom}")

        override fun drawMotionPicture(jpeg: ByteArray, params: WallpaperParams, blur: Double?): WallpaperStore.MotionPicture {
            failMotion?.let { throw it }
            blurs += blur
            motionDrawn++
            return WallpaperStore.MotionPicture("${String(jpeg)} drawn at ${params.zoom}".toByteArray(), blur ?: 0.8)
        }
    }

    /** Reads "video:N" as N pictures; anything else is a still picture. */
    private class FakeDecoder : MotionDecoder {
        var asked = 0
        var during: (() -> Unit)? = null
        var fail: Throwable? = null
        var frameMs = 100
        var sawCancelled = false

        override fun decode(source: File, pack: File, cancelled: () -> Boolean, progress: (Int) -> Unit): MotionInfo? {
            asked++
            fail?.let { throw it }
            during?.invoke()
            if (cancelled()) {
                sawCancelled = true
                throw CancellationException()
            }
            val text = source.readText()
            if (!text.startsWith("video:")) return null
            val n = text.substringAfter("video:").toInt()
            MotionPack.Writer(pack, frameMs).use { writer ->
                repeat(n) { writer.add("$text#$it".toByteArray()) }
                writer.finish()
            }
            progress(100)
            return MotionInfo("video/mp4", 1920, 1080, 1052, 592, n, false, "fake")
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

    private val moving = listOf("frame.png", "motion.frames", "motion.of", "motion.src", "original.jpg")

    @Test
    fun `a video is kept as its first picture and its pictures, drawn and at the pack's pace`() {
        val store = store()
        assertEquals(WallpaperStore.Outcome.Done, store.import(source("video:3")))
        assertEquals(moving, files())
        assertEquals("original of video:3#0", store.originalFile.readText())
        assertEquals("frame of original of video:3#0 at 1.0", store.frameFile.readText())
        assertTrue(store.hasMotion())
        assertEquals(100, store.motionFrameMs())
        val frames = store.motionFrames()
        assertNotNull(frames)
        assertEquals(listOf("video:3#0 drawn at 1.0", "video:3#1 drawn at 1.0", "video:3#2 drawn at 1.0"), pictures(frames!!))
        assertEquals("the softening is chosen once and then kept", listOf<Double?>(null, 0.8, 0.8, 0.8), imaging.blurs)
        assertEquals(
            listOf("wallpaper: kept video/mp4 1920x1080 (0 KiB) as a moving picture of 1052x592, 3 pictures, read by fake, 3 ms"),
            lines,
        )
    }

    @Test
    fun `a moving format with one picture is a photo, with the photo's files and line`() {
        val store = store()
        assertEquals(WallpaperStore.Outcome.Done, store.import(source("GIF89a one picture")))
        assertEquals(1, decoder.asked)
        assertEquals(listOf("frame.png", "original.jpg"), files())
        assertFalse(store.hasMotion())
        assertNull(store.motionFrameMs())
        assertEquals(listOf("wallpaper: kept image/jpeg 40x30 (0 KiB) as 40x30, 3 ms"), lines)
    }

    @Test
    fun `a photo never reaches the decoder`() {
        val store = store()
        assertEquals(WallpaperStore.Outcome.Done, store.import(source("\u00FF\u00D8\u00FF photo")))
        assertEquals(0, decoder.asked)
        assertEquals(listOf("frame.png", "original.jpg"), files())
        assertEquals(0, imaging.motionDrawn)
    }

    @Test
    fun `a photo chosen over a video takes the movement away`() {
        val store = store()
        store.import(source("video:2"))
        store.import(source("\u00FF\u00D8\u00FF photo"))
        assertEquals(listOf("frame.png", "original.jpg"), files())
        assertNull(store.motionFrames())
    }

    @Test
    fun `a video that cannot be taken leaves what was kept, its movement too`() {
        val store = store()
        store.import(source("video:2"))
        val kept = moving.associateWith { File(dir, it).readText(Charsets.ISO_8859_1) }
        for (failure in listOf<() -> Unit>(
            { decoder.fail = WallpaperFailure(WallpaperProblem.UNSUPPORTED) },
            { decoder.fail = null; imaging.failMotion = java.io.IOException("write failed: No space left on device") },
        )) {
            failure()
            assertTrue(store.import(source("video:4")) is WallpaperStore.Outcome.Failed)
            assertEquals(moving, files())
            assertEquals(kept, moving.associateWith { File(dir, it).readText(Charsets.ISO_8859_1) })
        }
    }

    @Test
    fun `with the phone nearly full a video is not copied`() {
        free = 1_000L
        assertEquals(WallpaperStore.Outcome.Failed(WallpaperProblem.NO_ROOM), store().import(source("video:2")))
        assertEquals(0, decoder.asked)
        assertEquals(emptyList<String>(), files())
    }

    @Test
    fun `adjusting the picture never shows the old drawing, and draws it again from the decoder's pictures`() {
        val store = store()
        store.import(source("video:2"))
        assertEquals(WallpaperStore.Outcome.Done, store.edit(WallpaperParams(zoom = 2.0)))
        assertNull(store.motionFrames())
        assertEquals("the decoder is not asked again", 1, decoder.asked)
        val frames = store.rebuildMotion()!!
        assertEquals(listOf("video:2#0 drawn at 2.0", "video:2#1 drawn at 2.0"), pictures(frames))
        assertNotNull(store.motionFrames())
    }

    @Test
    fun `pictures with no note or cut short are not shown, and a drawing given up leaves none`() {
        val store = store()
        store.import(source("video:2"))
        File(dir, "motion.of").delete()
        assertNull(store.motionFrames())
        assertNull("given up", store.rebuildMotion { true })
        assertNotNull(store.rebuildMotion())
        val frames = File(dir, "motion.frames")
        frames.writeBytes(frames.readBytes().copyOf(10))
        assertNull(store.motionFrames())
    }

    @Test
    fun `going back to the default takes the movement's files`() {
        val store = store()
        store.import(source("video:2"))
        store.clear()
        assertEquals(emptyList<String>(), files())
    }

    @Test
    fun `a choice given up while it is converted keeps nothing`() {
        val store = store()
        val ticket = WallpaperConversion.begin()
        decoder.during = { WallpaperConversion.cancel() }
        assertEquals(WallpaperStore.Outcome.Superseded, store.import(source("video:2"), watch = ticket))
        assertTrue(decoder.sawCancelled)
        assertEquals(emptyList<String>(), files())
    }

    @Test
    fun `a moving picture has the longer wait, and running out of it stops the decoder`() {
        // Not ended by an interrupt, as a codec's work is not: only the choice given up stops it.
        decoder.during = {
            val until = System.nanoTime() + 400_000_000L
            while (System.nanoTime() < until) Thread.onSpinWait()
        }
        assertEquals(WallpaperStore.Outcome.Done, WallpaperPick.importBounded(store(), 100, movingTimeoutMs = 5_000, open = source("video:2")))
        val given = WallpaperPick.importBounded(store(), 50, movingTimeoutMs = 100, open = source("video:3"))
        assertEquals(WallpaperStore.Outcome.Failed(WallpaperProblem.CHOICE_TOO_SLOW), given)
        Thread.sleep(600)
        assertTrue(decoder.sawCancelled)
        assertEquals("original of video:2#0", File(dir, "original.jpg").readText())
    }
}
