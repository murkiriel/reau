package com.reau.app.dash

import com.reau.app.OnAPhone
import com.reau.app.service.DashLink
import com.reau.app.service.Phase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** [DashWifiManager] on a phone made of stand-ins ([TestPhone]): what it asks of Android and what it tells, as the rider, the dash and the scans come and go. */
@RunWith(OnAPhone::class)
class DashWifiManagerOnAPhoneTest {
    /** A dash that REau knows at an address that the rider has not approved: each request for it opens Android's window. */
    private fun unapproved() = TestMemory(joinedPoints = emptyList())

    /** The phone joined another dash, at this one's address: a request for this one is a first approval. */
    private fun anotherDash() = TestMemory(joinedSsid = "RE_TEST_000009")

    private fun TestPhone.locks() = apply { locked = true }

    private fun TestPhone.unlocks() {
        locked = false
        pass(LOOK)
    }

    // ── Which request is held ──

    @Test
    fun `Android 13 is asked at once, with the dash away and the phone locked`() {
        val phone = TestPhone(sdk = 33).locks()
        phone.dash = null
        phone.scan()
        phone.connect()
        assertEquals(1, phone.asks.size)
    }

    @Test
    fun `Android 12 is not asked for a dash that is not in the list, and the start ends`() {
        val phone = TestPhone(sdk = 32)
        phone.dash = null
        phone.scan()
        phone.connect()
        assertEquals(0, phone.asks.size)
        assertEquals(WifiConnStatus.ERROR, phone.state.status)
    }

    @Test
    fun `a first approval is asked for whether the dash is in the list or not`() {
        val phone = TestPhone(memory = TestMemory.empty())
        phone.dash = null
        phone.scan()
        phone.connect()
        assertEquals(DashJoin.FIRST_APPROVAL_TIMEOUT_MS, phone.asked?.timeoutMs)
    }

    @Test
    fun `a first approval with the dash in the list waits for the phone to be unlocked, and is asked for as it is`() {
        val phone = TestPhone(memory = TestMemory.empty()).locks()
        phone.connect()
        phone.pass(MINUTE)
        assertEquals(0, phone.asks.size)
        phone.unlocks()
        assertEquals(1, phone.asks.size)
        assertNull("by the name alone", phone.asked?.address)
    }

    @Test
    fun `a first approval does not wait behind the lock with the dash not in the list`() {
        val phone = TestPhone(memory = TestMemory.empty()).locks()
        phone.dash = null
        phone.scan()
        phone.connect()
        assertNotNull(phone.asked)
    }

    @Test
    fun `a first approval does not wait behind the lock with a window left there already`() {
        val phone = TestPhone(memory = TestMemory.empty().apply { windowLeft = true }).locks()
        phone.connect()
        assertNotNull(phone.asked)
    }

    @Test
    fun `a first approval that waits goes on waiting when it is asked for anew, with the dash gone from the list too`() {
        val phone = TestPhone(memory = TestMemory.empty()).locks()
        phone.connect()
        phone.dash = null
        phone.scan()
        phone.connect()
        assertEquals(0, phone.asks.size)
    }

    @Test
    fun `a first approval waits behind the lock also at an address that was approved, which its request does not name`() {
        val phone = TestPhone(memory = anotherDash()).locks()
        phone.connect()
        phone.pass(MINUTE)
        assertEquals(0, phone.asks.size)
    }

    // ── A first connection that waits for the rider ──

    @Test
    fun `a first connection that waits for the rider says so once, and is under way from there on`() {
        val phone = TestPhone(memory = unapproved()).locks()
        phone.start()
        assertEquals("the projection's own clock goes on", 1, phone.failures.size)
        assertTrue(phone.state.untilUnlocked)
        phone.pass(MINUTE)
        assertTrue(phone.manager.reconnectUnderWay())
        phone.start()
        phone.pass(MINUTE)
        phone.unlocks()
        assertEquals("the start that joined it asked for nothing anew", 1, phone.asks.size)
    }

