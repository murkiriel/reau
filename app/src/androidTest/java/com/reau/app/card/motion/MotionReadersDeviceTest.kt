package com.reau.app.card.motion

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.reau.app.card.WallpaperFailure
import com.reau.app.card.WallpaperProblem
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * The readers of moving wallpapers on the phone's own decoders. Each sample (assets/motion, made with ffmpeg and Pillow) is two seconds: one of four flat colours (red green over blue
 * white), then the same turned half around (the AVI, FLV and animated PNG ones too). A format the phone has no decoder for is SKIPPED with the reason, never passed.
 */
@RunWith(AndroidJUnit4::class)
class MotionReadersDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val folder = File(instrumentation.targetContext.cacheDir, "motion-test").apply { mkdirs() }
    private val pack = File(folder, "pack")

    @After
    fun tearDown() {
        folder.deleteRecursively()
    }

    /** The sample, under a name that says nothing of what it is. */
    private fun source(asset: String): File = File(folder, "source").also { file ->
        instrumentation.context.assets.open("motion/$asset").use { input -> file.outputStream().use { input.copyTo(it) } }
    }

    private fun decoderFor(mime: String) {
        val found = MediaCodecList(MediaCodecList.REGULAR_CODECS).findDecoderForFormat(MediaFormat.createVideoFormat(mime, W, H))
        assumeTrue("SKIPPED: this phone has no decoder for $mime", found != null)
    }

    /** Xvid's pictures are MPEG-4 Advanced Simple Profile: a decoder that only says Simple Profile (the emulator's software one) does not read them. */
    private fun xvidDecoder() {
        val found = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.any { codec ->
            !codec.isEncoder && codec.supportedTypes.any { it.equals(MPEG4, ignoreCase = true) } &&
                codec.getCapabilitiesForType(MPEG4).profileLevels.any { it.profile == MediaCodecInfo.CodecProfileLevel.MPEG4ProfileAdvancedSimple }
        }
        assumeTrue("SKIPPED: this phone has no decoder for MPEG-4 Advanced Simple Profile (xvid)", found)
    }

    private fun decode(asset: String, cut: MotionCut = MotionCut(), place: (Bitmap) -> Bitmap = { it }): MotionInfo? {
        val start = SystemClock.elapsedRealtime()
        val percents = mutableListOf<Int>()
        val info = MotionReaders.decode(source(asset), pack, cut, place, { false }, percents::add)
        Log.i("MotionReadersDeviceTest", "$asset: $info in ${SystemClock.elapsedRealtime() - start} ms, ${pack.length()} bytes")
        assertEquals(percents.sorted(), percents)
        assertEquals(false, File(pack.path + ".part").exists())
        return info
    }

    private fun picture(reader: MotionPack.Reader, i: Int): Bitmap = reader.jpeg(i).let { checkNotNull(BitmapFactory.decodeByteArray(it, 0, it.size)) }

    private val red = Color.RED
    private val green = Color.GREEN
    private val blue = Color.BLUE
    private val white = Color.WHITE

    /** The colours at the middle of the four quarters: top left, top right, bottom left, bottom right. */
    private fun assertQuarters(what: String, picture: Bitmap, vararg expected: Int) {
        for (i in 0 until 4) {
            val got = picture.getPixel(picture.width * (1 + 2 * (i % 2)) / 4, picture.height * (1 + 2 * (i / 2)) / 4)
            for (channel in listOf(Color::red, Color::green, Color::blue)) {
                assertTrue("$what, quarter $i: ${Integer.toHexString(got)}", (channel(got) > 128) == (channel(expected[i]) > 128))
            }
        }
    }

    private fun check(asset: String, mime: String? = null, turned: Boolean = false) {
        mime?.let(::decoderFor)
        val info = decode(asset)
        assertNotNull("$asset was not read", info)
        checkNotNull(info)
        val w = if (turned) H else W
        val h = if (turned) W else H
        assertEquals(listOf(w, h, w, h), listOf(info.width, info.height, info.keptW, info.keptH))
        assertEquals(false, info.cut)
        MotionPack.Reader(pack).use { r ->
            assertEquals(info.frames, r.count)
            // Two seconds, whatever the step: the sound and the container may round the end a little.
            assertTrue("${r.count} pictures ${r.frameMs} ms apart", r.count * r.frameMs in 1_800..2_300)
            val first = if (turned) intArrayOf(green, white, red, blue) else intArrayOf(red, green, blue, white)
            val last = if (turned) intArrayOf(blue, red, white, green) else intArrayOf(white, blue, green, red)
            assertQuarters("$asset first", picture(r, 0), *first)
            assertQuarters("$asset before the change", picture(r, 800 / r.frameMs), *first)
            assertQuarters("$asset after the change", picture(r, 1_300 / r.frameMs), *last)
            assertQuarters("$asset last", picture(r, r.count - 1), *last)
        }
    }

    @Test
    fun gif() = check("quad.gif")

    @Test
    fun animatedWebp() = check("quad.webp")

    @Test
    fun h264InMp4() = check("h264.mp4", "video/avc")

    @Test
    fun h264InMkv() = check("h264.mkv", "video/avc")

    @Test
    fun h264InMov() = check("h264.mov", "video/avc")

    @Test
    fun h264InTransportStream() = check("h264.ts", "video/avc")

    @Test
    fun h264WithSound() = check("sound.mp4", "video/avc")

    @Test
    fun h264Turned() = check("rotated.mp4", "video/avc", turned = true)

    @Test
    fun h265InMp4() = check("h265.mp4", "video/hevc")

    @Test
    fun vp8InWebm() = check("vp8.webm", "video/x-vnd.on2.vp8")

    @Test
    fun vp9InWebm() = check("vp9.webm", "video/x-vnd.on2.vp9")

    @Test
    fun av1InMp4() = check("av1.mp4", "video/av01")

    @Test
    fun h263In3gp() = check("h263.3gp", "video/3gpp")

    @Test
    fun mpeg4InMp4() = check("mpeg4.mp4", "video/mp4v-es")

    // AVI and FLV, read by REau; the decoders are the phone's.

    @Test
    fun h264InAvi() = check("h264.avi", "video/avc")

    @Test
    fun xvidInAvi() {
        xvidDecoder()
        check("xvid.avi", MPEG4)
    }

    @Test
    fun motionJpegInAvi() = check("mjpeg.avi")

    @Test
    fun aviWithNoIndex() = check("noindex.avi", "video/avc")

    @Test
    fun h264InFlv() = check("h264.flv", "video/avc")

    @Test
    fun h265InFlv() = check("h265.flv", "video/hevc")

    @Test
    fun animatedPng() = check("quad.png")

    /** The file stops two thirds into its pictures: what came before is a moving picture. */
    @Test
    fun aviCutShort() {
        decoderFor("video/avc")
        val info = checkNotNull(decode("cut.avi"))
        MotionPack.Reader(pack).use { r ->
            assertEquals(info.frames, r.count)
            assertTrue("${r.count} pictures ${r.frameMs} ms apart", r.count * r.frameMs in 600..1_900)
            assertQuarters("first", picture(r, 0), red, green, blue, white)
        }
    }

    @Test
    fun anOldFlvCodecIsRefused() {
        val failure = assertThrows(WallpaperFailure::class.java) { decode("sorenson.flv") }
        // A phone whose extractor opens FLV would reach its own decoder: then this is not the way of the refusal.
        assertEquals(WallpaperProblem.UNSUPPORTED, failure.problem)
    }

    @Test
    fun excerptOfAvi() = checkExcerpt("h264.avi", "video/avc")

    @Test
    fun excerptOfFlv() = checkExcerpt("h264.flv", "video/avc")

    @Test
    fun excerptOfMotionJpeg() = checkExcerpt("mjpeg.avi", null)

    @Test
    fun excerptOfAnimatedPng() = checkExcerpt("quad.png", null)

    @Test
    fun picturesOfTheCutScreenFromAviFlvAndPng() {
        decoderFor("video/avc")
        checkPictures("h264.avi", "mjpeg.avi", "h264.flv", "quad.png")
    }

    /** Apart from the others: xvid needs a decoder that not every phone has, and they do not go unchecked for it. */
    @Test
    fun picturesOfTheCutScreenFromXvid() {
        xvidDecoder()
        checkPictures("xvid.avi")
    }

    private fun checkPictures(vararg assets: String) {
        for (asset in assets) {
            val file = source(asset)
            val probe = checkNotNull(MotionReaders.probe(file)) { asset }
            assertEquals(asset, W to H, probe.width to probe.height)
            assertTrue("$asset lasts ${probe.durationMs}", probe.durationMs in 1_800..2_300)
            for ((atMs, second) in listOf(200L to false, 1_500L to true, 400L to false, 9_000L to true)) {
                val picture = checkNotNull(MotionReaders.picture(file, atMs, 64)) { "$asset at $atMs" }
                assertEquals("$asset at $atMs", 64 to 48, picture.width to picture.height)
                assertQuarters("$asset at $atMs", picture, *(if (second) intArrayOf(white, blue, green, red) else intArrayOf(red, green, blue, white)))
            }
            assertEquals(false, File(file.path + ".peek").exists())
        }
    }

    @Test
    fun avifSequence() {
        decoderFor("video/av01")
        val info = decode("sequence.avif")
        assumeTrue("SKIPPED: this phone's extractor does not read an AVIF sequence; it is shown as a photo", info != null)
        MotionPack.Reader(pack).use { r ->
            assertQuarters("first", picture(r, 0), red, green, blue, white)
            assertQuarters("last", picture(r, r.count - 1), white, blue, green, red)
        }
    }

    /** The excerpt that starts after the change holds only the second picture: the start is the right instant, not the whole picture before it (the only one is the first). */
    private fun checkExcerpt(asset: String, mime: String?) {
        mime?.let(::decoderFor)
        val info = checkNotNull(decode(asset, MotionCut(1_200, 600)))
        assertTrue(info.cut)
        MotionPack.Reader(pack).use { r ->
            assertTrue("${r.count} pictures ${r.frameMs} ms apart", r.count * r.frameMs in 600..800)
            for (i in listOf(0, r.count - 1)) assertQuarters("$asset from 1,2 s, picture $i", picture(r, i), white, blue, green, red)
        }
        checkNotNull(decode(asset, MotionCut(600, 800)))
        MotionPack.Reader(pack).use { r ->
            assertQuarters("$asset from 0,6 s", picture(r, 0), red, green, blue, white)
            assertQuarters("$asset to 1,4 s", picture(r, r.count - 1), white, blue, green, red)
        }
    }

    /** The watching of the cut's screen: every reader hands its pictures over in turn, reduced, and leaves no file behind. */
    @Test
    fun watchingAPiece() {
        for (asset in listOf("h264.mp4", "h264.mkv", "h264.avi", "h264.flv", "mjpeg.avi", "quad.gif", "quad.webp", "quad.png")) {
            val file = source(asset)
            var shown = 0
            var longest = 0
            val live = LivePictures({ jpeg ->
                val picture = checkNotNull(BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size)) { asset }
                longest = maxOf(longest, picture.width, picture.height)
                shown++
            }, SystemClock::elapsedRealtime)
            assertTrue(asset, MotionReaders.play(file, MotionCut(), 64, live) { false })
            assertTrue("$asset shown $shown", shown >= 2)
            assertTrue("$asset side $longest", longest in 1..64)
            assertFalse(asset, File(file.path + ".play").exists())
        }
    }

    @Test
    fun excerptOfH264() = checkExcerpt("h264.mp4", "video/avc")

    @Test
    fun excerptOfTransportStream() = checkExcerpt("h264.ts", "video/avc")

    @Test
    fun excerptOfGif() = checkExcerpt("quad.gif", null)

    @Test
    fun excerptOfWebp() = checkExcerpt("quad.webp", null)

    @Test
    fun whatThePlacingGivesIsWhatIsKept() {
        decoderFor("video/avc")
        val given = mutableListOf<Pair<Int, Int>>()
        val info = checkNotNull(decode("h264.mp4") { upright ->
            given += upright.width to upright.height
            Bitmap.createScaledBitmap(upright, 528, 304, true)
        })
        assertEquals(listOf(W, H, 528, 304), listOf(info.width, info.height, info.keptW, info.keptH))
        assertEquals(setOf(W to H), given.toSet())
        assertTrue("only what is kept goes through: ${given.size} of ${info.frames}", given.size <= info.frames)
        MotionPack.Reader(pack).use { assertEquals(528, picture(it, 0).width) }
    }

    @Test
    fun probeSaysWhatItIsUpright() {
        decoderFor("video/avc")
        for ((asset, size) in listOf("h264.mp4" to (W to H), "rotated.mp4" to (H to W), "quad.gif" to (W to H), "quad.webp" to (W to H))) {
            val probe = checkNotNull(MotionReaders.probe(source(asset))) { asset }
            assertEquals(asset, size, probe.width to probe.height)
            assertTrue("$asset lasts ${probe.durationMs}", probe.durationMs in 1_800..2_300)
        }
        assertNull(MotionReaders.probe(source("audio.mp4")))
    }

    @Test
    fun picturesAtAnInstant() {
        decoderFor("video/avc")
        for (asset in listOf("h264.mp4", "quad.gif", "quad.webp")) {
            val file = source(asset)
            // Forward, back again and past the end, on the same file.
            for ((atMs, second) in listOf(200L to false, 1_500L to true, 400L to false, 9_000L to true)) {
                val picture = checkNotNull(MotionReaders.picture(file, atMs, 64)) { "$asset at $atMs" }
                assertEquals("$asset at $atMs", 64 to 48, picture.width to picture.height)
                val colours = if (second) intArrayOf(white, blue, green, red) else intArrayOf(red, green, blue, white)
                assertQuarters("$asset at $atMs", picture, *colours)
            }
        }
    }

    @Test
    fun soundAloneIsNotAMovingPicture() {
        assertNull(decode("audio.mp4"))
        assertEquals(false, pack.exists())
    }

    /** Also the measure of the time a whole conversion takes (in the log, tag MotionReadersDeviceTest): 61 s of 1280x720 at 6 a second. */
    @Test
    fun aLongVideoStopsAtAMinute() {
        decoderFor("video/avc")
        val info = checkNotNull(decode("long.mp4") { Bitmap.createScaledBitmap(it, 528, 304, true) })
        assertTrue(info.cut)
        assertEquals(166, MotionPack.Reader(pack).use { it.frameMs })
        assertEquals(361, info.frames)
    }

    private companion object {
        const val MPEG4 = "video/mp4v-es"
        const val W = 128
        const val H = 96
    }
}
