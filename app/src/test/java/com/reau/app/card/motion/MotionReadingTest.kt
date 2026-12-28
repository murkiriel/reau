package com.reau.app.card.motion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.CancellationException

/** The choice of the reader by the file's bytes, the sampling by time and the sizes. */
class MotionReadingTest {
    @get:Rule val folder = TemporaryFolder()

    private fun head(vararg parts: Any): ByteArray = parts.fold(ByteArray(0)) { bytes, p ->
        bytes + when (p) {
            is String -> p.toByteArray(Charsets.ISO_8859_1)
            is Int -> byteArrayOf(p.toByte())
            else -> error("$p")
        }
    }

    private fun ftyp(major: String, vararg others: String) = head(0, 0, 0, 16 + 4 * others.size, "ftyp", major, 0, 0, 0, 0, *others)

    @Test
    fun `only a reading that stopped on its way, with more than two seconds missing of what the file has, fell short`() {
        val run = MotionRun(File("unused"), MotionWatch({ false }) {}, MotionCut(10_000L, 30_000L))
        assertFalse("all of it", run.fellShort(true, 60_000_000L, 300, 100))
        assertFalse("two seconds missing", run.fellShort(true, 60_000_000L, 280, 100))
        assertTrue(run.fellShort(true, 60_000_000L, 279, 100))
        assertFalse("it reached the end, however long the last picture stays", run.fellShort(false, 60_000_000L, 20, 100))
        assertFalse("a video that ends before the piece does", run.fellShort(true, 25_000_000L, 140, 100))
        assertTrue(run.fellShort(true, 25_000_000L, 100, 100))
        assertFalse("one picture a second is not less of the piece", run.fellShort(true, 60_000_000L, 30, 1_000))
        assertFalse("a length not known says nothing", run.fellShort(true, 0L, 2, 100))
    }

    @Test
    fun `the video's readers say when they stopped short`() {
        fun source(name: String) = File("src/main/java/com/reau/app/card/motion/$name.kt").readText()
        val codec = source("CodecPictures")
        assertTrue("run.fellShort(!whole || frames.gaveUp, durationUs, sink.count, sink.frameMs)" in codec)
        assertTrue("gaveUp = !sink.full" in codec)
        val sought = source("SoughtPictures")
        assertTrue("run.fellShort(!through, said.durationUs, sink.count, sink.frameMs)" in sought)
        assertTrue("return reachedEnd(sink.full, atUs, said.durationUs) { lastPictureUs(track, said.durationUs) }" in sought)
        val jpeg = source("JpegPictures")
        assertTrue("run.fellShort(lost, video.durationUs, sink.count, sink.frameMs)" in jpeg)
        assertTrue("lost = made == null" in jpeg)
    }

    @Test
    fun `the second way is at the end when the file's last picture is already on, however long it stays`() {
        val last = { 10_000_000L }
        assertTrue("the excerpt is covered", SoughtPictures.reachedEnd(true, 0L, 30_000_000L) { error("not looked at") })
        assertTrue("the length is reached", SoughtPictures.reachedEnd(false, 30_000_000L, 30_000_000L) { error("not looked at") })
        assertTrue("on the last picture", SoughtPictures.reachedEnd(false, 10_000_000L, 30_000_000L, last))
        assertTrue("past it", SoughtPictures.reachedEnd(false, 12_000_000L, 30_000_000L, last))
        assertFalse("pictures still to come", SoughtPictures.reachedEnd(false, 9_999_999L, 30_000_000L, last))
        assertFalse("not known", SoughtPictures.reachedEnd(false, 12_000_000L, 30_000_000L) { null })
    }

    /** A track whose pictures come at [times], in the order they are decoded; a seek lands on the one at [landsAt]. */
    private fun track(vararg times: Long, landsAt: Int = 0) = object : VideoTrack {
        override fun format(): android.media.MediaFormat = error("not asked")

        override fun <T> samples(block: (VideoSamples) -> T): T {
            var at = 0
            return block(object : VideoSamples {
                override val timeUs: Long get() = times.getOrElse(at) { -1L }
                override fun read(into: java.nio.ByteBuffer): Int = error("not asked")
                override fun advance() {
                    at++
                }
                override fun seekToWhole(timeUs: Long): Boolean {
                    at = landsAt
                    return true
                }
            })
        }
    }

    @Test
    fun `the last picture is the latest one, counted from the first`() {
        // A stream that does not begin at zero, with a B frame decoded after the picture that follows it.
        assertEquals(3_000L, SoughtPictures.lastPictureUs(track(5_000L, 6_000L, 8_000L, 7_000L, landsAt = 2), 30_000_000L))
        assertNull(SoughtPictures.lastPictureUs(track(), 30_000_000L))
    }