    /** What is heard of the window of a first approval begun with the phone locked, which is unlocked after [lockedMs]; [then] is what the projection does next. */
    private fun heardOfTheWindow(lockedMs: Long, then: TestPhone.() -> Unit = {}): List<Boolean> {
        val phone = TestPhone(memory = anotherDash()).locks()
        val heard = ArrayList<Boolean>()
        phone.link.onFirstJoin { heard += it }
        phone.start()
        phone.start()
        phone.pass(lockedMs)
        assertEquals("asked for, and then left to the unlocking", listOf(true, false), heard)
        phone.unlocks()
        phone.then()
        assertEquals("one request, whoever listens", 1, phone.asks.size)
        return heard
    }

    @Test
    fun `whoever waits for the window of a first connection hears that it comes as the phone is unlocked`() {
        assertEquals("with a try waiting", listOf(true, false, true), heardOfTheWindow(lockedMs = 5_000))
        assertEquals("with that try over, from the next one", listOf(true, false, true), heardOfTheWindow(lockedMs = MINUTE) { start() })
    }

    @Test
    fun `a first connection that comes to wait for the rider only after a scan says so then`() {
        val phone = TestPhone(memory = unapproved(), scans = false).locks()
        phone.connect()
        assertFalse(phone.state.untilUnlocked)
        phone.pass(TestPhone.SCAN_MS + LOOK)
        assertTrue(phone.state.untilUnlocked)
    }

    @Test
    fun `a first connection asked for anew says again that it waits for the rider`() {
        val phone = TestPhone(memory = unapproved()).locks()
        phone.connect()
        phone.pass(MINUTE)
        phone.connect()
        assertTrue(phone.state.untilUnlocked)
    }

    @Test
    fun `a request is worth waiting for past the usual time only if the rider was waited for`() {
        val phone = TestPhone(memory = unapproved())
        phone.connect()
        assertNotNull(phone.asked)
        assertFalse(phone.manager.worthWaiting())
    }

    @Test
    fun `a first connection that waits for the rider goes on through an ignition cycle, and asks as he comes`() {
        val phone = TestPhone(memory = unapproved()).locks()
        phone.start()
        phone.pass(6 * MINUTE)
        phone.dash = null
        phone.pass(5 * MINUTE)
        assertTrue("nobody has to begin it again", phone.manager.reconnectUnderWay())
        phone.dash = TestPhone.THERE
        phone.pass(MINUTE)
        phone.unlocks()
        assertEquals(TestPhone.THERE, phone.asked?.address)
    }

    @Test
    fun `the scans for a first connection that waits for the rider space out as those of a reconnection`() {
        val phone = TestPhone(memory = unapproved()).locks()
        phone.connect()
        phone.dash = null
        phone.pass(10 * MINUTE)
        phone.scansAsked.clear()
        phone.pass(15 * MINUTE)
        assertEquals(20, phone.scansAsked.size)
    }

    // ── The rider unlocks the phone ──

    /** A reconnection for which Android's window opens, with the phone's location off, held behind the lock. */
    private fun heldWithNoList(): TestPhone {
        val phone = TestPhone(memory = unapproved())
        phone.hadJoinedByItself()
        phone.location = false
        phone.locks().pass(MINUTE)
        assertEquals(0, phone.asks.size)
        return phone
    }

    @Test
    fun `the projection is told once that the rider is there`() {
        val phone = TestPhone(memory = unapproved()).locks()
        phone.connect()
        phone.pass(MINUTE)
        assertEquals(0, phone.sightings)
        phone.unlocks()
        phone.pass(MINUTE)
        assertEquals(1, phone.sightings)
    }

    @Test
    fun `with no Wi-Fi list only the first unlocking of an absence gives the rider time to tap`() {
        val phone = heldWithNoList()
        phone.unlocks()
        assertTrue(phone.manager.riderJustUnlocked())
        phone.locks().pass(MINUTE)
        phone.unlocks()
        assertEquals("asked for at each of them all the same", 2, phone.asks.size)
        phone.pass(MINUTE + 1)
        assertFalse(phone.manager.riderJustUnlocked())
        assertEquals("the projection is told to look now at the first alone", 1, phone.sightings)
    }

