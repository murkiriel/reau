package com.reau.app.dash

import com.reau.app.R
import com.reau.app.dash.JoinRules.Refusal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A dash's Wi-Fi can stop answering mid-ride and, for minutes, stay on the air on the same channel while refusing
 * every join (deauth reason 15, the four-way handshake), with the factory password that had just worked. Android gives
 * up on each request after 5-12 s of a 30 s wait, and a "rede não encontrada ou senha errada" each time would be wrong:
 * only a bike power-off clears a dash in that state.
 *
 * And the same drop asked for the network twice: the request the link loss scheduled 4 s ahead went out after the
 * projection's own, 1.4 s later, and cancelled it half-way.
 */
class DashStuckTest {
    private val timeout = 30_000

    @Test
    fun `a dash that refuses the join after it worked in this projection is a stuck dash, the first time`() {
        // 5723 ms after the request, scan unreadable in the background.
        assertEquals(Refusal.DASH_STUCK, JoinRules.refusal(seenInScan = null, tookMs = 5_723, timeoutMs = timeout, joinedBefore = true, earlyInARow = 1))
        assertEquals(Refusal.DASH_STUCK, JoinRules.refusal(seenInScan = true, tookMs = 9_550, timeoutMs = timeout, joinedBefore = true, earlyInARow = 1))
    }

    @Test
    fun `with no join yet, three quick refusals in a row are a stuck dash, fewer are not`() {
        // After REau was restarted it had no join of its own to go by.
        assertEquals(Refusal.UNKNOWN, JoinRules.refusal(seenInScan = null, tookMs = 9_550, timeoutMs = timeout, joinedBefore = false, earlyInARow = 1))
        assertEquals(Refusal.SEEN_NOT_JOINED, JoinRules.refusal(seenInScan = true, tookMs = 10_407, timeoutMs = timeout, joinedBefore = false, earlyInARow = 2))
        assertEquals(Refusal.DASH_STUCK, JoinRules.refusal(seenInScan = true, tookMs = 6_000, timeoutMs = timeout, joinedBefore = false, earlyInARow = 3))
    }

    @Test
    fun `a dash missing from the scan is not there, whatever came before, and the log says whether it had been there`() {
        // The bike turned off: no access point at all, nothing to power-cycle.
        assertEquals(Refusal.GONE_AFTER_JOIN, JoinRules.refusal(seenInScan = false, tookMs = 5_000, timeoutMs = timeout, joinedBefore = true, earlyInARow = 5))
        // Never joined in this projection: it is just not found.
        assertEquals(Refusal.NOT_FOUND, JoinRules.refusal(seenInScan = false, tookMs = 30_000, timeoutMs = timeout, joinedBefore = false, earlyInARow = 0))
        assertEquals(Refusal.NOT_FOUND, JoinRules.refusal(seenInScan = false, tookMs = 5_000, timeoutMs = timeout, joinedBefore = false, earlyInARow = 5))
    }

    @Test
    fun `a dash that worked and left the scan has gone away, even when no join started for the request that ended`() {
        // Bike off after a join: awaitsRider() is true, so joinedBefore is false, but the network had worked.
        fun verdict(seen: Boolean?, everJoined: Boolean) =
            JoinRules.refusal(seen, 5_000, timeout, joinedFor(seen, joinedBefore = false, everJoined = everJoined), earlyInARow = 0)
        assertEquals(Refusal.GONE_AFTER_JOIN, verdict(seen = false, everJoined = true))
        assertEquals(Refusal.NOT_FOUND, verdict(seen = false, everJoined = false))
        // A Cancel with the dash in sight, or with no scan to read, is still no stuck dash.
        assertEquals(Refusal.SEEN_NOT_JOINED, verdict(seen = true, everJoined = true))
        assertEquals(Refusal.UNKNOWN, verdict(seen = null, everJoined = true))
        fun adoptionFailed(seen: Boolean) = JoinRules.onUnavailable(
            everConnected = false, wantConnected = true, dashNetworkUp = { false }, seenInScan = { seen },
            JoinRules.Attempt(5_000, timeout, joinedBefore = false, earlyInARow = 0, everJoined = true),
        )
        assertEquals(JoinRules.Unavailable.Refused(Refusal.GONE_AFTER_JOIN), adoptionFailed(seen = false))
        assertEquals(JoinRules.Unavailable.Refused(Refusal.SEEN_NOT_JOINED), adoptionFailed(seen = true))
    }

