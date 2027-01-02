package com.reau.app.service

import com.reau.app.dash.WifiConnStatus
import com.reau.app.dash.WifiState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test

/**
 * The link to the bike's Wi-Fi tells whether the network it is about to ask for was never approved by the rider AND the dash
 * is in the last scan (Android's dialog is really expected), and that it is joined; the screen's hint follows. With the bike
 * off or out of reach no dialog ever comes, so the hint is not told (the 18/10 phone session waited minutes for it).
 */
class WifiDashLinkUpFirstJoinTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val wifi = MutableStateFlow(WifiState())
    private val told = mutableListOf<Boolean>()

    private class Pairing(
        override val joinedSsid: String?,
        override var ssid: String = "RE_AB12_345678",
        var dashInScan: Boolean = true,
        override var scanReadable: Boolean = true,
        override var enteredName: String? = null,
    ) : WifiDashLinkUp.Pairing {
        override val ssidPrefix = "RE_"
        override val password = "secret"
        override fun remember(ssid: String) { this.ssid = ssid }
        val asked = mutableListOf<Pair<String, Boolean>>()

        @Volatile var freshened = 0
        override fun freshenScan() { freshened++ }
        override fun seenInScan(wanted: String, isPrefix: Boolean): Boolean {
            asked += wanted to isPrefix
            return dashInScan
        }
    }

    private val connects = mutableListOf<Pair<String, Boolean>>()
    private val logged = mutableListOf<String>()
    private val failed = mutableListOf<String>()

    private fun linkUp(pairing: Pairing) = WifiDashLinkUp(
        scope, wifi, { null }, { ssid, _, prefix -> connects += ssid to prefix }, {}, pairing,
    ).also { up ->
        up.onFirstJoin { told += it }
        up.joining = WifiDashLinkUp.Joining(log = { logged += it })
    }

    private fun WifiDashLinkUp.go() = start({ _, _ -> }, { failed += it })

    @After
    fun tearDown() = scope.cancel()

    @Test
    fun `a dash never joined from here is announced as a first approval before it is asked for`() {
        linkUp(Pairing(joinedSsid = "")).start({ _, _ -> }, {})

        assertEquals(listOf(true), told)
    }

    @Test
    fun `a dash never joined that the scan does not see is not announced, the dialog will not come`() {
        linkUp(Pairing(joinedSsid = "", dashInScan = false)).start({ _, _ -> }, {})

        assertEquals(listOf(false), told)
    }

    @Test
    fun `while the dash never approved is waited for, new lists of networks are asked for`() {
        val waiting = Pairing(joinedSsid = "", dashInScan = false)
        val up = linkUp(waiting).also { it.sightingPollMs = 10 }
        up.go()
        repeat(500) { if (waiting.freshened < 3) Thread.sleep(10) }
        assertTrue("asked ${waiting.freshened} times", waiting.freshened >= 3)
        up.stop()
        Thread.sleep(100)
        val then = waiting.freshened
        Thread.sleep(200)
        assertEquals("not once the projection is off", then, waiting.freshened)

        val there = Pairing(joinedSsid = "", dashInScan = true)
        linkUp(there).also { it.sightingPollMs = 10 }.go()
        val approved = Pairing(joinedSsid = "RE_AB12_345678", dashInScan = false)
        linkUp(approved).also { it.sightingPollMs = 10 }.go()
        Thread.sleep(200)
        assertEquals("the request is out: Android looks by itself", 0, there.freshened)
        assertEquals("approved before: nothing of this", 0, approved.freshened)
    }

    @Test
    fun `the phone asks for the lists at the pace shared with the screen, and only where the list may be read`() {
        val sides = java.io.File("src/main/java/com/reau/app/service/LiveSides.kt").readText()
        assertTrue(sides.contains("if (PhonePlace.mayScan(context)) com.reau.app.dash.ScanPace.ask(context, onlyIfDue = true)"))
    }

    @Test
    fun `the hint comes with the next request once the scan sees the dash`() {
        val pairing = Pairing(joinedSsid = "", dashInScan = false)
        val up = linkUp(pairing)
        up.start({ _, _ -> }, {})

        pairing.dashInScan = true
        up.start({ _, _ -> }, {})

        assertEquals(listOf(false, true), told)
    }

    @Test
    fun `the scan is asked about the exact name when it is known and the prefix when it is not`() {
        val known = Pairing(joinedSsid = "")
        linkUp(known).start({ _, _ -> }, {})
        assertEquals(listOf("RE_AB12_345678" to false), known.asked)

        val unknown = Pairing(joinedSsid = "", ssid = "")
        linkUp(unknown).start({ _, _ -> }, {})
        assertEquals(listOf("RE_" to true), unknown.asked)
    }

    @Test
    fun `a dash joined before does not even look at the scan`() {
        val pairing = Pairing(joinedSsid = "RE_AB12_345678")
        linkUp(pairing).start({ _, _ -> }, {})

        assertEquals(emptyList<Pair<String, Boolean>>(), pairing.asked)
    }

    @Test
    fun `a dash joined before is not a first approval`() {
        linkUp(Pairing(joinedSsid = "RE_AB12_345678")).start({ _, _ -> }, {})

        assertEquals(listOf(false), told)
    }

    @Test
    fun `without a memory of joins nothing is announced as a first approval`() {
        linkUp(Pairing(joinedSsid = null)).start({ _, _ -> }, {})

        assertEquals(listOf(false), told)
    }

    @Test
    fun `another dash than the one joined is a first approval`() {
        linkUp(Pairing(joinedSsid = "RE_OTHER_000001")).start({ _, _ -> }, {})

        assertEquals(listOf(true), told)
    }

    @Test
    fun `joining the network ends the first approval`() {
        val up = linkUp(Pairing(joinedSsid = ""))
        up.start({ _, _ -> }, {})

        wifi.value = WifiState(WifiConnStatus.CONNECTED, ssid = "RE_AB12_345678")

        assertEquals(listOf(true, false), told)
    }

    @Test
    fun `a refusal leaves the first approval standing for the next try`() {
        val up = linkUp(Pairing(joinedSsid = ""))
        up.start({ _, _ -> }, {})

        wifi.value = WifiState(WifiConnStatus.ERROR, ssid = "RE_AB12_345678", error = "no")

        assertEquals(listOf(true), told)
    }

    @Test
    fun `a Wi-Fi already up is no first approval and clears any hint left`() {
        wifi.value = WifiState(WifiConnStatus.CONNECTED, ssid = "RE_AB12_345678")

        linkUp(Pairing(joinedSsid = "")).start({ _, _ -> }, {})

        assertEquals(listOf(false), told)
    }

    // ── the request that opens Android's dialog waits for a sighting of the dash ─────────────────────────────────

    @Test
    fun `a first approval with the dash not in the recent scan asks Android for nothing and fails at once`() {
        linkUp(Pairing(joinedSsid = "", dashInScan = false)).go()

        assertEquals(emptyList<Pair<String, Boolean>>(), connects)
        assertEquals(listOf(WifiDashLinkUp.DASH_NOT_SEEN_YET), failed)
        assertEquals(DashLink.DROPPED, WifiDashLinkUp.linkAfterFailure(failed.single()))
    }

    @Test
    fun `the request of the first approval goes out on the retry that finds the dash in the scan`() {
        val pairing = Pairing(joinedSsid = "", dashInScan = false)
        val up = linkUp(pairing)
        up.go()
        up.go()

        pairing.dashInScan = true
        up.go()

        assertEquals(listOf("RE_AB12_345678" to false), connects)
        assertEquals(2, failed.size)
        assertEquals(listOf(false, false, true), told)
    }

    @Test
    fun `a dash unknown by name is not asked for by the prefix before it is seen either`() {
        val pairing = Pairing(joinedSsid = "", ssid = "", dashInScan = false)
        val up = linkUp(pairing)
        up.go()
        assertEquals(emptyList<Pair<String, Boolean>>(), connects)

        pairing.dashInScan = true
        up.go()
        assertEquals(listOf("RE_" to true), connects)
    }

    @Test
    fun `with no list to see the dash in, the name the rider typed is asked for, once a Ligar`() {
        val up = linkUp(Pairing(joinedSsid = "", dashInScan = false, scanReadable = false))
        up.go()
        assertEquals("the location refused and the whole name typed: Android is asked", listOf("RE_AB12_345678" to false), connects)
        assertEquals("and the screen says that Android will ask", listOf(true), told)

        wifi.value = WifiState(WifiConnStatus.ERROR, ssid = "RE_AB12_345678", error = "no device found")
        up.go()
        assertEquals("the retries open no other window over the phone", 1, connects.size)
        assertEquals(WifiDashLinkUp.DASH_NOT_SEEN_YET, failed.last())
        assertEquals(listOf(true, false), told)
    }

    private fun refused() {
        wifi.value = WifiState(WifiConnStatus.ERROR, ssid = "RE_", error = "no device found")
    }

    @Test
    fun `a name typed with the projection on is asked for once it stops changing, never half typed`() {
        val pairing = Pairing(joinedSsid = "", ssid = "", dashInScan = false, scanReadable = false)
        val up = linkUp(pairing)
        up.go()
        for (halfTyped in listOf("RE_A", "RE_AB12")) {
            pairing.ssid = halfTyped
            up.go()
        }
        pairing.ssid = "RE_AB12_345678"
        up.go()
        assertEquals("no window over the keyboard", emptyList<Pair<String, Boolean>>(), connects)

        up.go()
        assertEquals("the same name twice in a row: it is whole", listOf("RE_AB12_345678" to false), connects)
        refused()
        up.go()
        assertEquals("and then the silent wait", 1, connects.size)
    }

    @Test
    fun `a name the rider is done with is asked for at the very next start, one still being typed is not`() {
        val pairing = Pairing(joinedSsid = "", ssid = "", dashInScan = false, scanReadable = false)
        val up = linkUp(pairing)
        up.go()

        pairing.ssid = "RE_AB12"
        pairing.enteredName = "RE_ZZ99_000000"
        up.go()
        assertTrue("half typed, and the name done with is another: nothing is asked", connects.isEmpty())

        pairing.ssid = "RE_AB12_345678"
        pairing.enteredName = "RE_AB12_345678"
        up.go()
        assertEquals("done with it: asked at once, by the whole name", listOf("RE_AB12_345678" to false), connects)

        up.go()
        assertEquals("and only once", 1, connects.size)
    }

    @Test
    fun `a wrong name put right is asked for too, and so is the same name at the next Ligar`() {
        val pairing = Pairing(joinedSsid = "", ssid = "RE_AB12_34567", dashInScan = false, scanReadable = false)
        val up = linkUp(pairing)
        up.go()
        refused()
        pairing.ssid = "RE_AB12_345678"
        up.go()
        up.go()
        assertEquals(listOf("RE_AB12_34567" to false, "RE_AB12_345678" to false), connects)

        refused()
        up.stop()
        up.go()
        assertEquals("switched off and on: asked again, at once", 3, connects.size)
    }

    @Test
    fun `with no list and no whole name nothing is asked by the beginning of the name`() {
        linkUp(Pairing(joinedSsid = "", ssid = "", dashInScan = false, scanReadable = false)).go()

        assertEquals(emptyList<Pair<String, Boolean>>(), connects)
        assertEquals(listOf(WifiDashLinkUp.DASH_NOT_SEEN_YET), failed)
    }

    @Test
    fun `the phone says whether the list comes by the permission and its own Location switch`() {
        val place = java.io.File("src/main/java/com/reau/app/service/PhonePlace.kt").readText()
        assertEquals(1, Regex("mayScan\\(context\\) && context\\.getSystemService\\(LocationManager::class\\.java\\)\\?\\.isLocationEnabled != false").findAll(place).count())
        val sides = java.io.File("src/main/java/com/reau/app/service/LiveSides.kt").readText()
        assertEquals(1, Regex("override val scanReadable: Boolean get\\(\\) = PhonePlace\\.listComes\\(context\\)").findAll(sides).count())
    }

    @Test
    fun `a network already approved is asked for with the dash out of the scan, as always`() {
        val pairing = Pairing(joinedSsid = "RE_AB12_345678", dashInScan = false)
        linkUp(pairing).go()

        assertEquals(listOf("RE_AB12_345678" to false), connects)
        assertEquals(emptyList<String>(), failed)
        assertEquals(emptyList<Pair<String, Boolean>>(), pairing.asked)
    }

    @Test
    fun `without a memory of joins the request goes out whatever the scan says`() {
        linkUp(Pairing(joinedSsid = null, dashInScan = false)).go()

        assertEquals(listOf("RE_AB12_345678" to false), connects)
        assertEquals(emptyList<String>(), failed)
    }

    @Test
    fun `waiting for the dash is told to the log once per wait, not at every retry`() {
        val pairing = Pairing(joinedSsid = "", dashInScan = false)
        val up = linkUp(pairing)
        repeat(3) { up.go() }
        assertEquals(1, logged.size)

        pairing.dashInScan = true
        up.go()
        pairing.dashInScan = false
        up.go()

        assertEquals("a new wait after the request went out is told again", 2, logged.size)
    }

    @Test
    fun `a first approval waiting for the dash tells the projection as soon as the scan sees it`() {
        val pairing = Pairing(joinedSsid = "", dashInScan = false)
        val up = linkUp(pairing).also { it.sightingPollMs = 20 }
        val sighted = java.util.concurrent.CountDownLatch(1)
        com.reau.app.dash.DashSighting.listener = { sighted.countDown() }
        try {
            up.go()
            assertEquals(listOf(WifiDashLinkUp.DASH_NOT_SEEN_YET), failed)
            assertEquals("nothing yet: the dash is not in the scan", 1L, sighted.count)
            pairing.dashInScan = true
            assertEquals("the news came", true, sighted.await(2, java.util.concurrent.TimeUnit.SECONDS))
        } finally {
            com.reau.app.dash.DashSighting.listener = null
            up.stop()
        }
    }

    @Test
    fun `no news once the wait is over, a dash already approved is asked for as always`() {
        val pairing = Pairing(joinedSsid = "RE_AB12_345678", dashInScan = false)
        val up = linkUp(pairing).also { it.sightingPollMs = 20 }
        var told = 0
        com.reau.app.dash.DashSighting.listener = { told++ }
        try {
            up.go()
            Thread.sleep(200)
            assertEquals(0, told)
            assertEquals(listOf("RE_AB12_345678" to false), connects)
        } finally {
            com.reau.app.dash.DashSighting.listener = null
            up.stop()
        }
    }

    // ── whether a start may have Android ask the rider, looked at before anything starts ─────────────────────────

    @Test
    fun `a window may come for a dash never joined from here, seen or not, and for another dash`() {
        assertTrue(linkUp(Pairing(joinedSsid = "")).mayAsk)
        assertTrue(linkUp(Pairing(joinedSsid = "", ssid = "", dashInScan = false)).mayAsk)
        assertTrue(linkUp(Pairing(joinedSsid = "RE_OTHER_000001")).mayAsk)
        assertTrue(linkUp(Pairing(joinedSsid = "", scanReadable = false)).mayAsk)
    }

    @Test
    fun `no window for a dash joined before, and the look asks Android for nothing`() {
        val pairing = Pairing(joinedSsid = "RE_AB12_345678")
        assertFalse(linkUp(pairing).mayAsk)
        assertFalse("the name forgotten by the pairing, but a dash joined", linkUp(Pairing(joinedSsid = "RE_AB12_345678", ssid = "")).mayAsk)
        assertFalse("no memory of joins, nothing assumed", linkUp(Pairing(joinedSsid = null)).mayAsk)

        assertEquals(emptyList<Pair<String, Boolean>>(), connects)
        assertEquals(emptyList<Boolean>(), told)
        assertEquals(emptyList<Pair<String, Boolean>>(), pairing.asked)
    }

    // ── the window asked for blind is asked once: the screen stops saying that REau keeps trying ─────────────────

    private fun spentBy(up: WifiDashLinkUp): MutableList<Boolean> = mutableListOf<Boolean>().also { said -> up.onAskSpent { said += it } }

    /** A link whose one blind request was refused and whose next start said so. */
    private fun spentLink(pairing: Pairing, up: WifiDashLinkUp = linkUp(pairing)): WifiDashLinkUp {
        up.go()
        refused()
        up.go()
        return up
    }

    @Test
    fun `Try again asks once more, and a window closed again goes back to nothing left to ask`() {
        val pairing = Pairing(joinedSsid = "", dashInScan = false, scanReadable = false)
        val up = linkUp(pairing)
        val spent = spentBy(up)
        spentLink(pairing, up)

        assertTrue(up.askAgain())
        assertEquals("the tap itself asks nothing: the start that follows does", 1, connects.size)
        up.go()
        assertEquals(List(2) { "RE_AB12_345678" to false }, connects)

        refused()
        repeat(3) { up.go() }
        assertEquals("never again by itself", 2, connects.size)
        assertEquals(listOf(false, true, false, true, true, true), spent)
    }

    @Test
    fun `a tap with a request under way, or with nothing spent, changes nothing`() {
        val up = linkUp(Pairing(joinedSsid = "", dashInScan = false, scanReadable = false))
        assertFalse("before the first start", up.askAgain())
        up.go()
        assertFalse("the window is up", up.askAgain())
        refused()
        up.go()

        assertTrue(up.askAgain())
        assertFalse("a second tap", up.askAgain())
        up.go()
        assertFalse("a tap during the request", up.askAgain())
        refused()
        up.go()

        assertEquals(2, connects.size)
    }

    @Test
    fun `the tap reaches only the projection that listens, and a late release leaves the next one's`() {
        var heard = 0
        val old: () -> Unit = { heard += 100 }
        val next: () -> Unit = { heard++ }
        com.reau.app.dash.DashAskAgain.listener = old
        com.reau.app.dash.DashAskAgain.listener = next
        com.reau.app.dash.DashAskAgain.release(old)
        com.reau.app.dash.DashAskAgain.tapped()
        com.reau.app.dash.DashAskAgain.release(next)
        com.reau.app.dash.DashAskAgain.tapped()

        assertEquals(1, heard)
    }

    @Test
    fun `a tap taken by a start that could not ask is not kept for a later one`() {
        var radio = true
        val pairing = Pairing(joinedSsid = "", dashInScan = false, scanReadable = false)
        val up = WifiDashLinkUp(scope, wifi, { null }, { ssid, _, prefix -> connects += ssid to prefix }, {}, pairing, { radio })
        spentLink(pairing, up)

        assertTrue(up.askAgain())
        radio = false
        up.go()
        radio = true
        repeat(2) { up.go() }

        assertEquals("no window on a timer", 1, connects.size)
        assertTrue("and the button works again", up.askAgain())
    }

    @Test
    fun `after the one blind request is refused, the starts say that nothing is asked again`() {
        val up = linkUp(Pairing(joinedSsid = "", dashInScan = false, scanReadable = false))
        val spent = spentBy(up)
        up.go()
        assertEquals("the window is up", listOf(false), spent)

        wifi.value = WifiState(WifiConnStatus.ERROR, ssid = "RE_AB12_345678", error = "cancelled")
        up.go()
        up.go()
        assertEquals(listOf(false, true, true), spent)
        assertEquals("nothing is left to ask, so no window is still to come", false, up.windowLater)

        up.stop()
        wifi.value = WifiState()
        up.go()
        assertEquals("switched on anew, it is asked again", listOf(false, true, true, false), spent)
        assertEquals(2, connects.size)
    }

    @Test
    fun `the location allowed after the blind request takes the spent back, the sighting will ask again`() {
        val pairing = Pairing(joinedSsid = "", dashInScan = false, scanReadable = false)
        val up = linkUp(pairing)
        val spent = spentBy(up)
        up.go()
        wifi.value = WifiState(WifiConnStatus.ERROR, ssid = "RE_AB12_345678", error = "cancelled")

        pairing.scanReadable = true
        up.go()

        assertEquals(listOf(false, false), spent)
    }

    @Test
    fun `with the list to see the dash in, or a dash approved, nothing is ever spent`() {
        for (pairing in listOf(Pairing(joinedSsid = ""), Pairing(joinedSsid = "", dashInScan = false), Pairing(joinedSsid = "RE_AB12_345678"))) {
            val up = linkUp(pairing)
            val spent = spentBy(up)
            up.go()
            wifi.value = WifiState(WifiConnStatus.ERROR, ssid = "RE_AB12_345678", error = "no")
            up.go()
            assertEquals(listOf(false, false), spent)
            up.stop()
            wifi.value = WifiState()
        }
    }

    @Test
    fun `with no name and no list to see the dash in, the starts say so until the name or the list comes`() {
        val pairing = Pairing(joinedSsid = "", ssid = "", dashInScan = false, scanReadable = false)
        val up = linkUp(pairing)
        val unseen = mutableListOf<Boolean>().also { said -> up.onNameUnseen { said += it } }
        up.go()
        up.go()
        assertEquals(listOf(true, true), unseen)

        pairing.scanReadable = true
        up.go()
        assertEquals("with the list, REau looks for it", false, unseen.last())

        pairing.scanReadable = false
        pairing.ssid = "RE_AB12_345678"
        up.go()
        assertEquals("with the name, Android can be asked", false, unseen.last())
    }

    @Test
    fun `a dash approved, or one the list is there for, is never said to be unseen`() {
        for (pairing in listOf(Pairing(joinedSsid = "", ssid = "", dashInScan = false), Pairing(joinedSsid = "RE_AB12_345678", ssid = "", scanReadable = false))) {
            val up = linkUp(pairing)
            val unseen = mutableListOf<Boolean>().also { said -> up.onNameUnseen { said += it } }
            up.go()
            assertEquals(listOf(false), unseen)
            up.stop()
            wifi.value = WifiState()
        }
    }

    // ── the link and the machine together: Android Auto waits for a window that only comes later ([AndroidAutoHold]) ─

    /** The projection switched on with this link, fed the way [LiveSides] feeds the machine. [underWay]: the Wi-Fi manager goes on by itself with what it was asked for, so the next tries join that. */
    private inner class Ride(private val pairing: Pairing, var radio: Boolean = true, underWay: Boolean = false, waitMs: Long = 30_000) {
        var state = Projection()
        val effects = mutableListOf<ProjectionEffect>()
        private val up = WifiDashLinkUp(scope, wifi, { null }, { ssid, _, prefix -> connects += ssid to prefix }, {}, pairing, { radio })

        init {
            up.joining = WifiDashLinkUp.Joining(underWay = { underWay }, waitMs = waitMs)
            up.onWifiRadio { say(ProjectionEvent.WifiRadio(it)) }
            up.onFirstJoin { say(ProjectionEvent.DashFirstJoin(it, later = up.windowLater)) }
            say(ProjectionEvent.Start)
            if (up.mayAsk) say(ProjectionEvent.FirstApprovalAhead)
            say(ProjectionEvent.Prepared)
            start()
        }

        fun say(event: ProjectionEvent) {
            val step = ProjectionMachine.step(state, event)
            state = step.state
            effects += step.effects
        }

        private fun start() = up.start({ _, _ -> }, { say(ProjectionEvent.DashChanged(WifiDashLinkUp.linkAfterFailure(it))) })

        /** The next try, with the Wi-Fi manager as it is by [then]: with nothing asked for, if nothing is said. */
        fun retry(then: WifiState = WifiState()) {
            wifi.value = then
            say(ProjectionEvent.DashRetryDue)
            start()
        }

        fun refuse(dashVisible: Boolean = false) {
            wifi.value = WifiState(WifiConnStatus.ERROR, ssid = pairing.ssid, error = "cancelled", dashVisible = dashVisible)
        }

        val windowLater get() = up.windowLater
        val androidAutoStarts get() = effects.count { it == ProjectionEffect.StartAndroidAuto }
        val limits get() = effects.filterIsInstance<ProjectionEffect.StartAndroidAutoHold>()
    }

    /** Held with nothing asked over two tries; [comes] brings the window on; its refusal starts Android Auto, once. The limit counts from the switch-on, and anew from the window. */
    private fun heldUntilTheWindow(ride: Ride, comes: () -> Unit) {
        ride.retry()
        assertEquals("nothing is asked yet", emptyList<Pair<String, Boolean>>(), connects)
        assertEquals("and Android Auto waits", 0, ride.androidAutoStarts)
        val limit = ProjectionEffect.StartAndroidAutoHold(AndroidAutoHold.LIMIT_MS)
        assertEquals("one limit, counted from the switch-on, however many tries ask nothing", listOf(limit), ride.limits)
        assertEquals(true, ride.state.aaHeld)

        comes()
        ride.retry()
        assertEquals("the window is asked for", 1, connects.size)
        assertEquals("and is not covered", 0, ride.androidAutoStarts)
        assertEquals(true, ride.state.dashFirstJoin)
        assertEquals("the window has the whole wait", listOf(limit, limit), ride.limits)

        ride.refuse()
        assertEquals(1, ride.androidAutoStarts)
        assertEquals("no other limit", 2, ride.limits.size)
    }

    @Test
    fun `the dash away at the switch-on holds Android Auto until the window has been answered`() {
        val pairing = Pairing(joinedSsid = "", dashInScan = false)
        heldUntilTheWindow(Ride(pairing)) { pairing.dashInScan = true }
    }

    @Test
    fun `the phone's Wi-Fi off at the switch-on holds Android Auto until the window has been answered`() {
        val ride = Ride(Pairing(joinedSsid = ""), radio = false)
        heldUntilTheWindow(ride) { ride.radio = true }
    }

    /** A first approval that was left behind the lock and then asked for, with the projection's next try waiting for its answer. */
    private fun askedAsThePhoneWasUnlocked(waitMs: Long = 30_000): Ride {
        val ride = Ride(Pairing(joinedSsid = ""), underWay = true, waitMs = waitMs)
        assertEquals(true, ride.state.dashFirstJoin)
        val held = WifiState(WifiConnStatus.REQUESTING, ssid = "RE_AB12_345678", untilUnlocked = true)
        wifi.value = held
        assertEquals("the try is over, the window is still to come", 0, ride.androidAutoStarts)
        assertEquals(true, ride.state.aaHeld)
        assertEquals("nobody is told to look for it yet", false, ride.state.dashFirstJoin)

        ride.retry(then = held)
        wifi.value = held.copy(untilUnlocked = false)
        assertEquals("the same request, not another", 1, connects.size)
        assertEquals("its window is up", 0, ride.androidAutoStarts)
        return ride
    }

    @Test
    fun `a first approval that waits for the phone to be unlocked holds Android Auto until its window has been answered`() {
        val ride = askedAsThePhoneWasUnlocked()
        ride.refuse(dashVisible = true)
        assertEquals(1, ride.androidAutoStarts)
        assertEquals("from the switch-on, from the window asked for at once, and from the unlocking", 3, ride.limits.size)
    }

    @Test
    fun `a request held again by another lock gives no new wait, and a try that ends with the window up does not uncover it`() {
        val ride = askedAsThePhoneWasUnlocked(waitMs = 1_000)
        assertEquals(3, ride.limits.size)
        Thread.sleep(2_500)
        assertEquals("the try ended by its own time and the window is still up", true, ride.state.aaHeld)
        assertEquals(0, ride.androidAutoStarts)

        val held = WifiState(WifiConnStatus.REQUESTING, ssid = "RE_AB12_345678", cause = "the phone is locked")
        repeat(3) { ride.retry(then = held) }
        assertEquals("no window comes of a request that is held", 3, ride.limits.size)
    }

    @Test
    fun `once the Wi-Fi came the unlocking is over, a reconnection that is late has no window to come`() {
        val ride = askedAsThePhoneWasUnlocked(waitMs = 1_000)
        wifi.value = WifiState(WifiConnStatus.CONNECTED, ssid = "RE_AB12_345678")
        ride.retry(then = WifiState(WifiConnStatus.REQUESTING, ssid = "RE_AB12_345678", cause = "the dash is away"))
        Thread.sleep(2_500)
        assertEquals(false, ride.windowLater)
    }

    @Test
    fun `a first approval that waited for the phone to be unlocked goes on holding Android Auto if the dash is gone by then`() {
        val ride = askedAsThePhoneWasUnlocked()
        ride.refuse(dashVisible = false)
        assertEquals("the window comes with the dash", 0, ride.androidAutoStarts)
        assertEquals(true, ride.state.aaHeld)
    }

    @Test
    fun `no name and no list holds Android Auto until the typed name is asked for`() {
        val pairing = Pairing(joinedSsid = "", ssid = "", dashInScan = false, scanReadable = false)
        heldUntilTheWindow(Ride(pairing)) {
            pairing.ssid = "RE_AB12_345678"
            pairing.enteredName = "RE_AB12_345678"
        }
    }

    @Test
    fun `the limit starts Android Auto with the window still to come, and no new wait is made after it`() {
        val pairing = Pairing(joinedSsid = "", dashInScan = false)
        val ride = Ride(pairing)

        ride.say(ProjectionEvent.AndroidAutoHoldOver)
        ride.retry()
        pairing.dashInScan = true
        ride.retry()

        assertEquals(1, ride.androidAutoStarts)
        assertEquals(false, ride.state.aaHeld)
        assertEquals(1, ride.limits.size)
    }

    @Test
    fun `once the Wi-Fi is up no window is still to come`() {
        val pairing = Pairing(joinedSsid = "", dashInScan = false)
        val up = linkUp(pairing)
        up.go()
        assertEquals(true, up.windowLater)

        wifi.value = WifiState(WifiConnStatus.CONNECTED, ssid = "RE_AB12_345678")
        up.go()

        assertEquals(false, up.windowLater)
    }

    @Test
    fun `a dash approved starts Android Auto at once, with the dash away or the Wi-Fi off`() {
        for (radio in listOf(true, false)) {
            val ride = Ride(Pairing(joinedSsid = "RE_AB12_345678", dashInScan = false), radio)

            assertEquals(ProjectionEffect.StartAndroidAuto, ride.effects[1])
            assertEquals(1, ride.androidAutoStarts)
            assertEquals(false, ride.state.aaHeld)
            assertEquals(false, ride.state.aaWindowLater)
            assertEquals(emptyList<ProjectionEffect.StartAndroidAutoHold>(), ride.limits)
            wifi.value = WifiState()
        }
    }
}
