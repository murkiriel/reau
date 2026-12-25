package com.reau.app.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Plan 35, step E (26/11/2026): the rider is told once per fall when the battery is at 15 % or under with no charger (10 % until 06/12/2026; the owner's decision: the phone went 27 -> 1 % in an hour) (the ride of 25/11/2026 went from 12 % to 4 %
 * in about 2 minutes at 3.0 V and the system closed REau twice). The rule is [BatteryLowWatch]; where it is fed from and what it shows are in BatteryLowIsWiredTest.
 * The dash's pill is another decision of the same watch (the owner of 26/11/2026: it alternates, a minute on and a minute out, while the battery is low with no charger):
 * when it starts, is kept and stops, and why.
 */
class BatteryLowWatchTest {
    private fun BatteryLowWatch.run(vararg looks: Pair<Int?, Boolean?>) = looks.map { offer(it.first, it.second) }

    @Test
    fun `the limit is 15 percent and the notice is armed again at 20`() {
        assertEquals(15, BatteryLowWatch.LOW_PCT)
        assertEquals(20, BatteryLowWatch.REARM_PCT)
        assertEquals("5 points of hysteresis", 5, BatteryLowWatch.REARM_PCT - BatteryLowWatch.LOW_PCT)
    }

    @Test
    fun `it comes at the first look at 10 or under with no charger, and not before`() {
        val watch = BatteryLowWatch()
        assertEquals(listOf(false, false, true), watch.run(17 to false, 16 to false, 15 to false))
    }

    @Test
    fun `it comes once, however the percentage wobbles around the limit`() {
        val watch = BatteryLowWatch()
        assertEquals(listOf(true, false, false, false, false), watch.run(15 to false, 16 to false, 15 to false, 9 to false, 4 to false))
    }

    @Test
    fun `a projection that starts already under the limit is told at its first look`() {
        assertTrue(BatteryLowWatch().offer(7, false))
    }

    @Test
    fun `a new projection is a new watch, armed`() {
        val first = BatteryLowWatch()
        assertTrue(first.offer(9, false))
        assertFalse(first.offer(8, false))
        assertTrue(BatteryLowWatch().offer(9, false))
    }

    @Test
    fun `with the charger in it says nothing, and it is still armed for the charger going out`() {
        val watch = BatteryLowWatch()
        assertEquals(listOf(false, false, false), watch.run(3 to true, 4 to true, 5 to true))
        assertTrue("the charger out at 5 %", watch.offer(5, false))
    }

    @Test
    fun `an unknown look says nothing and changes nothing`() {
        val watch = BatteryLowWatch()
        assertEquals(listOf(false, false, false, false), watch.run(null to false, -1 to false, 5 to null, null to null))
        assertTrue("the first known look still comes", watch.offer(5, false))
    }

    @Test
    fun `16 percent is not low, 15 is, 0 is`() {
        assertFalse(BatteryLowWatch().offer(16, false))
        assertTrue(BatteryLowWatch().offer(15, false))
        assertTrue(BatteryLowWatch().offer(0, false))
    }

    @Test
    fun `a limit given to the watch is the one it uses`() {
        val watch = BatteryLowWatch(lowPct = 5)
        assertEquals(listOf(false, true), watch.run(6 to false, 5 to false))
    }

    // ── the dash's pill: it alternates for as long as the battery is low with no charger (the owner of 26/11/2026) ──

    private fun BatteryLowWatch.look(pct: Int?, charging: Boolean?, dashUp: Boolean = true): BatteryLowWatch.PillStep {
        offer(pct, charging)
        return pillStep(dashUp)
    }

    private val start = BatteryLowWatch.PillStep.START
    private val keep = BatteryLowWatch.PillStep.KEEP
    private val none = BatteryLowWatch.PillStep.NONE

    @Test
    fun `the pill starts at the look that is low with no charger, is kept while that holds, and says nothing before`() {
        val w = BatteryLowWatch()
        assertEquals(none, w.look(17, false))
        assertEquals(none, w.look(16, false))
        assertEquals(start, w.look(15, false))
        assertEquals(keep, w.look(9, false))
        assertEquals(keep, w.look(9, false))
        assertTrue(w.lowNow)
    }

    @Test
    fun `the pill follows the level, at 20 or over it stops, back under 15 it starts again`() {
        val w = BatteryLowWatch()
        assertEquals(start, w.look(15, false))
        assertEquals("16 is the same margin as the notice: it stays", keep, w.look(16, false))
        assertEquals(BatteryLowWatch.PillStep.STOP_LEVEL, w.look(20, false))
        assertEquals("under again: it starts again", start, w.look(15, false))
    }

