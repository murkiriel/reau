package com.reau.app.service

import com.reau.app.dash.AssociationInFlight
import com.reau.app.dash.DashJoin
import com.reau.app.dash.HoldWhileJoining
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The Wi-Fi manager needs Android to run, so what wires [com.reau.app.dash.SystemRejoin] is read from the source, as [AssociationHoldIsWiredTest] does.
 * What matters: the hand-over of a network the phone joined by itself never asks for the network again (the A2: a request put out under a join in
 * course drops it), puts the watcher up before the request is let go, and leaves the request as it was when anything differs; and the manager tells
 * of a re-join of the system in the ride log.
 */
class SystemRejoinIsWiredTest {
    private val dir = "src/main/java/com/reau/app/"
    private val wifi = File(dir + "dash/DashWifiManager.kt").readText()

    private fun String.between(start: String, end: String): String {
        assertTrue("the anchor is gone: $start", contains(start))
        val rest = substringAfter(start)
        assertTrue("the end anchor is gone after '$start': $end", rest.contains(end))
        return rest.substringBefore(end)
    }

    private val handOver = wifi.between("private fun handOver(callback", "private inner class Keeper")

    @Test
    fun `the hand-over never asks for the dash's network again, so the join of the system is never dropped by it (the A2 stays gone)`() {
        for (call in listOf("askForTheNetwork(", "requestNetwork()", "dashNetworkRequest(", "setNetworkSpecifier", "WifiNetworkSpecifier", "scheduleReconnect(", "startScan")) {
            assertFalse("the hand-over must not call $call", handOver.contains(call))
        }
        // Its one request is the plain one of the watcher: Wi-Fi, no specifier, and it asks for nothing of the system's request handler.
        assertEquals(1, Regex("""cm\.requestNetwork\(""").findAll(handOver).count())
        assertTrue(handOver.contains("val watch = NetworkRequest.Builder()\n            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)"))
    }

    @Test
    fun `the watcher is up and answered before the request is let go, and anything that differs leaves the request as it was`() {
        val now = handOver.substringAfter("private suspend fun handOverNow(").substringBefore("/** Puts the watcher's request out")
        assertTrue("the watcher is asked for first", now.indexOf("askForTheKeeper(callback, joined, request, keeper)") in 0 until now.indexOf("cm.unregisterNetworkCallback(callback)"))
        assertTrue("and waited for", now.indexOf("keeper.up") in 0 until now.indexOf("cm.unregisterNetworkCallback(callback)"))
        val last = now.substringAfter("val why = when {")
        assertTrue("the request is let go only in the branch with no reason against", last.indexOf("if (why != null)") in 0 until last.indexOf("cm.unregisterNetworkCallback(callback)"))
        assertTrue(last.contains("!stillTheOne(callback, joined, request)"))
        assertTrue(last.contains("!keeper.up"))
        assertTrue("the watcher of a refused hand-over is let go", last.substringBefore("cm.unregisterNetworkCallback(callback)").contains("cm.unregisterNetworkCallback(keeper)"))
        assertTrue(now.contains("SystemRejoin.KEEPER_WAIT_MS"))
        val ask = handOver.substringAfter("private fun askForTheKeeper(")
        assertTrue("the watcher goes out only for the request still out", ask.indexOf("stillTheOne(callback, joined, request)") in 0 until ask.indexOf("cm.requestNetwork(watch, keeper)"))
    }

    @Test
    fun `only an entry that proves the phone's own join starts the hand-over, once for each network, and only for the request's own answer`() {
        val judge = wifi.between("private fun judgeEntry(", "private fun handOver(callback")
        assertTrue(judge.contains("if (joined != network || joined == judgedNetwork) return"))
        assertTrue(judge.contains("JoinedConfigIds.shared.note(id)"))
        assertTrue(judge.contains("SystemRejoin.keepByWatcher(age) && networkCallback === callback && requestAnswered"))
        assertTrue("read where Android has the entry in the capabilities", wifi.between("override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {\n            if (!wantConnected) return\n            noteNetwork(caps)", "override fun onUnavailable").contains("judgeEntry(this, network, caps)"))
        assertTrue("the phone's own joins taken without a request count for the next judgement", wifi.contains("entryIdOf(caps)?.let { JoinedConfigIds.shared.note(it) }"))
    }

    @Test
    fun `the watcher's loss is the manager's loss, and every way the manager lets go of its callbacks lets the watcher go`() {
        val keeper = wifi.between("private inner class Keeper", "// ── A hung dash")
        assertTrue(keeper.contains("override fun onLost(network: Network)"))
        assertTrue(keeper.contains("networkCallback === this) linkLost(joined)"))
        val release = wifi.between("private fun release() {", "// ── Android <12")
        assertTrue(release.contains("pendingKeeper?.let { runCatching { cm.unregisterNetworkCallback(it) } }"))
    }

    @Test
    fun `a re-join of the system is told in the ride log when the network comes, and the loss notes what it needs`() {
        val available = wifi.between("override fun onAvailable(network: Network) {", "override fun onCapabilitiesChanged")
        assertTrue(available.contains("SystemRejoin.detected(loss, nowMs, requests, network)"))
        assertTrue(available.contains("SystemRejoin.detectedLine("))
        val lost = wifi.between("private fun bikeLost(lost: Network) {", "private fun watchAfterLoss()")
        assertTrue(lost.contains("rejoinLoss = SystemRejoin.Loss(now, requests, network)"))
    }

    @Test
    fun `the join in course is still held as before, the sighting while the supplicant associates is not put out again`() {
        // The A2 guard of the 23/11 ride log, one look: the hand-over adds nothing to the watches.
        val flight = AssociationInFlight()
        flight.look("ASSOCIATING", ofTheDash = true, nowMs = 55_100L)
        val decision = DashJoin.refileAfterLossHeld(
            firstApproval = false, lostAtUs = 0L, sightingStampUs = 50_000_000L, nowUs = 56_000_000L, requestAgeMs = 6_200L, inPause = false,
            sinceLastRefileMs = null, hold = HoldWhileJoining(), nowMs = 55_600L, joiningNow = { flight.inFlight(55_600L, networkUp = false) },
        )
        assertEquals(DashJoin.LossRefile.HELD_FIRST, decision)
        assertEquals("the six seconds of the hold are the same", 6_000L, DashJoin.HOLD_WHILE_JOINING_MS)
    }
}
