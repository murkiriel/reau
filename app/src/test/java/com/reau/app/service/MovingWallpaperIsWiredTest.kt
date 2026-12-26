package com.reau.app.service

import com.reau.app.card.motion.MotionLimits
import com.reau.app.settings.REauSettings
import com.reau.app.stream.StreamGovernor
import com.reau.app.stream.ThermalCeiling
import com.reau.app.stream.VideoLoop
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** What a moving wallpaper changes of the video to the dash, and where the live sides, the screens and the gallery meet it. */
class MovingWallpaperIsWiredTest {
    private val main = File("src/main/java/com/reau/app")
    private fun source(path: String) = File(main, path).readText()
    private val live = source("service/LiveSides.kt")

    private fun String.between(start: String, end: String): String {
        assertTrue("the anchor is gone: $start", contains(start))
        return substringAfter(start).substringBefore(end)
    }

    @Test
    fun `with nothing moving the stream's settings are the very ones of before, byte for byte`() {
        for (settings in listOf(VideoLoop.Settings(), VideoLoop.Settings().withRider(REauSettings()))) {
            assertSame(settings, settings.forMovingWallpaper(null, contain = false))
            assertFalse(settings.holdBitrate)
        }
    }

    @Test
    fun `a moving wallpaper takes its pace at the rider's bitrate, with the big frames contained`() {
        val rider = VideoLoop.Settings().withRider(REauSettings())
        val moving = rider.forMovingWallpaper(MotionLimits.FPS, contain = true)
        assertEquals(12, moving.ceilingFps)
        assertTrue(moving.holdBitrate && moving.containBigFrames)
        assertEquals(rider.bitrateBps, moving.bitrateBps)
        assertTrue("contained even when the rider had it off", rider.copy(containBigFrames = false).forMovingWallpaper(null, contain = true).containBigFrames)
        val back = rider.forMovingWallpaper(null, contain = true)
        assertEquals(rider.ceilingFps, back.ceilingFps)
        assertTrue(back.containBigFrames && !back.holdBitrate)
    }

    @Test
    fun `at twelve frames a second the bitrate stays at 400 kbps, and the heat still lowers the pace`() {
        assertTrue("without holding it the pace would raise it", StreamGovernor(12, bitrateCeilingBps = 400_000).activeBitrateBps > 400_000)
        assertEquals(400_000, StreamGovernor(12, bitrateCeilingBps = 400_000, holdBitrate = true).activeBitrateBps)
        assertEquals(400_000, StreamGovernor(6, bitrateCeilingBps = 400_000).activeBitrateBps)
        assertEquals(12, StreamGovernor(12, holdBitrate = true).fps)
        assertTrue(ThermalCeiling.capFor(2, 12) < 12)
        val loop = source("stream/VideoLoop.kt")
        assertTrue("holdBitrate = settings.holdBitrate," in loop)
    }

    @Test
    fun `only the wallpaper mode follows a movement, and a stream already running starts again with it`() {
        val follow = live.between("private fun followMotion() {", "private fun markedMotionFps()")
        assertTrue(follow, follow.trimStart().startsWith("if (!wallpaper) return"))
        assertTrue(follow, "if (fps == motionFps && contain == motionContained) return" in follow)
        assertTrue(follow, "riderVideo.forMovingWallpaper(fps, contain)" in follow && "loops.replace { live.newLoop(it) }" in follow)
        assertTrue("a new pace of the rider's keeps the movement's", "videoSettings = riderVideo.forMovingWallpaper(motionFps, motionContained)" in live)
        val marked = live.between("private fun markedMotionFps(): Int? {", "\n    }\n")
        assertTrue(marked, "cardImage != REauSettings.OWN_CARD) return null" in marked && "gallery.playlist()" in marked && "MotionStreamPace::of" in marked)
    }

    @Test
    fun `the movement stops before another picture is drawn and starts after it, for the rider's own only`() {
        for ((start, draw) in listOf(
            "override fun redrawCard(): Boolean {" to "drawCardTries(", "private fun changeSlide(id: String, ids: List<String>): Boolean {" to "drawCardTries(",
            "private fun changeRoad(): Boolean {" to "drawCardTries(", "private fun showCard(card: () -> Bitmap) {" to "drawCardTries(",
        )) {
            val body = live.between(start, "\n    }\n")
            assertTrue(start, body.indexOf("movie.stop()") in 0 until body.indexOf(draw))
        }
        val follow = live.between("private fun followMovie(id: String?, tryIndex: Int) {", "\n    }\n")
        assertTrue(follow, "tryIndex != 0" in follow && "REauSettings.OWN_CARD" in follow && "movie.play(id)" in follow && "slideshow.restart()" in follow)
        assertTrue("showing = { loops.loop != null }" in live)
        assertTrue("draw = { picture, turn -> compositor.inputSurface.takeIf { started }?.let { drawCard(it, picture, turn) } }" in live)
        assertTrue("\"wallpaper movie\" to { movie.stop() }," in live)
        assertFalse("no keyframe for a picture of the movement", "requestKeyframe" in source("service/WallpaperMovie.kt"))
    }