    @Test
    fun `the pill margin 14 15 16, 19 20 and the charger, on the borders`() {
        val w = BatteryLowWatch()
        assertEquals("16 and not low: nothing", none, w.look(16, false))
        assertFalse(w.lowNow)
        assertEquals("15 starts", start, w.look(15, false))
        assertEquals("14 keeps", keep, w.look(14, false))
        assertEquals("16 keeps (no blink out)", keep, w.look(16, false))
        assertEquals("19 keeps", keep, w.look(19, false))
        assertTrue(w.lowNow)
        assertEquals("20 stops", BatteryLowWatch.PillStep.STOP_LEVEL, w.look(20, false))
        assertFalse(w.lowNow)
        assertEquals("19 after the stop does not bring it back", none, w.look(19, false))
        assertEquals("16 neither", none, w.look(16, false))
        assertEquals("15 again does", start, w.look(15, false))
        assertEquals("charger in at 17 takes it off at once", BatteryLowWatch.PillStep.STOP_CHARGER, w.look(17, true))
        assertEquals("charger out at 17: not low, nothing", none, w.look(17, false))
        assertEquals("charger out under the limit: it begins", start, w.look(15, false))
    }

    @Test
    fun `the pill and the notice share the same two limits`() {
        // The pill's low state follows the notice's two limits at every level from 25 down to 10 and up again: low from LOW_PCT, off at REARM_PCT.
        val w = BatteryLowWatch()
        val levels = (25 downTo 10) + (10..25)
        val lowAt = ArrayList<Boolean>()
        for (pct in levels) {
            w.offer(pct, false)
            lowAt += w.lowNow
        }
        // Falling: low from 15 down; rising: stays low through 19, off from 20.
        for ((i, pct) in levels.withIndex()) {
            val falling = i < 16
            val expected = if (falling) pct <= BatteryLowWatch.LOW_PCT else pct < BatteryLowWatch.REARM_PCT
            assertEquals("level $pct (${if (falling) "falling" else "rising"})", expected, lowAt[i])
        }
    }

    @Test
    fun `the pill stops when the charger comes in, and the reason is the charger`() {
        val w = BatteryLowWatch()
        w.look(8, false)
        val step = w.look(8, true)
        assertEquals(BatteryLowWatch.PillStep.STOP_CHARGER, step)
        assertTrue(step.stops)
        assertEquals("charger in", step.reason)
        assertEquals("nothing more while it stays in", none, w.look(7, true))
    }

    @Test
    fun `the pill stops when the battery rises to 20, with the charger out, and not before`() {
        val w = BatteryLowWatch()
        w.look(9, false)
        assertEquals(keep, w.look(18, false))
        assertEquals(keep, w.look(19, false))
        assertEquals(BatteryLowWatch.PillStep.STOP_LEVEL, w.look(20, false))
        assertEquals(none, w.look(19, false))
        assertFalse(w.lowNow)
    }

    @Test
    fun `the charger and the level above together say the charger`() {
        val w = BatteryLowWatch()
        w.look(9, false)
        assertEquals(BatteryLowWatch.PillStep.STOP_CHARGER, w.look(30, true))
    }

    @Test
    fun `after a stop, a fall again with no charger starts it again, and the notice is not repeated`() {
        val w = BatteryLowWatch()
        assertTrue("the notice, once", w.offer(15, false))
        assertEquals(start, w.pillStep(true))
        assertFalse(w.offer(15, true))
        assertEquals(BatteryLowWatch.PillStep.STOP_CHARGER, w.pillStep(true))
        assertFalse("the charger out at 9 %: no second notice", w.offer(9, false))
        assertEquals("but the pill alternates again", start, w.pillStep(true))
        assertFalse(w.offer(17, false))
        assertEquals("17 is not 20: the pill stays", keep, w.pillStep(true))
        assertFalse(w.offer(21, false))
        assertEquals(BatteryLowWatch.PillStep.STOP_LEVEL, w.pillStep(true))
        assertTrue("21 armed the notice again, so the next fall tells again", w.offer(15, false))
        assertEquals(start, w.pillStep(true))
    }