    @Test
    fun `the rider reads that the dash went away after connecting, and a dash never found keeps its own words`() {
        assertEquals(R.string.dash_err_dash_gone, Refusal.GONE_AFTER_JOIN.message("RE_AB12_345678").first)
        assertEquals(R.string.dash_err_ssid_not_found, Refusal.NOT_FOUND.message("RE_AB12_345678").first)
    }

    @Test
    fun `a request that ran out the clock was not refused by the dash`() {
        // No answer at all (out of range, the network picker left open): the old messages stand.
        assertEquals(Refusal.UNKNOWN, JoinRules.refusal(seenInScan = null, tookMs = 30_000, timeoutMs = timeout, joinedBefore = true, earlyInARow = 0))
        assertEquals(Refusal.SEEN_NOT_JOINED, JoinRules.refusal(seenInScan = true, tookMs = 15_000, timeoutMs = timeout, joinedBefore = true, earlyInARow = 0))
        assertEquals("just under half the wait is quick", Refusal.DASH_STUCK,
            JoinRules.refusal(seenInScan = true, tookMs = 14_999, timeoutMs = timeout, joinedBefore = true, earlyInARow = 1))
    }

    @Test
    fun `quick refusals are counted in a row and a slow one starts over`() {
        assertEquals(1, JoinRules.earlyInARow(previous = 0, tookMs = 5_723, timeoutMs = timeout))
        assertEquals(3, JoinRules.earlyInARow(previous = 2, tookMs = 6_003, timeoutMs = timeout))
        assertEquals(0, JoinRules.earlyInARow(previous = 2, tookMs = 30_000, timeoutMs = timeout))
    }

    @Test
    fun `the reconnect a link loss scheduled does not go out after a newer request`() {
        // Scheduled as request 7; the projection's request 8 went out 2 s later.
        assertFalse(JoinRules.reconnectDue(wantConnected = true, scheduledAt = 7, latestRequest = 8))
        assertTrue(JoinRules.reconnectDue(wantConnected = true, scheduledAt = 7, latestRequest = 7))
        assertFalse(JoinRules.reconnectDue(wantConnected = false, scheduledAt = 7, latestRequest = 7))
    }

    // ── Android's "Connect to device" window may be up: the network has no approval yet ──

    private val firstWait = DashJoin.FIRST_APPROVAL_TIMEOUT_MS

    /** The verdicts of [tooks] unavailables in a row, counted and ruled as the manager does for a network with no join yet. */
    private fun verdicts(tooks: List<Int>, firstApproval: Boolean, seen: Boolean? = true): List<Refusal> {
        var inARow = 0
        return tooks.map { took ->
            val awaiting = JoinRules.awaitingApproval(firstApproval, joinedBefore = false, approved = false)
            inARow = JoinRules.earlyInARow(inARow, took.toLong(), firstWait, awaiting)
            JoinRules.refusal(seen, took.toLong(), firstWait, joinedBefore = false, earlyInARow = inARow)
        }
    }

    @Test
    fun `taps on Cancel in Android's window are never a stuck dash`() {
        val cancels = listOf(13_069, 10_483, 9_264, 3_101, 2_598, 2_564, 2_569, 2_364)
        assertEquals(List(cancels.size) { Refusal.SEEN_NOT_JOINED }, verdicts(cancels, firstApproval = true))
        assertEquals(List(cancels.size) { Refusal.UNKNOWN }, verdicts(cancels, firstApproval = true, seen = null))
        // The same refusals of a network already approved are the stuck dash, from the third one, as before.
        assertEquals(listOf(Refusal.SEEN_NOT_JOINED, Refusal.SEEN_NOT_JOINED, Refusal.DASH_STUCK), verdicts(listOf(6_000, 6_000, 6_000), firstApproval = false))
    }

    @Test
    fun `only a first approval with no join in this projection waits for the rider`() {
        assertTrue(JoinRules.awaitingApproval(firstApproval = true, joinedBefore = false, approved = false))
        // A network the phone joined by itself is not remembered as approved (Android's window may still show for it in a later projection): a stuck one
        // is told only in the projection that joined it.
        assertFalse(JoinRules.awaitingApproval(firstApproval = true, joinedBefore = true, approved = false))
        assertFalse(JoinRules.awaitingApproval(firstApproval = false, joinedBefore = false, approved = false))
        assertFalse(JoinRules.awaitingApproval(firstApproval = false, joinedBefore = true, approved = false))
        // Another dash joined since, so the wait is the first one's, but a request of REau's once connected to this one.
        assertFalse(JoinRules.awaitingApproval(firstApproval = true, joinedBefore = false, approved = true))
    }