    @Test
    fun `with no Wi-Fi list the first unlocking of another absence counts again`() {
        val phone = heldWithNoList()
        phone.unlocks()
        phone.beginsToJoin()
        phone.isJoined()
        phone.pass(MINUTE)
        assertEquals(WifiConnStatus.CONNECTED, phone.state.status)
        assertFalse("he has nothing to tap", phone.manager.riderJustUnlocked())
        phone.locks()
        phone.loses()
        phone.pass(MINUTE)
        phone.unlocks()
        assertTrue(phone.manager.riderJustUnlocked())
    }

    @Test
    fun `with the dash in the list each unlocking gives the rider time to tap`() {
        val phone = TestPhone(memory = unapproved())
        phone.hadJoinedByItself()
        repeat(2) {
            phone.locks().pass(15 * MINUTE)
            phone.unlocks()
        }
        assertEquals(2, phone.sightings)
    }

    @Test
    fun `the phone's Wi-Fi switched off just after the unlocking ends the wait at once, and the dash is asked for as it is on again`() {
        val phone = heldWithNoList()
        phone.start()
        phone.unlocks()
        phone.radio = false
        phone.refuses()
        phone.pass(6 * SECOND)
        assertEquals(1, phone.failures.size)
        phone.radio = true
        phone.start()
        assertEquals(2, phone.asks.size)
    }

    @Test
    fun `a connection lost with the phone's Wi-Fi off is under way no more, also one that began behind the lock`() {
        val phone = TestPhone(memory = unapproved()).locks()
        phone.connect()
        phone.unlocks()
        phone.connects()
        phone.pass(10 * SECOND)
        phone.radio = false
        phone.loses()
        phone.pass(6 * SECOND)
        assertFalse(phone.manager.reconnectUnderWay())
    }

    // ── The phone's Wi-Fi off and on again ──

    @Test
    fun `the phone's Wi-Fi on again ends the pause between two requests, also the long one of a dash that has been away`() {
        for (away in listOf(MINUTE, 5 * MINUTE)) {
            val phone = TestPhone(sdk = 33).apply { hadConnected() }
            phone.dash = null
            phone.scan()
            phone.pass(away)
            phone.passUntil { phone.asked != null }
            val before = phone.asks.size
            phone.switchesWifi(on = false)
            phone.pass(2 * SECOND)
            phone.switchesWifi(on = true)
            phone.pass(0)
            assertEquals(before + 1, phone.asks.size)
        }
    }

    @Test
    fun `the projection and the manager both hear that the phone's Wi-Fi is on again, whichever first, and one request goes out`() {
        // Within the manager's own pause it is the manager's, and the projection waits for it; with that pause over nobody but the projection asks.
        val cases = listOf(2 * SECOND to RECONNECT_TIMEOUT, MINUTE to JoinRules.CONNECT_TIMEOUT)
        for (sdk in listOf(30, 33)) for (lateMs in listOf(0L, 100L)) for ((offMs, givenMs) in cases) {
            val phone = TestPhone(sdk)
            val projection = TestProjection(phone, lateMs)
            phone.pass(SECOND)
            phone.connects()
            phone.pass(10 * SECOND)
            assertEquals(DashLink.READY, projection.dash)
            projection.losesTheDash()
            phone.pass(5 * MINUTE)
            phone.passUntil { phone.asked != null }
            phone.switchesWifi(on = false)
            phone.pass(offMs)
            val before = phone.asks.size
            phone.switchesWifi(on = true)
            phone.pass(9 * SECOND)
            val case = "Android $sdk, off for $offMs ms, the projection told $lateMs ms late"
            assertEquals(case, before + 1, phone.asks.size)
            assertEquals(case, givenMs, phone.asked?.timeoutMs)
        }
    }

    @Test
    fun `whoever waits for a reconnection hears at once that the phone's Wi-Fi is off`() {
        val phone = TestPhone(sdk = 33).apply { hadConnected() }
        phone.start()
        phone.switchesWifi(on = false)
        phone.pass(5 * SECOND)
        assertEquals(1, phone.failures.size)
        phone.switchesWifi(on = true)
        phone.start()
        assertNotNull(phone.asked)
    }

