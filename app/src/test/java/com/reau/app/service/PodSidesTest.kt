package com.reau.app.service

import com.reau.app.settings.REauSettings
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
    fun `the navigation channel is announced whatever the setting says, and touch, sound and music are not`() {
        val config = PodSides.aaConfigOf(REauSettings(maneuverData = false, phoneTouch = true, webAudio = com.reau.app.settings.WebAudioMode.BOTH, dashMusic = true))
        assertTrue(config.navigation)
        assertFalse(config.touch)
        assertFalse(config.audio)
        assertFalse(config.media)
    }

    @Test
    fun `the calls stay as the rider chose, and the rest of the configuration is the rider's own`() {
        val rider = REauSettings(dashCaller = true, density = 200)
        assertTrue(PodSides.aaConfigOf(rider).phone)
        assertEquals(200, PodSides.aaConfigOf(rider).density)
        assertFalse(PodSides.aaConfigOf(REauSettings(dashCaller = false)).phone)
    }

    @Test
    fun `the guidance and the call go to the drive, on the handler the pod works on`() {
        has("onNavigation = { guidance -> handler.post { drive.onGuidance(guidance) } }")
        has("onCaller = { caller -> handler.post { drive.onCaller(caller) } }")
        has("AndroidPodTransport(appContext, store, handler, clockMs, ::note)")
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
    fun `a run starts clean, the release lets every step go on its own, and a receiver that cannot be made frees the drain`() {
        has("            drive.reset()\n            events.reset()\n            linkOpen = true\n            session.start()")
        has("closeDesk = desk::close, stopAndroidAuto = ::stopAndroidAuto, releaseDrain = drain::release, endLink = ::endPodLink,")
        has("clearTransport = { transport.listener = null; transport.observer = null }, post = { handler.post(it) },")
        has("        drain.release()\n        throw e")
        has("private val receiver = receiverOrFreeTheDrain(settings)")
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
        has("PodSideEvents(report, desk, ::submitPin, store::markPaired, ::wakeTick, ::note, clockMs) { session.failure }")
        assertEquals("markPaired is passed once and called nowhere else", 1, Regex("""markPaired""").findAll(source).count())
    }

    @Test
    fun `nothing of the dash is built - no Wi-Fi, no dash session, no compositor, no encoder`() {
        for (never in listOf("DashSession", "DashWifiManager", "DashFinder", "VideoLoop", "Compositor", "DashSocket", "RtpOutput", "WifiDashLinkUp")) {
            assertFalse("PodSides mentions $never", never in source)
        }
        has("PodVideoDrain(AaVideo.WIDTH, AaVideo.HEIGHT)")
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
}
