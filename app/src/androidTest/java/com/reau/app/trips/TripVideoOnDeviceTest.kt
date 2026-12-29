package com.reau.app.trips

import android.graphics.Color
import android.media.MediaExtractor
import android.media.MediaFormat
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** A short video by the phone's own encoders: an MP4 with one H.264 track, standing as it is seen, as long as its frames say, and nothing else in it. */
class TripVideoOnDeviceTest {
    @Test
    fun aShortVideoIsWrittenByAnEncoderOfThePhone() {
        val file = File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "trip_video_test.mp4")
        val cameras = TripEncoder.cameras { canvas, frame -> canvas.drawColor(if (frame % 2 == 0) Color.BLACK else Color.YELLOW) }
        assertTrue("an encoder takes one of the sizes", cameras.isNotEmpty())
        try {
            // While REau is on, by the encoders that the projection does not need; and then by any.
            for (projecting in listOf(true, false)) {
                assertTrue(TripVideoMaker(cameras, { projecting }, FRAMES).make(file, {}, {}))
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
                    assertTrue("$wide by $high turned $turn", TRIP_SIZES.any { it.wide == wide && it.high == high && turn == if (it.turned) 90 else 0 })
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

    private companion object {
        const val FRAMES = 45
    }
}
