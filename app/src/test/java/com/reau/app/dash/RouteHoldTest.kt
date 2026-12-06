package com.reau.app.dash

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The route card held back after the dash's own "Exit navigation?" ([RouteHold]): nothing held until the exit, the "navigation off" sent in the same step that starts
 * the hold, and the hold ended only by a new guidance: with a guidance active at the exit, an inactive spell of 10 s or more and then an active one, never the guidance Android Auto goes on
 * with or a recalculation; with none active at the exit, the first active one. The hold keeps its own view of whether the guidance is active.
 */
class RouteHoldTest {
    private val hold = RouteHold()
    private val sent = mutableListOf<String>()

    private fun card() = hold.sendUnlessHeld { sent += "card" }

    /** The exit while Android Auto's guidance is active (it was active at [at]). */
    private fun exitGuiding(at: Long = 0, send: () -> Boolean = { true }) {
        hold.active(at)
        hold.hold(nowMs = at, send = send)
    }

    @Test
    fun `with no exit the card and the packet always go`() {
        assertFalse(hold.isHeld)
        assertTrue(card())
        assertTrue(card())
        assertEquals(listOf("card", "card"), sent)
        assertFalse("an active guidance is nothing to end", hold.active(1_000))
    }

    @Test
    fun `the exit sends the navigation off and then the card no longer goes`() {
        hold.active(500)
        assertTrue(
            hold.hold {
                sent += "nav off"
                true
            },
        )
        assertTrue(hold.isHeld)
        assertFalse(card())
        assertEquals(listOf("nav off"), sent)
    }

    @Test
    fun `the guidance Android Auto goes on with is not a new one, however long`() {
        exitGuiding(1_000)
        for (at in listOf(2_000L, 30_000L, 600_000L)) assertFalse("at $at", hold.active(at))
        assertTrue(hold.isHeld)
        assertFalse(card())
    }

    @Test
    fun `a recalculation, an inactive spell shorter than ten seconds, is not a new guidance`() {
        exitGuiding()
        hold.inactive(5_000)
        assertFalse(hold.active(5_000 + RouteHold.NEW_GUIDANCE_AFTER_MS - 1))
        assertTrue(hold.isHeld)
        // The spell was forgotten: the next one counts from its own start.
        hold.inactive(30_000)
        assertFalse(hold.active(35_000))
        assertTrue(hold.isHeld)
    }

    @Test
    fun `an inactive spell of ten seconds or more and then an active guidance is a new one, and the card goes again`() {
        exitGuiding()
        hold.inactive(5_000)
        assertTrue(hold.active(5_000 + RouteHold.NEW_GUIDANCE_AFTER_MS))
        assertFalse(hold.isHeld)
        assertTrue(card())
        assertFalse("it ends once", hold.active(20_000))
    }

    @Test
    fun `the time without a guidance counts from its first inactive message, not the last`() {
        exitGuiding()
        hold.inactive(1_000)
        hold.inactive(9_000)
        hold.inactive(10_500)
        assertTrue(hold.active(11_000))
    }

    @Test
    fun `an exit with no guidance is ended by the first active guidance, however soon it comes`() {
        hold.hold { true }
        assertTrue(hold.isHeld)
        assertFalse(card())
        assertTrue("the first one ends it, with no ten seconds to wait", hold.active(2_000))
        assertFalse(hold.isHeld)
        assertTrue(card())
        assertFalse("it ends once", hold.active(3_000))
    }

    @Test
    fun `an exit with no guidance after one that ended is ended by the next active guidance too`() {
        hold.active(0)
        hold.inactive(1_000)
        hold.hold { true }
        assertTrue(hold.active(1_500))
        assertFalse(hold.isHeld)
    }

    @Test
    fun `a second exit in the middle of a recalculation is ended by the guidance that returns`() {
        exitGuiding(0)
        hold.inactive(5_000)
        hold.hold { true }
        assertTrue(hold.active(6_000))
    }

    @Test
    fun `a second exit with the guidance active still waits for the ten seconds`() {
        exitGuiding(0)
        hold.hold { true }
        assertFalse(hold.active(1_000))
        assertTrue(hold.isHeld)
        hold.inactive(2_000)
        assertTrue(hold.active(2_000 + RouteHold.NEW_GUIDANCE_AFTER_MS))
    }

    @Test
    fun `the hold knows the guidance ended even when nothing was held at the time`() {
        hold.active(0)
        hold.inactive(1_000)
        assertFalse(hold.isHeld)
        hold.hold { true }
        assertTrue("no guidance at the exit: the first active one ends it", hold.active(2_000))
    }

    @Test
    fun `the exit tells whether the navigation off went, and the hold is on either way`() {
        assertFalse(hold.hold { false })
        assertTrue(hold.isHeld)
        assertFalse(card())
    }

    @Test
    fun `an inactive message with nothing held starts no clock for a later hold`() {
        hold.active(0)
        hold.inactive(1_000)
        exitGuiding(2_000)
        assertFalse("the earlier inactive does not count", hold.active(20_000))
        assertTrue(hold.isHeld)
    }

