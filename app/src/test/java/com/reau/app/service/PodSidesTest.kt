package com.reau.app.service

import com.reau.app.aa.AaVehicle
import com.reau.app.aa.AaVideoSize
import com.reau.app.settings.REauSettings
import com.reau.app.video.AaAnchor
import com.reau.app.video.AaMargins
import com.reau.app.video.PodScreenSpec
import com.reau.app.video.PodVideoPlan
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What can be proven of the pod mode's sides without a phone: what Android Auto is told, and what the class is built from (read from its source). */
class PodSidesTest {
    private val source = File("src/main/java/com/reau/app/service/PodSides.kt").readText()

    private fun has(text: String) = assertTrue("not in PodSides: $text", text in source)

    @Test
    fun `the navigation channel is announced whatever the setting says, and so is a touch screen, but no sound and no music`() {
        val config = PodSides.aaConfigOf(REauSettings(maneuverData = false, phoneTouch = true, webAudio = com.reau.app.settings.WebAudioMode.BOTH, dashMusic = true))
        assertTrue(config.navigation)
        assertTrue("the full screen's fingers need the touch screen announced, whatever the dash's switch says", config.touch)
        assertTrue(PodSides.aaConfigOf(REauSettings(phoneTouch = false)).touch)
        assertFalse(config.audio)
        assertFalse(config.media)
    }

    @Test
    fun `the sessions the video fallback asks for keep the identity the run began with, whatever the switch says by then`() {
        val plan = PodVideoPlan.plan(PodVideoPlan.REFERENCE_SCREEN)
        val liveOn = REauSettings(googleHeadUnit = true, podDensity = 150)
        val liveOff = REauSettings(googleHeadUnit = false, podDensity = 150)
        assertFalse("began as REau, the switch turned on meanwhile", PodSides.reconfiguredOf(liveOn, plan, googleHeadUnit = false, vehicle = AaVehicle.MOTORCYCLE).googleHeadUnit)
        assertTrue("began as the Google head unit, the switch turned off meanwhile", PodSides.reconfiguredOf(liveOff, plan, googleHeadUnit = true, vehicle = AaVehicle.MOTORCYCLE).googleHeadUnit)
        // Only the identity and the kind of vehicle are frozen: the rest is the live settings' own, as before.
        assertEquals(PodSides.aaConfigOf(liveOn, plan).copy(googleHeadUnit = false), PodSides.reconfiguredOf(liveOn, plan, googleHeadUnit = false, vehicle = AaVehicle.MOTORCYCLE))
        // The class keeps the identity of its start and the fallback uses it, not the live settings'.
        has("private val identityAtStart: Boolean = settings.googleHeadUnit")
        // and so is the kind of vehicle
        val asCar = liveOn.copy(aaVehicle = AaVehicle.CAR)
        assertEquals(AaVehicle.MOTORCYCLE, PodSides.reconfiguredOf(asCar, plan, googleHeadUnit = false, vehicle = AaVehicle.MOTORCYCLE).vehicle)
        assertEquals(AaVehicle.CAR, PodSides.reconfiguredOf(liveOn, plan, googleHeadUnit = false, vehicle = AaVehicle.CAR).vehicle)
        assertEquals("the Pod is told the choice when the run begins", AaVehicle.CAR, PodSides.aaConfigOf(asCar, plan).vehicle)
        has("private val vehicleAtStart: AaVehicle = settings.aaVehicle")
        assertTrue(source.substringAfter("private fun failed(").substringBefore("private fun webPicture").contains("reconfiguredOf(tuned, plan, identityAtStart, vehicleAtStart)"))
        assertFalse("the fallback does not read the live identity", source.substringAfter("private fun failed(").substringBefore("private fun webPicture").contains("aaConfigOf(tuned, plan)"))
    }

    @Test
    fun `the calls stay as the rider chose, and the rest of the configuration is the rider's own`() {
        val rider = REauSettings(dashCaller = true, density = 200)
        assertTrue(PodSides.aaConfigOf(rider).phone)
        assertFalse(PodSides.aaConfigOf(REauSettings(dashCaller = false)).phone)
        assertEquals(REauSettings(aaNewProtocol = true).aaConfig.protocolMinor, PodSides.aaConfigOf(REauSettings(aaNewProtocol = true)).protocolMinor)
    }