    @Test
    fun `the reader is chosen by what the bytes say`() {
        val ts = ByteArray(MotionSniff.HEAD_BYTES).also { for (i in 0..2) it[i * 188] = 0x47 }
        val cases = listOf(
            MotionKind.GIF to head("GIF89a"), MotionKind.GIF to head("GIF87a"), MotionKind.WEBP to head("RIFF", 0, 0, 0, 0, "WEBPVP8X"),
            MotionKind.VIDEO to head("RIFF", 0, 0, 0, 0, "AVI LIST"), MotionKind.VIDEO to head(0x1A, 0x45, 0xDF, 0xA3), MotionKind.VIDEO to head("FLV", 1),
            MotionKind.VIDEO to head(0, 0, 1, 0xBA), MotionKind.VIDEO to ts, MotionKind.VIDEO to head(0, 0, 0, 8, "wide"),
            MotionKind.VIDEO to ftyp("isom", "mp41"), MotionKind.VIDEO to ftyp("qt  "), MotionKind.VIDEO to ftyp("3gp4"),
            MotionKind.STILL to ftyp("heic", "mif1"), MotionKind.STILL to ftyp("avif", "mif1", "miaf"),
            MotionKind.SEQUENCE to ftyp("avis", "avif"), MotionKind.SEQUENCE to ftyp("mif1", "msf1"), MotionKind.SEQUENCE to ftyp("msf1", "hevc"),
            MotionKind.STILL to head(0xFF, 0xD8, 0xFF, 0xE0), MotionKind.STILL to head(0x89, "PNG"), MotionKind.STILL to head("BM"),
            MotionKind.UNKNOWN to head("hello"), MotionKind.UNKNOWN to ByteArray(0), MotionKind.UNKNOWN to head(0x47, "not a stream"),
        )
        cases.forEachIndexed { i, (kind, bytes) -> assertEquals("case $i", kind, MotionSniff.kind(bytes)) }
    }

    @Test
    fun `a photo goes on as a photo, whatever its name, and nothing is written`() {
        val source = folder.newFile("picture.mp4").apply { writeBytes(head(0xFF, 0xD8, 0xFF, 0xE0, "JFIF")) }
        val pack = File(folder.root, "pack")
        assertNull(MotionReaders.decode(source, pack, MotionCut(), { it }, { false }, {}))
        assertFalse(pack.exists())
        assertFalse(File(pack.path + ".part").exists())
    }

    @Test
    fun `a cancelled reading says so`() {
        val source = folder.newFile().apply { writeBytes(head("GIF89a")) }
        assertThrows(CancellationException::class.java) { MotionReaders.decode(source, File(folder.root, "pack"), MotionCut(), { it }, { true }, {}) }
    }

    @Test
    fun `the step is the source's own, between six pictures a second and one`() {
        assertEquals(listOf(6, 166, 361), listOf(MotionLimits.FPS, MotionLimits.FRAME_MS, MotionLimits.MAX_FRAMES))
        val cases = mapOf(0L to 166, 16_667L to 166, 83_333L to 166, 100_000L to 166, 166_000L to 166, 166_001L to 167, 200_000L to 200, 5_000_000L to 1000, Long.MAX_VALUE to 1000)
        for ((us, ms) in cases) assertEquals("$us us", ms, MotionPace.frameMs(us))
    }

    @Test
    fun `the usual step is the middle one, in the order the frames are shown`() {
        // A video's samples come in the order they are decoded, not the one they are shown.
        assertEquals(100L, MotionPace.usualUs(listOf(0L, 300L, 100L, 200L, 400L, 5_000L)))
        assertEquals(0L, MotionPace.usualUs(listOf(7L, 7L)))
    }

    /** A sink fed with the frames ([untilMs], byte); gives the pictures of its pack. */
    /** A short excerpt of a slow source is still a moving picture: its step is never more than half of what the excerpt holds. */
    @Test
    fun aShortExcerptOfASlowSourceStillGivesTwoPictures() {
        fun step(cut: MotionCut, durationMs: Long, frameMs: Int = 1000) =
            MotionRun(File("unused"), MotionWatch({ false }, {}), cut).sink(frameMs, durationMs * 1000).frameMs
        assertEquals(300, step(MotionCut(1_200, 600), 2_000))
        assertEquals("what is left of the source counts, not what was asked", 250, step(MotionCut(1_500, 60_000), 2_000))
        assertEquals("never faster than the most", MotionLimits.FRAME_MS, step(MotionCut(0, 100), 2_000))
        assertEquals("a long one keeps the source's", 1000, step(MotionCut(0, 60_000), 30_000))
        assertEquals("not known how long", 400, step(MotionCut(5_000, 800), 0))
    }

    private fun sampled(frameMs: Int, vararg frames: Pair<Long, Int>): List<Int>? {
        val file = folder.newFile()
        val kept = MotionSink(file, frameMs).use { sink ->
            for ((untilMs, value) in frames) sink.until(untilMs * 1000) { MotionPicture(byteArrayOf(value.toByte()), 1, 1) }
            sink.keep()
        }
        if (!kept) return null.also { assertFalse("nothing is left", file.exists()) }
        return MotionPack.Reader(file).use { r ->
            assertEquals(frameMs, r.frameMs)
            (0 until r.count).map { r.jpeg(it)[0].toInt() }
        }
    }

