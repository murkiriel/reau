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
    private var raw: CallNotice? = null
    private val glass: CallNotice?
        get() {
            drain()
            return raw
        }

    // What the gate reads now, and what it was told to do later.
    private var why: String? = "dash"
    private val queue = ArrayDeque<() -> Unit>()

    private val words = CallCards.lockNotice("Phone lock in use", "When you stop")
    private val lock: LockPill = LockPill({ now }, { log += it }, { gate.confirm() })
    private val gate: LockPillGate = LockPillGate(lock, false, { words }, { queue += it }, { pill.underChanged() })
    private val pill: BatteryPill = BatteryPill(
        show = { raw = it },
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

    private fun drain() {
        while (queue.isNotEmpty()) queue.removeFirst()()
    }

    private fun look() {
        gate.look { why }
        drain()
    }

    private fun eligible() {
        why = null
        look()
    }

    private fun ineligible(reason: String = "unlocked") {
        why = reason
        look()
    }

    /** Moves the clock [ms] ahead, running each wait at its own moment. */
    private fun pass(ms: Long) {
        val end = now + ms
        drain()
        while (true) {
            val at = waitAt?.takeIf { it <= end } ?: break
            val action = wait!!
            waitAt = null
            wait = null
            now = at
            action()
            drain()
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
        look()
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
        gate.end()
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
        gate.end()
        eligible()
        pass(10_000)
        assertEquals(words, glass)
    }

    @Test
    fun `unlocked with no new look before the 10 s, nothing shows, nothing is written and the 10 s start over`() {
        eligible()
        pass(7_000)
        why = "unlocked"
        pass(3_000)
        assertNull(glass)
        assertTrue(log.isEmpty())
        pass(5_000)
        eligible()
        pass(9_999)
        assertNull(glass)
        pass(1)
        assertEquals("no period was counted for the one that did not show", words, glass)
        assertEquals(listOf("shown n=1"), log)
    }

    @Test
    fun `REau's lock with no new look before the 10 minutes, it does not repeat`() {
        eligible()
        pass(100_000)
        why = "reau-lock"
        pass(600_000)
        assertNull(glass)
        assertEquals(listOf("shown n=1", "gone reason=time"), log)
    }

    @Test
    fun `not eligible any more while covered, with no new look, it does not come back`() {
        eligible()
        pass(30_000)
        pill.callChanged(call)
        why = "unlocked"
        pill.callChanged(null)
        assertNull(glass)
        assertEquals(listOf("shown n=1", "gone reason=covered"), log)
    }

    @Test
    fun `the read for showing is never made while the glass is being looked at`() {
        var reads = 0
        gate.look { reads++; null }
        now += 10_000
        pill.callChanged(null)
        assertEquals(1, reads)
        assertNull(raw)
        drain()
        assertEquals(2, reads)
        assertEquals(words, raw)
    }

    @Test
    fun `the joystick's legend goes in front of it and leaves the low battery's pill as it was`() {
        eligible()
        pass(30_000)
        pill.legendChanged(true)
        assertNull(glass)
        assertEquals("gone reason=covered", log.last())
        pass(3_000)
        pill.legendChanged(false)
        assertEquals(words, glass)
        pass(36_999)
        assertEquals(words, glass)
        pass(1)
        assertNull(glass)
        pill.request(battery)
        pill.legendChanged(true)
        assertEquals(battery, glass)
    }

    @Test
    fun `the battery comes back on time while the notice's own minute runs longer`() {
        pill.request(battery)
        pass(80_000)
        eligible()
        pass(10_000)
        assertEquals(words, glass)
        pass(29_999)
        assertEquals(words, glass)
        pass(1)
        assertEquals(battery, glass)
    }

    @Test
    fun `in the wallpaper mode nothing is eligible and nothing is read`() {
        val wall = LockPillGate(lock, true, { words }, { queue += it }, { pill.underChanged() })
        var reads = 0
        wall.look {
            reads++
            null
        }
        pass(100_000)
        assertNull(glass)
        assertNull(waitAt)
        assertTrue(log.isEmpty())
        assertEquals(0, reads)
    }

    @Test
    fun `a check that fails reads as not eligible`() {
        eligible()
        pass(20_000)
        gate.look { error("no") }
        assertNull(glass)
        assertEquals("gone reason=dash", log.last())
    }

    @Test
    fun `never eligible, nothing is waited for nor written`() {
        look()
        pill.callChanged(call)
        pill.callChanged(null)
        assertNull(glass)
        assertNull(waitAt)
        assertTrue(log.isEmpty())
    }
}
