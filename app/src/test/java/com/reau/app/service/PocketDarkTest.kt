package com.reau.app.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The pocket's plan B of REau's lock mode ([PocketDark], 0.4.1): with the proximity sensor saying "far", five seconds of dark with no touch make the lock screen
 * absolute black and deaf to touches; the light or the power button bring it back. Made-up sensors and a made-up clock.
 */
class PocketDarkTest {
    private val far: Boolean? = false

    /** A reading every half second from [from] for [forMs]; the changes that came of it. */
    private fun PocketDark.readings(lux: Float, from: Long, forMs: Long, proximityNear: Boolean? = far): List<PocketDark.Change> {
        val changes = mutableListOf<PocketDark.Change>()
        var at = from
        while (at <= from + forMs) {
            light(lux, at, proximityNear)?.let { changes += it }
            at += 500
        }
        return changes
    }

    @Test
    fun `in the pocket, dark and untouched for five seconds, it goes in, not before`() {
        val p = PocketDark()
        assertEquals(emptyList<PocketDark.Change>(), p.readings(0.5f, from = 0, forMs = 4_500))
        assertFalse("4.5 s of dark", p.dark)
        val change = p.light(0.5f, 5_000, far)
        assertTrue(change is PocketDark.Change.In)
        assertTrue(p.dark)
        assertEquals("pocket plan B on: dark (0.5 lux) for 5.0 s with no touch and the proximity not near: black screen, touches ignored", change!!.line)
        assertNull("in already: nothing more to say", p.light(0.2f, 6_000, far))
    }

    @Test
    fun `a light sensor that speaks once and then stays quiet is looked at again when the time is up`() {
        val p = PocketDark()
        assertNull(p.light(1f, 1_000, far))
        assertEquals(5_000L, p.msUntilLook(1_000))
        assertEquals(1_000L, p.msUntilLook(5_000))
        assertNull(p.look(5_999, far))
        assertTrue(p.look(6_000, far) is PocketDark.Change.In)
        assertNull("nothing counted once it is in", p.msUntilLook(6_500))
    }

    @Test
    fun `in the hand in the dark, with touches, it never goes in`() {
        val p = PocketDark()
        var at = 0L
        // A minute of a dark room with the rider touching the screen every three seconds.
        while (at < 60_000) {
            assertNull("at $at ms", p.light(0f, at, far))
            if (at % 3_000 == 0L) p.touch(at)
            assertNull(p.look(at, far))
            at += 500
        }
        assertFalse(p.dark)
        p.touch(at)
        // He stops touching: five seconds later it is a pocket (or a table) for all the rule knows.
        assertNull(p.look(at + 4_400, far))
        assertTrue(p.look(at + 5_000, far) is PocketDark.Change.In)
    }

    @Test
    fun `the power button takes it out and holds it off for sixty seconds, then the dark counts again`() {
        val p = PocketDark()
        p.readings(0f, from = 0, forMs = 5_000)
        assertTrue(p.dark)
        val power = p.powerButton(20_000)
        assertFalse(p.dark)
        assertEquals("pocket plan B off: power button, suspended for 60 s", power.line)
        // Still dark, the rider looking at the screen at night: nothing for a minute.
        assertEquals(emptyList<PocketDark.Change>(), p.readings(0f, from = 20_500, forMs = 59_000))
        assertFalse(p.dark)
        assertNull("59.9 s after the button", p.look(79_900, far))
        assertTrue("the minute is over and it is still dark and untouched", p.look(80_000, far) is PocketDark.Change.In)
        assertEquals(60_000L, PocketDark.SUSPEND_MS)
    }

    @Test
    fun `the power button with nothing in still holds it off, and the hold outlives the end of the lock`() {
        val p = PocketDark()
        assertEquals("pocket plan B held off: power button, suspended for 60 s", p.powerButton(1_000).line)
        p.ended()
        // The lock is entered again 10 s later, in the dark.
        assertEquals(emptyList<PocketDark.Change>(), p.readings(0f, from = 11_000, forMs = 49_500))
        assertTrue(p.look(61_000, far) is PocketDark.Change.In)
    }