    @Test
    fun `a look that does not know changes nothing for the pill`() {
        val w = BatteryLowWatch()
        w.look(9, false)
        assertEquals("a null level", keep, w.look(null, false))
        assertEquals("a negative level", keep, w.look(-1, false))
        assertEquals("an unknown charger", keep, w.look(9, null))
        assertEquals("nothing known at all", keep, w.look(null, null))
        assertEquals(BatteryLowWatch.PillStep.STOP_CHARGER, w.look(9, true))
        assertEquals("the charger is still in: an unknown look does not turn it low", none, w.look(null, null))
        assertEquals("an unknown level with the charger out is not known to be low", none, w.look(null, false))
    }

    @Test
    fun `a charger that is unknown with a level above the limit stops it, the level is known`() {
        val w = BatteryLowWatch()
        w.look(9, false)
        assertEquals(BatteryLowWatch.PillStep.STOP_LEVEL, w.look(50, null))
    }

    @Test
    fun `with no dash the pill waits, and starts when the dash is up, still low`() {
        val w = BatteryLowWatch()
        assertEquals(none, w.look(9, false, dashUp = false))
        assertEquals(none, w.look(8, false, dashUp = false))
        assertTrue(w.lowNow)
        assertEquals(start, w.look(8, false, dashUp = true))
    }

    @Test
    fun `the dash going stops the pill, and the dash coming back starts it again while still low`() {
        val w = BatteryLowWatch()
        assertEquals(start, w.look(9, false))
        val gone = w.look(9, false, dashUp = false)
        assertEquals(BatteryLowWatch.PillStep.STOP_DASH, gone)
        assertTrue(gone.stops)
        assertEquals(none, w.look(9, false, dashUp = false))
        assertEquals("the cycle starts again", start, w.look(9, false, dashUp = true))
    }

    @Test
    fun `the dash going and the battery coming up at the same look says the battery`() {
        val w = BatteryLowWatch()
        w.look(9, false)
        assertEquals(BatteryLowWatch.PillStep.STOP_LEVEL, w.look(20, false, dashUp = false))
    }

    @Test
    fun `the end of the projection takes the pill off if it was alternating, and says it only once`() {
        val w = BatteryLowWatch()
        assertEquals("not alternating: nothing to take off", none, w.pillEnds())
        w.look(9, false)
        val end = w.pillEnds()
        assertEquals(BatteryLowWatch.PillStep.STOP_END, end)
        assertEquals("projection over", end.reason)
        assertEquals(none, w.pillEnds())
    }

    @Test
    fun `the end of the projection writes no line when the pill was not alternating, and one with its reason when it was`() {
        val full = BatteryLowWatch()
        full.look(80, false)
        assertEquals("a full battery: no line at all, not one with an empty reason", null, full.endLine())
        assertEquals("never looked at: none either", null, BatteryLowWatch().endLine())
        val low = BatteryLowWatch()
        low.look(9, false)
        assertEquals("battery pill alternation stops: projection over", low.endLine())
        assertEquals("said once", null, low.endLine())
    }

    @Test
    fun `only the starts and the keeps ask for the pill, only the stops take it off`() {
        for (step in BatteryLowWatch.PillStep.entries) {
            assertEquals(step.name, step == start || step == keep, step.asks)
            assertEquals(step.name, step.name.startsWith("STOP"), step.stops)
        }
    }

    @Test
    fun `a projection resumed after the system closed REau does not tell again what the ride's mark says was told`() {
        val resumed = BatteryLowWatch(alreadyTold = true)
        assertEquals("the same low battery, the same ride: nothing", listOf(false, false, false), resumed.run(9 to false, 7 to false, 4 to false))
        assertEquals("but the pill is not the notice: the rider must see it on the dash after the resume", start, resumed.pillStep(true))
        assertEquals("and it is kept, without a notice", keep, resumed.look(4, false))
        assertTrue("a ride that was not told is told at its first look", BatteryLowWatch(alreadyTold = false).offer(9, false))
    }

    // ── one notice per fall: armed again only after the battery went back up to 20 % (06/12/2026) ──

    @Test
    fun `a rise to 20 percent arms the notice again, and the next fall to 15 tells again`() {
        val w = BatteryLowWatch()
        assertEquals(listOf(true, false, false, false), w.run(15 to false, 18 to false, 19 to false, 15 to false))
        assertFalse("19 did not arm it", w.takeRearmed())
        assertEquals(listOf(false, false), w.run(20 to false, 16 to false))
        assertTrue("20 armed it", w.takeRearmed())
        assertFalse("said once", w.takeRearmed())
        assertEquals("the next fall, under the limit", listOf(true, false), w.run(15 to false, 14 to false))
    }

