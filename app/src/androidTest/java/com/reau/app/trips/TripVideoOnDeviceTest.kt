package com.reau.app.trips

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A short video by the phone's own encoders: an MP4 with one H.264 track, standing as it is seen, as long as its frames say, and nothing else in it. */
class TripVideoOnDeviceTest {
    @Test
    fun aShortVideoIsWrittenByAnEncoderOfThePhone() {
        val file = File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "trip_video_test.mp4")
        // Black, with a yellow square at the top left of the standing picture.
        val mark = Paint().apply { color = Color.YELLOW }
        val draw = { canvas: Canvas, _: Int ->
            canvas.drawColor(Color.BLACK)
            canvas.drawRect(0f, 0f, MARK, MARK, mark)
        }
        try {
            // Standing in the file and on its side; with REau on, more slowly by the same encoders, and with it off.
            for ((turned, projecting) in listOf(false, true).flatMap { turned -> listOf(true, false).map { turned to it } }) {
                val cameras = TripEncoder.cameras(draw) { it.turned == turned }
                assertTrue("an encoder takes a size, turned $turned", cameras.isNotEmpty())
                assertNotNull(TripVideoMaker(cameras, { projecting }, FRAMES).make(file, {}, {}))
                seenStanding(file, turned)
                val extractor = MediaExtractor()
                try {
                    extractor.setDataSource(file.path)
                    assertEquals(1, extractor.trackCount)
                    val format = extractor.getTrackFormat(0)
                    assertEquals(MediaFormat.MIMETYPE_VIDEO_AVC, format.getString(MediaFormat.KEY_MIME))
                    // Standing in the file, or on its side with the turn that stands it.
                    val wide = format.getInteger(MediaFormat.KEY_WIDTH)
                    val high = format.getInteger(MediaFormat.KEY_HEIGHT)
                    val turn = if (format.containsKey(MediaFormat.KEY_ROTATION)) format.getInteger(MediaFormat.KEY_ROTATION) else 0
                    assertTrue("$wide by $high turned $turn", TRIP_SIZES.any { it.turned == turned && it.wide == wide && it.high == high && turn == it.hint })
                    extractor.selectTrack(0)
                    var frames = 0
                    var last = 0L
                    do {
                        last = extractor.sampleTime
                        frames++
                    } while (extractor.advance())
                    assertEquals(FRAMES, frames)
                    assertEquals((FRAMES - 1) * 1_000_000L / TripReel.FPS, last)
                } finally {
                    extractor.release()
                }
            }
        } finally {
            file.delete()
        }
    }

    /** Full HD where the phone takes it, its picture standing as the others'; a phone that does not makes a smaller one, and the test only says which. */
    @Test
    fun aShortVideoIsWrittenInFullHd() {
        val file = File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "trip_video_test_full.mp4")
        val mark = Paint().apply { color = Color.YELLOW }
        val draw = { canvas: Canvas, _: Int ->
            canvas.drawColor(Color.BLACK)
            canvas.drawRect(0f, 0f, MARK, MARK, mark)
        }
        try {
            val by = TripVideoMaker(TripEncoder.cameras(draw, fullHd = true), { false }, FRAMES).make(file, {}, {})
            assertNotNull(by)
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(file.path)
                val frame = checkNotNull(retriever.getFrameAtTime(0))
                // 1088 where the chip takes only whole blocks.
                val wide = checkNotNull(by).wide
                assertTrue("${frame.width} by ${frame.height} of $wide", (frame.width == wide || frame.width == wide + 8) && frame.height == wide * 16 / 9)
                assertEquals("this phone made it smaller", TripEncoder.FULL_WIDE, wide)
            } finally {
                retriever.release()
            }
        } finally {
            file.delete()
        }
    }

    /** As a player shows it: standing, its mark at the top left, and turned as the file says. */
    private fun seenStanding(file: File, turned: Boolean) {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(file.path)
            assertEquals(if (turned) "90" else "0", retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION))
            val frame = checkNotNull(retriever.getFrameAtTime(0))
            assertTrue("${frame.width} by ${frame.height}", frame.width < frame.height)
            val side = (frame.width * MARK / TripEncoder.WIDE / 2).toInt()
            fun yellow(x: Int, y: Int) = frame.getPixel(x, y).let { Color.red(it) > 150 && Color.green(it) > 150 && Color.blue(it) < 100 }
            assertTrue("the mark is at the top left", yellow(side, side))
            assertFalse(yellow(frame.width - side, side))
            assertFalse(yellow(side, frame.height - side))
            assertFalse(yellow(frame.width - side, frame.height - side))
        } finally {
            retriever.release()
        }
    }

    private companion object {
        const val MARK = 240f
        const val FRAMES = 45
    }
}