    @Test
    fun `the picker takes pictures and videos, the file picker the rest, and the screen shows the conversion`() {
        val pickers = source("ui/WallpaperPickers.kt")
        assertTrue("PickVisualMedia.ImageAndVideo" in pickers)
        assertTrue("ActivityResultContracts.OpenDocument()" in pickers && "pickDocument.launch(WallpaperPick.FILE_TYPES)" in pickers)
        val activity = source("MainActivity.kt")
        assertTrue("WallpaperPickers(this) { wallpaperIntake.pick(it) }" in activity)
        for (wire in listOf("cardPickers::photo", "cardPickers::file", "wallpaperIntake::confirmCut", "wallpaperIntake::discardCut")) assertTrue(wire, wire in activity)
        for (type in listOf("\"image/*\"", "\"video/*\"", "\"application/x-matroska\"", "\"video/x-msvideo\"", "\"application/octet-stream\"")) {
            assertTrue(type, type in source("card/WallpaperPick.kt"))
        }
        val screen = source("ui/WallpaperScreen.kt")
        assertTrue("WallpaperConversion.percent" in screen && "WallpaperConversion.cancel()" in screen && "settingsActions.onPickCardFile" in screen)
        assertTrue("ValueAnimator.areAnimatorsEnabled()" in screen && "repeatOnLifecycle(Lifecycle.State.STARTED)" in screen)
        assertTrue("if (moving) VideoBadge(" in source("ui/WallpaperGalleryRow.kt"))
        assertTrue("decoder = MotionReaders" in source("card/WallpaperImaging.kt"))
    }

    @Test
    fun `a video chosen opens its cut, with the editor's pieces, and a moving picture is not adjusted afterwards`() {
        val screen = source("ui/WallpaperScreen.kt")
        assertTrue("if (cutting != null) return WallpaperCutScreen(cutting, actions)" in screen)
        assertTrue(".takeIf { looked != null && !moving }" in screen)
        val cut = source("ui/WallpaperCutScreen.kt")
        for (piece in listOf("PhotoWindow(", "FitRow(", "ZoomRow(", "WallpaperTransform.turned(", "RangeSlider(", "movedTo(", "BackHandler(onBack = actions.onCutDiscard)")) {
            assertTrue(piece, piece in cut)
        }
        assertTrue("it opens covering the frame", "fitted(params, WallpaperFit.COVER" in cut)
        assertTrue("actions.onCutConfirm(choice.trim.cut(), it)" in cut)
    }

    @Test
    fun `with a movement marked the compositor's input is the video's size, one to one, and with none the dash's frame as always`() {
        val input = live.between("private fun followCardInput() {", "private fun markedMotionFps()")
        assertTrue(input, "if (motionFps != null) setup.video.frame else com.reau.app.dash.DashConfig.FULL_FRAME" in input)
        assertTrue(input, "compositor.setSource(input.width, input.height)" in input)
        assertTrue(input, "if (motionFps != null && area == com.reau.app.dash.DashConfig.VIDEO_FRAME) WHOLE_VIDEO else WHOLE_FRAME" in input)
        assertTrue("the start is as it was", "compositor.start(DashGlass.FRAME_W, DashGlass.FRAME_H, setup.video.frame) && compositor.setMapping(WHOLE_FRAME)" in live)
        assertTrue("black past a still picture on the larger input", "if (!moving && canvas.width > DashGlass.FRAME_W) canvas.drawColor(android.graphics.Color.BLACK)" in live)
        assertTrue("if (setup.card != null && started && motionFps != null) fitCardInput(used)" in live)
    }

    @Test
    fun `in the dash's own area the video's picture is cut, not stretched`() {
        // The top left 526x300 of the 528x304 input on the 526x300 area: source and destination are one and the same size.
        assertTrue("RectPx(0, 0, DashGlass.FRAME_W, DashGlass.FRAME_H).let { FrameFit.Mapping(it, it) }" in live)
    }
}