    @Test
    fun `behind the lock the rider is told no more to tap Connect once the phone's Wi-Fi is off`() {
        val phone = TestPhone(memory = unapproved())
        phone.hadJoinedByItself()
        phone.locks().pass(6 * SECOND)
        assertTrue(phone.toldToTap)
        phone.switchesWifi(on = false)
        phone.pass(LOOK)
        assertFalse(phone.toldToTap)
        phone.switchesWifi(on = true)
        phone.start()
        phone.pass(30 * SECOND)
        assertTrue("the window waits for him again", phone.toldToTap)
    }

    // ── The projection's stopping by itself ──

    /** The dash that the phone had joined by itself is back only after nineteen minutes away, with twenty the most that the projection waits for it. */
    private fun TestPhone.projectsWithTheDashLongAway(): TestProjection {
        beginsToJoin()
        isJoined()
        val projection = TestProjection(this)
        pass(MINUTE)
        assertEquals(DashLink.READY, projection.dash)
        projection.losesTheDash()
        pass(19 * MINUTE)
        assertEquals(Phase.RUNNING, projection.phase)
        dash = TestPhone.HERE
        pass(30 * SECOND)
        assertNotNull(asked)
        return projection
    }

    @Test
    fun `the projection does not stop by itself under the window of a dash that is back`() {
        val phone = TestPhone(memory = unapproved())
        val projection = phone.projectsWithTheDashLongAway()
        phone.pass(3 * MINUTE)
        assertEquals(Phase.RUNNING, projection.phase)
        phone.connects()
        phone.pass(SECOND)
        assertEquals(DashLink.READY, projection.dash)
    }

    @Test
    fun `the projection stops by itself as ever with that window left behind the lock, or for a dash that went again`() {
        for (leaves in listOf<TestPhone.() -> Unit>({ locked = true }, { dash = null })) {
            val phone = TestPhone(memory = unapproved())
            val projection = phone.projectsWithTheDashLongAway()
            phone.leaves()
            phone.pass(3 * MINUTE)
            assertEquals(Phase.STOPPED, projection.phase)
        }
    }

    /** The dash was lost and is in the list, and REau asks for it. */
    private fun TestPhone.askedForAtOnce() = apply {
        passUntil { asked != null }
        scan()
    }

    @Test
    fun `a tap is waited for under a window in the rider's hand, for a dash in the list, and on Android 10 to 12 alone`() {
        val phone = TestPhone(memory = unapproved()).apply { hadJoinedByItself() }.askedForAtOnce()
        assertTrue(phone.manager.tapPending())
        phone.locked = true
        assertFalse("nobody sees it", phone.manager.tapPending())
        phone.locked = false
        phone.dash = null
        phone.scan()
        assertNotNull(phone.asked)
        assertFalse("the dash went", phone.manager.tapPending())

        assertFalse("no window", TestPhone().apply { hadConnected() }.askedForAtOnce().manager.tapPending())
        val newer = TestPhone(sdk = 33, memory = unapproved()).apply { hadJoinedByItself() }.askedForAtOnce()
        assertFalse(newer.manager.tapPending())
    }

    // ── What the rider is told ──

    @Test
    fun `behind the lock the rider is told to tap Connect if the dash is there, and that it is away if it is not`() {
        val phone = TestPhone(memory = unapproved())
        phone.hadJoinedByItself()
        phone.locks().pass(6 * SECOND)
        assertTrue(phone.toldToTap)
        phone.dash = null
        phone.pass(2 * MINUTE)
        assertFalse(phone.toldToTap)
        assertNotNull(phone.toldAway)
    }

    @Test
    fun `with no Wi-Fi list the rider is told to tap Connect in the first minutes of an absence, behind the lock`() {
        val phone = TestPhone(memory = unapproved())
        phone.hadJoinedByItself()
        phone.location = false
        phone.locks().pass(2 * MINUTE)
        assertTrue(phone.toldToTap)
        phone.pass(2 * MINUTE)
        assertFalse(phone.toldToTap)
        assertEquals("the window is held for him all the same", 0, phone.asks.size)
    }

