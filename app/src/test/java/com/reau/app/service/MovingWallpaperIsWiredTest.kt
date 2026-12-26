package com.reau.app.service

import com.reau.app.card.motion.MotionLimits
import com.reau.app.dash.DashConfig
import com.reau.app.dash.SendPacer
import com.reau.app.dash.video.BigFrames
import com.reau.app.settings.REauSettings
import com.reau.app.stream.RaisedLimits
import com.reau.app.stream.StreamGovernor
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
            assertEquals(16_000, settings.keyframeCapBytes)
        }
    }

    @Test
    fun `a moving wallpaper takes 12 fps, 1024 kbps and a 32 kB keyframe cap, with the big frames contained`() {
        assertEquals(1_024_000, RaisedLimits.STREAM_BPS)
        assertEquals(32_000, RaisedLimits.KEYFRAME_CAP_BYTES)
        assertTrue(RaisedLimits.STREAM_BPS <= DashConfig.MAX_STREAM_BITRATE_BPS)
        val rider = VideoLoop.Settings().withRider(REauSettings())
        val moving = rider.forMovingWallpaper(MotionLimits.FPS, contain = true)
        assertEquals(listOf(12, 1_024_000, 1_024_000, 32_000), listOf(moving.ceilingFps, moving.bitrateBps, moving.profileBBps, moving.keyframeCapBytes))
        assertTrue(moving.containBigFrames)
        val governor = StreamGovernor(moving.ceilingFps, bitrateCeilingBps = moving.bitrateBps, keyframeSec = 1, profileBBitrateBps = moving.profileBBps)
        assertEquals(1_024_000, governor.activeBitrateBps)
        assertEquals(12, governor.fps)
        val running = VideoLoop.governorFor(moving, 0)
        running.start(0)
        running.onPoll(
            StreamGovernor.Poll(
                250, com.reau.app.video.DashCompositor.Stats(0, 0, 0, 0L), framesOut = 3, bytesOut = 30_000, lateFrames = 0, encodeNs = 0, dashAcks = 0,
                firstFrameConfirmed = true, thermalStatus = 2,
            ),
        )
        assertEquals("the heat still lowers the pace", 8, running.fps)
        assertTrue("contained even when the rider had it off", rider.copy(containBigFrames = false).forMovingWallpaper(null, contain = true).containBigFrames)
        val back = rider.forMovingWallpaper(null, contain = true)
        assertEquals(listOf(rider.ceilingFps, rider.bitrateBps, rider.keyframeCapBytes), listOf(back.ceilingFps, back.bitrateBps, back.keyframeCapBytes))
        assertTrue(back.containBigFrames)
    }

    @Test
    fun `with the movement gone nothing of it stays but the containment`() {
        val rider = VideoLoop.Settings().withRider(REauSettings())
        assertEquals(rider.copy(containBigFrames = true), rider.forMovingWallpaper(null, contain = true))
    }

    @Test
    fun `the loop gives the cap to the regulator, the transitions and the count, and says what was asked and what is in use`() {
        val loop = source("stream/VideoLoop.kt")
        for (wired in listOf(
            "KeyframeCap(settings.keyframeCap, settings.keyframeCapBytes)", "TransitionGuard(capBytes = settings.keyframeCapBytes)", "FullPictureTally(settings.keyframeCapBytes)",
            "limitsLine(g)?.let(log)", "streamFps = { g.fps },",
        )) assertTrue(wired, wired in loop)
        val line = loop.between("private fun limitsLine(", "/** With \"Conter quadros grandes\"")
        assertTrue(line, "asked ${'$'}{settings.ceilingFps} fps" in line && "in use ${'$'}{g.fps} fps" in line && "keyframeCap.capBytes" in line)
    }

    @Test
    fun `a big frame is out in 85 per cent of the time between two frames, and at 6 and 4 fps exactly as before`() {
        for (fps in listOf(0, 2, 4, 6)) assertEquals("$fps fps", BigFrames.MAX_SEND_NS, BigFrames.maxSendNs(fps))
        assertEquals(70_833_333L, BigFrames.maxSendNs(12))
        for (bytes in listOf(20_000, 31_000, 32_000, 55_000, 90_000)) {
            for (fps in listOf(4, 6)) assertEquals("$bytes B at $fps fps", BigFrames.extraGapNs(bytes), BigFrames.extraGapNs(bytes, BigFrames.maxSendNs(fps)))
            val gaps = BigFrames.packetsOf(bytes) - 1
            val whole = gaps * (SendPacer.GAP_NS + BigFrames.extraGapNs(bytes, BigFrames.maxSendNs(12)))
            assertTrue("$bytes B: $whole ns", whole <= maxOf(BigFrames.maxSendNs(12), gaps * SendPacer.GAP_NS))
        }
        assertTrue("32 kB would take 92 ms with the whole extra gap", BigFrames.extraGapNs(32_000, BigFrames.maxSendNs(12)) < BigFrames.extraGapNs(32_000))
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
        assertTrue("WallpaperWords.badge(kind)?.let { MovingBadge(" in source("ui/WallpaperGalleryRow.kt"))
        assertTrue("decoder = MotionReaders" in source("card/WallpaperImaging.kt"))
    }

    @Test
    fun `a video chosen opens its cut, with the editor's pieces, and a moving picture is cut again from its original`() {
        val screen = source("ui/WallpaperScreen.kt")
        assertTrue("if (cutting != null) return WallpaperCutScreen(cutting, actions)" in screen)
        assertTrue("if (moving) settingsActions.onAdjustVideo(looked!!) else settingsActions.onAdjustCard()" in screen)
        assertTrue("onAdjustVideo = wallpaperIntake::recut" in source("MainActivity.kt"))
        val cut = source("ui/WallpaperCutScreen.kt")
        for (piece in listOf("PhotoWindow(", "FitRow(", "ZoomRow(", "WallpaperTransform.turned(", "RangeSlider(", "movedTo(", "BackHandler(onBack = discard)", "actions.onCutDiscard()")) {
            assertTrue(piece, piece in cut)
        }
        assertTrue("it opens covering the frame", "fitted(params, WallpaperFit.COVER" in cut)
        assertTrue("actions.onCutConfirm(choice.trim.cut(), it)" in cut)
    }

    @Test
    fun `the piece is watched with the conversion's reader, and stops by itself`() {
        val cut = source("ui/WallpaperCutScreen.kt")
        for (piece in listOf(
            "testTag(\"wallpaper_cut_play\")", "size(48.dp)", "R.string.wallpaper_cut_pause else R.string.wallpaper_cut_play",
            "if (converting && playback.playing) SideEffect { playback.stop() }", "Lifecycle.Event.ON_STOP", "repeatOnLifecycle(Lifecycle.State.STARTED)",
            "!job.isActive || !playback.playing", "PhotoWindow(", "val shown = playing ?: choice.picture",
        )) {
            assertTrue(piece, piece in cut)
        }
        // The piece touched, "Usar" and going back stop it first.
        assertTrue(cut.between("val onTrim: (WallpaperTrim) -> Unit = {\n        stopWatching()", "TrimControls(").isNotEmpty())
        assertTrue("stopWatching()\n                    actions.onCutConfirm(choice.trim.cut(), it)" in cut)
        assertTrue("playback.stop()\n        actions.onCutDiscard()" in cut)
        assertFalse("the system's animations do not stop what was asked for", "areAnimatorsEnabled" in cut)
        val reader = source("card/motion/MotionReaders.kt")
        assertTrue("@Synchronized\n    internal fun play(" in reader && "@Synchronized\n    override fun decode(" in reader)
        assertTrue("MotionReaders.play(store.stagedFile" in source("card/WallpaperImaging.kt"))
        assertTrue("if (run.live == null && !best.file.renameTo(run.part))" in source("card/motion/VideoFrames.kt"))
        val pickers = source("ui/WallpaperPickers.kt")
        assertTrue("takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)" in pickers)
        assertTrue("both pickers", pickers.split("if (uri != null) take(uri)").size == 3)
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