    @Test
    fun `the light coming back takes it out by itself, and between the two marks nothing changes`() {
        val p = PocketDark()
        p.readings(0f, from = 0, forMs = 5_000)
        assertTrue(p.dark)
        assertNull("3 lux: not light yet", p.light(3f, 7_000, far))
        assertNull("9.9 lux: the cloth moving", p.light(9.9f, 7_500, far))
        assertTrue(p.dark)
        val out = p.light(10f, 8_000, far)
        assertTrue(out is PocketDark.Change.Light)
        assertEquals("pocket plan B off: light back (10.0 lux) after 3.0 s", out!!.line)
        assertFalse(p.dark)
        // Out, the dark has to last again: a reading between the marks is not dark, and does not count.
        assertEquals(emptyList<PocketDark.Change>(), p.readings(5f, from = 8_500, forMs = 20_000))
        assertFalse(p.dark)
        assertEquals(3f, PocketDark.ENTER_LUX, 0f)
        assertEquals(10f, PocketDark.EXIT_LUX, 0f)
    }

    @Test
    fun `exactly at the marks, 3 lux is dark and 10 lux is light`() {
        val p = PocketDark()
        p.readings(3f, from = 0, forMs = 5_000)
        assertTrue("3.0 lux is dark", p.dark)
        val q = PocketDark()
        q.readings(3.1f, from = 0, forMs = 20_000)
        assertFalse("3.1 lux is not", q.dark)
    }

    @Test
    fun `a short tunnel with no touch goes in only after the time, and out in the light`() {
        val p = PocketDark()
        assertEquals(emptyList<PocketDark.Change>(), p.readings(8_000f, from = 0, forMs = 3_000))
        // A tunnel of three seconds: nothing.
        assertEquals(emptyList<PocketDark.Change>(), p.readings(1f, from = 3_500, forMs = 3_000))
        assertEquals(emptyList<PocketDark.Change>(), p.readings(8_000f, from = 7_000, forMs = 2_000))
        assertFalse(p.dark)
        // A tunnel of eight: in at five seconds of it, out at the mouth.
        val changes = p.readings(1f, from = 10_000, forMs = 8_000) + p.readings(8_000f, from = 18_500, forMs = 1_000)
        assertEquals(listOf(PocketDark.Change.In::class, PocketDark.Change.Light::class), changes.map { it::class })
        assertFalse(p.dark)
    }

    @Test
    fun `a break in the dark starts the five seconds again`() {
        val p = PocketDark()
        p.readings(0f, from = 0, forMs = 4_000)
        assertNull("a lamp for a moment", p.light(40f, 4_500, far))
        assertEquals(emptyList<PocketDark.Change>(), p.readings(0f, from = 5_000, forMs = 4_500))
        assertTrue(p.light(0f, 10_000, far) is PocketDark.Change.In)
    }

    @Test
    fun `with the proximity saying near it does not go in, the proximity lock has the display off, and it goes in when only the light says dark`() {
        val p = PocketDark()
        assertEquals(emptyList<PocketDark.Change>(), p.readings(0f, from = 0, forMs = 20_000, proximityNear = true))
        assertFalse(p.dark)
        // The Xiaomi's sensor: "near" while stopped, "far" once the bike moves, the phone in the pocket all along.
        assertTrue(p.light(0f, 21_000, proximityNear = false) is PocketDark.Change.In)
        val unknown = PocketDark()
        unknown.readings(0f, from = 0, forMs = 5_000, proximityNear = null)
        assertTrue("a sensor that said nothing is not near", unknown.dark)
    }

    @Test
    fun `the end of the lock clears it, and with no light sensor it never goes in`() {
        val p = PocketDark()
        p.readings(0f, from = 0, forMs = 5_000)
        p.ended()
        assertFalse(p.dark)
        assertNull("nothing is counted without a new reading", p.look(60_000, far))
        assertNull(p.msUntilLook(60_000))
        val none = PocketDark()
        assertNull("never a reading", none.look(600_000, far))
        assertFalse(none.dark)
        assertEquals(5_000L, PocketDark.ENTER_AFTER_MS)
    }
}