    @Test
    fun `the refusals counted while waiting for the rider do not carry over`() {
        assertEquals(0, JoinRules.earlyInARow(previous = 2, tookMs = 2_500, timeoutMs = firstWait, awaitingApproval = true))
        assertEquals(3, JoinRules.earlyInARow(previous = 2, tookMs = 2_500, timeoutMs = firstWait, awaitingApproval = false))
    }

    /**
     * Text of the source: the manager counts with the question asked, and while it waits for the rider it does not take the verdict to
     * [StuckMemory] or the watch of a hung dash (a verdict already held would show the notice over Android's window, and be renewed).
     */
    @Test
    fun `the manager neither counts nor asks the memory of a hung dash while it waits for the rider`() {
        val manager = java.io.File("src/main/java/com/reau/app/dash/DashWifiManager.kt").readText()
        val callback = manager.substringAfter("override fun onUnavailable()").substringBefore("override fun onLosing(")
        assertTrue(callback, "earlyInARow(quickRefusals, tookMs, requestTimeoutMs, awaitsRider())" in callback)
        val giveUp = manager.substringAfter("private fun giveUpAfterUnavailable(").substringBefore("Canonical place to read the connected SSID")
        assertTrue(giveUp, "val refusal = if (awaitsRider()) ruled else stuckAtFirstTry(ruled)\n" in giveUp)
        val awaits = manager.substringAfter("private fun awaitsRider()").substringBefore("private fun rememberJoined(")
        assertTrue(awaits, "awaitingApproval(requestFirstApproval, joinedOnce, approved)" in awaits)
        assertTrue(awaits, "if (!wifi.isWifiEnabled || neverBeganToJoin()) return true\n" in awaits)
        assertTrue(awaits, "runCatching { JoinRules.amongJoined(joinMemory?.joinedSsids, pendingSsid, pendingPrefix) }.getOrDefault(false)" in awaits)
    }

    @Test
    fun `a network the phone joined by itself is not remembered as joined by a request`() {
        val manager = java.io.File("src/main/java/com/reau/app/dash/DashWifiManager.kt").readText()
        val adopted = manager.substringAfter("private fun useAlreadyConnectedNetwork()").substringBefore("private fun verifyJoinedLater(")
        assertFalse("rememberJoined(" in adopted)
        assertEquals("the request's onAvailable and its resolved name, and the function itself", 3, Regex("""rememberJoined\(""").findAll(manager).count())
    }

    // ── The phone already has the dash's network up when Android lets the request go (19/11/2026, 01:26) ──

    private val adopt = JoinRules.Unavailable.AdoptExisting

    private fun unavailable(
        everConnected: Boolean = false,
        wantConnected: Boolean = true,
        up: Boolean,
        seen: Boolean? = true,
        tookMs: Long = 1_798,
        joinedBefore: Boolean = true,
        earlyInARow: Int = 1,
    ) = JoinRules.onUnavailable(everConnected, wantConnected, { up }, { seen }, JoinRules.Attempt(tookMs, timeout, joinedBefore, earlyInARow))

    @Test
    fun `a quick refusal with the dash's network already up is adopted, not called a stuck dash`() {
        assertEquals(adopt, unavailable(up = true))
        // The same refusal with no network up is the stuck dash it was taken for, as before.
        assertEquals(JoinRules.Unavailable.Refused(Refusal.DASH_STUCK), unavailable(up = false))
    }

    @Test
    fun `a slow refusal with the dash's network already up is adopted too`() {
        assertEquals(adopt, unavailable(up = true, tookMs = 29_000))
        assertEquals(JoinRules.Unavailable.Refused(Refusal.SEEN_NOT_JOINED), unavailable(up = false, tookMs = 29_000))
    }

    @Test
    fun `with no network up the verdicts are the ones they always were`() {
        assertEquals(JoinRules.Unavailable.Refused(Refusal.NOT_FOUND), unavailable(up = false, seen = false, joinedBefore = false))
        assertEquals(JoinRules.Unavailable.Refused(Refusal.GONE_AFTER_JOIN), unavailable(up = false, seen = false, joinedBefore = true))
        assertEquals(JoinRules.Unavailable.Refused(Refusal.UNKNOWN), unavailable(up = false, seen = null, tookMs = 29_000, joinedBefore = false))
        assertEquals(JoinRules.Unavailable.Refused(Refusal.DASH_STUCK), unavailable(up = false, joinedBefore = false, earlyInARow = 3))
    }

