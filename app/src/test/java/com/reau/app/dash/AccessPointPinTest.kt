package com.reau.app.dash

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The address a request on Android 10 to 12 names ([AccessPointPin]), and whether a window may come of it. Every address is made up. */
class AccessPointPinTest {
    private val nowUs = 10_000_000_000L
    private val approvals = ApprovedAddresses()
    private var pin = AccessPointPin(30, approvals)

    private fun us(ageMs: Long) = nowUs - ageMs * 1_000

    private fun ap(address: String = DASH, level: Int = -50, ageMs: Long = 1_000) = ApSeen(address, level, us(ageMs))

    @Suppress("LongParameterList")
    private fun facts(
        vararg seen: ApSeen = arrayOf(ap()),
        present: Boolean? = true,
        tappable: Boolean = true,
        windowOk: Boolean = tappable,
        elsewhere: Boolean = false,
        joinBegun: Boolean = false,
    ) = AskFacts(seen.toList(), present, tappable, windowOk, elsewhere, joinBegun, nowUs)

    private fun choose(facts: AskFacts = facts()) = pin.choose(byName = false, facts)

    /** The dash's network came by a request that named [address], and went [agoMs] ago. */
    private fun connectedAndLost(address: String = DASH, agoMs: Long = 30_000) {
        choose(facts(ap(address)))
        pin.connected(asked = true, us(agoMs + 60_000)) { error("the request named the address") }
        pin.lost(us(agoMs))
    }

    @Test
    fun `with nothing scanned since the network went, the address the phone was on is asked for`() {
        connectedAndLost(OTHER)
        assertEquals("the list is empty", OTHER, choose(facts(seen = emptyArray(), present = null)))
        assertEquals("the list is from before the loss", OTHER, choose(facts(ap(ageMs = 20 * 60_000), present = null)))
        assertEquals("a scan after the loss has it elsewhere", DASH, choose(facts(ap(ageMs = 5_000), present = null)))
    }

    @Test
    fun `with no loss, the newest scan that has the dash gives the address, however old`() {
        assertEquals(DASH, choose(facts(ap(ageMs = 20 * 60_000), present = null)))
        assertEquals("the strongest of one scan", OTHER, choose(facts(ap(level = -70), ap(OTHER, level = -40, ageMs = 5_000))))
        assertNull("the dash was never seen", choose(facts(seen = emptyArray(), present = null)))
    }

    @Test
    fun `in a first connection a newer list with no dash in it does not take away the approved address being asked for`() {
        approvals.add(DASH, named = true)
        assertEquals("the list is old", DASH, choose(facts(ap(ageMs = 20 * 60_000), present = null)))
        val away = facts(seen = emptyArray(), present = false)
        assertEquals("the dash is off, and the request is to be out when it comes", DASH, choose(away))
        assertEquals("and the one after it too", DASH, pin.next(byName = false, away))
        assertEquals("a newer list has it elsewhere", OTHER, pin.next(byName = false, facts(ap(OTHER, ageMs = 5_000))))
        assertNull("the phone is on another Wi-Fi", pin.next(byName = false, away.copy(elsewhere = true)))
        pin.forget()
        assertNull("the rider switched off", pin.next(byName = false, away))
    }

    @Test
    fun `on Android 10 the address the phone was on is asked for no more once the dash was seen at another, though the list has gone since`() {
        val nothing = facts(seen = emptyArray(), present = null)
        for ((sdk, afterwards) in listOf(29 to null, 30 to DASH, 32 to DASH)) {
            pin = AccessPointPin(sdk, approvals)
            connectedAndLost()
            pin.seenAt(facts(seen = emptyArray()))
            pin.seenAt(facts(ap(ageMs = 5_000)))
            assertEquals("seen at the same one, on API $sdk", DASH, pin.next(byName = false, nothing))
            pin.seenAt(facts(ap(OTHER, ageMs = 5_000)))
            assertEquals("only where a request for it always opens the window, on API $sdk", afterwards, pin.next(byName = false, nothing))
        }
    }

    @Test
    fun `an address whose window needs the tap is not kept, since with the dash off it would be empty, nor is any once the dash was joined`() {
        val away = facts(seen = emptyArray(), present = false)
        assertEquals(DASH, choose())
        assertNull(pin.next(byName = false, away))
        approvals.add(DASH, named = true)
        choose(facts(ap(ageMs = 5_000), present = null))
        pin.connected(asked = false, nowUs) { listOf(ap(OTHER)) }
        pin.lost(nowUs)
        assertEquals("the phone was on another of the dash's since", OTHER, pin.next(byName = false, away))
    }