    @Test
    fun `Android Auto is asked for the frame, the margins, the anchor and the density of the plan`() {
        val plan = PodVideoPlan.plan(PodScreenSpec(1080, 2400, 393f, 393f, 420, 80, 0), resolution = 720)
        val config = PodSides.aaConfigOf(REauSettings(), plan)
        assertEquals(AaVideoSize.PORTRAIT_720X1280, config.video)
        assertEquals(AaMargins(124, 0), config.margins)
        assertEquals(AaAnchor.CENTER, config.anchor)
        assertEquals(130, config.density)
        assertTrue("the touch screen has the frame's size", config.touch)
    }

    @Test
    fun `the anchor of the plan goes to the configuration`() {
        val phone = PodScreenSpec(1080, 2400, 393f, 393f, 420, 80, 0)
        assertEquals(AaAnchor.CENTER, PodSides.aaConfigOf(REauSettings(), PodVideoPlan.plan(phone, anchor = AaAnchor.CENTER)).anchor)
        assertEquals(AaAnchor.TOP_LEFT, PodSides.aaConfigOf(REauSettings(), PodVideoPlan.plan(phone, anchor = AaAnchor.TOP_LEFT)).anchor)
    }

    @Test
    fun `the dash's density and margins are the dash's alone`() {
        val rider = REauSettings(density = 220, marginW = 40, marginH = 30, podResolution = 720)
        val config = PodSides.aaConfigOf(rider)
        assertEquals(AaVideoSize.PORTRAIT_720X1280, config.video)
        assertEquals(130, config.density)
        assertEquals("the margins are the plan's for the area, not the rider's 40x30", AaMargins(124, 0), config.margins)
    }

    @Test
    fun `the pod's own density and the internal larger size are read from the settings`() {
        assertEquals(140, PodSides.aaConfigOf(REauSettings(podDensity = 140)).density)
        assertEquals(190, PodSides.aaConfigOf(REauSettings(podDensity = 0, podResolution = 1080)).density)
        assertEquals(AaVideoSize.PORTRAIT_1080X1920, PodSides.aaConfigOf(REauSettings(podResolution = 1080)).video)
        assertEquals(AaVideoSize.PORTRAIT_720X1280, PodSides.aaConfigOf(REauSettings(podResolution = 720)).video)
    }

    @Test
    fun `the size option of the phone on its side reaches what Android Auto is told, and the upright 720 picture ignores it`() {
        val side = REauSettings(podOrientation = com.reau.app.video.PodOrientation.DEG_90, podResolution = 720)
        assertEquals(240, PodSides.aaConfigOf(side).density)
        assertEquals(280, PodSides.aaConfigOf(side.copy(podLandscapeSize = com.reau.app.video.PodLandscapeSize.LARGE)).density)
        assertEquals(320, PodSides.aaConfigOf(side.copy(podLandscapeSize = com.reau.app.video.PodLandscapeSize.LARGER)).density)
        assertEquals("the rider's own density wins", 150, PodSides.aaConfigOf(side.copy(podLandscapeSize = com.reau.app.video.PodLandscapeSize.LARGER, podDensity = 150)).density)
        val upright = REauSettings(podResolution = 720, podLandscapeSize = com.reau.app.video.PodLandscapeSize.LARGER)
        assertEquals("upright ignores it", 130, PodSides.aaConfigOf(upright).density)
        assertEquals("the dash's density is untouched", REauSettings().density, upright.aaConfig.density)
    }