    @Test
    fun `with no Wi-Fi list a first connection too tells the rider to tap Connect for some minutes alone`() {
        val phone = TestPhone(memory = unapproved(), scans = false).locks()
        phone.location = false
        phone.connect()
        phone.pass(2 * MINUTE)
        assertTrue(phone.toldToTap)
        phone.pass(2 * MINUTE)
        assertFalse(phone.toldToTap)
    }

    @Test
    fun `with the dash in the list the rider is told to tap Connect for as long as it takes`() {
        val phone = TestPhone(memory = unapproved())
        phone.hadJoinedByItself()
        phone.locks().pass(20 * MINUTE)
        assertTrue(phone.toldToTap)
    }

    @Test
    fun `under the window the rider is told to tap Connect until the phone joins the dash, not another Wi-Fi`() {
        val phone = TestPhone(memory = unapproved())
        phone.connect()
        phone.pass(15 * SECOND)
        assertTrue(phone.toldToTap)
        phone.goesToAnotherWifi()
        phone.pass(15 * SECOND)
        assertTrue(phone.toldToTap)
        phone.isJoinedToNone()
        phone.beginsToJoin()
        phone.pass(5 * SECOND)
        assertFalse(phone.toldToTap)
    }

    @Test
    fun `the rider told to tap Connect on the lock screen goes on being told under the window, on a phone that never joined a dash too`() {
        val phone = TestPhone(memory = TestMemory.empty()).locks()
        phone.connect()
        phone.pass(MINUTE)
        assertTrue(phone.toldToTap)
        phone.unlocks()
        phone.pass(MINUTE)
        assertTrue("the window is still up", phone.toldToTap)
        phone.beginsToJoin()
        phone.pass(5 * SECOND)
        assertFalse("he has tapped it", phone.toldToTap)
    }

    @Test
    fun `with no Wi-Fi list the rider is told of the window too in the first minutes alone`() {
        val phone = TestPhone(sdk = 29, memory = unapproved())
        phone.hadJoinedByItself()
        phone.location = false
        phone.pass(3 * MINUTE)
        assertTrue(true in phone.tells)
        phone.tells.clear()
        phone.pass(5 * MINUTE)
        assertTrue("windows still open", phone.asks.last().atMs > phone.time.nowMs - 2 * MINUTE)
        assertFalse(true in phone.tells)
    }

    @Test
    fun `the rider who closed the window is told nothing more of it`() {
        val phone = TestPhone(sdk = 29, memory = unapproved())
        phone.hadJoinedByItself()
        phone.location = false
        repeat(60) { if (!phone.toldToTap) phone.pass(SECOND) }
        assertTrue(phone.toldToTap)
        phone.refuses()
        phone.pass(20 * SECOND)
        assertEquals(listOf(true, false), phone.tells)
    }

    // ── A window with nothing to connect to, or nothing left to do ──

    @Test
    fun `a network that the phone joined by itself under the window is taken`() {
        val phone = TestPhone(sdk = 32, memory = unapproved())
        phone.connect()
        phone.pass(10 * SECOND)
        phone.beginsToJoin()
        phone.pass(TestPhone.JOIN_MS)
        phone.isJoined()
        phone.pass(20 * SECOND)
        assertEquals(WifiConnStatus.CONNECTED, phone.state.status)
        assertNull("its window goes", phone.asked)
    }

    @Test
    fun `the window of a dash that was switched off is let go after a minute`() {
        val phone = TestPhone(memory = unapproved())
        phone.connect()
        phone.pass(15 * SECOND)
        phone.dash = null
        phone.pass(MINUTE)
        assertNotNull(phone.asked)
        phone.pass(MINUTE)
        assertNull(phone.asked)
        assertEquals("the projection's own retries come back to it", WifiConnStatus.ERROR, phone.state.status)
    }

    @Test
    fun `the window of a first approval stays for its whole time, with the dash switched off too`() {
        val phone = TestPhone(memory = anotherDash())
        phone.connect()
        phone.dash = null
        phone.pass(DashJoin.FIRST_APPROVAL_TIMEOUT_MS - SECOND)
        assertTrue(phone.asks.single().out)
    }