    @Test
    fun `on another Wi-Fi only a dash seen a moment ago, and after the loss, is asked for by address`() {
        connectedAndLost()
        assertNull(choose(facts(seen = emptyArray(), present = null, elsewhere = true)))
        assertNull("seen before the loss", choose(facts(ap(ageMs = 31_000), present = null, elsewhere = true)))
        assertEquals(DASH, choose(facts(ap(ageMs = 29_000), elsewhere = true)))
        pin.forget()
        assertNull(choose(facts(ap(ageMs = 61_000), present = null, elsewhere = true)))
    }

    @Test
    fun `a prefix, a first approval and the rider's switch-off leave the name alone`() {
        connectedAndLost()
        assertNull(pin.choose(byName = true, facts()))
        pin.forget()
        assertNull(choose(facts(seen = emptyArray(), present = null)))
    }

    @Test
    fun `where no address has worked, two requests with no join are followed by one by the name, if a window may open`() {
        repeat(AccessPointPin.MAX_MISSES) { assertEquals(DASH, choose()) }
        assertEquals("nobody to tap a window", DASH, pin.next(byName = false, facts(tappable = false)))
        assertEquals("a wait is running or a scan is coming", DASH, pin.next(byName = false, facts(windowOk = false)))
        repeat(3) { assertNull("and by the name again while the dash is in sight", choose()) }
        assertEquals("the tap that began a join approved it", DASH, pin.next(byName = false, facts(joinBegun = true)))
        assertEquals("behind the lock too", DASH, pin.next(byName = false, facts(tappable = false)))
        pin.dashAway()
        assertEquals("the dash went and came back", DASH, choose())
    }

    @Test
    fun `where no address has worked and the list says nothing, every third request goes by the name`() {
        val blind = facts(present = null)
        assertEquals(listOf(DASH, DASH, null, DASH, DASH, null), (1..6).map { choose(blind) })
    }

    @Test
    fun `a join begun, or a dash that is away, explains a request that brought nothing`() {
        repeat(6) { assertEquals(DASH, choose(facts(joinBegun = true))) }
        repeat(6) {
            assertEquals(DASH, choose())
            pin.dashAway()
        }
    }

    @Test
    fun `where an address has worked, the name alone waits for about three minutes of requests with a scan that says nothing`() {
        val blind = facts(seen = emptyArray(), present = null)
        for ((sdk, requests) in listOf(29 to 4, 30 to 12, 32 to 12)) {
            pin = AccessPointPin(sdk, approvals)
            connectedAndLost()
            repeat(requests) { assertEquals("request $it on API $sdk", DASH, choose(blind)) }
            assertEquals("the scan has the dash: the address is right", DASH, pin.next(byName = false, facts()))
            assertNull(choose(blind))
            assertEquals(DASH, choose(blind))
        }
    }

    @Test
    fun `Android 11 and 12 answer with no window the address REau connected to, and Android 10 none`() {
        connectedAndLost()
        assertTrue(pin.silent(DASH, facts()))
        assertFalse(pin.silent(OTHER, facts()))
        assertFalse(pin.silent(null, facts()))
        assertFalse(AccessPointPin(29, approvals).silent(DASH, facts()))
        choose()
        assertTrue(pin.outSilent)
        assertFalse(pin.outScans)
        pin.choose(byName = true, facts())
        assertFalse(pin.outSilent)
    }

    @Test
    fun `an approval that brings nothing with the dash in sight is doubted, and with the dash away or unknown is not`() {
        connectedAndLost()
        repeat(AccessPointPin.MAX_MISSES) { choose() }
        assertFalse(pin.silent(DASH, facts()))
        assertTrue(pin.silent(DASH, facts(present = null)))
        assertTrue(pin.silent(DASH, facts(present = false)))
        assertTrue("a join began: the approval is there", pin.silent(DASH, facts(joinBegun = true)))
    }

    @Test
    fun `an address REau connected to gets in with no tap on every version, also one that is doubted, and the name alone never`() {
        connectedAndLost()
        repeat(AccessPointPin.MAX_MISSES) { choose() }
        assertFalse("doubted", pin.silent(DASH, facts()))
        assertTrue(pin.approved(DASH))
        assertTrue(AccessPointPin(29, approvals).approved(DASH))
        assertFalse(pin.approved(OTHER))
        assertFalse(pin.approved(null))
    }

