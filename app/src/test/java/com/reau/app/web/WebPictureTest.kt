package com.reau.app.web

import com.reau.app.video.PodOrientation
import com.reau.app.video.PodVideoPlan
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the network server's picture is: the dash's, as it always was, and the pod's, shrunk from the usable rectangle at a limited pace. */
class WebPictureTest {
    @Test
    fun `the dash's picture is the 800x480 at 30 a second and 1500 kbps with no limit of its own, and says only its size`() {
        val panel = WebPicture.PANEL
        assertEquals(800, panel.width)
        assertEquals(480, panel.height)
        assertEquals(30, panel.fps)
        assertEquals(1_500_000, panel.bitrate)
        assertEquals("no limit but Android Auto's own pace", 0L, panel.minGapMs)
        assertEquals("web: encoder on, 800x480", panel.encoderLine())
    }

    @Test
    fun `the encoder's own constants are the dash's picture`() {
        assertEquals(WebPicture.PANEL_WIDTH, WebEncoder.WIDTH)
        assertEquals(WebPicture.PANEL_HEIGHT, WebEncoder.HEIGHT)
        assertEquals(WebPicture.PANEL_FPS, WebEncoder.FPS)
        assertEquals(WebPicture.PANEL_BITRATE, WebEncoder.BITRATE)
    }

    @Test
    fun `an upright pod rectangle is shrunk into 576x1024, whole blocks, never enlarged`() {
        val shown = WebPicture.forPod(720, 1228)
        assertEquals(576, shown.width)
        assertEquals(976, shown.height)
        assertEquals("a 1080 frame gives the same picture", shown, WebPicture.forPod(1080, 1842).copy(note = shown.note))
        // A rectangle smaller than the box is not made larger.
        assertEquals(WebPicture.forPod(400, 600).width, 400 / 16 * 16)
        assertEquals(592, WebPicture.forPod(400, 600).height)
    }

    @Test
    fun `a landscape pod rectangle is shrunk into 1024x576`() {
        val shown = WebPicture.forPod(1280, 690)
        assertEquals(1024, shown.width)
        assertEquals(544, shown.height)
        assertTrue(shown.width > shown.height)
    }

    @Test
    fun `every side is a whole number of blocks of 16, at least one, and the box's own with no rectangle`() {
        for ((w, h) in listOf(720 to 1280, 719 to 1233, 1280 to 720, 1081 to 1921, 33 to 17, 1 to 1)) {
            val shown = WebPicture.forPod(w, h)
            assertEquals("$w x $h", 0, shown.width % 16)
            assertEquals("$w x $h", 0, shown.height % 16)
            assertTrue(shown.width >= 16 && shown.height >= 16)
        }
        assertEquals(576 to 1024, WebPicture.forPod(0, 0).let { it.width to it.height })
        assertEquals(576 to 1024, WebPicture.forPod(-5, 100).let { it.width to it.height })
    }

    @Test
    fun `the shape of the picture is the rectangle's own to within a block, in the four positions the pod is held`() {
        for (orientation in PodOrientation.entries) {
            val plan = PodVideoPlan.plan(PodVideoPlan.REFERENCE_SCREEN, orientation = orientation)
            val content = plan.touchContent
            val shown = WebPicture.forPod(content.w, content.h)
            assertEquals("${orientation.degrees}: landscape for the positions on the side", orientation.landscape, shown.width > shown.height)
            val wanted = content.w.toDouble() / content.h
            val got = shown.width.toDouble() / shown.height
            assertEquals("${orientation.degrees}: ${content.w}x${content.h} -> ${shown.width}x${shown.height}", wanted, got, wanted * 0.04)
            assertTrue("fits the box", shown.width <= (if (orientation.landscape) 1024 else 576) && shown.height <= (if (orientation.landscape) 576 else 1024))
        }
    }

    @Test
    fun `the pod's pace is 15 a second with a gap of 67 ms (rounded up, so never more than 15), and its pixels a second are not more than the dash's at its fastest`() {
        val shown = WebPicture.forPod(720, 1228)
        assertEquals(15, shown.fps)
        assertEquals(67L, shown.minGapMs)
        assertTrue("never more frames a second than said", 1000.0 / shown.minGapMs <= shown.fps)
        assertEquals(2_000_000, shown.bitrate)
        val podRate = shown.width.toLong() * shown.height * shown.fps
        val panelRate = WebPicture.PANEL.width.toLong() * WebPicture.PANEL.height * WebPicture.PANEL.fps
        assertTrue("$podRate against $panelRate", podRate <= panelRate)
    }

    @Test
    fun `the pod's lines of the log say the size and the pace, and where the numbers came from`() {
        val shown = WebPicture.forPod(720, 1228)
        assertEquals(
            "web: encoder on, 576x976, at most 15 frames a second, 2000 kbps (the pod's usable 720x1228, shrunk to fit 576x1024)",
            shown.encoderLine(),
        )
        assertEquals(
            "web: the server serves 576x976, at most 15 frames a second, 2000 kbps (the pod's usable 720x1228, shrunk to fit 576x1024)",
            shown.serverLine(),
        )
    }

    @Test
    fun `the state message of the dash has no size, the pod's has it, and the page keeps 800x480 without it`() {
        assertEquals("{\"state\":\"live\",\"touch\":true}", WebProtocol.status(WebProtocol.State.LIVE, true))
        assertEquals("{\"state\":\"off\",\"touch\":false}", WebProtocol.status(WebProtocol.State.OFF, false))
        assertEquals("{\"state\":\"live\",\"touch\":true}", WebProtocol.status(WebProtocol.State.LIVE, true, null))
        assertEquals("{\"state\":\"live\",\"touch\":false,\"w\":576,\"h\":976}", WebProtocol.status(WebProtocol.State.LIVE, false, WebPicture.forPod(720, 1228)))
        val page = File("src/main/assets/web/index.html").readText()
        assertTrue("the page's own size is the dash's", "var VIDEO_W = 800;\n  var VIDEO_H = 480;" in page)
        assertTrue("and the server's words change it", "VIDEO_W = message.w;" in page && "VIDEO_H = message.h;" in page)
        assertTrue("only for a whole positive size", "message.w > 0 && message.h > 0" in page && "Number.isInteger(message.w)" in page)
        assertFalse("not from anything else", Regex("VIDEO_W = (?!800;|message\\.w;)").containsMatchIn(page))
    }
}