    @Test
    fun `a rise with the charger in arms it too, a short charge does not`() {
        val w = BatteryLowWatch()
        assertTrue(w.offer(14, false))
        assertEquals("a short charge up to 19", listOf(false, false, false), w.run(16 to true, 19 to true, 14 to false))
        assertFalse(w.takeRearmed())
        assertEquals("a long one, up to 20 and more", listOf(false, false), w.run(20 to true, 50 to true))
        assertTrue(w.takeRearmed())
        assertTrue("unplugged at 15 after a long charge: a new notice", w.run(15 to false).single())
    }

    @Test
    fun `an unknown look does not arm it, and it is armed only by a level the look knows`() {
        val w = BatteryLowWatch()
        assertTrue(w.offer(10, false))
        assertEquals(listOf(false, false, false), w.run(null to false, -1 to false, null to null))
        assertFalse(w.takeRearmed())
        assertFalse("still told", w.offer(10, false))
        assertEquals("an unknown charger with a known level of 20 arms it", listOf(false), w.run(20 to null))
        assertTrue(w.takeRearmed())
    }

    @Test
    fun `a watch that was not told has nothing to arm, and the one resumed told is armed by a high level`() {
        val fresh = BatteryLowWatch()
        fresh.offer(80, false)
        assertFalse("nothing was told: nothing re-armed", fresh.takeRearmed())
        val resumed = BatteryLowWatch(alreadyTold = true)
        assertFalse(resumed.offer(9, false))
        assertFalse(resumed.takeRearmed())
        resumed.offer(25, false)
        assertTrue("the ride's mark is to be cleared", resumed.takeRearmed())
        assertTrue(resumed.offer(12, false))
    }

    @Test
    fun `the arming level is the one given to the watch`() {
        val w = BatteryLowWatch(lowPct = 15, rearmPct = 30)
        assertTrue(w.offer(15, false))
        w.offer(29, false)
        assertFalse(w.takeRearmed())
        w.offer(30, false)
        assertTrue(w.takeRearmed())
    }

    // ── the cable in and the battery still falling: a weak cable or charger ──

    @Test
    fun `with the cable in, a real fall of 2 points under the limit tells once`() {
        assertEquals(2, BatteryLowWatch.FALL_PCT)
        val w = BatteryLowWatch()
        assertEquals("one point is the gauge's wobble", listOf(false, false, false), w.run(14 to true, 13 to true, 13 to true))
        assertTrue(w.offer(12, true))
        assertEquals("once", listOf(false, false), w.run(9 to true, 5 to true))
    }

    @Test
    fun `a fall that starts above the limit is told when it reaches it`() {
        val w = BatteryLowWatch()
        assertEquals(listOf(false, false, false, true), w.run(19 to true, 17 to true, 16 to true, 15 to true))
    }

    @Test
    fun `a phone that charges, holds or wobbles with the cable in is told nothing and has no pill`() {
        for (levels in listOf(listOf(5, 6, 8, 11, 15), listOf(10, 10, 10, 10), listOf(12, 13, 12, 13, 12), listOf(9, 10, 9, 10, 11, 10))) {
            val w = BatteryLowWatch()
            for (pct in levels) {
                assertFalse("$levels at $pct", w.offer(pct, true))
                assertEquals("$levels at $pct", none, w.pillStep(true))
            }
        }
    }

    @Test
    fun `the fall is from the highest since the cable went in`() {
        val w = BatteryLowWatch()
        assertEquals(listOf(false, false, false), w.run(8 to true, 12 to true, 11 to true))
        assertTrue("12 to 10", w.offer(10, true))
    }

    @Test
    fun `the cable out forgets what was seen with it in, and unknown looks change nothing`() {
        val w = BatteryLowWatch(alreadyTold = true)
        w.run(14 to true, 18 to false, 12 to true)
        assertFalse("the 14 of before is forgotten: nothing low with the new cable", w.lowNow)
        val x = BatteryLowWatch()
        assertEquals(listOf(false, false, false, false), x.run(14 to true, null to true, -1 to true, 9 to null))
        assertEquals("one jump from the 14", false, x.offer(12, true))
        assertTrue(x.offer(11, true))
    }