    @Test
    fun `a network that is up is adopted even when the scan does not list the dash`() {
        assertEquals(adopt, unavailable(up = true, seen = false, joinedBefore = false))
    }

    @Test
    fun `in a reconnection nothing is adopted here, the request is made again as always`() {
        assertEquals(JoinRules.Unavailable.RetryMidSession, unavailable(everConnected = true, up = true))
        assertEquals(JoinRules.Unavailable.RetryMidSession, unavailable(everConnected = true, up = false))
    }

    @Test
    fun `the network and the scan are asked only when the answer needs them`() {
        var asked = ""
        JoinRules.onUnavailable(true, true, { asked += "n"; true }, { asked += "s"; true }, JoinRules.Attempt(100, timeout, true, 1))
        assertEquals("a reconnection asks neither", "", asked)
        JoinRules.onUnavailable(false, true, { asked += "n"; true }, { asked += "s"; true }, JoinRules.Attempt(100, timeout, true, 1))
        assertEquals("a network that is up needs no scan", "n", asked)
        asked = ""
        JoinRules.onUnavailable(false, true, { asked += "n"; false }, { asked += "s"; true }, JoinRules.Attempt(100, timeout, true, 1))
        assertEquals("ns", asked)
    }

    /**
     * Text of the source: what the callback does with each answer. The adoption is one step under the request lock that lets the request that
     * ended go for good, takes the network by the path of every network the phone joined by itself, says so in the log, and leaves the
     * refusal as it was when nothing could be taken.
     */
    @Test
    fun `the callback adopts the network under the lock, lets the request go and leaves the refusal when it cannot`() {
        val manager = java.io.File("src/main/java/com/reau/app/dash/DashWifiManager.kt").readText()
        val callback = manager.substringAfter("override fun onUnavailable()").substringBefore("override fun onLosing(")
        assertTrue(
            callback,
            "outcome == JoinRules.Unavailable.AdoptExisting &&\n                    adoptTheNetworkThePhoneJoined(this, tookMs, early) != JoinRules.Adoption.GONE -> Unit" in callback,
        )
        assertTrue(callback, "else -> giveUpAfterUnavailable(outcome, seenNow, tookMs, early)" in callback)
        assertTrue(callback, "dashNetworkUp = { findAlreadyConnectedDashNetwork() != null }" in callback)
        val giveUp = manager.substringAfter("private fun giveUpAfterUnavailable(").substringBefore("Canonical place to read the connected SSID")
        assertTrue("the refusal stays for an adoption that did not hold", "?: refusal(seenInScan, tookMs, requestTimeoutMs, joinedFor(seenInScan, joinedOnce && !awaitsRider(), joinedOnce), quickRefusals)" in giveUp)
        val adoption = manager.substringAfter("private fun adoptTheNetworkThePhoneJoined(").substringBefore("private fun askForTheNetwork")
        assertTrue(adoption, "synchronized(requestLock)" in adoption)
        assertTrue("a stale request or a switch-off adopts nothing", "JoinRules.adoption(wantConnected, requestIsCurrent = networkCallback === dead)" in adoption)
        assertTrue("it says one of three things", "): JoinRules.Adoption {" in adoption)
        assertTrue("a stale callback only logs one line", "JoinRules.Adoption.STALE -> com.reau.app.data.RideDiagnostics.log(" in adoption)
        assertFalse("and touches no state", "wantConnected = false" in adoption || "WifiConnStatus.ERROR" in adoption)
        assertTrue("the request that ended is let go", "cm.unregisterNetworkCallback(dead)" in adoption)
        assertTrue(adoption.indexOf("networkCallback = null") in 0 until adoption.indexOf("useAlreadyConnectedNetwork()"))
        assertTrue(adoption, "dash network already up (joined by the phone itself): adopting it instead of a refusal" in adoption)
        assertTrue("the same path as any network the phone joined by itself", "useAlreadyConnectedNetwork()" in adoption)
    }