    @Test
    fun `the end of the link lets everything go`() {
        hold.hold { true }
        hold.reset()
        assertFalse(hold.isHeld)
        assertTrue(card())
        assertFalse("nothing is waiting for a guidance any more", hold.active(1_000))
    }

    @Test
    fun `the release ends the hold at once and says whether one was on`() {
        assertFalse("nothing held, nothing released", hold.release())
        exitGuiding()
        assertFalse(card())
        assertTrue(hold.release())
        assertFalse(hold.isHeld)
        assertTrue(card())
        assertFalse("it ends once", hold.release())
        assertFalse("the guidance Android Auto goes on with is no new one", hold.active(1_000))
    }

    @Test
    fun `the release of an exit made with no guidance leaves nothing waiting for the first guidance`() {
        hold.hold { true }
        assertTrue(hold.release())
        assertFalse(hold.active(1_000))
        hold.hold { true }
        assertFalse("a second exit with the guidance active waits for ten seconds again", hold.active(2_000))
        assertTrue(hold.isHeld)
    }

    @Test
    fun `the recovery of the picture holds the card from its projection off to its projection on, and ends by itself`() {
        assertFalse(hold.isRecovering)
        assertTrue(hold.recoveryBegin { sent += "projection off"; true })
        assertTrue(hold.isRecovering)
        assertFalse("the card does not go while the picture is recovered", card())
        assertFalse("the recovery is not the rider's exit: nothing is held in that sense", hold.isHeld)
        hold.recoveryEnd()
        assertFalse(hold.isRecovering)
        assertTrue(card())
        assertEquals(listOf("projection off", "card"), sent)
    }

    @Test
    fun `the recovery does nothing while the rider's exit holds the projection`() {
        hold.active(0)
        hold.hold { true }
        assertFalse(hold.recoveryBegin { sent += "projection off"; true })
        assertFalse(hold.isRecovering)
        assertEquals("the projection off of the recovery never ran", emptyList<String>(), sent)
    }

    @Test
    fun `a link that ends lets the recovery's hold go`() {
        hold.recoveryBegin { true }
        hold.reset()
        assertFalse(hold.isRecovering)
        assertTrue(card())
    }

    @Test
    fun `the recovery's hold, ended with none on, is harmless`() {
        hold.recoveryEnd()
        assertTrue(card())
    }

    // The dash's own 0x0B, which it sends by itself about 1.8 s after the exit (a clock of its own, measured in the dash's behaviour): within 3 s of the exit it is ignored.

    private val quiet = RouteHold.DASH_OWN_OPEN_QUIET_MS

    @Test
    fun `a 0B 1,8 s after the exit is too soon and the hold stays, 5 s after it ends it`() {
        hold.hold(nowMs = 10_000) { true }
        assertEquals(RouteHold.Release.TooSoon(1_800), hold.releaseAfterQuiet(11_800, quiet))
        assertTrue("the ignored 0B left the hold on", hold.isHeld)
        assertFalse("and the card still does not go", card())
        assertEquals(RouteHold.Release.Released, hold.releaseAfterQuiet(15_000, quiet))
        assertFalse(hold.isHeld)
        assertTrue(card())
    }

    @Test
    fun `the quiet time is 3 s counted from the start of the hold, and at exactly 3 s the 0B is still the dash's own`() {
        assertEquals(3_000L, quiet)
        hold.hold(nowMs = 0) { true }
        assertEquals(RouteHold.Release.TooSoon(0), hold.releaseAfterQuiet(0, quiet))
        assertEquals(RouteHold.Release.TooSoon(3_000), hold.releaseAfterQuiet(3_000, quiet))
        assertEquals(RouteHold.Release.Released, hold.releaseAfterQuiet(3_001, quiet))
    }

    @Test
    fun `with nothing held the 0B has nothing to end`() {
        assertEquals(RouteHold.Release.NotHeld, hold.releaseAfterQuiet(1_800, quiet))
        hold.hold(nowMs = 0) { true }
        hold.release()
        assertEquals("a hold that ended is no hold", RouteHold.Release.NotHeld, hold.releaseAfterQuiet(9_000, quiet))
        hold.hold(nowMs = 0) { true }
        hold.reset()
        assertEquals("nor one the link's end let go", RouteHold.Release.NotHeld, hold.releaseAfterQuiet(9_000, quiet))
    }

    @Test
    fun `a second exit starts the quiet time again from itself`() {
        hold.hold(nowMs = 0) { true }
        hold.release()
        hold.hold(nowMs = 20_000) { true }
        assertEquals(RouteHold.Release.TooSoon(1_800), hold.releaseAfterQuiet(21_800, quiet))
    }

    @Test
    fun `the guidance rule is the same after the quiet release as after any release`() {
        hold.hold(nowMs = 0) { true }
        assertEquals(RouteHold.Release.Released, hold.releaseAfterQuiet(5_000, quiet))
        // Nothing held now: a new guidance has nothing to end, and the next exit's hold knows no old clock.
        assertFalse(hold.active(6_000))
        hold.hold(nowMs = 7_000) { true }
        assertFalse("a guidance that never went inactive is the old one", hold.active(8_000))
        assertTrue(hold.isHeld)
    }
}