    @Test
    fun `a tap on Connect whose join then fails leaves the address approved, as Android has it`() {
        choose()
        assertFalse(pin.approved(DASH))
        pin.noteTap(DASH.uppercase())
        assertTrue("in capitals or not", pin.approved(DASH))
        assertTrue("so it opens no window", pin.silent(DASH, facts()))
        assertTrue("nothing connected yet, so nothing is kept for another process", approvals.points().isEmpty())
        pin.connected(asked = true, nowUs) { error("the request named the address") }
        assertTrue(approvals.has(DASH))
    }

    @Test
    fun `a join of another network, at another address, or none, is no tap`() {
        choose()
        pin.noteTap(null)
        pin.noteTap(OTHER)
        assertFalse(pin.approved(DASH) || pin.approved(OTHER))
        pin.choose(byName = true, facts())
        pin.noteTap(DASH)
        assertFalse("the request named no address, so its window was for whichever the rider picked", pin.approved(DASH))
    }

    @Test
    fun `a join that brings the network with no request answered was the phone's own, and no tap`() {
        choose()
        pin.noteTap(DASH)
        pin.connected(asked = false, nowUs) { listOf(ap()) }
        assertFalse(pin.approved(DASH))
        pin.noteTap(DASH)
        pin.forget()
        assertFalse("and the rider's switch-off starts anew", pin.approved(DASH))
    }

    @Test
    fun `another process has the addresses from what was kept, and none once the dash was forgotten`() {
        for (address in listOf(DASH, OTHER, DASH)) approvals.add(address, named = true)
        val kept = approvals.points()
        assertEquals("the latest last", listOf(OTHER, DASH).map { NetNotes.apFingerprint(it) }, kept)

        val next = ApprovedAddresses().also { it.recall(kept) }
        assertTrue(AccessPointPin(30, next).silent(DASH, facts()))
        assertTrue("in capitals or not", next.has(OTHER.uppercase()))
        assertFalse("whether this phone takes an address is seen anew", next.namingWorks)
        next.recall(emptyList())
        assertFalse(next.has(DASH))
        next.recall((0..ApprovedAddresses.KEPT).toList())
        assertEquals("no more than are kept", (1..ApprovedAddresses.KEPT).toList(), next.points())
    }

    @Test
    fun `only a request that connects approves an address, by its own or by the scan of that moment`() {
        pin.connected(asked = false, nowUs) { listOf(ap()) }
        assertFalse("the phone joined by itself", approvals.has(DASH))
        pin.lost(nowUs)
        assertEquals("but it is where the dash was", DASH, choose(facts(seen = emptyArray(), present = null)))
        pin = AccessPointPin(30, approvals)
        pin.choose(byName = true, facts())
        pin.connected(asked = true, nowUs) { listOf(ap(OTHER)) }
        assertTrue(approvals.has(OTHER))
        assertFalse("nothing says that this phone takes an address", approvals.namingWorks)
        choose()
        pin.connected(asked = true, nowUs) { error("the request named the address") }
        assertTrue(approvals.has(DASH) && approvals.namingWorks)
        pin.choose(byName = true, facts())
        pin.lost(nowUs)
        pin.connected(asked = true, nowUs) { listOf(ap("an old address", ageMs = 61_000)) }
        assertFalse("an old entry may not be the one that connected", approvals.has("an old address"))
    }

    @Test
    fun `the approved addresses are few, the oldest goes first, and one used again is new`() {
        for (i in 1..ApprovedAddresses.KEPT) approvals.add("a$i", named = false)
        approvals.add("a1", named = false)
        approvals.add("one more", named = false)
        assertTrue(approvals.has("a1"))
        assertFalse(approvals.has("a2"))
        assertTrue(approvals.has("a3") && approvals.has("one more"))
    }

    @Test
    fun `Android 10 joins an approved address by its own scans`() {
        pin = AccessPointPin(29, approvals)
        assertFalse(pin.outScans)
        choose()
        assertTrue(pin.outScans)
        assertFalse(pin.outSilent)
        pin.choose(byName = true, facts())
        assertFalse(pin.outScans)
    }

    private companion object {
        const val DASH = "one address"
        const val OTHER = "another address"
    }
}
