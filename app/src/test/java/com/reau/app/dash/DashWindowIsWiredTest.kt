package com.reau.app.dash

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The lines that wire [DashWindow], [WindowTurn] and [AccessPointPin] into the manager, which needs Android to run: read from the source. */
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
    fun `on Android 13 and newer every entry to these rules turns back at its first line`() {
        wifi.has("private val windowRules = DashWindow.applies(Build.VERSION.SDK_INT)")
        for (entry in listOf(
            "private fun heldForTheWindow(): Boolean {" to "if (!windowRules || asksFreely()) return false",
            "private fun watchTheWindow(request: Int) {" to "if (!windowRules) return",
            "private fun noteWindowEnd(tookMs: Long): Boolean {" to "if (!windowRules) return false",
            "private fun lookInThePause() {" to "if (!windowRules) return",
            "private fun recallApprovals() {" to "if (windowRules) runCatching {",
            "private fun noteTap() {" to "if (!windowRules || ",
            "private fun windowOver(byAndroid: Boolean = false) {" to "if (!windowRules ||",
        )) assertTrue(entry.first, wifi.between(entry.first, "\n    }").trimStart().startsWith(entry.second))
        wifi.between("private fun leftForTheWindow(): Boolean {", "\n    }").inOrder("if (heldFor != null) return true", "if (!windowRules) return false", "windowWaits()")
        assertEquals("the door before the request is this hold too", 1, Regex("""heldBehindTheLock\(address\)""").findAll(wifi).count())
        wifi.has(
            "private fun heldBehindTheLock(address: String?): Boolean = !requestTappable && !pin.approved(address) && heldForTheWindow()",
            "val address = if (windowRules) chooseAddress() else null",
            "if (requestFirstApproval || !windowRules) return timeoutForAttempt(everConnected, requestFirstApproval)",
            "if (windowRules) maxOf(requestWaitMs, RECONNECT_TIMEOUT) else RECONNECT_TIMEOUT",
            "if (windowRules) pin.connected(",
        )
        assertEquals("a hold is said in one place, for these versions alone", 1, Regex("""heldFor = why""").findAll(wifi).count())
    }

    @Test
    fun `every request passes the hold, and a network the phone has joined is not held`() {
        wifi.between("private fun requestNetwork()", "private fun heldForTheWindow").has("!heldForQuietDash() && !heldForTheWindow()")
        wifi.between("private fun heldForTheWindow(): Boolean {", "private fun isHeld(").inOrder(
            "if (callbackRegistered && !requestAnswered) {", "noteTap()", "windowOver()", "if (windowOpened()) gate.leftUp(seen = screenUsable())",
            "val why = if (findAlreadyConnectedDashNetwork() == null) windowHold() else null",
            "heldFor = null",
            "release()",
            "isHeld(why)",
            "if (waitsHere()) waitForTheDash() else endNotAsked(why)",
        )
        wifi.has(
            "asReconnection() || heldFor == WindowHold.SCANNING || heldFor == WindowHold.WORD || heldFor == WindowHold.LOCKED",
            "private fun stillHeld(): Boolean = findAlreadyConnectedDashNetwork() == null && isHeld(windowHold()) && waitsHere() && !lockedAtFirst()",
        )
    }

    @Test
    fun `the hold is told the scan, the screen, the other Wi-Fi and the phone's own join of this moment, and there is none with the radio off`() {
        wifi.between("private fun windowHold()", "private fun forgetRefusals").has(
            "if (!wifi.isWifiEnabled) return null", "facts.present == false && joinedOnce",
            "facts, byName = pendingPrefix || firstApprovalDue(), reconnection = everConnected, joining = joiningByItself(), watched = asReconnection(),",
            // Not with a list that says nothing: the dash may well be back, refusing, and each look would wipe the count of its refusals.
            "if (facts.present == false && gate.awayMs() >= DashStuck.GONE_AFTER_MS) forgetRefusals()",
        )
        wifi.between("private fun forgetRefusals() {", "private fun askFacts").has("DashStuck.Sighting.GONE)", "ladder.reset()")
        wifi.between("private fun askFacts(): AskFacts {", "private fun joiningByItself").has(
            "scan.presence(pendingSsid, pendingPrefix, lostAtUs)", "val tappable = screenUsable()",
            "windowOk = tappable && !gate.waiting() && !scan.scanOnItsWay()", "elsewhere = joins.probe.onAnotherWifi(pendingSsid, pendingPrefix)",
            "joinBegun = joinsBegun() != 0L",
        )
        wifi.between("private fun askFacts(): AskFacts {", "private fun joiningByItself").has(
            "elsewhere = elsewhere,", "scanAwaited = present != true && !elsewhere && scan.scanAwaited(),",
            "windowCame = joinsHeard() && joinsBegun() == 0L && scan.cameByItself(requestBegunAt),",
        )
        wifi.between("private fun joiningByItself(): Boolean {", "private fun waitForTheDash").has("if (!everConnected || (callbackRegistered && !requestAnswered)) return false")
        wifi.has("private fun screenUsable(): Boolean = screenOn() && !locked()")
        File("${main}dash/AssociationProbe.kt").readText().between("fun onAnotherWifi(", "\n    }").has(
            "?: return false", "info.supplicantState?.name == \"COMPLETED\" &&", "!AssociationInFlight.ofTheDash(",
        )
    }

    @Test
    fun `behind the lock the rider is told of the window that opens at the unlock, and of none under any other hold`() {
        wifi.between("private fun isHeld(why: WindowHold?): Boolean {", "\n    }").inOrder(
            "if (why == null) return false", "if (why != heldFor)", "heldFor = why", "windowUp.tell(why == WindowHold.LOCKED && worthTelling())",
        )
        // Said by the hold alone, which is looked at every half second: a word more after it would take the notice away.
        assertFalse(wifi.between("private fun heldForTheWindow(): Boolean {", "\n    }").contains("windowUp"))
    }

    @Test
    fun `with no Wi-Fi list the rider is told to tap Connect in the first minutes of an absence alone`() {
        wifi.has(
            "private fun tapWaited(): Boolean = (windowWaits() || (heldAtFirst && !everConnected && joinsBegun() == 0L && windowOpened())) && worthTelling()",
        )
        wifi.has("private fun worthTelling(): Boolean = !scan.read().isNullOrEmpty() || absence.pauseMs(MonotonicClock.nowMs()) == RECONNECT_DELAY")
    }

    @Test
    fun `a first approval is asked for at once, but not with the dash in sight and nobody to see its window`() {
        wifi.has(
            "private fun asksFreely(): Boolean = firstApprovalDue() && heldFor == null &&\n" +
                "        (screenUsable() || gate.unanswered() || scan.presence(pendingSsid, pendingPrefix, lostAtUs) != true)",
        )
    }

    @Test
    fun `a first connection held for the unlock is told once to whoever waits for it, and is under way from there on`() {
        wifi.has(
            "private fun lockedAtFirst(): Boolean = heldFor == WindowHold.LOCKED && !asReconnection()",
            "private fun asReconnection(): Boolean = everConnected || heldAtFirst",
        )
        wifi.between("private fun waitForTheDash() {", "reconnectJob = scope.launch {").inOrder(
            "val untilUnlocked = lockedAtFirst()", "if (untilUnlocked) {", "heldAtFirst = true",
            // The notice has its first minutes here too, counted from this moment.
            "absence.lost(MonotonicClock.nowMs())", "_state.value = WifiState(", "untilUnlocked = untilUnlocked,",
        )
        wifi.has("wantConnected, asReconnection(), _state.value.status, nowMs - reconnectActedMs, currentPauseMs(nowMs),")
        // Asked anew, or stopped by the radio, it is no more: the projection is then told of its end as of any first connection's.
        wifi.between("fun connect(ssid: String", "requestNetwork()").inOrder("everConnected    = false", "heldAtFirst      = false")
        wifi.between("private fun radioOffNoRequest(", "\n    }").inOrder(
            "endUnasked()", "everConnected = false", "windowUp.tell(false)",
        )
    }

    @Test
    fun `the rider who unlocks the phone to a window held for that is given the time to tap, and the projection's pause ends`() {
        wifi.between("private fun windowHold()", "private fun forgetRefusals").inOrder(
            "turn.hold(", "if (heldFor == WindowHold.LOCKED && facts.tappable) riderUnlocked(seen = facts.present == true)",
        )
        wifi.between("private fun riderUnlocked(seen: Boolean) {", "\n    }").inOrder(
            "heldFor = null", "if (!seen && unlockedAt != 0L) return", "unlockedAt = SystemClock.elapsedRealtime()", "DashSighting.sighted()",
        )
        wifi.has(
            "fun riderJustUnlocked(): Boolean = unlockedAt != 0L && SystemClock.elapsedRealtime() - unlockedAt < DashJoin.FIRST_APPROVAL_TIMEOUT_MS",
            "fun worthWaiting(): Boolean = (heldAtFirst && !everConnected && networkCallback != null) || riderJustUnlocked()",
        )
        File("${main}service/LiveSides.kt").readText().has(
            "{ wifi.reconnectUnderWay() }, worthWaiting = { wifi.worthWaiting() }, log = ",
        )
    }

    @Test
    fun `whether a tap is waited for goes from the manager to the projection, which does not stop by itself meanwhile`() {
        File("${main}service/LiveSides.kt").readText().has(
            "tapPending = { wifi.tapPending() },", "override val dashTapPending: Boolean get() = linkUp.tapPending",
        )
        File("${main}service/ProjectionService.kt").readText().has("override fun dashTapPending(): Boolean = sides?.dashTapPending ?: false")
    }

    @Test
    fun `REau is back in front when it got there after the last request was made, with the screen on and unlocked`() {
        wifi.has(
            "frontAtRequest = FrontNow.resumes",
            "private fun backInFront(): Boolean = FrontNow.cameBack(frontAtRequest) && screenUsable()",
            "private fun windowIsUp(): Boolean = callbackRegistered && !requestAnswered && windowWaits()",
            "private fun windowGone(): Boolean = windowIsUp() && backInFront()",
        )
        assertEquals("only a request's making sets the count", 1, Regex("""frontAtRequest = Front""").findAll(wifi).count())
        wifi.between("private fun windowHold()", "private fun forgetRefusals").inOrder(
            "if (!wifi.isWifiEnabled) return null", "if (gate.unanswered() && backInFront()) gate.gone()", "val facts = askFacts()", "turn.hold(",
        )
    }

    @Test
    fun `a window that is gone with nobody's answer is asked for anew, a moment later and only if it is still gone`() {
        wifi.between("private fun watchTheWindow(request: Int) {", "private fun windowIsUp").inOrder(
            "while (stillRequesting(request)) {",
            "if (heldFor != null && !out()) return@launch",
            "if (windowGone()) {", "delay(DashWindow.BACK_FOR_MS)", "if (askForTheWindowAgain(request)) return@launch",
            "val inVain = windowInVain(request, joined)", "windowUp.tell(waits)",
        )
        // Let go before the gate is told that nothing is left: the new request is then looked at as any other.
        wifi.between("private fun askForTheWindowAgain(request: Int): Boolean = synchronized(requestLock) {", "\n    }").inOrder(
            "val due = stillRequesting(request) && windowGone()", "if (due) {", "DashWindowLines.askedAgain(request)", "release()", "gate.gone()", "requestNetwork()",
        )
    }

    @Test
    fun `a window that waits for the tap with the dash switched off is let go, but not that of a first approval`() {
        wifi.between("private fun windowInVain(", "\n    }").inOrder(
            "= when {\n        joinedByItself(joined) -> DashWindowLines.joinedByItself(request)\n",
            "        !requestFirstApproval && windowIsUp() && turn.deserted(askFacts()) -> DashWindowLines.deserted(request)\n", "else -> null",
        )
    }

    @Test
    fun `under a window where Android looks for the dash no more REau does, with the rider there and not while a request is young`() {
        wifi.has("private fun androidLooks(): Boolean = scan.cameByItself(SystemClock.elapsedRealtime() - DashWindow.SCANS_STOP_MS)")
        wifi.between("private fun lookUnderTheWindow() {", "\n    }").inOrder(
            "if (!windowIsUp() || !screenUsable()) return",
            "val old = SystemClock.elapsedRealtime() - requestBegunAt > DashWindow.SCANS_STOP_MS",
            "if (old && !androidLooks()) scan.askForScan(DashWindow.scanEveryMs(awayMs = 0L))",
        )
    }

    @Test
    fun `a held first connection ends, and a held reconnection stays under way and asks as soon as nothing holds it`() {
        wifi.between("private fun waitForTheDash", "private fun endNotAsked").has(
            "error  = if (everConnected) context.getString(com.reau.app.R.string.dash_err_wifi_lost) else null",
            "reconnectActedMs = MonotonicClock.nowMs()", "while (reconnectDue(wantConnected, scheduledAt, requests) && stillHeld())",
            "if (reconnectDue(wantConnected, scheduledAt, requests)) requestNetwork()",
        )
        wifi.between("private fun endNotAsked", "private fun heldForQuietDash").has(
            "requests++", "val there = why != WindowHold.DASH_AWAY", "there -> Refusal.SEEN_NOT_JOINED", "joinedOnce -> Refusal.GONE_AFTER_JOIN",
            "dashVisible = there", "request = requests", "wantConnected = false", "request #\$requests is not made, only counted: \${why.words}",
        )
    }

    @Test
    fun `the address is chosen before the request out is let go, and named in the next`() {
        wifi.between("private fun askForTheNetwork() {", "private fun chooseAddress").inOrder(
            "chooseAddress()", "release()", "joinsAtRequest = JoinTries.shared.totalStarted()", "frontAtRequest = FrontNow.resumes",
            "val timeout = chooseTimeout()", "requestWaitMs = timeout", "if (useAlreadyConnectedNetwork() || heldBehindTheLock(address)) return",
            "dashNetworkRequest(address)", "cm.requestNetwork(request, cb, timeout)", "watchTheWindow(requests)",
        )
        wifi.between("private fun chooseAddress(): String? {", "private fun watchTheWindow").has(
            "requestTappable = facts.tappable", "turn.goes(facts, byName = pendingPrefix || firstApprovalDue())",
        )
        wifi.has("return turn.waitMs(requestTimeoutMs, heard = joinsHeard()).also { requestTimeoutMs = minOf(it, CONNECT_TIMEOUT) }")
        wifi.between("private fun dashNetworkRequest(", "private fun passphraseRefusedLine").has("?.let(specBuilder::setBssid)")
    }

    @Test
    fun `the window is up on Android 10 and by the name, or once Android scans for the address`() {
        wifi.between("private fun windowShown(): Boolean =", "\n\n").has(
            "Build.VERSION.SDK_INT == DashWindow.ALWAYS_SHOWN_SDK || pin.out == null ||", "> requestBegunAt * MICROS_PER_MILLI",
        )
        wifi.between("private fun windowWaits(): Boolean {", "\n    }").has(
            "joinsHeard() && joinsBegun() == 0L", "return untapped && windowOpened()",
        )
        wifi.has("private fun windowOpened(): Boolean = !pin.outSilent && windowShown()")
        wifi.between("private fun watchTheWindow(request: Int) {", "private fun joinedByItself").has(
            "if (pin.outSilent) return windowUp.tell(false)", "while (stillRequesting(request)) {", "windowUp.tell(waits)",
        )
    }

    @Test
    fun `no window is told of in the pause or the hold after a request, when none is out`() {
        // The state stays REQUESTING there and the request's number does not change, so the watch of its window goes on looking.
        wifi.between("private fun watchTheWindow(request: Int) {", "private fun joinedByItself").inOrder(
            "val out = { callbackRegistered && !requestAnswered }",
            "val waits = out() && tapWaited()",
            "windowUp.tell(waits)",
            "if (waits && !out()) windowUp.tell(false)", "lookUnderTheWindow()", "delay(DashWindow.NOTICE_AFTER_MS)",
        )
        wifi.between("override fun onUnavailable() {", "noteWindowEnd(tookMs)").has("callbackRegistered = false")
    }

    @Test
    fun `what was approved before this process is known before the first request, and what is approved now is kept once the projection was told`() {
        wifi.between("fun connect(ssid: String", "private fun recallApprovals").inOrder("recallApprovals()", "requestNetwork()")
        // With a list that has no dash the air is looked at before the address of the last try goes out again.
        wifi.between("fun connect(ssid: String", "private fun recallApprovals").inOrder(
            "pausedAt         = SystemClock.elapsedRealtime()",
            "if (windowRules && scan.presence(ssid, prefixMatch, lostAtUs) == false) scan.askForScan(DashWindow.scanEveryMs(awayMs = 0L))", "requestNetwork()",
        )
        wifi.between("private fun recallApprovals() {", "\n    }").has("joinMemory?.let { ApprovedAddresses.shared.recall(it.joinedPoints) }")
        wifi.between("private fun recallApprovals() {", "\n    }").has("if (windowRules) runCatching { joinMemory?.let { LeftWindow.shared.recall(it.windowLeft) } }")
        wifi.between("private fun keepApprovals() {", "\n    }").inOrder(
            "if (!windowRules || memory == null) return", "ApprovedAddresses.shared.points()",
            "runCatching { if (memory.joinedPoints != points) memory.joinedPoints = points }",
        )
        wifi.between("override fun onAvailable(network: Network) {", "override fun onCapabilitiesChanged").inOrder(
            "tellTheDashIsUp(asked = true)", "WifiState(status = WifiConnStatus.CONNECTED", "onNetworkAvailable?.invoke()", "keepApprovals()",
        )
    }

    @Test
    fun `a request that ended under its window is no refusal of the dash's`() {
        wifi.between("override fun onUnavailable() {", "val early = ").has("val byTheWindow = noteWindowEnd(tookMs)")
        wifi.between("private fun retryAfterUnavailable(", "private fun lookInThePause").inOrder(
            "if (!byTheWindow) noteFailedTry()", "lookInThePause()", "scheduleReconnect()",
        )
        wifi.between("private fun noteWindowEnd(", "private fun windowEnd(").inOrder(
            "val waited = windowWaits()",
            "!pin.outSilent && !requestFirstApproval && wifi.isWifiEnabled", "if (end != null) {", "gate.ended(end)", "} else if (windowOpened()) {", "gate.leftUp()",
            "return waited || end != null",
        )
        wifi.between("private fun windowEnd(", "private fun firstApprovalDue").has(
            "tookMs, requestWaitMs,", "tappable = requestTappable && screenUsable()", "val shown = windowShown()", "surelyShown = shown",
            "noneCame = !shown && !scan.read().isNullOrEmpty()",
        )
    }

    @Test
    fun `the pause after a request that brought no list has a scan of REau's, the screen off and the pauses short, or with none of Android's since the last`() {
        wifi.between("private fun lookInThePause() {", "\n    }").inOrder(
            "val since = pausedAt", "pausedAt = SystemClock.elapsedRealtime()", "if (windowShown()) return",
            "val short = absence.pauseMs(MonotonicClock.nowMs()) == RECONNECT_DELAY",
            "if ((short && !screenOn()) || !scan.cameByItself(since)) scan.askForScan(DashWindow.scanEveryMs(awayMs = 0L))",
        )
        // The first pause is counted from the rider's start or the loss, and a first connection that ends has its pause too: the projection's.
        wifi.between("fun connect(ssid: String", "\n    }").inOrder("pausedAt         = SystemClock.elapsedRealtime()", "requestNetwork()")
        wifi.between("private fun linkLost(lost: Network) {", "watchAfterLoss()").inOrder("pausedAt = SystemClock.elapsedRealtime()", "scheduleReconnect()")
        wifi.between("private fun giveUpAfterUnavailable(", "\n    }").inOrder("wantConnected = false", "lookInThePause()")
        File("${main}dash/DashScan.kt").readText().has(
            "DashWindow.looksByItself(newestStamp(read().orEmpty()), sinceMs, scanAskedMs.takeIf { scanTaken })",
        )
    }

    @Test
    fun `the dash's network ends every wait and notice, its loss keeps the address, and the switch-off forgets it`() {
        wifi.between("override fun onAvailable(network: Network) {", "clearStuck()").inOrder("DashWindowLines.joined", "tellTheDashIsUp(asked = true)")
        wifi.between("private fun useAlreadyConnectedNetwork()", "clearStuck()").has("tellTheDashIsUp(asked = false)")
        wifi.between("private fun tellTheDashIsUp(asked: Boolean) {", "private fun verifyJoinedLater").has(
            "pin.connected(asked,", "gate.up()", "heldFor = null", "unlockedAt = 0L", "windowUp.tell(false)", "dashAway.tell(null)",
        )
        wifi.between("private fun release() {", "// ── Android <12").inOrder("if (network != null) pin.lost(", "network = null")
        wifi.between("private fun linkLost(lost: Network) {", "watchAfterLoss()").inOrder("pin.lost(", "requestWaitMs = RECONNECT_TIMEOUT", "network = null")
        wifi.between("fun disconnect()", "private fun requestNetwork").has("pin.forget()", "gate.reset()", "turn.over()", "windowUp.tell(false)", "dashAway.tell(null)")
    }

    @Test
    fun `the window of a request is judged once, when it is over and before the next address is chosen, and what is known of it is the app's`() {
        wifi.has("private val gate = WindowGate(LeftWindow.shared, SystemClock::elapsedRealtime)")
        wifi.between("private fun windowOver(byAndroid: Boolean = false) {", "\n    }").inOrder(
            "if (!windowRules || windowJudged == requests) return", "\n        windowJudged = requests", "if (!windowOpened()) return",
            "val covered = usable && FrontNow.frontMs >= DashWindow.BACK_FOR_MS",
            // Ended early with the phone locked, and not at an address Android may join with no window: a tap that led to no join.
            "gate.left.over(tapped(gaveUp = byAndroid && !usable && endedEarly()), seen = usable && !covered, covered = covered)",
        )
        wifi.between("private fun tapped(gaveUp: Boolean): Boolean? = when {", "\n    }").inOrder(
            "pin.outScans && pin.approved(pin.out) -> false",
            "gaveUp || joinsBegun() > 0L -> true",
            // Android looks for the dash every 10 s until the tap, and one for a dash that has gone begins no join.
            "else -> if (joinsHeard() && androidLooks()) false else null",
        )
        wifi.between("private fun endedEarly(): Boolean =", "private fun windowEnd(").has(
            "DashWindow.cutShort(MonotonicClock.nowMs() - requestStartMs, requestWaitMs) && wifi.isWifiEnabled && !pin.approved(pin.out)",
        )
        wifi.between("override fun onAvailable(network: Network) {", "clearStuck()").inOrder("windowOver()", "tellTheDashIsUp(asked = true)")
        wifi.between("override fun onUnavailable() {", "override fun onLosing(").inOrder(
            "if (!wantConnected) return",
            "windowOver(byAndroid = true)",
            "noteTap()",
        )
        wifi.between("private fun release() {", "// ── Android <12").inOrder("if (callbackRegistered && !requestAnswered) windowOver()", "callbackRegistered = false")
    }

    @Test
    fun `a window that may be left is kept for the next process, after the request that needs the tap is out and once the image waits for nothing`() {
        wifi.between("private fun keepWindowLeft(left: Boolean) {", "\n    }").inOrder(
            "if (!windowRules || memory == null) return", "runCatching { if (memory.windowLeft != left) memory.windowLeft = left }",
        )
        wifi.between("private fun askForTheNetwork() {", "} catch (e: Exception) {").inOrder(
            "cm.requestNetwork(request, cb, timeout)", "watchTheWindow(requests)", "if (!pin.approved(pin.out)) keepWindowLeft(true)",
        )
        wifi.between("override fun onAvailable(network: Network) {", "override fun onCapabilitiesChanged(").inOrder(
            "tellTheDashIsUp(asked = true)", "onNetworkAvailable?.invoke()", "keepApprovals()", "keepWindowLeft(gate.unanswered())",
        )
    }

    @Test
    fun `the loss watch leaves a held request, one under its window and one that scans by itself, unless it asks for the wrong address`() {
        wifi.has("if (stillLost() && !leftForTheWindow() && refileForSighting(hold)) requestNetwork()")
        wifi.between("private fun leftForTheWindow(): Boolean {", "\n    }").has(
            "reconnectJob?.isActive != true && callbackRegistered && !requestAnswered",
            // On a phone whose joins are not heard an open window is never known to be tapped, so it always waits for the rider.
            "requestOut && (pin.outScans || windowWaits() || (!joinsHeard() && windowOpened()) || (!pin.outSilent && windowMayBeUp()))",
            "return byTheWindow && !turn.outdated(askFacts(), byName = pendingPrefix)",
        )
    }

    @Test
    fun `a request that ends, or is let go, with the phone joining the dash under it notes the tap, before anything else is made of it`() {
        wifi.between("private fun noteTap() {", "\n    }").has(
            "if (!windowRules || joinsBegun() == 0L) return", "requestJoins.over()", "pin.noteTap(joins.probe.joiningAt(SystemClock.elapsedRealtime()))",
        )
        wifi.between("override fun onUnavailable() {", "override fun onLosing(").inOrder("if (!wantConnected) return", "noteTap()", "noteWindowEnd(tookMs)")
        File("${main}dash/AssociationProbe.kt").readText().has("flight.look(state, ofTheDash, nowMs, info.bssid)")
        // The looks that remember it go on for as long as the window waits, in a first connection as in the watch after the loss.
        wifi.between("suspend fun tick() {", "\n        }").inOrder("delay(DashJoin.WATCH_PERIOD_MS)", "probe.look(pendingSsid, pendingPrefix, SystemClock.elapsedRealtime())")
    }

    @Test
    fun `the phone going back to another of its networks under a request is not taken for the rider's tap`() {
        wifi.has("private fun joinsBegun(): Long = requestJoins.begun { joins.probe.whose(pendingSsid, pendingPrefix) }")
        wifi.between("private fun askForTheNetwork() {", "cm.requestNetwork(").inOrder("release()", "requestJoins = RequestJoins(JoinTries.shared::totalStarted)")
        wifi.between("private fun windowEnd(tookMs: Long): WindowEnd? {", "\n    }").has("joinsBegun = joinsBegun(), tappable")
        File("${main}dash/AssociationProbe.kt").readText().between("fun whose(", "\n    }").inOrder(
            "if (!AssociationInFlight.counts(info?.supplicantState?.name)) return null", "val dash = AssociationInFlight.ofTheDash(info?.ssid, info?.bssid,",
            "return if (dash) true else false.takeIf { AssociationInFlight.ofAnother(info?.ssid, pendingSsid, pendingPrefix) }",
        )
    }

    @Test
    fun `an end that Android tells late says nothing of the request made since`() {
        wifi.between("override fun onUnavailable() {", "if (!wantConnected) return").inOrder(
            "synchronized(requestLock) {", "if (networkCallback !== this) return", "callbackRegistered = false",
        )
        // Its window and the tap are judged before anybody can make another request, whose window and address are not theirs.
        wifi.between("override fun onUnavailable() {", "\n            }\n").inOrder(
            "synchronized(requestLock) {", "callbackRegistered = false", "if (!wantConnected) return", "windowOver(byAndroid = true)", "noteTap()",
        )
    }

    @Test
    fun `a first connection's request that is left to the rider is asked anew for a dash at another address, but not over a tap`() {
        wifi.between("private suspend fun leaveForTheRider(", "private fun askElsewhere").inOrder(
            "while (stillRequesting(request)) {", "repeat((DashWindow.NOTICE_AFTER_MS / DashJoin.WATCH_PERIOD_MS).toInt()) { joins.tick() }",
            "if (windowIsUp() && turn.outdated(askFacts(), byName = pendingPrefix)) return askElsewhere(request)",
        )
        wifi.between("private fun askElsewhere(request: Int): Unit = synchronized(requestLock) {", "\n    }").inOrder(
            "if (stillRequesting(request) && windowIsUp()) {", "DashWindowLines.elsewhere(request)", "requestNetwork()",
        )
    }

    @Test
    fun `a dash the phone joined by itself under Android's window is taken, however long the request may wait`() {
        wifi.between("private fun watchTheWindow(request: Int) {", "private fun joinedByItself").inOrder(
            "val inVain = windowInVain(request, joined)", "if (inVain != null) {", "return@launch requestNetwork()", "windowUp.tell(waits)",
        )
        wifi.between("private fun joinedByItself(", "\n    }").has("hasLocalAddress(joined)", "return !hold.holds(up, SystemClock.elapsedRealtime()).holds && up")
        wifi.between("private suspend fun takeWhatNobodyAnswered(", "\n    }").inOrder(
            "val out = networkCallback", "while (wantConnected && requests == request && answeredRequest != request) {",
            "if (networkCallback !== out) return", "if (joinedByItself(joined)) return requestNetwork()",
        )
        wifi.between("override fun onAvailable(network: Network) {", "tellTheDashIsUp").has("answeredRequest = requests")
    }

    @Test
    fun `the old Android path waits for the address and looks again before it says connected`() {
        val polling = wifi.between("private fun startAndroid11SsidPolling()", "private suspend fun takeWhatNobodyAnswered")
        polling.substring(polling.indexOf("waitForLocalAddress(activeNetwork)").coerceAtLeast(0)).inOrder(
            "waitForLocalAddress(activeNetwork)",
            "if (!wantConnected || requests != request) return@launch",
            "network = activeNetwork",
            "tellTheDashIsUp(asked = false)",
            "WifiState(status = WifiConnStatus.CONNECTED",
            "return@launch takeWhatNobodyAnswered(request)",
        )
        wifi.between("private suspend fun waitForLocalAddress", "private fun findAlreadyConnectedDashNetwork").has(
            "while (!hasLocalAddress(joined) && waited < LOCAL_ADDRESS_WAIT_MS)", "DashWindow.hasLocalAddress(",
        )
        wifi.has("private const val LOCAL_ADDRESS_WAIT_MS = 3_000L")
    }

    @Test
    fun `a scan is asked for at most once in the time given, and one that Android refused is not waited for`() {
        val scan = File("${main}dash/DashScan.kt").readText()
        scan.between("fun askForScan(everyMs: Long, nowMs: Long = SystemClock.elapsedRealtime()): Boolean {", "\n    }").has(
            "if (scanAskedMs?.let { nowMs - it < everyMs } != true) {", "scanAskedMs = nowMs", "scanTaken = runCatching { wifi.startScan() }.getOrDefault(false)",
        )
        scan.has("scanTaken && scanAskedMs?.let { nowMs - it < DashWindow.SCAN_WAIT_MS } == true")
    }

    @Test
    fun `the list of a scan that REau asked for is waited for until it comes, for 10 s at most, and not once a join has cut it`() {
        val scan = File("${main}dash/DashScan.kt").readText()
        scan.between("fun askForScan(everyMs: Long, nowMs: Long = SystemClock.elapsedRealtime()): Boolean {", "\n    }").inOrder(
            "joinsWhenAsked = JoinTries.shared.totalStarted()", "wifi.startScan()",
        )
        scan.between("fun scanAwaited(nowMs: Long = SystemClock.elapsedRealtime()): Boolean = ", "\n\n").inOrder(
            "scanOnItsWay(nowMs) &&", "JoinTries.shared.totalStarted() == joinsWhenAsked &&",
            "newestStamp(read().orEmpty()) <= (scanAskedMs ?: 0L) * MICROS_PER_MILLI",
        )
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
        val logged = wifi.lines().filter { "RideDiagnostics" in it || "Log." in it || "DashWindowLines." in it }
        assertFalse(logged.any { "\$address" in it || "bssid" in it.lowercase() || "oints" in it || Regex("""pin\.out\b(?! != null)""") in it })
    }
}