    @Test
    fun `an adoption of a stale callback is neither taken nor refused, only a gone network is refused`() {
        var asked = false
        val take = { asked = true; true }
        assertEquals("switched off", JoinRules.Adoption.STALE, JoinRules.adoption(wantConnected = false, requestIsCurrent = true, taken = take))
        assertEquals("a newer request is out", JoinRules.Adoption.STALE, JoinRules.adoption(wantConnected = true, requestIsCurrent = false, taken = take))
        assertEquals("both", JoinRules.Adoption.STALE, JoinRules.adoption(wantConnected = false, requestIsCurrent = false, taken = take))
        assertFalse("a stale callback takes nothing", asked)
        assertEquals(JoinRules.Adoption.ADOPTED, JoinRules.adoption(wantConnected = true, requestIsCurrent = true, taken = take))
        assertTrue(asked)
        assertEquals("the network went in between", JoinRules.Adoption.GONE, JoinRules.adoption(wantConnected = true, requestIsCurrent = true) { false })
    }

    /** Only GONE reaches the refusal; ADOPTED and STALE do nothing more in the callback. */
    @Test
    fun `the callback gives up only for a gone network`() {
        val manager = java.io.File("src/main/java/com/reau/app/dash/DashWifiManager.kt").readText()
        val callback = manager.substringAfter("override fun onUnavailable()").substringBefore("override fun onLosing(")
        assertEquals(1, Regex("""!= JoinRules\.Adoption\.GONE -> Unit""").findAll(callback).count())
        assertFalse("a stale callback is no refusal", "Adoption.STALE ->" in callback)
    }

    // ── The approval Android forgot: the window comes back and the app does not know it ──

    /** The count of quick refusals after [cancels] ends at 3 s of a 30 s wait, each with [began] joins of the phone's Wi-Fi under its request. */
    private fun refusalAfter(cancels: Int, heard: Boolean, began: Long, onAnotherWifi: Boolean = false, joinedBefore: Boolean = false): Refusal {
        var early = 0
        var last = Refusal.UNKNOWN
        repeat(cancels) {
            val rider = DashStuck.neverBeganToJoin(heard, began, onAnotherWifi)
            early = JoinRules.earlyInARow(early, 3_000, timeout, rider)
            last = JoinRules.refusal(seenInScan = true, tookMs = 3_000, timeoutMs = timeout, joinedBefore = joinedBefore && !rider, earlyInARow = early)
        }
        return last
    }

    @Test
    fun `cancels of a window for an approval Android forgot are never a stuck dash`() {
        assertEquals(Refusal.SEEN_NOT_JOINED, refusalAfter(5, heard = true, began = 0))
        assertEquals(Refusal.SEEN_NOT_JOINED, refusalAfter(1, heard = true, began = 0, joinedBefore = true))
    }

    @Test
    fun `a dash that was tried and refused, or a phone that cannot tell, is judged as before`() {
        assertEquals(Refusal.DASH_STUCK, refusalAfter(3, heard = true, began = 1))
        assertEquals(Refusal.DASH_STUCK, refusalAfter(3, heard = false, began = 0))
        assertEquals(Refusal.DASH_STUCK, refusalAfter(3, heard = true, began = 0, onAnotherWifi = true))
        assertEquals(Refusal.DASH_STUCK, refusalAfter(1, heard = true, began = 4, joinedBefore = true))
    }

    @Test
    fun `the manager counts the joins from each request, keeps that they are heard, and asks before calling a refusal the dash's`() {
        val manager = java.io.File("src/main/java/com/reau/app/dash/DashWifiManager.kt").readText()
        val ask = manager.substringAfter("private fun askForTheNetwork()").substringBefore("private fun watchForTheDash(")
        assertTrue(ask.indexOf("joinsAtRequest = JoinTries.shared.totalStarted()") in 0 until ask.indexOf("cm.requestNetwork("))
        assertTrue("noteJoinsAreHeard()" in manager.substringAfter("override fun onAvailable(network: Network)").substringBefore("override fun onCapabilitiesChanged"))
        val never = manager.substringAfter("private fun neverBeganToJoin()").substringBefore("private fun rememberJoined(")
        assertTrue(never, "heard = runCatching { joinMemory?.joinsHeard == true }.getOrDefault(false)" in never)
        assertTrue(never, "began = JoinTries.shared.totalStarted() - joinsAtRequest" in never)
        assertTrue(never, "supplicantState.name == \"COMPLETED\" }.getOrDefault(true)" in never)
        assertTrue(never, "if (JoinTries.shared.totalStarted() == joinsAtRequest) return" in never)
        assertTrue(never, "joinMemory.joinsHeard = true" in never)
    }
}
