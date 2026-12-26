package com.reau.app.aa

import com.reau.app.aa.proto.Control
import com.reau.app.video.AaAnchor
import com.reau.app.video.AaMargins
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The picture asked of Android Auto: the dash's 800x480 exactly as it always was, and, only when the configuration says so (the Tripper Pod mode), an upright 720x1280 or 1080x1920
 * with its margins and its touch screen of the same size.
 */
class ServiceDiscoveryPodVideoTest {
    private fun videoOf(config: AaConfig): Control.Service.MediaSinkService.VideoConfiguration {
        val message = ServiceDiscoveryResponse(config).parse(Control.ServiceDiscoveryResponse.newBuilder()).build()
        return message.servicesList.single { it.id == Channel.ID_VID }.mediaSinkService.videoConfigsList.single()
    }

    private fun touchOf(config: AaConfig): Control.Service.InputSourceService {
        val message = ServiceDiscoveryResponse(config).parse(Control.ServiceDiscoveryResponse.newBuilder()).build()
        return message.servicesList.single { it.id == Channel.ID_INP }.inputSourceService
    }

    @Test
    fun `the dash's configuration asks for 800x480 whatever the pod's anchor says`() {
        for (config in listOf(AaConfig(), AaConfig(density = 220, margins = AaMargins(26, 4)), AaConfig(anchor = AaAnchor.CENTER, touch = true))) {
            assertEquals(Control.Service.MediaSinkService.VideoConfiguration.VideoCodecResolutionType._800x480, videoOf(config).codecResolution)
        }
        assertEquals(AaVideoSize.LANDSCAPE_800X480, AaConfig().video)
        val touch = touchOf(AaConfig(touch = true)).touchscreen
        assertEquals(800 to 480, touch.width to touch.height)
    }

    @Test
    fun `the dash's response is the same bytes with the pod's fields at their defaults or not`() {
        val dash = AaConfig(density = 200, margins = AaMargins(26, 4), navigation = true, touch = true)
        val bytes = ServiceDiscoveryResponse(dash).parse(Control.ServiceDiscoveryResponse.newBuilder()).build().toByteArray()
        val same = ServiceDiscoveryResponse(dash.copy(anchor = AaAnchor.CENTER)).parse(Control.ServiceDiscoveryResponse.newBuilder()).build().toByteArray()
        assertTrue("the anchor is not announced: it is for the phone's own cut and touch", bytes.contentEquals(same))
    }

    @Test
    fun `720x1280 upright asks for the upright size with its margins and its density`() {
        val video = videoOf(AaConfig(video = AaVideoSize.PORTRAIT_720X1280, margins = AaMargins(124, 0), density = 190))
        assertEquals(Control.Service.MediaSinkService.VideoConfiguration.VideoCodecResolutionType._720x1280, video.codecResolution)
        assertEquals(Control.Service.MediaSinkService.VideoConfiguration.VideoFrameRateType._30, video.frameRate)
        assertEquals(124, video.marginWidth)
        assertEquals(0, video.marginHeight)
        assertEquals(190, video.density)
        assertEquals(com.reau.app.aa.proto.Media.MediaCodecType.MEDIA_CODEC_VIDEO_H264_BP, video.videoCodecType)
    }

    @Test
    fun `1080x1920 upright asks for its own size`() {
        val video = videoOf(AaConfig(video = AaVideoSize.PORTRAIT_1080X1920, margins = AaMargins(186, 0), density = 150))
        assertEquals(Control.Service.MediaSinkService.VideoConfiguration.VideoCodecResolutionType._1080x1920, video.codecResolution)
        assertEquals(186, video.marginWidth)
        assertEquals(150, video.density)
    }

    @Test
    fun `an announced touch screen has the size of the frame asked for, and none is announced without touch`() {
        val upright = touchOf(AaConfig(video = AaVideoSize.PORTRAIT_720X1280, touch = true)).touchscreen
        assertEquals(720 to 1280, upright.width to upright.height)
        val large = touchOf(AaConfig(video = AaVideoSize.PORTRAIT_1080X1920, touch = true)).touchscreen
        assertEquals(1080 to 1920, large.width to large.height)
        val side = touchOf(AaConfig(video = AaVideoSize.LANDSCAPE_1280X720, touch = true)).touchscreen
        assertEquals(1280 to 720, side.width to side.height)
        assertFalse(touchOf(AaConfig(video = AaVideoSize.PORTRAIT_720X1280, touch = false)).hasTouchscreen())
    }

    @Test
    fun `each size has its protocol name, and its label is the way a log writes it`() {
        assertEquals(
            Control.Service.MediaSinkService.VideoConfiguration.VideoCodecResolutionType._800x480,
            codecResolutionOf(AaVideoSize.LANDSCAPE_800X480),
        )
        assertEquals(
            Control.Service.MediaSinkService.VideoConfiguration.VideoCodecResolutionType._720x1280,
            codecResolutionOf(AaVideoSize.PORTRAIT_720X1280),
        )
        assertEquals(
            Control.Service.MediaSinkService.VideoConfiguration.VideoCodecResolutionType._1080x1920,
            codecResolutionOf(AaVideoSize.PORTRAIT_1080X1920),
        )
        assertEquals(
            Control.Service.MediaSinkService.VideoConfiguration.VideoCodecResolutionType._1280x720,
            codecResolutionOf(AaVideoSize.LANDSCAPE_1280X720),
        )
        assertEquals(
            Control.Service.MediaSinkService.VideoConfiguration.VideoCodecResolutionType._1920x1080,
            codecResolutionOf(AaVideoSize.LANDSCAPE_1920X1080),
        )
        assertEquals(listOf("800x480", "720x1280", "1080x1920", "1280x720", "1920x1080"), AaVideoSize.values().map { it.label })
        assertEquals(800 to 480, AaVideo.WIDTH to AaVideo.HEIGHT)
        assertEquals(AaVideo.WIDTH to AaVideo.HEIGHT, AaVideoSize.LANDSCAPE_800X480.width to AaVideoSize.LANDSCAPE_800X480.height)
    }

    @Test
    fun `the decoder's reserve size is the one announced, not always the dash's`() {
        val receiver = java.io.File("src/main/java/com/reau/app/aa/AaReceiver.kt").readText()
        assertTrue("AaVideoSink(stats, AaHighRes.wire(told).video, compositorBusyMs = downstreamBusyMs)" in receiver)
        val sink = java.io.File("src/main/java/com/reau/app/aa/AaVideoSink.kt").readText()
        assertTrue("fallbackWidth = size.width\n        fallbackHeight = size.height" in sink)
        assertTrue("size: AaVideoSize = AaVideoSize.LANDSCAPE_800X480," in sink)
        assertTrue("decoder.dimensionsListener = listener?.let { l -> VideoDimensionsListener { w, h -> l(w, h) } }" in sink)
        assertTrue("        sink.setSizeListener(sizeListener(transport, told.highRes))\n" in receiver)
        assertTrue("val choice = highRes?.takeIf { asked } ?: return onVideoSize" in receiver)
    }

    @Test
    fun `the upright sizes are the portrait ones`() {
        assertEquals(listOf(false, true, true, false, false), AaVideoSize.values().map { it.portrait })
    }

    @Test
    fun `the anchor of a configuration is the centre unless said otherwise, as measured on the phone`() {
        assertEquals(AaAnchor.CENTER, AaConfig().anchor)
        assertEquals(AaAnchor.TOP_LEFT, AaConfig(anchor = AaAnchor.TOP_LEFT).anchor)
    }
}