    @Test
    fun `with the cable in the pill alternates only while the battery falls, and the notice comes once more after one with it out`() {
        val w = BatteryLowWatch()
        assertTrue(w.offer(14, false))
        assertEquals(start, w.pillStep(true))
        assertEquals("the cable in: nothing known against it yet", BatteryLowWatch.PillStep.STOP_CHARGER, w.look(14, true))
        assertEquals(none, w.look(13, true))
        assertTrue("the cable does not keep up: told once more", w.offer(12, true))
        assertEquals("falling: it alternates again", start, w.pillStep(true))
        assertEquals("one point up is not a recovery", keep, w.look(13, true))
        assertEquals("two are", BatteryLowWatch.PillStep.STOP_CHARGER, w.look(14, true))
        assertEquals(none, w.look(13, true))
        assertEquals("falling again from the 14", start, w.look(12, true))
    }

    @Test
    fun `a new cable begins the count of the falls anew`() {
        val x = BatteryLowWatch(alreadyTold = true)
        x.run(14 to true, 13 to true, 18 to false, 14 to true, 12 to true)
        assertFalse("the step of the first cable is forgotten", x.lowNow)
    }

    @Test
    fun `after a recovery with the cable in, one jump is not enough again`() {
        val w = BatteryLowWatch(alreadyTold = true)
        w.run(14 to true, 13 to true, 12 to true, 14 to true, 12 to true)
        assertFalse(w.lowNow)
        w.offer(11, true)
        assertTrue(w.lowNow)
    }

    // ── item 59: one jump of the gauge is not a fall, and a charger that does not keep up after the notice is told ──

    @Test
    fun `with the cable in, one jump of the gauge that holds tells nothing and draws no pill`() {
        val w = BatteryLowWatch()
        assertEquals(listOf(false, false, false, false), w.run(14 to true, 12 to true, 12 to true, 12 to true))
        assertFalse(w.lowNow)
        assertEquals(none, w.pillStep(true))
        assertEquals("a wobble above the lowest is no second fall", listOf(false, false), w.run(13 to true, 12 to true))
    }

    @Test
    fun `with the cable in, a jump confirmed by a further fall tells`() {
        val w = BatteryLowWatch()
        assertEquals(listOf(false, false, false, true), w.run(14 to true, 12 to true, 12 to true, 11 to true))
        assertEquals(start, w.pillStep(true))
    }

    @Test
    fun `falls that came back to the highest do not count towards the next one`() {
        val w = BatteryLowWatch()
        assertEquals(listOf(false, false, false, false), w.run(14 to true, 13 to true, 14 to true, 12 to true))
        assertTrue(w.offer(11, true))
    }

    @Test
    fun `after the notice with no cable, a charger that does not keep up is told once more`() {
        val w = BatteryLowWatch()
        assertTrue(w.offer(15, false))
        assertEquals("plugged in and not yet known to fall", listOf(false, false), w.run(15 to true, 14 to true))
        assertTrue("13: two falls with the cable in", w.offer(13, true))
        assertEquals("once, whatever the cable does", listOf(false, false, false, false, false), w.run(12 to true, 11 to false, 11 to true, 10 to true, 9 to true))
    }

    @Test
    fun `the notice of the charger that does not keep up waits for the limit`() {
        val w = BatteryLowWatch()
        assertTrue(w.offer(15, false))
        assertEquals(listOf(false, false, false, false, false), w.run(17 to true, 19 to true, 18 to true, 17 to true, 16 to true))
        assertTrue(w.offer(15, true))
    }

    @Test
    fun `after a notice given with the cable in there is no second one`() {
        val w = BatteryLowWatch()
        assertEquals(listOf(false, false, true), w.run(14 to true, 13 to true, 12 to true))
        assertEquals(listOf(false, false, false, false), w.run(12 to false, 12 to true, 11 to true, 10 to true))
    }

    @Test
    fun `a rise to 20 closes the fall, and the next one has its own two notices`() {
        val w = BatteryLowWatch()
        assertEquals(listOf(true, false, false), w.run(15 to false, 20 to true, 19 to true))
        assertEquals("armed again, the first notice of the new fall is the plugged one", listOf(false, false, false, true), w.run(18 to true, 17 to true, 16 to true, 15 to true))
        assertEquals("and it has no second", listOf(false, false), w.run(14 to true, 13 to true))
        assertEquals(listOf(false, true, false, false, true), w.run(20 to true, 15 to false, 15 to true, 14 to true, 13 to true))
    }

    @Test
    fun `a resumed projection does not know how the first notice was given, and does not tell again`() {
        val w = BatteryLowWatch(alreadyTold = true)
        assertEquals(listOf(false, false, false, false), w.run(14 to false, 14 to true, 13 to true, 12 to true))
        assertTrue("the pill says it anyway", w.lowNow)
    }
}
