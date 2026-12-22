package com.reau.app.dash

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The timing of the notice of the phone's own lock, alone and in its place under the call card, the low battery's pill and the volume card ([BatteryPill]). */
class LockPillTest {
    private var now = 1_000_000L
    private val log = mutableListOf<String>()
    private var waitAt: Long? = null
    private var wait: (() -> Unit)? = null
    private var glass: CallNotice? = null

    private val words = CallCards.lockNotice("Phone lock in use", "When you stop")
    private val lock = LockPill({ now }, { log += it })
    private val pill = BatteryPill(
        show = { glass = it },
        nowMs = { now },
        schedule = { delayMs, action ->
            val at = now + delayMs
            waitAt = at
            wait = action
            ({ if (waitAt == at) { waitAt = null; wait = null } })
        },
        under = lock,
    )

    private val call = CallNotice(CallCard(CallPhase.RINGING, "Ana"), emptyList())
    private val battery = CallCards.batteryNotice("Battery 10 %", "Plug in")

    private fun eligible() {
        if (lock.set(words, "dash")) pill.underChanged()
    }

    private fun ineligible(why: String = "unlocked") {
        if (lock.set(null, why)) pill.underChanged()
    }

    /** Moves the clock [ms] ahead, running each wait at its own moment. */
    private fun pass(ms: Long) {
        val end = now + ms
        while (true) {
            val at = waitAt?.takeIf { it <= end } ?: break
            val action = wait!!
            waitAt = null
            wait = null
            now = at
            action()
        }
        now = end
    }

    @Test
    fun `it shows after 10 s eligible, not 9,999`() {
        eligible()
        pass(9_999)
        assertNull(glass)
        pass(1)
        assertEquals(words, glass)
        assertEquals(listOf("shown n=1"), log)
    }

    @Test
    fun `the same eligibility said again does not start the 10 s over`() {
        eligible()
        pass(5_000)
        assertFalse(lock.set(words, "dash"))
        pass(5_000)
        assertEquals(words, glass)
    }

    @Test
    fun `it stays 60 s`() {
        eligible()
        pass(10_000 + 59_999)
        assertEquals(words, glass)
        pass(1)
        assertNull(glass)
        assertEquals(listOf("shown n=1", "gone reason=time"), log)
    }

    @Test
    fun `it repeats 10 minutes after the start of the last one`() {
        eligible()
        pass(10_000 + 599_999)
        assertNull(glass)
        pass(1)
        assertEquals(words, glass)
        assertEquals("shown n=2", log.last())
        pass(60_000)
        assertNull(glass)
        pass(540_000)
        assertEquals("shown n=3", log.last())
    }

    @Test
    fun `not eligible takes it off at once, with why`() {
        eligible()
        pass(20_000)
        ineligible("reau-lock")
        assertNull(glass)
        assertEquals("gone reason=reau-lock", log.last())
    }

    @Test
    fun `unlocked and locked again in the first minute waits for the 10 minutes, not for the rest of the minute`() {
        eligible()
        pass(20_000)
        ineligible()
        pass(5_000)
        eligible()
        pass(10_000)
        assertNull(glass)
        pass(610_000 - 35_000 - 1)
        assertNull(glass)
        pass(1)
        assertEquals(words, glass)
    }

    @Test
    fun `eligible again after the period still needs 10 s`() {
        eligible()
        pass(70_000)
        ineligible()
        pass(700_000)
        eligible()
        pass(9_999)
        assertNull(glass)
        pass(1)
        assertEquals(words, glass)
    }

    @Test
    fun `a loss before the first notice starts the 10 s over`() {
        eligible()
        pass(9_000)
        ineligible("dash")
        pass(1_000)
        eligible()
        pass(9_999)
        assertNull(glass)
        pass(1)
        assertEquals(words, glass)
        assertEquals(listOf("shown n=1"), log)
    }

    @Test
    fun `a call covers it and it comes back for what is left of the minute`() {
        eligible()
        pass(30_000)
        pill.callChanged(call)
        assertEquals(call, glass)
        assertEquals("gone reason=covered", log.last())
        pass(10_000)
        pill.callChanged(null)
        assertEquals(words, glass)
        assertEquals("shown n=1", log.last())
        pass(29_999)
        assertEquals(words, glass)
        pass(1)
        assertNull(glass)
    }

    @Test
    fun `covered until the minute is over, it does not come back before the next period`() {
        eligible()
        pass(30_000)
        pill.callChanged(call)
        pass(40_000)
        pill.callChanged(null)
        assertNull(glass)
        pass(610_000 - 70_000 - 1)
        assertNull(glass)
        pass(1)
        assertEquals(words, glass)
    }

    @Test
    fun `due while a call is up, its minute begins when it really shows`() {
        eligible()
        pill.callChanged(call)
        pass(100_000)
        assertTrue(log.isEmpty())
        pill.callChanged(null)
        assertEquals(words, glass)
        pass(59_999)
        assertEquals(words, glass)
        pass(1)
        assertNull(glass)
        pass(540_000)
        assertEquals("the period counts from the real start", words, glass)
    }

    @Test
    fun `the volume card goes in front of it`() {
        eligible()
        pill.volumeChanged(true)
        pass(20_000)
        assertNull(glass)
        pill.volumeChanged(false)
        assertEquals(words, glass)
        pill.volumeChanged(true)
        assertNull(glass)
        assertEquals("gone reason=covered", log.last())
        pill.volumeChanged(false)
        assertEquals(words, glass)
    }

    @Test
    fun `the low battery goes first, and the notice shows in the battery's minute out`() {
        pill.request(battery)
        eligible()
        pass(59_999)
        assertEquals(battery, glass)
        pass(1)
        assertEquals(words, glass)
        pass(59_999)
        assertEquals(words, glass)
        pass(1)
        assertEquals(battery, glass)
    }

    @Test
    fun `the battery coming in the middle of the minute takes its place`() {
        eligible()
        pass(30_000)
        pill.request(battery)
        assertEquals(battery, glass)
        assertEquals("gone reason=covered", log.last())
        pill.stop()
        assertEquals("what is left of the minute", words, glass)
        pass(40_000)
        assertNull(glass)
    }

    @Test
    fun `the end of the projection forgets the period too`() {
        eligible()
        pass(20_000)
        if (lock.reset("dash")) pill.underChanged()
        assertNull(glass)
        assertEquals("gone reason=dash", log.last())
        eligible()
        pass(10_000)
        assertEquals(words, glass)
        assertEquals("shown n=1", log.last())
    }

    @Test
    fun `an end while not eligible still forgets the period`() {
        eligible()
        pass(20_000)
        ineligible()
        assertFalse(lock.reset("dash"))
        eligible()
        pass(10_000)
        assertEquals(words, glass)
    }

    @Test
    fun `never eligible, nothing is waited for nor written`() {
        assertFalse(lock.set(null, "dash"))
        pill.callChanged(call)
        pill.callChanged(null)
        assertNull(glass)
        assertNull(waitAt)
        assertTrue(log.isEmpty())
    }
}