    @Test
    fun `the window that the rider has tapped stays, with the dash switched off too`() {
        val phone = TestPhone(memory = unapproved())
        phone.connect()
        phone.pass(15 * SECOND)
        phone.beginsToJoin()
        phone.dash = null
        phone.pass(2 * MINUTE)
        assertTrue(phone.asks.single().out)
    }

    // ── Android's word that REau gave up, in the place of the next window ──

    /** A window that nobody answers, until REau lets go of its request: the dash has started again at another address. */
    private fun TestPhone.losesItsWindow(behindTheLock: Boolean = false) = apply {
        connect()
        pass(20 * SECOND)
        val ask = asked!!
        dash = TestPhone.THERE
        scan()
        locked = behindTheLock
        passUntil { !ask.out }
    }

    @Test
    fun `the next window is not asked for before the rider has had the time to tap Android's word away`() {
        for (sdk in listOf(29, 30, 32)) {
            val phone = TestPhone(sdk, unapproved()).losesItsWindow()
            phone.pass(8 * SECOND)
            assertNull(phone.asked)
            assertFalse("there is no window", phone.toldToTap)
            assertTrue("but his tap is still what is missing", phone.manager.tapPending())
            phone.pass(3 * SECOND)
            assertEquals(TestPhone.THERE, phone.asked?.address)
        }
    }

    @Test
    fun `Android's word is waited out as well for a dash that was switched off, and is back at another address within seconds`() {
        for (sdk in listOf(30, 32)) {
            val phone = TestPhone(sdk, unapproved()).apply { hadJoinedByItself() }
            phone.passUntil { phone.asked != null }
            phone.dash = null
            phone.passUntil { phone.asked == null }
            phone.dash = TestPhone.THERE
            phone.scan()
            phone.pass(8 * SECOND)
            assertNull(phone.asked)
            phone.pass(3 * SECOND)
            assertEquals(TestPhone.THERE, phone.asked?.address)
        }
    }

    @Test
    fun `a window that went behind the lock delays no other`() {
        val phone = TestPhone(memory = unapproved()).losesItsWindow(behindTheLock = true)
        assertNull(phone.asked)
        phone.unlocks()
        assertNotNull(phone.asked)
    }

    @Test
    fun `with REau back in front Android's word is gone, and the next window is asked for`() {
        val phone = TestPhone(memory = unapproved()).losesItsWindow()
        phone.reauInFront(true)
        phone.pass(LOOK)
        assertNotNull(phone.asked)
    }

    @Test
    fun `Android's word is in the way of no address that was approved, on Android 10 too`() {
        val approvedThere = TestMemory(joinedPoints = listOfNotNull(NetNotes.apFingerprint(TestPhone.THERE)))
        for (sdk in listOf(29, 30)) assertEquals(TestPhone.THERE, TestPhone(sdk, approvedThere).losesItsWindow().asked?.address)
    }

    // ── REau's own scans under the window ──

    @Test
    fun `REau looks for the dash under a window where Android looks no more`() {
        val phone = TestPhone(sdk = 29)
        phone.scans = false
        phone.pass(25 * SECOND)
        phone.connect()
        phone.pass(20 * SECOND)
        assertEquals("the request may still have a scan of its own", 0, phone.scansAsked.size)
        phone.pass(10 * SECOND)
        assertEquals(1, phone.scansAsked.size)
    }

    @Test
    fun `REau does not look for the dash under a window where Android does, behind the lock, nor once the rider has tapped it`() {
        val phone = TestPhone(memory = unapproved())
        phone.connect()
        phone.pass(2 * MINUTE)
        assertEquals("Android looks", 0, phone.scansAsked.size)
        phone.locks().pass(MINUTE)
        assertEquals("nobody is there", 0, phone.scansAsked.size)
        phone.scans = false
        phone.unlocks()
        phone.beginsToJoin()
        phone.pass(MINUTE)
        assertEquals("a scan would cut the join", 0, phone.scansAsked.size)
        assertNotNull(phone.asked)
    }

    // ── What is known of a window once its request is over ──