    @Test
    fun `upright with the 1080 picture Large and Larger reach what Android Auto is told, 220 and 228 on a 904 px usable width`() {
        // The owner's phone as measured: a 1080x2400 screen under a bar of 106 px, so the usable width of the 1080x1920 frame is 904 px (margin 176).
        val screen = com.reau.app.video.PodScreenSpec(1080, 2400, 393f, 393f, 420, 106, 0)
        val base = REauSettings(podResolution = 1080)
        fun config(settings: REauSettings) = PodSides.aaConfigOf(
            settings, com.reau.app.video.PodVideoPlan.plan(screen, settings.podResolution, settings.podDensity, landscapeSize = settings.podLandscapeSize),
        )
        val normal = config(base)
        assertEquals(190, normal.density)
        val large = config(base.copy(podLandscapeSize = com.reau.app.video.PodLandscapeSize.LARGE))
        assertEquals(220, large.density)
        assertEquals(AaVideoSize.PORTRAIT_1080X1920, large.video)
        assertEquals(AaMargins(176, 0), large.margins)
        assertEquals(228, config(base.copy(podLandscapeSize = com.reau.app.video.PodLandscapeSize.LARGER)).density)
        assertEquals("the rider's own density wins", 150, config(base.copy(podLandscapeSize = com.reau.app.video.PodLandscapeSize.LARGE, podDensity = 150)).density)
        val small = base.copy(podResolution = 720)
        assertEquals("the 720 picture ignores it", config(small).density, config(small.copy(podLandscapeSize = com.reau.app.video.PodLandscapeSize.LARGE)).density)
    }

    @Test
    fun `the dash's mode is not changed by the pod's keys - 800x480, its density, its margins, the centred rule`() {
        val dash = REauSettings(density = 220, marginW = 26, marginH = 4, podDensity = 130, podResolution = 1080)
        val config = dash.aaConfig
        assertEquals(AaVideoSize.LANDSCAPE_800X480, config.video)
        assertEquals(220, config.density)
        assertEquals(AaMargins(26, 4), config.margins)
        assertEquals(AaMargins(26, 4).contentRect(800, 480), dash.content)
        assertEquals(REauSettings(density = 220, marginW = 26, marginH = 4).aaConfig, config)
    }

    @Test
    fun `the guidance and the call go to the drive, on the handler the pod works on`() {
        has("onNavigation = { guidance ->\n                // The route's speed says whether the bike moves, for the \"Pod lost\" phrase ([NavMotion]).\n                NavMotion.shared.onGuidance(guidance)\n                // A route that moves says the rider is there, whatever the Pod says ([PodAway]).\n                PodRiderSigns.shared.guidance(guidance)\n                handler.post { drive.onGuidance(guidance) }\n            },")
        has("onDistanceSettled = { handler.post { drive.onDistanceSettled() } },")
        has("PodRiderSigns.shared.caller(caller != null)\n                handler.post { drive.onCaller(caller) }")
        has("AndroidPodTransport(appContext, store, handler, clockMs, ::note)")
    }

    @Test
    fun `a new maneuver held for its distance asks for one more tick, and never takes a pending one away`() {
        has("wakeIn = { delayMs -> if (podOn) scheduleTick(delayMs) },")
        // Only posted: a nearer tick is not put off, and the periodic one is not lost when maneuvers change fast.
        has("private fun scheduleTick(delayMs: Long) {\n        handler.postDelayed(ticker, delayMs)\n    }")
        // Which holds, since the tick that runs first takes the other posts of itself away and asks again by its own wait.
        has("override fun run() {\n            handler.removeCallbacks(this)\n            if (!podOn) return")
    }

    @Test
    fun `the session is driven from the transport's handler only, and the tick moves its own loop`() {
        for (call in listOf("session.start()", "session.stop()", "drive.tick()")) {
            val at = source.indexOf(call)
            assertTrue("$call is in the source", at >= 0)
            val before = source.substring(maxOf(0, at - 300), at)
            assertTrue(
                "$call is not on the handler: $before",
                "handler.post" in before || "handler.postDelayed" in before || "fun endPodLink" in before || "override fun run()" in before,
            )
        }
        has("handler.postDelayed(this, drive.tick())")
        has("Looper.myLooper() === handler.looper -> session.submitPin(pin)")
        has("else -> true.also { handler.post { session.submitPin(pin) } }")
        has("handler.removeCallbacks(ticker)\n            handler.post(ticker)")
    }

