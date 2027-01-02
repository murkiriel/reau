package com.reau.app.trips

import com.reau.app.service.DashLink
import com.reau.app.service.Phase
import com.reau.app.service.PodLink
import com.reau.app.service.Projection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** When the GPS is on for the trips. Everything it needs on, and each thing that turns it off alone. */
class TripGpsRuleTest {
    private val riding = TripFacts(wanted = true, running = true, linked = true)

    @Test
    fun `it is on while REau projects with the panel connected`() {
        assertTrue(TripGpsRule.wantsGps(riding, quietMs = 0))
        assertTrue("for as long as it takes", TripGpsRule.wantsGps(riding, quietMs = 9 * 3_600_000L))
        assertFalse("not by default", TripGpsRule.wantsGps(TripFacts(running = true, linked = true), quietMs = 0))
    }

    @Test
    fun `with REau off the page is told what would be in the way, and a recording under way says it by itself`() {
        val off = TripStatus(changes = 7)
        assertEquals(TripStatus(TripMoment.OFF, TripHindrance.NO_PERMISSION, changes = 7), off.seenOff(TripFacts(wanted = true, place = PlaceAccess.NONE)))
        assertEquals("and that it is no longer there", off, off.copy(hindrance = TripHindrance.NO_ROOM).seenOff(TripFacts(wanted = true)))
        for (moment in TripMoment.entries - TripMoment.OFF) {
            val status = TripStatus(moment, current = 5)
            assertEquals(status, status.seenOff(TripFacts(wanted = true, place = PlaceAccess.NONE)))
        }
    }

    @Test
    fun `each thing in the way turns it off, and is what the page says`() {
        val inTheWay = mapOf(
            riding.copy(place = PlaceAccess.NONE) to TripHindrance.NO_PERMISSION,
            riding.copy(place = PlaceAccess.APPROXIMATE) to TripHindrance.ONLY_APPROXIMATE,
            riding.copy(useLocation = false) to TripHindrance.LOCATION_NOT_USED,
            riding.copy(phoneLocation = false) to TripHindrance.PHONE_LOCATION_OFF,
            riding.copy(room = false) to TripHindrance.NO_ROOM,
            riding.copy(serverOnly = true) to TripHindrance.SERVER_ONLY,
            riding.copy(serviceLocates = false) to TripHindrance.TURN_ON_AGAIN,
        )
        assertEquals(TripHindrance.entries.toSet(), inTheWay.values.toSet())
        for ((facts, wanted) in inTheWay) {
            assertEquals(wanted, TripGpsRule.hindrance(facts))
            assertFalse("$wanted", TripGpsRule.wantsGps(facts, quietMs = 0))
        }
        assertNull(TripGpsRule.hindrance(riding))
        assertFalse(TripGpsRule.wantsGps(riding.copy(wanted = false), quietMs = 0))
        assertFalse(TripGpsRule.wantsGps(riding.copy(running = false), quietMs = 0))
    }

    @Test
    fun `what only a running projection has in the way is not said before Ligar`() {
        assertNull(TripGpsRule.hindrance(TripFacts(serverOnly = true, serviceLocates = false)))
    }

    @Test
    fun `the panel is gone only after it was seen, and a Pod on its clock is not`() {
        for (seen in listOf(true, false)) assertEquals(TripPanel.HERE, TripPanel.of(riding, seen))
        val gone = riding.copy(linked = false)
        assertEquals(TripPanel.SILENT, TripPanel.of(gone, seen = false))
        assertEquals(TripPanel.GONE, TripPanel.of(gone, seen = true))
        assertEquals(TripPanel.SILENT, TripPanel.of(gone.copy(podOnClock = true), seen = true))
    }

    @Test
    fun `with the panel gone it stays for eight minutes, longer than a stop that is of the trip, and with the Pod on its clock for the hour that REau stays on`() {
        val gone = riding.copy(linked = false)
        assertTrue(TripGpsRule.wantsGps(gone, quietMs = 480_000))
        assertTrue(TripGpsRule.QUIET_MS > TripRules.ALONE_MS)
        assertFalse(TripGpsRule.wantsGps(gone, quietMs = 480_001))
        val clock = gone.copy(podOnClock = true)
        assertTrue(TripGpsRule.wantsGps(clock, quietMs = 3_600_000))
        assertFalse(TripGpsRule.wantsGps(clock, quietMs = 3_600_001))
    }

    @Test
    fun `the projection says what it is of the bike`() {
        val base = TripFacts(wanted = true)
        fun of(state: Projection) = base.with(state)
        assertFalse(of(Projection()).running)
        assertFalse("only while it runs", of(Projection(Phase.PREPARING, dash = DashLink.READY)).linked)
        val dash = Projection(Phase.RUNNING, dash = DashLink.READY)
        assertEquals(base.copy(running = true, linked = true), of(dash))
        assertEquals("the wallpaper rides too", base.copy(running = true, linked = true), of(dash.copy(card = true)))
        assertFalse(of(dash.copy(dash = DashLink.CONNECTING)).linked)
        assertTrue(of(Projection(Phase.RUNNING, networkServer = true)).serverOnly)
        assertFalse("with the Pod the server changes nothing", of(Projection(Phase.RUNNING, networkServer = true, podMode = true)).serverOnly)
        assertFalse("nor with the wallpaper", of(dash.copy(networkServer = true, card = true)).serverOnly)
        val pod = Projection(Phase.RUNNING, podMode = true, pod = PodLink.READY)
        assertEquals(base.copy(running = true, linked = true, podMode = true), of(pod))
        assertEquals(base.copy(running = true, podOnClock = true, podMode = true), of(pod.copy(podLostAtMs = 5)))
        val missing = pod.copy(pod = PodLink.SCANNING, podLostAtMs = 5, podGoneAtRest = true)
        assertEquals("found missing from its clock", base.copy(running = true, podOnClock = true, podMode = true), of(missing.copy(podGoneFromClock = true)))
        assertEquals("lost with a route on that is over since", base.copy(running = true, podMode = true), of(missing))
        assertFalse("a dash left from before is no Pod", of(pod.copy(pod = PodLink.DROPPED, podLostAtMs = 5, dash = DashLink.READY)).linked)
    }
}
