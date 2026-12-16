package com.reau.app.aa

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The dash mode, byte for byte as it was before the Tripper Pod's upright picture (the owner's requirement of 12/12/2026), with the one change the owner decided on 16/12/2026: what
 * [ServiceDiscoveryResponse] announces to Android Auto (the video's size, margins and density, the touch screen, every service) for 576 combinations of the dash's settings, and the cut of the picture
 * the same settings make, are the ones of `golden/panel-mode-20261216.txt` (made by [PanelModeGolden]). Each of its 576 lines is the line that the code of `pod` 42d36718 produced with "Anunciar como moto" and
 * "Aparecer como o emulador do Google" both on (same sha256 and length); the 1728 combinations of the old file with either off are gone with the two switches, which are no longer settings: since that
 * day the announcement is a motorcycle of Google's "Desktop Head Unit" in every build, the Dev build's own and the published one's. The pod's own keys, set to anything, change nothing of it.
 */
class PanelModeGoldenTest {
    private val golden: List<String> = checkNotNull(javaClass.classLoader!!.getResourceAsStream("golden/panel-mode-20261216.txt")) { "no golden file" }
        .bufferedReader().readLines()

    private fun assertSame(now: List<String>) {
        assertEquals("the number of lines", golden.size, now.size)
        for (i in golden.indices) assertEquals("line $i", golden[i], now[i])
    }

    @Test
    fun `the dash's announcement is the same bytes as before, for every combination of its settings`() {
        assertSame(PanelModeGolden.lines())
    }

    @Test
    fun `the pod's own settings change nothing of the dash's announcement or cut`() {
        assertSame(PanelModeGolden.lines { it.copy(podDensity = 126, podResolution = 1080, tripperPod = false) })
        assertSame(PanelModeGolden.lines { it.copy(podDensity = 190, podResolution = 0) })
        // The full screen's own keys of the pod (the position of the phone, the finger's offset) change nothing of it either.
        assertSame(PanelModeGolden.lines { it.copy(podOrientation = com.reau.app.video.PodOrientation.DEG_270, podTouchOffset = PodTouchOffset.CENTER_OFFSET) })
        assertSame(PanelModeGolden.lines { it.copy(podOrientation = com.reau.app.video.PodOrientation.DEG_90, tripperPod = true) })
    }

    @Test
    fun `the golden is not empty, says 800x480 whole for some combinations, and holds the cut and the defaults`() {
        assertEquals(576 + 6 + 3 + 1, golden.size)
        assertEquals(6, golden.count { " bytes=" in it })
        assertTrue(golden.any { it.startsWith("cut m26x4 ") })
        assertTrue(golden.any { it.startsWith("defaults config=density=180 ") })
        assertFalse("a golden of the pod's size would be a golden of something else", golden.any { "720x1280" in it })
    }

    @Test
    fun `the dash's default configuration still asks for 800x480 with the centred rule, and its video path is the code of before`() {
        val config = AaConfig()
        assertEquals(AaVideo.WIDTH to AaVideo.HEIGHT, config.video.width to config.video.height)
        assertEquals(com.reau.app.video.RectPx(13, 0, 774, 480), com.reau.app.video.AaMargins(26, 0).contentRect(800, 480))
        val main = "src/main/java/com/reau/app/"
        val dash = File(main + "service/LiveSides.kt").readText()
        for (line in listOf(
            "started = compositor.start(com.reau.app.aa.AaVideo.WIDTH, com.reau.app.aa.AaVideo.HEIGHT, setup.video.frame)",
            "compositor.setSource(com.reau.app.aa.AaVideo.WIDTH, com.reau.app.aa.AaVideo.HEIGHT)",
            "val (w, h) = com.reau.app.aa.AaVideo.WIDTH to com.reau.app.aa.AaVideo.HEIGHT",
            "if (shown == null || surface == null) compositor.clearPreview() else compositor.setPreview(surface, shown.width, shown.height)",
            "if (started) PhonePreview.attach(previewTarget)",
        )) assertTrue("the dash's sides changed: $line", line in dash)
        assertFalse("the dash's sides never name the pod's picture", "PodPicture" in dash || "PodVideo" in dash || "PodPreview" in dash)
        // The decoder's reserve size is the dash's frame unless asked otherwise, and the compositor's clock and its 6 frames a second are the dash's alone.
        assertTrue("size: AaVideoSize = AaVideoSize.LANDSCAPE_800X480," in File(main + "aa/AaVideoSink.kt").readText())
        val compositor = File(main + "video/DashCompositor.kt").readText()
        assertTrue("if (!gl.hasOutput && gl.hasPreview) drawPreview()" in compositor)
        assertTrue("if (gl.hasPreview && hasImage) drawPreview()" in compositor)
        assertTrue("fun setPace(pace: Pace) {\n        onGlThread(wait = false) {\n            this.pace = CompositorRules.normalized(pace)" in compositor)
        assertEquals("nothing of the pod is in the compositor", 0, Regex("(?i)pod").findAll(compositor.replace("podcast", "")).count())
    }
}
