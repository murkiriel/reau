package com.reau.app.service

import com.reau.app.dash.video.KeyframeCap
import com.reau.app.settings.REauSettings
import com.reau.app.settings.VideoPace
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
            assertSame(settings, settings.forMovingWallpaper(false))
            assertFalse(settings.movingWallpaper)
        }
    }

    @Test
    fun `a moving wallpaper is 6 fps at 512 kbps in either pace, whatever the movement's own`() {
        for (pace in VideoPace.entries) {
            val rider = VideoLoop.Settings().withRider(REauSettings(videoPace = pace)).withoutAndroidAuto()
            val moving = rider.forMovingWallpaper(true)
            assertEquals("$pace", listOf(6, 512_000, 512_000), listOf(moving.ceilingFps, moving.bitrateBps, moving.profileBBps))
            assertTrue(moving.movingWallpaper)
            val g = VideoLoop.governorFor(moving, 0)
            assertEquals(listOf(6, 6, 512_000, 1), listOf(g.fps, g.encoderFps, g.activeBitrateBps, g.encoderKeyframeSec))
            assertEquals("one profile 6 fps / 512 kbps", g.profilesText)
        }
    }

    @Test
    fun `the wallpaper is 6 fps in either pace, still or moving, and no screen of Android Auto slows it`() {
        for (pace in VideoPace.entries) {
            val still = VideoLoop.Settings().withRider(REauSettings(videoPace = pace)).withoutAndroidAuto()
            for (settings in listOf(still, still.forMovingWallpaper(true), still.forMovingWallpaper(true).forMovingWallpaper(false))) {
                val g = VideoLoop.governorFor(settings, 0).also { it.start(0) }
                for (i in 1..40) {
                    // The screen's word comes and goes: the pace is the same with it and without it.
                    g.onPoll(poll(i * 250L).copy(lightScreen = i > 20))
                    assertEquals("$pace movingWallpaper=${settings.movingWallpaper}", 6, g.fps)
                }
            }
        }
        assertTrue("lightScreen = { !wallpaper && com.reau.app.stream.LightScreen.wanted(" in live)
    }

    @Test
    fun `the moving wallpaper's keyframe cap is the app's 16 kB and it has no profile B, far from a maneuver or fast`() {
        val moving = VideoLoop.Settings().withRider(REauSettings()).forMovingWallpaper(true)
        assertEquals(16_000, KeyframeCap.CAP_BYTES)
        val loop = source("stream/VideoLoop.kt")
        for (wired in listOf("KeyframeCap(settings.keyframeCap)", "TransitionGuard()", "FullPictureTally()")) assertTrue(wired, wired in loop)
        val g = VideoLoop.governorFor(moving, 0).also { it.start(0) }
        val said = (1..120).flatMap { i -> g.onPoll(poll(i * 250L, navSample = StreamGovernor.NavSample(true, true, 1_450, 120.0))) }
        assertEquals(6, g.fps)
        assertTrue(said.none { it is StreamGovernor.Action.SetBitrate || (it is StreamGovernor.Action.Log && "nav profile" in it.line) })
    }

    @Test
    fun `heat takes the moving wallpaper down as any stream of 6, at its start and never above 6`() {
        val moving = VideoLoop.Settings().withRider(REauSettings()).forMovingWallpaper(true)
        for (status in 0..6) assertEquals("thermal $status", ThermalCeiling.capFor(status, 6), VideoLoop.governorFor(moving, status).fps)
    }

    private fun poll(nowMs: Long, navSample: StreamGovernor.NavSample? = null) = StreamGovernor.Poll(
        nowMs, com.reau.app.video.DashCompositor.Stats(3, 1, 0, 0L), framesOut = 1, bytesOut = 10_000, lateFrames = 0, encodeNs = 0, dashAcks = 0,
        firstFrameConfirmed = true, navSample = navSample,
    )

    @Test
    fun `only the wallpaper mode follows a movement, and a stream already running starts again with it`() {
        val follow = live.between("private fun followMotion() {", "private fun motionIsMarked()")
        assertTrue(follow, follow.trimStart().startsWith("if (!wallpaper) return"))
        assertTrue(follow, "if (moving == motionMarked) return" in follow)
        assertTrue(follow, "riderVideo.forMovingWallpaper(moving)" in follow && "loops.replace { live.newLoop(it) }" in follow)
        assertTrue("a new pace of the rider's keeps the movement's", "videoSettings = riderVideo.forMovingWallpaper(motionMarked)" in live)
        val marked = live.between("private fun motionIsMarked(): Boolean {", "\n    }\n")
        assertTrue(marked, "cardImage != REauSettings.OWN_CARD) return false" in marked && "gallery.playlist().any" in marked && "motionPace() != null" in marked)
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
        val input = live.between("private fun followCardInput() {", "private fun motionIsMarked()")
        assertTrue(input, "if (motionMarked) setup.video.frame else com.reau.app.dash.DashConfig.FULL_FRAME" in input)
        assertTrue(input, "compositor.setSource(input.width, input.height)" in input)
        assertTrue(input, "if (motionMarked && area == com.reau.app.dash.DashConfig.VIDEO_FRAME) WHOLE_VIDEO else WHOLE_FRAME" in input)
        assertTrue("the start is as it was", "compositor.start(DashGlass.FRAME_W, DashGlass.FRAME_H, setup.video.frame) && compositor.setMapping(WHOLE_FRAME)" in live)
        assertTrue("black past a still picture on the larger input", "if (!moving && canvas.width > DashGlass.FRAME_W) canvas.drawColor(android.graphics.Color.BLACK)" in live)
        assertTrue("if (setup.card != null && started && motionMarked) fitCardInput(used)" in live)
    }

    @Test
    fun `in the dash's own area the video's picture is cut, not stretched`() {
        // The top left 526x300 of the 528x304 input on the 526x300 area: source and destination are one and the same size.
        assertTrue("RectPx(0, 0, DashGlass.FRAME_W, DashGlass.FRAME_H).let { FrameFit.Mapping(it, it) }" in live)
    }
}
