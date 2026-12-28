package com.reau.app.trips

import com.reau.app.aa.UsbSessionEnd
import com.reau.app.dash.DashStuck
import com.reau.app.dash.ImageGapClock
import com.reau.app.dash.LinkLoss
import com.reau.app.dash.NetFacts
import com.reau.app.dash.RtpStall
import com.reau.app.dash.SilenceHold
import com.reau.app.dash.video.KeyframeCap
import com.reau.app.data.CrashRecorder
import com.reau.app.pod.PodState
import com.reau.app.stream.OutputWatch
import com.reau.app.stream.ThermalCeiling
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * What the page of a trip points out in the log ([TripSigns]). The lines are made by the code that writes them, wherever it is a function of its own; what the others say is held to the source, in the last test. The
 * trip begins at noon.
 */
class TripSignsTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun ride(seconds: Int = 0) = MadeUpPhone(tmp.newFolder()).process().turnOn().begin().ride(seconds)

    /** The dash's Wi-Fi went, the dash heard for the last time [agoMs] before. */
    private fun lost(agoMs: Long = 500) = "[wifi] W: " + LinkLoss.lostLine(NetFacts(upAtMs = 0, mhz = 2447, rssiDbm = -61), nowMs = 60_000, packetAgoMs = agoMs, screenOn = true, reconnectInMs = 4_000)

    /** The picture is back [totalS] seconds after it went; the dash says that it has been on for [onS]. */
    private fun back(totalS: Int, onS: Int): String {
        val clock = ImageGapClock()
        clock.streaming(nowMs = 1_000_000)
        clock.lost(nowMs = 2_000_000, heardAgoMs = 0)
        clock.dashAge(nowMs = 2_000_000 + totalS * 1_000L, ageSeconds = onS)
        return "[session] " + checkNotNull(clock.streaming(2_000_000 + totalS * 1_000L))
    }

    private val ready = "[session] nav-mode kick sent — READY (waiting for video pipeline)"
    private val ended = "[aa] [AA] AaReceiver: session ended (clean=false, userExit=false)"

    @Test
    fun `a good ride has none, with all that a good ride has in its log`() {
        val phone = ride(600)
        // Eleven windows of a weak signal, big frames for 50 s, a bitrate given back, a phone that got warm with the whole pace kept.
        phone.ride(55, dbm = -80).ride(60)
        phone.say(cap(0.62)).ride(50).say(cap(1.0)).ride(20)
        phone.say(thermal(1)).ride(60).stand(90)
        // The bike off at a petrol station and on again: everything drops, and nothing of it is a trouble.
        phone.stand(30).pass(4_000).say(lost(3_500)).say("[error] E: RX watchdog: dash silent 3s → link lost").say(ended).say(usb()).pass(300_000)
        phone.say(ready).say(back(totalS = 310, onS = 12)).ride(1_200).stand(60)
        // And at home.
        phone.pass(3_000).say(lost(2_800)).pass(20_000).say(ended).say("[session] W: x").turnOff()
        assertEquals(emptyList<String>(), phone.signs())
        assertTrue(phone.look().whole)
    }

    @Test
    fun `the dash lost on the move is told once, at the last it was heard, however many lines speak of it`() {
        val phone = ride(600).say("[error] E: RX watchdog: dash silent 3s → link lost").ride(1).say(lost(4_000)).ride(8)
        phone.say(ready).say(back(totalS = 12, onS = 900)).ride(300)
        assertEquals(listOf("DASH_GONE 12:09:57"), phone.signs())
        val sign = phone.look().signs.single()
        assertEquals("the line that says so", "[error] E: RX watchdog: dash silent 3s → link lost", MadeUpPhone.lineAt(sign.spot))
        assertEquals("where the bike was", 597_000, sign.point!!.tMs)
        // Again, half an hour later: twice.
        phone.ride(1_800).say(lost()).ride(60)
        assertEquals(listOf("DASH_GONE 12:09:57", "DASH_GONE 12:45:08"), phone.signs())
    }

    @Test
    fun `each way of losing the dash counts, and it is lost once until it is back`() {
        for (line in listOf(lost(), "[error] E: " + RtpStall.line(stalledMs = 5_200, rxAgoMs = 500))) assertEquals(line, listOf("DASH_GONE 12:00:59"), ride(60).say(line).ride(60).signs())
        val phone = ride(60).say(lost()).ride(20).say(lost()).ride(20).say(lost()).ride(60)
        assertEquals("tried again and again", listOf("DASH_GONE 12:00:59"), phone.signs())
        phone.say(ready).ride(20).say(lost()).ride(60)
        assertEquals("back, and lost again", listOf("DASH_GONE 12:00:59", "DASH_GONE 12:02:59"), phone.signs())
    }

    @Test
    fun `a dash that went with the bike stopped, or out of the GPS's sight, is a trouble only if it says that it stayed on`() {
        for (where in listOf("stopped", "blind")) {
            fun there() = if (where == "stopped") ride(60).stand(60) else ride(100).ride(20, heard = false)
            assertEquals(where, emptyList<String>(), there().say(lost()).pass(30_000).ride(60).signs())
            assertEquals("$where, switched off", emptyList<String>(), there().say(lost()).pass(30_000).say(ready).say(back(totalS = 30, onS = 9)).ride(60).signs())
            val phone = there().say(lost()).pass(30_000).say(ready).say(back(totalS = 30, onS = 400)).ride(60)
            assertEquals("$where, on all along", listOf("DASH_GONE 12:02:00"), phone.signs())
            assertEquals("the line of the loss, and not the one that proves it", lost(), MadeUpPhone.lineAt(phone.look().signs.single().spot))
        }
        // Refused by a dash that is there: it is on.
        val refused = "[wifi] W: " + DashStuck.line(visibleMs = 25_000, absentMs = 40_000, tries = 3, rssiDbm = -50)
        assertEquals(listOf("DASH_GONE 12:01:59"), ride(60).stand(60).say(lost()).pass(40_000).say(refused).pass(5_000).signs())
    }

    @Test
    fun `one hole in the picture with two losses in it is one, told where the bike was moving`() {
        val phone = ride(60).stand(30).say(lost()).pass(20_000).say(ready).ride(30).say(lost()).ride(20).say(ready).say(back(totalS = 70, onS = 900)).ride(60)
        assertEquals(listOf("DASH_GONE 12:02:19"), phone.signs())
    }

    @Test
    fun `what one projection leaves open is not of the next one`() {
        assertEquals("Desligar, and Ligar at once", emptyList<String>(), ride(60).say(ended).ride(2).turnOff().pass(1_000).turnOn().ride(60).signs())
        assertEquals("less quality", emptyList<String>(), ride(60).say(cap(0.6)).ride(40).turnOff().turnOn().ride(40).signs())
        assertEquals("a weak signal", emptyList<String>(), ride(60).ride(45, dbm = -80).turnOff().turnOn().ride(45, dbm = -80).signs())
        val gone = ride(60).stand(60).say(lost()).pass(30_000).turnOff().pass(5_000).turnOn().ride(30).say(lost()).ride(60)
        assertEquals("a dash lost again", listOf("DASH_GONE 12:03:04"), gone.signs())
    }

    @Test
    fun `the Pod lost on the move is told, and the one that left with the bike is not`() {
        val gone = "[pod] state ${PodState.READY} -> ${PodState.RETRY_WAIT}"
        assertEquals(listOf("POD_GONE 12:01:00"), ride(60).say(gone).ride(60).signs())
        assertEquals(emptyList<String>(), ride(60).stand(60).say(gone).stand(60).signs())
        assertEquals("back on its clock by itself", emptyList<String>(), ride(60).say("[pod] state ${PodState.READY} -> ${PodState.STANDBY}").ride(60).signs())
    }

    @Test
    fun `a dash that went silent and spoke again is told from when it was silent`() {
        assertEquals(listOf("DASH_MUTE 12:00:52"), ride(60).say("[session] " + SilenceHold.resumedLine(heldMs = 8_400)).ride(30).signs())
    }

    private fun usb() = "[aa] [AA] " + UsbSessionEnd.line(sinceMs = 120)

    @Test
    fun `Android Auto that closed by itself is told, unless REau was being turned off`() {
        assertEquals(listOf("AUTO_CLOSED 12:01:00"), ride(60).say(ended).ride(30).signs())
        assertEquals("parked or not", listOf("AUTO_CLOSED 12:02:00"), ride(60).stand(60).say(ended).stand(30).signs())
        assertEquals("Desligar", emptyList<String>(), ride(60).say(ended).pass(900).say("[aa] [AA] AaReceiver: x").pass(900).say("[ui] x").turnOff().signs())
        for (asked in listOf("clean=true, userExit=false", "clean=false, userExit=true")) {
            assertEquals(asked, emptyList<String>(), ride(60).say("[aa] [AA] AaReceiver: session ended ($asked)").ride(30).signs())
        }
    }

    @Test
    fun `Android Auto that the USB closed is told as that, and only on the move - parked, it is the bike being switched`() {
        val phone = ride(60).say(ended).pass(40).say(usb()).ride(60)
        assertEquals(listOf("AUTO_USB 12:01:00"), phone.signs())
        assertEquals(ended, MadeUpPhone.lineAt(phone.look().signs.single().spot))
        assertEquals(emptyList<String>(), ride(60).stand(60).say(ended).pass(40).say(usb()).stand(60).signs())
    }

    @Test
    fun `Android Auto with no answer or no picture is told`() {
        assertEquals(listOf("AUTO_NO_PICTURE 12:01:00"), ride(60).say("[aa] [AA] W: AaReceiver: Android Auto accepts the connection and does not answer (3 handshakes in a row); it").ride(30).signs())
        assertEquals(listOf("AUTO_NO_PICTURE 12:01:00"), ride(60).say("[aa] [AA] W: AaReceiver: the session is open and Android Auto has sent no picture for 8 s").ride(30).signs())
    }

    @Test
    fun `a picture that stood still is told, whichever half of the video stopped`() {
        assertEquals(listOf("PICTURE_STILL 12:01:00"), ride(60).say("[aa] [AA] W: Decoder stall detected (no output for 3012ms, input 20ms ago). Forcing restart.").ride(30).signs())
        var now = 10_000L
        val said = ArrayList<String>()
        val watch = OutputWatch({ now }, { 100 }, { "Thread.wait:1" }, { said += it })
        watch.emitStarted()
        watch.emitEnded()
        repeat(8) {
            now += 500
            watch.drawn()
            watch.tick()
        }
        val phone = ride(60).say("[stream] " + said.single()).ride(30)
        assertEquals("from when it stopped: ${said.single()}", listOf("PICTURE_STILL 12:00:58"), phone.signs())
    }

    private fun cap(factor: Double) = "[stream] " + KeyframeCap.changeLine(KeyframeCap.Change(factor, 41_000, overCap = factor < 1, capBytes = 24_000), bps = (512_000 * factor).toInt())

    @Test
    fun `less quality is told when it lasts a minute, from when it began`() {
        assertEquals(emptyList<String>(), ride(60).say(cap(0.7)).ride(30).say(cap(0.6)).ride(29).say(cap(1.0)).ride(60).signs())
        assertEquals(listOf("PICTURE_POOR 12:01:00"), ride(60).say(cap(0.7)).ride(30).say(cap(0.6)).ride(31).say(cap(1.0)).ride(60).signs())
        val restart = "[stream] stream restart: the keyframes start at 60 % of the bitrate and climb"
        assertEquals("a new stream begins again", emptyList<String>(), ride(60).say(cap(0.7)).ride(40).say(restart).ride(40).signs())
        assertEquals("a dash that is gone shows none", emptyList<String>(), ride(60).stand(9).say(cap(0.7)).pass(40_000).say(lost()).pass(40_000).say("[ui] x").signs())
        val stop = "[stream] video loop stop (0 frames held back before a keyframe, 0 keyframes withheld for lack of SPS/PPS)"
        assertEquals("nor does one whose rider went to its analog screen", emptyList<String>(), ride(60).say(cap(0.7)).ride(6).say(stop).ride(180).signs())
        val phone = ride(60).say(cap(KeyframeCap.SUSTAINED_FLOOR)).ride(180)
        assertEquals("a phone at the lasting floor has the bitrate of 0.5.0: no trouble", emptyList<String>(), phone.signs())
        val back = ride(60).say(cap(0.4)).ride(30).say(cap(KeyframeCap.SUSTAINED_FLOOR)).ride(180)
        assertEquals("back at the floor, the deep cut is over", emptyList<String>(), back.signs())
    }

    @Test
    fun `a weak signal is told when it lasts a minute, by the app's own limit, with the word of each window`() {
        assertEquals(emptyList<String>(), ride(60).ride(60, dbm = -75).ride(60).signs())
        val phone = ride(60).ride(70, dbm = -75).ride(60)
        assertEquals("once for all of it", listOf("WEAK_SIGNAL 12:01:05"), phone.signs())
        assertTrue(MadeUpPhone.lineAt(phone.look().signs.single().spot).startsWith("[stream] video fps "))
        assertEquals("one good window", emptyList<String>(), ride(60).ride(50, dbm = -80).ride(5, dbm = -74).ride(50, dbm = -80).signs())
        assertEquals("a window with no word of it", emptyList<String>(), ride(60).ride(50, dbm = -80).say(MadeUpPhone.video(null)).ride(50, dbm = -80).signs())
        assertEquals("and what it was in between is not known", emptyList<String>(), ride(60).ride(50, dbm = -80).pass(15_000).ride(50, dbm = -80).signs())
    }

    private fun thermal(status: Int) = "[stream] thermal ${ThermalCeiling.nameOf(status)}: ceiling ${ThermalCeiling.capFor(status, 6)} of 6"

    @Test
    fun `heat is told when it took something from the ride, or when the rider was told`() {
        assertEquals("warm, at the whole pace", emptyList<String>(), ride(60).say(thermal(1)).ride(60).signs())
        assertEquals(listOf("PHONE_HOT 12:01:00"), ride(60).say(thermal(2)).ride(60).say(thermal(0)).ride(60).signs())
        assertEquals(listOf("PHONE_HOT 12:01:00"), ride(60).say("[heat] W: battery at 45.2 C (charging=ac, thermal=1): at or over 45.0 C, rider told the phone is hot").ride(60).signs())
        assertEquals(emptyList<String>(), ride(60).say("[heat] battery at 41.0 C: cooled, the notice goes").ride(60).signs())
    }

    @Test
    fun `an error that ended REau is told`() {
        val phone = ride(60).say("[error] E: the app crashed: ${CrashRecorder.summary(IllegalStateException("x"))} (crash-1.txt)")
        assertEquals(listOf("CRASHED 12:01:00"), phone.signs())
    }

    @Test
    fun `the words looked for are the ones that REau writes`() {
        val main = File("src/main/java/com/reau/app")
        val written = mapOf(
            "dash/DashSession.kt" to listOf(
                "RideDiagnostics.error(\"error\", \"RX watchdog: dash silent \${silent}s → link lost\")", "RideDiagnostics.log(\"session\", \"nav-mode kick sent — READY (",
                "val line = RtpStall.line(", "RideDiagnostics.error(\"error\", line)", "RideDiagnostics.log(\"session\", SilenceHold.resumedLine(",
                "ImageGap.clock.streaming(MonotonicClock.nowMs())?.let { com.reau.app.data.RideDiagnostics.log(\"session\", it) }",
            ),
            "dash/DashWifiManager.kt" to listOf("\"wifi\", LinkLoss.lostLine(", "else DashStuck.line("),
            "service/PodSideEvents.kt" to listOf("log(\"state \$last -> \$state\")"),
            "service/PodSides.kt" to listOf("AaLog.sink = { RideDiagnostics.log(\"aa\", it) }", "RideDiagnostics.log(\"pod\", text.removePrefix(\"pod: \"))"),
            "service/LiveSides.kt" to listOf("AaLog.sink = { RideDiagnostics.log(\"aa\", it) }"),
            "aa/AaLog.kt" to listOf("s?.invoke(\"[AA] \$msg\")", "= emit(\"W: \" + fmt(msg, args))"),
            "aa/AaReceiver.kt" to listOf(
                "AaLog.i(\"AaReceiver: session ended (clean=\${clean.get()}, userExit=\${transport.wasUserExit})\")",
                "\"AaReceiver: Android Auto accepts the connection and does not answer (", "AaLog.w(\"AaReceiver: the session is open and Android Auto has sent no picture for ",
            ),
            "aa/VideoDecoder.kt" to listOf("\"Decoder stall detected (no output for "),
            "dash/video/DashEncoder.kt" to listOf("RideDiagnostics.log(\"stream\", KeyframeCap.changeLine(change, bps))"),
            "stream/VideoLoop.kt" to listOf(
                "private val log: (String) -> Unit = { RideDiagnostics.log(\"stream\", it) }", "log(\"stream restart: ", "log(\"video loop stop (",
                "log(\"thermal \${ThermalCeiling.nameOf(status)}: ceiling \${ThermalCeiling.capFor(status, settings.ceilingFps)} of \${settings.ceilingFps}\")",
            ),
            "stream/StreamGovernor.kt" to listOf("\"video fps target=%d", "w.link.text()"),
            "service/ProjectionService.kt" to listOf("\"heat\",\n                    \"battery at \$text C ("),
            "data/CrashHandler.kt" to listOf("RideDiagnostics.logAndWait(\"error\", \"\${RideDiagnostics.ERROR}the app crashed: \${CrashRecorder.summary(error)} ("),
            "data/ExitHistory.kt" to listOf("ExitReasons.describeRuns(news)", "RideDiagnostics.log(\"exit\", it)"),
        )
        for ((name, words) in written) File(main, name).readText().let { code -> for (word in words) assertTrue("$name no longer has: $word", word in code) }
    }
}