    @Test
    fun `each picture is the frame on the screen at its instant, whatever the frames' times`() {
        // Frames from 0, 50, 90, 400 and 410 ms to 600 ms; instants 0, 100, 200, 300, 400 and 500.
        assertEquals(listOf(1, 3, 3, 3, 4, 5), sampled(100, 50L to 1, 90L to 2, 400L to 3, 410L to 4, 600L to 5))
    }

    @Test
    fun `fewer than two pictures keep nothing`() {
        assertNull(sampled(100, 100L to 1))
        assertEquals(listOf(1, 2), sampled(100, 100L to 1, 101L to 2))
        assertNull(sampled(100))
    }

    @Test
    fun `no more than the excerpt, and never more than a minute`() {
        assertEquals(60_000 / 200, sampled(200, 90_000L to 1)!!.size)
        assertEquals(MotionLimits.MAX_FRAMES, sampled(MotionLimits.FRAME_MS, 90_000L to 1)!!.size)
        MotionSink(folder.newFile(), 100, lengthUs = 250_000).use { sink ->
            sink.until(9_000_000) { MotionPicture(byteArrayOf(1), 1, 1) }
            assertEquals("the instants 0, 100 and 200", 3, sink.count)
        }
    }

    @Test
    fun `an instant before the excerpt's start makes no picture`() {
        MotionSink(folder.newFile(), 100).use { sink ->
            var made = 0
            sink.until(-5_000) { MotionPicture(byteArrayOf(1), 1, 1).also { made++ } }
            sink.until(0) { MotionPicture(byteArrayOf(1), 1, 1).also { made++ } }
            assertEquals(listOf(0, 0), listOf(made, sink.count))
        }
    }

    @Test
    fun `a run keeps the excerpt within its limits`() {
        val watch = MotionWatch({ false }, {})
        val run = MotionRun(File(folder.root, "p"), watch, MotionCut(-10, 90_000))
        assertEquals(listOf(0L, 60_000_000L), listOf(run.startUs, run.lengthUs))
        run.startsWithin(0)
        run.startsWithin(1)
        val late = MotionRun(File(folder.root, "p"), watch, MotionCut(5_000, 1_000))
        late.startsWithin(5_000_001)
        assertThrows(com.reau.app.card.WallpaperFailure::class.java) { late.startsWithin(5_000_000) }
    }

    @Test
    fun `the sizes are upright, square-pixelled and never enlarged`() {
        fun sizes(w: Int, h: Int, shape: Pair<Int, Int> = 1 to 1, rotation: Int = 0) =
            MotionGeometry.sizes(w, h, shape, rotation).let { listOf(it.shownW, it.shownH, it.keptW, it.keptH) }
        assertEquals(listOf(1920, 1080, 1052, 592), sizes(1920, 1080))
        assertEquals(listOf(100, 50, 100, 50), sizes(100, 50))
        assertEquals(listOf(1080, 1920, 592, 1052), sizes(1920, 1080, rotation = 90))
        assertEquals(listOf(1080, 1920, 592, 1052), sizes(1920, 1080, rotation = -90))
        assertEquals(listOf(1920, 1080, 1052, 592), sizes(1920, 1080, rotation = 180))
        assertEquals("wide pixels shrink the height", listOf(720, 360, 720, 360), sizes(720, 480, shape = 4 to 3))
        assertEquals("tall pixels shrink the width", listOf(540, 576, 540, 576), sizes(720, 576, shape = 3 to 4))
        assertEquals("a shape that cannot be is not used", listOf(10, 10, 10, 10), sizes(10, 10, shape = 100 to 1))
        assertEquals(listOf(5000, 1, 1052, 1), sizes(5000, 1))
    }

    @Test
    fun `a picture of no pixels or of too many is refused`() {
        for ((w, h) in listOf(0 to 10, 10 to -1, 20_000 to 20_000)) {
            assertThrows(com.reau.app.card.WallpaperFailure::class.java) { MotionGeometry.sizes(w, h) }
        }
    }

    @Test
    fun `reducing averages over black`() {
        val half = 0x80FFFFFF.toInt()
        val out = MotionGeometry.overBlack(intArrayOf(-1, 0, -1, -1, half, half), 2, 3, 1, 3)
        assertEquals(listOf(0xFF808080.toInt(), -1, 0xFF808080.toInt()), out.toList())
    }

    @Test
    fun `the taps grow with the reduction the chip's filter does not cover`() {
        assertEquals(listOf(1, 1, 2, 4), listOf(1000, 2000, 4000, 20_000).map { MotionGeometry.taps(it, it / 2, 1000, 500) })
        assertTrue(MotionGeometry.taps(10, 10, 100, 100) == 1)
    }
}