    @Test
    fun `a run starts clean, the release lets every step go on its own, and a receiver that cannot be made frees the picture`() {
        has("            drive.reset()\n            events.reset()\n            linkOpen = true\n            session.start()")
        has("closeDesk = desk::close, stopAndroidAuto = ::stopAndroidAuto, releaseVideo = ::releasePicture, endLink = ::endPodLink,")
        has("clearTransport = { transport.listener = null; transport.observer = null }, post = { handler.post(it) },")
        has("        picture.release()\n        throw e")
        has("private val receiver = receiverOrFreeThePicture(settings)")
        has("    private fun releasePicture() {\n        PhonePreview.detachFingers(fingerTarget)\n        PodVideoNow.clear(videoToken)\n")
        has("        webDelayer.shutdown()\n        picture.release()\n        worker.shutdown()\n    }")
    }

    @Test
    fun `the clock is the monotonic one and the pod's clock format is the phone's own setting`() {
        has("private val clockMs: () -> Long = SystemClock::elapsedRealtime")
        has("clockFormat = { PodClockFormat.ofPhone(DateFormat.is24HourFormat(appContext)) }")
        has("is24Hour = { DateFormat.is24HourFormat(appContext) }")
        assertFalse("the store's format is not used", "store.clockFormat" in source)
    }

    @Test
    fun `the options are the real ones - day or night, 12 or 24 hours, the side of the road, the network and the battery`() {
        has("drivingSide = drivingSide::side")
        has("night = ::isNight")
        has("noNetwork = noNetwork::without")
        has("battery = ::batteryNow")
        has("PodSession(\n        transport, clockMs, { LocalTime.now() }, paired = store.paired,")
    }

    @Test
    fun `the pairing is kept only through the store's markPaired, which the events call when the pod confirms`() {
        has("PodSideEvents(report, desk, ::submitPin, store::markPaired, ::wakeTick, ::note, clockMs, { session.failure }, PodReadings.shared)")
        assertEquals("markPaired is passed once and called nowhere else", 1, Regex("""markPaired""").findAll(source).count())
    }

    @Test
    fun `nothing of the dash is built - no Wi-Fi, no dash session, no compositor of its own, no encoder`() {
        for (never in listOf("DashSession", "DashWifiManager", "DashFinder", "VideoLoop", "Compositor", "DashSocket", "RtpOutput", "WifiDashLinkUp")) {
            assertFalse("PodSides mentions $never", never in source)
        }
        has("PodScreenProbe.read(appContext)")
        has("PodPicture(video, ::note) { step -> runCatching { worker.execute(step) } }")
        has("appContext, aaConfigOf(settings, video), picture.surface,")
        assertFalse("the drain is the picture's reserve, not this class's", "PodVideoDrain" in source.substringAfter("class PodSides"))
        val picture = File("src/main/java/com/reau/app/service/PodPicture.kt").readText()
        assertTrue("DashCompositor { RideDiagnostics.log(\"compositor\", it) }" in picture)
        assertTrue("the compositor has no output: no setOutput, no clock", "setOutput" !in picture && "setPace" !in picture)
    }

    @Test
    fun `the video asked of Android Auto is told in the log at each start, and the screens are told of it until the picture goes`() {
        has("override fun startAndroidAuto() {\n        note(video.logLine())\n        videoToken = PodVideoNow.set(video)")
        has("PodScreenProbe.read(appContext), settings.podResolution, settings.podDensity,\n        orientation = settings.podOrientation, measured = PodAreaStore.open(appContext).get(settings.podOrientation.landscape),\n        decoder = PodDecoderProbe.read(), landscapeSize = settings.podLandscapeSize,")
        has("previewStats.line(clockMs(), picture.previewFrames, picture.previewActive, picture.frameWidth, picture.frameHeight)?.let(::note)")
        assertTrue("the preview line is written before the next tick is asked for", source.indexOf("previewStats.line(") < source.indexOf("handler.postDelayed(this, drive.tick())"))
    }

