package com.reau.app.dash

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The lines that wire [DashWindow] into the manager, which needs Android to run: read from the source. */
class DashWindowIsWiredTest {
    private val main = "src/main/java/com/reau/app/"
    private val wifi = File("${main}dash/DashWifiManager.kt").readText()

    private fun String.between(start: String, end: String): String {
        assertTrue("the anchor is gone: $start", contains(start))
        val rest = substringAfter(start)
        assertTrue("the end anchor is gone after '$start': $end", rest.contains(end))
        return rest.substringBefore(end)
    }

    private fun String.has(vararg lines: String) = lines.forEach { assertTrue(it, contains(it)) }

    private fun String.inOrder(vararg lines: String) {
        val at = lines.map { indexOf(it) }
        lines.zip(at).forEach { (line, i) -> assertTrue(line, i >= 0) }
        assertTrue("in this order: ${lines.toList()}", at == at.sorted())
    }

    @Test
    fun `the rules are for this phone's Android, and the request goes through the hold`() {
        wifi.has("private val windowRules = DashWindow.applies(Build.VERSION.SDK_INT)")
        wifi.between("private fun requestNetwork()", "private fun heldForTheWindow").has("!heldForQuietDash() && !heldForTheWindow()")
        wifi.between("private fun heldForTheWindow(): Boolean {", "private fun windowHold()").inOrder(
            "if (!windowRules || !wifi.isWifiEnabled || findAlreadyConnectedDashNetwork() != null) return false",
            "val why = windowHold()",
            "release()",
            "if (everConnected) waitForTheDash() else endNotAsked(why)",
        )
    }

    @Test
    fun `a dash not there is scanned for, and a held first connection ends while a reconnection waits under way`() {
        wifi.between("private fun windowHold()", "private fun waitForTheDash").has(
            "if (present == false) scan.askForScan()", "why == WindowHold.DASH_AWAY && joinedOnce",
        )
        wifi.between("private fun waitForTheDash", "private fun endNotAsked").has(
            "reconnectActedMs = MonotonicClock.nowMs()", "windowHold() != null", "findAlreadyConnectedDashNetwork() == null",
            "if (reconnectDue(wantConnected, scheduledAt, requests)) requestNetwork()",
        )
        wifi.between("private fun endNotAsked", "private fun heldForQuietDash").has(
            "requests++", "if (joinedOnce) Refusal.GONE_AFTER_JOIN else Refusal.NOT_FOUND", "request = requests", "wantConnected = false",
        )
    }

    @Test
    fun `the request names the address only on Android 10 to 12, told of the join under the last one`() {
        val ask = wifi.between("private fun askForTheNetwork() {", "private fun tellWhenTheWindowMayBeUp")
        ask.inOrder(
            "val joinBegun = JoinTries.shared.totalStarted() > joinsAtRequest",
            "joinsAtRequest = JoinTries.shared.totalStarted()",
            "val address = if (windowRules) {",
            "pin.choose(pendingPrefix, { scan.accessPoints(pendingSsid) }, nowUs, joinBegun)",
            "dashNetworkRequest(address)",
            "tellWhenTheWindowMayBeUp(requests)",
        )
        wifi.between("private fun dashNetworkRequest(", "private fun passphraseRefusedLine").has("?.let(specBuilder::setBssid)")
    }

    @Test
    fun `an unavailable request is judged for the window, and a join clears the waits`() {
        wifi.between("override fun onUnavailable() {", "val early = ").has("noteWindowEnd(tookMs)")
        wifi.between("private fun noteWindowEnd(", "private fun needsApproval").has("if (!windowRules) return", "tookMs, requestWaitMs,", "gate.ended(end)")
        wifi.between("val timeout = chooseTimeout()", "logRequestContext(timeout)").has("requestWaitMs = timeout")
        wifi.between("override fun onAvailable(network: Network) {", "clearStuck()").inOrder("DashWindowLines.joined", "tellTheDashIsUp()")
        wifi.between("private fun useAlreadyConnectedNetwork()", "clearStuck()").has("tellTheDashIsUp()")
        wifi.between("private fun tellTheDashIsUp() {", "private fun verifyJoinedLater").has(
            "pin.answered()", "gate.reset()", "heldFor = null", "windowUp.tell(false)", "dashAway.tell(null)",
        )
        wifi.between("fun disconnect()", "private fun requestNetwork").has("pin.forget()", "gate.reset()", "windowUp.tell(false)")
    }

    @Test
    fun `a longer wait with the screen unlocked, and the loss watch leaves a held or waiting request alone`() {
        wifi.has("if (windowRules && everConnected && screenUsable()) requestTimeoutMs = CONNECT_TIMEOUT")
        wifi.has("if (windowRules) maxOf(requestTimeoutMs, RECONNECT_TIMEOUT) else RECONNECT_TIMEOUT")
        wifi.has("if (stillLost() && !leftForTheWindow() && refileForSighting(hold)) requestNetwork()")
        wifi.between("private fun leftForTheWindow", "// ──").has("if (heldFor != null) return true", "!windowMayBeUp()) return false", "!pin.outdated(")
    }

    @Test
    fun `the old Android path waits for the address and looks again before it says connected`() {
        val polling = wifi.between("private fun startAndroid11SsidPolling()", "private suspend fun waitForLocalAddress")
        polling.substring(polling.indexOf("waitForLocalAddress(activeNetwork)").coerceAtLeast(0)).inOrder(
            "waitForLocalAddress(activeNetwork)",
            "if (!wantConnected || requests != request) return@launch",
            "network = activeNetwork",
            "tellTheDashIsUp()",
            "WifiState(status = WifiConnStatus.CONNECTED",
        )
        wifi.between("private suspend fun waitForLocalAddress", "private fun findAlreadyConnectedDashNetwork").has(
            "while (!hasLocalAddress(joined) && waited < LOCAL_ADDRESS_WAIT_MS)", "DashWindow.hasLocalAddress(",
        )
        wifi.has("private const val LOCAL_ADDRESS_WAIT_MS = 3_000L")
    }

    @Test
    fun `the two notices reach the screen, and no address is logged`() {
        File("${main}service/LiveSides.kt").readText().has(
            "windowNotices = { wifi.onWindowMayBeUp = it }", "awayNotices = { wifi.onDashAway = it }",
            "up.onWindowMayBeUp { report(ProjectionEvent.DashWindow(it)) }", "up.onDashAway { report(ProjectionEvent.DashAway(it)) }",
        )
        File("${main}ui/MainScreen.kt").readText().has(
            "if (p.headline == Headline.DASH_LOST && away != null) {", "resources.getString(R.string.dash_err_dash_gone, away)",
        )
        val logged = wifi.lines().filter { "RideDiagnostics" in it || "Log." in it }
        assertFalse(logged.any { "\$address" in it || "bssid" in it.lowercase() || "pin.out}" in it })
    }
}
