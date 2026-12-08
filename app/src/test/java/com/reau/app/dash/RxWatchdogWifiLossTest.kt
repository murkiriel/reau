package com.reau.app.dash

import com.reau.app.data.RideSummary
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A silence of the dash that comes after the Wi-Fi itself was lost is the Wi-Fi's loss, not an RX watchdog (28/11/2026). The Xiaomi pilot's ride of 27/11 ended at the
 * destination with the ignition off: the Wi-Fi was lost at 15:50:46.4, the line `RX watchdog: dash silent 4s` came 3.3 s later and the summary said `watchdogs=3
 * (dash-rx=3)` for a ride with 2 silences on a joined Wi-Fi. The session ends the same way; what changes is what it is called and whether it is counted.
 */
class RxWatchdogWifiLossTest {
    @After
    fun tearDown() = DashHeard.forget()

    @Test
    fun `with the Wi-Fi there a silence is the watchdog's, and with the Wi-Fi lost before it, it is not`() {
        assertTrue(DashSession.silenceIsTheWatchdogs(wifiLostAgoMs = null))
        assertFalse(DashSession.silenceIsTheWatchdogs(wifiLostAgoMs = 3_300))
        assertFalse("lost in this very millisecond", DashSession.silenceIsTheWatchdogs(wifiLostAgoMs = 0))
    }

    @Test
    fun `the Wi-Fi manager's loss is what the session reads, until a new link or a new projection`() {
        assertNull("nothing lost yet", DashHeard.wifiLostAgoMs(1_000))
        DashHeard.wifiLost(1_102_384)
        assertEquals(3_348L, DashHeard.wifiLostAgoMs(1_105_732))
        assertEquals("a clock that reads before the loss is no negative time", 0L, DashHeard.wifiLostAgoMs(1_000_000))
        DashHeard.wifiBack()
        assertNull("a new link: its Wi-Fi is there", DashHeard.wifiLostAgoMs(1_200_000))
        DashHeard.wifiLost(0)
        assertEquals("a loss at the clock's zero is still a loss", 9L, DashHeard.wifiLostAgoMs(10))
        DashHeard.forget()
        assertNull("a new projection starts with nothing lost", DashHeard.wifiLostAgoMs(50))
    }

    @Test
    fun `the pilot's arrival, as the session decides it, is not a watchdog, and the two silences with the Wi-Fi joined are`() {
        val summary = RideSummary()
        fun silence(nowMs: Long) {
            if (DashSession.silenceIsTheWatchdogs(DashHeard.wifiLostAgoMs(nowMs))) summary.watchdog("dash-rx")
        }
        silence(149_000) // 15:39:05, Wi-Fi joined at -54 dBm
        DashHeard.wifiBack() // the link that followed
        silence(245_000) // 15:40:41, the same
        DashHeard.wifiBack()
        DashHeard.wifiLost(1_102_384) // 15:50:46.4, the ignition off at the destination
        silence(1_105_732) // the heartbeat loop notices the silence 3.3 s later
        val line = summary.line(nowMs = 1_110_000, marks = 0)
        assertTrue(line, "watchdogs=2 (dash-rx=2)" in line)
    }

    @Test
    fun `the line of such a silence says what it is and that it is not counted, and is no RX watchdog line`() {
        val line = DashSession.wifiLossSilenceLine(silentS = 4, wifiLostAgoMs = 3_348)
        assertEquals("dash silent 4s after the Wi-Fi of the dash was lost 3.3 s before: the Wi-Fi's loss, not an RX watchdog (not counted in watchdogs=)", line)
        assertFalse("the readers of the log count the lines that start with it", line.startsWith("RX watchdog"))
    }

    private val main = "src/main/java/com/reau/app/"
    private fun String.between(a: String, b: String): String {
        assertTrue("the anchor is gone: $a", contains(a))
        return substringAfter(a).substringBefore(b)
    }

    @Test
    fun `the heartbeat loop asks it before it writes and before it counts, and still ends the session`() {
        val session = File(main + "dash/DashSession.kt").readText()
        val block = session.between("if (rxSilenceFails(_state.value", "if (rtpStallFails(sock, mine)) break")
        assertTrue(block, "val wifiLostAgoMs = DashHeard.wifiLostAgoMs(MonotonicClock.nowMs())" in block)
        assertTrue(block, block.indexOf("logSilence(silent, wifiLostAgoMs)") in 0 until block.indexOf("logBlackBox("))
        val written = session.between("private fun logSilence(silent: Long, wifiLostAgoMs: Long?) {", "\n    }\n")
        assertTrue(written, written.indexOf("if (silenceIsTheWatchdogs(wifiLostAgoMs)) {") in 0 until written.indexOf("\"RX watchdog: dash silent"))
        assertTrue(written, written.indexOf("\"RX watchdog: dash silent") in 0 until written.indexOf("} else {"))
        assertTrue(written, written.indexOf("wifiLossSilenceLine(silent, wifiLostAgoMs ?: 0L)") > written.indexOf("} else {"))
        assertTrue(block, "if (silenceIsTheWatchdogs(wifiLostAgoMs)) com.reau.app.data.ProjectionSummary.current.watchdog(\"dash-rx\")" in block)
        assertEquals("the watchdog is counted in that one place", 1, session.split("watchdog(\"dash-rx\")").size - 1)
        assertTrue("the session ends either way", block.indexOf("fail(\"Dash stopped responding") > block.indexOf("watchdog(\"dash-rx\")"))
    }

    @Test
    fun `the Wi-Fi manager says the loss when Android tells it, and a new link takes it back`() {
        val lost = File(main + "dash/DashWifiManager.kt").readText().between("private fun bikeLost(lost: Network) {", "RideDiagnostics.warn(")
        assertTrue(lost, "DashHeard.wifiLost(now)" in lost)
        assertTrue("before anything is written, so the session never reads a Wi-Fi that is there", lost.indexOf("DashHeard.wifiLost(now)") < lost.indexOf("stuck.lost("))
        val fresh = File(main + "dash/DashSession.kt").readText().between("private fun freshRecorders() {", "\n    }\n")
        assertTrue(fresh, "DashHeard.wifiBack()" in fresh)
    }
}