    @Test
    fun `the preview of the picture is counted when it is drawn, and the compositor says when no screen shows it`() {
        val compositor = File("src/main/java/com/reau/app/video/DashCompositor.kt").readText()
        assertTrue("shown.getOrDefault(false)) {\n            previewShown.incrementAndGet()\n            return\n        }" in compositor)
        assertTrue("previewW = width\n            previewH = height\n            previewActive = true" in compositor)
        assertTrue("previewActive = false\n        gl.detachPreview()" in compositor)
        assertTrue("previewActive = false\n        runCatching { gl.detachPreview() }" in compositor)
        val picture = File("src/main/java/com/reau/app/service/PodPicture.kt").readText()
        assertTrue("val previewActive: Boolean get() = picked.viaCompositor && compositor.previewActive" in picture)
        assertTrue("val previewFrames: Int get() = compositor.previewFrames" in picture)
    }

    @Test
    fun `the surface comes from the pure choice, the drain is the reserve and both are let go`() {
        val picture = File("src/main/java/com/reau/app/service/PodPicture.kt").readText()
        assertTrue("startCompositor = { if (compositor.start(video.size.width, video.size.height)) compositor.inputSurface else null }," in picture)
        assertTrue("releaseCompositor = compositor::release," in picture)
        assertTrue("makeDrain = { PodVideoDrain(video.size.width, video.size.height).also { drain = it }.surface }," in picture)
        assertTrue("if (picked.viaCompositor) runCatching { compositor.release() }" in picture)
        assertTrue("runCatching { drain?.release() }" in picture)
        assertTrue("if (picked.viaCompositor) later { compositor.setSource(width, height); compositor.setPreviewContent(content); compositor.setWebContent(webContent) }" in picture)
        assertTrue("frameWidth = width\n        frameHeight = height\n" in picture)
    }

    @Test
    fun `the real size of the picture, the plan B and the sessions go through the handler`() {
        has("onVideoSize = { width, height -> handler.post { sizeSeen(width, height) } },")
        has("handler.post {\n                    silence.silent(silent)\n                    if (silent) failed(fallback.silent(), \"sent no picture for 10 s\")\n                }")
        has("handler.post { failed(fallback.link(state == AaLinkState.ACTIVE, clockMs()), \"ended with no picture\") }")
        has("override fun stopAndroidAuto() {\n        // Before the stop: the end of the session that follows is the pod's own, no failure of the size ([PodVideoFallback.stopAsked]).\n        handler.post { fallback.stopAsked() }\n        try {\n            receiver.stop()")
        has("video = video.withSeen(width, height)\n        PodVideoNow.replace(videoToken, video)\n        webPlan.seen(width, height)\n        picture.sizeSeen(width, height, video.content, webPlan.plan.content)\n        fallback.picture()\n        PodVideoSize.warning(video.size, width, height)?.let(::note)")
        has("        if (!failure.fallBack) return\n        val plan = PodVideoPlan.landscapeFallback(video, dashDensity)\n        video = plan\n        PodVideoNow.replace(videoToken, plan)")
        has("runCatching { worker.execute { receiver.reconfigure(config); restartWeb() } }")
        assertEquals("the end of a session waits for it: never on the main thread", 1, Regex("""receiver\.reconfigure""").findAll(source).count())
        has("PodVideoNow.replace(videoToken, plan)\n        picture.setContent(plan.content)")
        has("PodVideoFallback(upright = !video.size.dash)")
        val drain = File("src/main/java/com/reau/app/service/PodVideoDrain.kt").readText()
        assertTrue(".getOrElse { thread.quitSafely(); throw it }" in drain)
    }

    @Test
    fun `a preview that is refused is not active, in both of the catches`() {
        val compositor = File("src/main/java/com/reau/app/video/DashCompositor.kt").readText()
        assertTrue("} catch (e: IllegalStateException) {\n            previewActive = false\n            log(\"compositor: phone preview refused" in compositor)
        assertTrue("// A surface released before it got here (the screen closed at once): EGL refuses it this way.\n            previewActive = false" in compositor)
    }