    /** The rider comes back to REau and waits there. */
    private fun TestPhone.comesBack() {
        reauInFront(false)
        reauInFront(true)
        pass(5 * SECOND)
    }

    @Test
    fun `the phone going back to another Wi-Fi under the window is no tap in it`() {
        val phone = TestPhone(memory = unapproved())
        phone.connect()
        phone.pass(15 * SECOND)
        phone.goesToAnotherWifi()
        phone.pass(15 * SECOND)
        phone.comesBack()
        assertEquals("asked for anew", 2, phone.asks.size)
        assertEquals("the window has its button", DashWindow.SWALLOWED_WAIT_MS, phone.asked?.timeoutMs)
    }

    /** How long the request is given that follows one whose window was over behind the lock, [lockedMs] after the rider went away, once he is back in REau. */
    private fun waitAfterAWindowBehindTheLock(phone: TestPhone, lockedMs: Long): Int? {
        phone.connect()
        phone.pass(phone.asked!!.timeoutMs - lockedMs)
        phone.locks().pass(lockedMs)
        phone.unlocks()
        phone.comesBack()
        phone.connect()
        phone.pass(10 * SECOND)
        return phone.asked?.timeoutMs
    }

    @Test
    fun `a window that nobody tapped, by Android's scans, leaves no doubt behind the lock`() {
        assertEquals(DashWindow.TAP_WAIT_MS, waitAfterAWindowBehindTheLock(TestPhone(memory = unapproved()), lockedMs = 10 * SECOND))
    }

    @Test
    fun `a window that may have been tapped, as Android looked for the dash no more, is one to doubt`() {
        assertEquals(DashWindow.SWALLOWED_WAIT_MS, waitAfterAWindowBehindTheLock(TestPhone(memory = unapproved()), lockedMs = MINUTE))
    }

    @Test
    fun `on a phone whose joins are not heard a window behind the lock is always one to doubt`() {
        val phone = TestPhone(memory = unapproved().apply { joinsHeard = false })
        assertEquals(DashWindow.SWALLOWED_WAIT_MS, waitAfterAWindowBehindTheLock(phone, lockedMs = 10 * SECOND))
    }

    @Test
    fun `a request that ends in the middle of the join that the rider's tap began leaves its address approved`() {
        val phone = TestPhone(memory = unapproved())
        phone.connect()
        phone.pass(15 * SECOND)
        phone.beginsToJoin()
        phone.pass(5 * SECOND)
        phone.refuses()
        phone.isJoinedToNone()
        phone.locks().connect()
        assertEquals("with no need of him", TestPhone.HERE, phone.asked?.address)
    }

    /** How long each request is given in the first [ms] of an absence, with the phone in the rider's pocket and the dash in a list that Android makes at each second in which it [looks]. */
    private fun TestPhone.waitsInThePocket(ms: Long, looks: TestPhone.() -> Boolean): List<Int> {
        hadConnected()
        locks()
        takesScans = false
        pass(SECOND)
        scan()
        val before = asks.size
        repeat((ms / SECOND).toInt()) {
            if (looks()) scan()
            pass(SECOND)
        }
        return asks.drop(before).map { it.timeoutMs }
    }

    @Test
    fun `behind the lock an address that Android lets in no more is asked for by the minute, once its windows show`() {
        val waits = TestPhone().waitsInThePocket(2 * MINUTE) { asked != null }
        assertEquals(listOf(10_000, 10_000, DashWindow.SWALLOWED_WAIT_MS, DashWindow.SWALLOWED_WAIT_MS), waits)
    }

    @Test
    fun `behind the lock a list from before the request shows no window of it`() {
        assertEquals(List(5) { 10_000 }, TestPhone().waitsInThePocket(MINUTE) { false })
    }

    @Test
    fun `behind the lock no window shows on a phone whose joins are not heard`() {
        val waits = TestPhone().waitsInThePocket(MINUTE) {
            memory.joinsHeard = false
            asked != null
        }
        assertEquals(List(5) { 10_000 }, waits)
    }

    private companion object {
        const val SECOND = 1_000L
        const val LOOK = 1_000L
        const val MINUTE = 60_000L
    }
}
