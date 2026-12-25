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
    fun `at night the light never reaches ten lux, so it goes out when it rises clearly over what the pocket read`() {
        val p = PocketDark()
        p.readings(0f, from = 0, forMs = 5_000)
        assertTrue(p.dark)
        assertNull("3 lux is still the pocket's mark", p.light(3f, 6_000, far))
        // The street at night, the phone just out of the pocket: 4 lux from a floor of 0.
        val out = p.light(4f, 7_000, far)
        assertTrue(out is PocketDark.Change.Rise)
        assertEquals("pocket plan B off: light rose (4.0 lux over 0.0 lux in the dark) after 2.0 s", out!!.line)
        assertTrue(out.lit)
        assertFalse(p.dark)
        assertEquals(2f, PocketDark.RELATIVE_FACTOR, 0f)
        assertEquals(3f, PocketDark.RELATIVE_MARGIN_LUX, 0f)
    }

    @Test
    fun `the rise is counted from the lowest reading of the dark, twice it and a margin, with the marks as hysteresis`() {
        val p = PocketDark()
        p.light(1f, 0, far)
        p.light(2f, 1_000, far)
        p.look(5_000, far)
        assertTrue(p.dark)
        // The floor is 1 lux, not the last reading of 2: the way out is 2 x 1 + 3 = 5 lux.
        assertNull(p.light(4.9f, 6_000, far))
        assertTrue(p.light(5f, 6_500, far) is PocketDark.Change.Rise)
        assertFalse(p.dark)
        // Out at 5 lux: it is over the entry mark, so the dark is not counted and it does not come back in by itself.
        assertEquals(emptyList<PocketDark.Change>(), p.readings(5f, from = 8_000, forMs = 30_000))
        assertFalse(p.dark)
    }

    @Test
    fun `a lower reading with the plan B in lowers the floor, and the next rise is counted from it`() {
        val p = PocketDark()
        p.light(1f, 0, far)
        p.look(5_000, far)
        assertTrue(p.dark)
        assertNull(p.light(0.5f, 6_500, far))
        assertNull("2 x 0.5 + 3 = 4: 3.9 is not yet", p.light(3.9f, 7_000, far))
        assertNull("back to 1: the floor stays 0.5", p.light(1f, 7_200, far))
        assertTrue(p.light(4f, 7_500, far) is PocketDark.Change.Rise)
    }

    @Test
    fun `a sensor that reads two lux in the pocket does not take it out at four`() {
        val p = PocketDark()
        p.readings(2f, from = 0, forMs = 5_000)
        assertTrue(p.dark)
        assertNull("2 x 2 + 3 = 7", p.light(6.9f, 6_000, far))
        assertTrue(p.light(7f, 6_500, far) is PocketDark.Change.Rise)
    }

    @Test
    fun `the phone taken out of the pocket after minutes of dark with the proximity near is never black in the hand`() {
        // The registered case (28/11/2026, 18:55 to 19:03): the proximity lock had the display off, near, with 0 lux for 489 s; the proximity then said far.
        val p = PocketDark()
        val near: Boolean? = true
        assertEquals(emptyList<PocketDark.Change>(), p.readings(0f, from = 0, forMs = 490_000, proximityNear = near))
        assertFalse("not counted while near", p.dark)
        assertNull("nothing to look at again while near", p.msUntilLook(490_000))
        // A dark that was being counted is let go as soon as the proximity says near (no look is asked for).
        val q = PocketDark()
        q.light(0f, 0, far)
        assertEquals(5_000L, q.msUntilLook(0))
        assertNull(q.proximity(true, 1_000))
        assertNull(q.msUntilLook(1_000))
        assertNull("the five seconds are long past, but the proximity says near", q.look(60_000, true))
        assertFalse(q.dark)
        // Out of the pocket: far, 0 lux, in the rider's hand.
        val out = p.light(0f, 490_000, proximityNear = false)
        assertTrue(out is PocketDark.Change.Uncovered)
        assertEquals("pocket dark count restarted: proximity uncovered, out of the pocket; held off for 15 s", out!!.line)
        assertTrue(out.lit)
        assertFalse(p.dark)
        // At 0 lux for 5, 10 and 14.9 s: still the normal lock screen.
        assertEquals(emptyList<PocketDark.Change>(), p.readings(0f, from = 490_500, forMs = 14_000))
        assertFalse(p.dark)
        assertNull(p.look(504_900, false))
        assertFalse(p.dark)
        // Only the hold over, and untouched: it is a table or a pocket for all the rule knows.
        assertTrue(p.look(505_000, false) is PocketDark.Change.In)
    }

    @Test
    fun `out of the pocket with a little light, 0 to 5 lux, the screen is not black either, and a touch keeps it that way`() {
        for (lux in listOf(0f, 1f, 2.5f, 3f, 4f, 5f)) {
            val p = PocketDark()
            p.readings(0f, from = 0, forMs = 120_000, proximityNear = true)
            p.light(lux, 120_000, proximityNear = false)
            assertEquals("at $lux lux", emptyList<PocketDark.Change>(), p.readings(lux, from = 120_500, forMs = 14_000))
            assertFalse("at $lux lux", p.dark)
        }
        val p = PocketDark()
        p.readings(0f, from = 0, forMs = 60_000, proximityNear = true)
        p.light(0f, 60_000, proximityNear = false)
        p.touch(74_000)
        assertNull("a touch near the end of the hold starts the five seconds again", p.look(78_900, false))
        assertTrue(p.look(79_000, false) is PocketDark.Change.In)
    }

    @Test
    fun `the proximity going to far with the plan B in takes it out, even if the light says nothing`() {
        val p = PocketDark()
        p.readings(0f, from = 0, forMs = 5_000)
        assertTrue(p.dark)
        assertNull("near with it in: the proximity lock has the display off, nothing changes", p.proximity(true, 6_000))
        assertTrue(p.dark)
        val out = p.proximity(false, 20_000)
        assertTrue(out is PocketDark.Change.Uncovered)
        assertEquals("pocket plan B off: proximity uncovered, out of the pocket, after 15.0 s; the dark is counted again after 15 s", out!!.line)
        assertFalse(p.dark)
        assertNull("far again, nothing more", p.proximity(false, 21_000))
        assertEquals(15_000L, PocketDark.REARM_MS)
    }

    @Test
    fun `a sensor that always says far, the Xiaomi's, goes in after five seconds of dark with no touch, as before`() {
        val p = PocketDark()
        assertEquals(emptyList<PocketDark.Change>(), p.readings(0f, from = 0, forMs = 4_500))
        assertTrue(p.light(0f, 5_000, proximityNear = false) is PocketDark.Change.In)
        assertTrue(p.dark)
        // And with a sensor that never said anything.
        val unknown = PocketDark()
        unknown.readings(0f, from = 0, forMs = 5_000, proximityNear = null)
        assertTrue(unknown.dark)
    }

    @Test
    fun `the long swipe takes it out whatever the light says, and holds it off for a minute`() {
        val p = PocketDark()
        p.readings(0f, from = 0, forMs = 5_000)
        assertTrue(p.dark)
        assertNull("a swipe with the plan B out is only a touch", PocketDark().swipe(1_000))
        val out = p.swipe(30_000)
        assertTrue(out is PocketDark.Change.Swipe)
        assertEquals("pocket plan B off: long swipe after 25.0 s, suspended for 60 s", out!!.line)
        assertTrue(out.lit)
        assertFalse(p.dark)
        // Still pitch dark, the rider at night with the phone in his hand: nothing for a minute.
        assertEquals(emptyList<PocketDark.Change>(), p.readings(0f, from = 30_500, forMs = 59_000))
        assertNull(p.look(89_900, far))
        assertTrue(p.look(90_000, far) is PocketDark.Change.In)
    }

    @Test
    fun `leaving the front with the plan B in holds it off for a minute, and with nothing in it says nothing`() {
        val p = PocketDark()
        assertNull(p.left(1_000))
        p.readings(0f, from = 0, forMs = 5_000)
        val out = p.left(20_000)
        assertTrue(out is PocketDark.Change.Left)
        assertEquals("pocket plan B off: the lock screen left the front after 15.0 s in, suspended for 60 s", out!!.line)
        assertFalse(p.dark)
        p.ended()
        // The lock screen is in front again, in the dark, 10 s later.
        assertEquals(emptyList<PocketDark.Change>(), p.readings(0f, from = 30_000, forMs = 49_500))
        assertTrue(p.look(80_000, far) is PocketDark.Change.In)
    }

    @Test
    fun `every way out of the plan B that lights the screen says so, and the power button's own is the display's`() {
        val p = PocketDark()
        p.readings(0f, from = 0, forMs = 5_000)
        assertFalse("the power button turns the display off", p.powerButton(6_000).lit)
        assertTrue(PocketDark.Change.Light(12f, 1L).lit)
        assertFalse(PocketDark.Change.In(0f, 1L).lit)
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

    /** At night, in: 0 lux in the pocket for five seconds, then 4 lux at 6 s, out by the rise. */
    private fun outByTheRise(): PocketDark = PocketDark().also { p ->
        p.readings(0f, from = 0, forMs = 5_000)
        assertTrue(p.light(4f, 6_000, far) is PocketDark.Change.Rise)
    }

    @Test
    fun `light wobbling at the limit does not blink the screen, black once and lit from then on`() {
        val p = PocketDark()
        val changes = mutableListOf<PocketDark.Change>()
        // Ten turns of 0 lux for ten seconds and then 4 lux, over the 3 of the entry mark and under the 10 of the light.
        repeat(10) { turn ->
            val at = turn * 10_500L
            changes += p.readings(0f, from = at, forMs = 10_000)
            p.light(4f, at + 10_500 - 250, far)?.let { changes += it }
        }
        assertEquals(listOf(PocketDark.Change.In::class, PocketDark.Change.Rise::class), changes.map { it::class })
        assertFalse(p.dark)
    }

    @Test
    fun `after the rise the dark has to last fifteen seconds to go in again, and the look is asked for then`() {
        val p = outByTheRise()
        assertNull(p.light(0f, 10_000, far))
        assertEquals(15_000L, p.msUntilLook(10_000))
        assertNull(p.look(24_999, far))
        assertTrue(p.look(25_000, far) is PocketDark.Change.In)
        // The night's way out works again, and leaves the same longer wait behind it.
        assertTrue(p.light(4f, 26_000, far) is PocketDark.Change.Rise)
        p.light(0f, 30_000, far)
        assertNull(p.look(44_999, far))
        assertTrue(p.look(45_000, far) is PocketDark.Change.In)
    }

    @Test
    fun `ten lux after the rise is the light for good, and the dark takes five seconds again`() {
        val p = outByTheRise()
        assertNull(p.light(10f, 8_000, far))
        p.light(0f, 10_000, far)
        assertEquals(5_000L, p.msUntilLook(10_000))
        assertTrue(p.look(15_000, far) is PocketDark.Change.In)
        // Just under it, a lamp of the street, is not: the fifteen seconds stay.
        val q = outByTheRise()
        q.light(9.9f, 8_000, far)
        q.light(0f, 10_000, far)
        assertEquals(15_000L, q.msUntilLook(10_000))
    }

    @Test
    fun `the end of the lock forgets the rise`() {
        val p = outByTheRise()
        p.ended()
        p.light(0f, 10_000, far)
        assertEquals(5_000L, p.msUntilLook(10_000))
        assertTrue(p.look(15_000, far) is PocketDark.Change.In)
    }

    @Test
    fun `the other ways out leave the five seconds as they were`() {
        val p = PocketDark()
        p.readings(0f, from = 0, forMs = 5_000)
        assertTrue(p.light(12f, 6_000, far) is PocketDark.Change.Light)
        p.light(0f, 7_000, far)
        assertEquals(5_000L, p.msUntilLook(7_000))
    }

    @Test
    fun `a wobble right on the entry mark never takes it out, the pocket read three lux`() {
        val p = PocketDark()
        p.readings(2.9f, from = 0, forMs = 5_000)
        repeat(20) { assertNull(p.light(if (it % 2 == 0) 3.1f else 2.9f, 6_000L + it * 1_000, far)) }
        assertTrue(p.dark)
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
        // A sensor that says "near" and then "far" is taken for a phone taken out: the dark is counted again after the hold (see the test of that).
        assertTrue(p.light(0f, 21_000, proximityNear = false) is PocketDark.Change.Uncovered)
        assertFalse(p.dark)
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

/** The notice that must be read (0.4.1: Android Auto needs the rider's hands) and the pocket's black screen. */
class PocketDarkNoticeTest {
    private val far: Boolean? = false

    private fun inTheDark(): PocketDark = PocketDark().also { p ->
        var at = 0L
        while (at <= 5_000) {
            p.light(0.5f, at, far)
            at += 500
        }
        assertTrue(p.dark)
    }

    @Test
    fun `a notice takes the black screen out and the screen is lit again`() {
        val p = inTheDark()
        val change = p.notice(true, 6_000)
        assertTrue(change is PocketDark.Change.Notice)
        assertFalse(p.dark)
        assertFalse("the notice lights the screen by its own road (the lock screen's repair effect), not as a light of the pocket: that would move the track and say `pocket`", change!!.lit)
        assertEquals("pocket plan B off: a notice for the rider is up (Android Auto needs a hand); held off while it lasts", change.line)
    }

    @Test
    fun `while the notice is up the dark never goes in again, however long and however dark`() {
        val p = PocketDark()
        p.notice(true, 0)
        var at = 0L
        while (at < 120_000) {
            assertNull("at $at", p.light(0f, at, far))
            assertNull(p.look(at, far))
            at += 500
        }
        assertFalse(p.dark)
    }

    @Test
    fun `when the notice goes the dark is counted from that moment, and then it goes in`() {
        val p = PocketDark()
        p.notice(true, 0)
        p.light(0f, 1_000, far)
        assertNull(p.notice(false, 60_000))
        assertNull("not at once: five seconds of dark after it", p.light(0f, 62_000, far))
        assertNull(p.light(0f, 64_999, far))
        assertTrue(p.light(0f, 65_000, far) is PocketDark.Change.In)
    }

    @Test
    fun `while the notice is up there is nothing to look at again, so the lock screen does not wake every 50 ms in the pocket`() {
        val p = PocketDark()
        p.notice(true, 0)
        p.light(0f, 1_000, far)
        // The dark has been counted for 19 s and the notice holds the plan B off: a "look again in 0 ms" would be posted again and again by the screen.
        assertNull(p.msUntilLook(20_000))
        assertNull(p.look(20_000, far))
        assertNull("still nothing to look at", p.msUntilLook(20_050))
        // The notice goes: the count starts again from then and the screen is told when to look.
        p.notice(false, 60_000)
        assertEquals(5_000L, p.msUntilLook(60_000))
    }

    @Test
    fun `a notice that comes with the plan B out says it held it off, is no light of the pocket either, and the same state says nothing twice`() {
        val p = PocketDark()
        val change = p.notice(true, 0)!!
        assertEquals("pocket plan B held off: a notice for the rider is up (Android Auto needs a hand)", change.line)
        assertFalse(change.lit)
        assertNull(p.notice(true, 1_000))
        assertNull("it was not up", PocketDark().notice(false, 0))
    }

    @Test
    fun `the end of the lock mode keeps the notice, which is the projection's and not the mode's`() {
        val p = PocketDark()
        p.notice(true, 0)
        p.ended()
        p.light(0f, 1_000, far)
        assertNull(p.light(0f, 10_000, far))
        assertFalse(p.dark)
    }
}