    @Test
    fun `the stats line comes from the ticker, a run starts its count, and the summary counts the run's own frames`() {
        has("stats.line(clockMs(), session.counters(), session.state, drive.lastNav, session.isRinging)?.let(::note)")
        has("session.start()\n            runFramesBase = session.counters().frames\n            stats.restart(clockMs(), session.counters())\n            ticker.run()")
        has("note(events.summary(session.counters().frames - runFramesBase))")
        assertTrue("the stats line is written before the next tick is asked for", source.indexOf("stats.line(") < source.indexOf("handler.postDelayed(this, drive.tick())"))
    }

    @Test
    fun `the lines go to the ride log under the tag pod and never say the address`() {
        has("RideDiagnostics.log(\"pod\", text.removePrefix(\"pod: \"))")
        assertFalse("store.address" in source)
        assertEquals(1, Regex("""RideDiagnostics\.log\("pod"""").findAll(source).count())
    }

    @Test
    fun `the video drain lets every image go at once`() {
        val drain = File("src/main/java/com/reau/app/service/PodVideoDrain.kt").readText()
        assertTrue("acquireLatestImage()?.close()" in drain)
        assertTrue("ImageReader.newInstance(width, height, ImageFormat.YUV_420_888, IMAGES)" in drain)
        assertTrue("reader.close()" in drain)
    }

    @Test
    fun `the steps that wait for the GL thread or for a session to end are on one worker, in order, never on the main thread`() {
        has("private val worker: ExecutorService = Executors.newSingleThreadExecutor")
        val picture = File("src/main/java/com/reau/app/service/PodPicture.kt").readText()
        assertEquals("the compositor's size is asked only through the worker", 1, Regex("""compositor\.setSource""").findAll(picture).count())
        assertTrue("if (picked.viaCompositor) later { compositor.setPreviewContent(content) }" in picture)
        has("        picture.release()\n        worker.shutdown()")
    }

    @Test
    fun `the picture the screens find follows the real size of the frame and the plan B`() {
        has("video = video.withSeen(width, height)")
        has("PodVideoNow.replace(videoToken, video)")
        has("picture.setContent(plan.content)")
        has("private var videoToken = PodVideoNow.NONE")
    }

    @Test
    fun `the fingers are for a session that is up, are converted by the plan, and one line of the log is written for each that goes down`() {
        has("private fun fingerTouched(touch: PodTouch, shown: PhonePreview.Shown?) {\n        if (!sessionUp) return\n        val plan = video")
        has("sessionUp = state == AaLinkState.ACTIVE")
        has("val viewport = PodFingers.viewport(plan.content, shown?.width ?: 0, shown?.height ?: 0)")
        has("sent.pressed?.let { noteDown(sent, it, shown, plan) }")
        has("val sent = fingers.next(touch, viewport, content) ?: return")
        has("        receiver.sendInput(AaCommand.Fingers(sent.action, sent.actionIndex, sent.fingers))\n        sent.pressed?.let { noteDown(")
        has("note(\n            \"touch \${sent.action.name.lowercase()}: screen \${down.x.toInt()},\${down.y.toInt()} of \${shown?.width}x\${shown?.height}, sent \${at.x},\${at.y} \" +")
        has("PhonePreview.attachFingers(fingerTarget)")
        has("PhonePreview.detachFingers(fingerTarget)")
    }

    @Test
    fun `a stop that was asked is told to the fallback before the session ends`() {
        assertTrue(source.indexOf("handler.post { fallback.stopAsked() }") < source.indexOf("        receiver.stop()"))
    }

    @Test
    fun `the fingers are forgotten when a session comes up or goes, and are measured in the announced frame`() {
        has("sessionUp = state == AaLinkState.ACTIVE\n            // The fingers of a session are not the next one's: no move or lift of an old finger goes to a new session.\n            handler.post { fingers.reset() }")
        has("val viewport = PodFingers.viewport(plan.content, shown?.width ?: 0, shown?.height ?: 0)")
        has("val content = plan.touchContent\n        val sent = fingers.next(touch, viewport, content) ?: return")
    }
}
