package com.reau.app.web

import android.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.reau.app.dash.video.EglPainter
import java.util.concurrent.CopyOnWriteArrayList
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The web viewers' encoder with the pod's picture ([WebPicture.forPod]): a real MediaCodec of the upright and of the landscape size comes up, is fed on its input surface at the pod's pace and gives a key frame a viewer
 * can start from. The dash's own is in [WebEncoderTest].
 */
@RunWith(AndroidJUnit4::class)
class WebEncoderPodPictureTest {
    private val keyFrames = CopyOnWriteArrayList<Int>()
    private var encoder: WebEncoder? = null
    private var painter: EglPainter? = null

    @After
    fun tearDown() {
        painter?.release()
        encoder?.release()
    }

    private fun feedsAKeyFrame(picture: WebPicture) {
        val enc = WebEncoder({ bytes, key, config -> if (key && !config) keyFrames += bytes.size }, picture).also { encoder = it }
        assertTrue("prepare failed for ${picture.width}x${picture.height}: ${enc.lastError}", enc.prepare())
        painter = EglPainter(checkNotNull(enc.inputSurface))
        val colors = listOf(Color.RED, Color.GREEN, Color.BLUE, Color.WHITE)
        repeat(FRAMES) { i ->
            checkNotNull(painter).paint(colors[i % colors.size], i * picture.minGapMs)
            Thread.sleep(picture.minGapMs)
        }
        val deadline = System.currentTimeMillis() + AWAIT_MS
        while (keyFrames.isEmpty() && System.currentTimeMillis() < deadline) Thread.sleep(20)
        assertTrue("no key frame for ${picture.width}x${picture.height}", keyFrames.isNotEmpty())
    }

    @Test
    fun theUprightPicturesEncoderGivesAKeyFrame() = feedsAKeyFrame(WebPicture.forPod(720, 1228))

    @Test
    fun theLandscapePicturesEncoderGivesAKeyFrame() = feedsAKeyFrame(WebPicture.forPod(1280, 690))

    private companion object {
        const val FRAMES = 20
        const val AWAIT_MS = 3_000L
    }
}
