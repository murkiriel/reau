package com.reau.app.ui

import androidx.compose.ui.graphics.Color
import com.reau.app.trips.TripFix
import com.reau.app.trips.TripHindrance
import com.reau.app.trips.TripMoment
import com.reau.app.trips.TripParked
import com.reau.app.trips.TripStatus
import java.util.Locale
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** The rules of the card "Onde estacionei": what it says, when it points, how far it says the bike is and how the tap on "update" ends. */
class TripParkedLookTest {
    private val bike = TripParked.of(TripFix(0, 10.001, 20.0, 5f), 1_000, 0)
    private val here = TripFix(100_000, 10.0, 20.0, 5f)
    private val off = TripStatus()
    private val recording = TripStatus(TripMoment.STANDING)

    private fun sight(fix: TripFix? = here, nowMs: Long = 101_000, compass: CompassSays? = CompassSays.GOOD, seeking: Boolean = false) =
        ParkedSight(fix, nowMs, compass, seeking = seeking)

    private fun card(
        read: ParkedRead? = ParkedRead(bike), looking: Boolean = false, linked: Boolean = false, status: TripStatus = off, sight: ParkedSight = sight(),
    ) = TripParkedLook.card(read, looking, linked, status, sight)

    @Test
    fun `before the point is read the card holds its place, and with none it says so`() {
        assertEquals(ParkedSays.LOADING, card(read = null).says)
        assertEquals(ParkedSays.NOTHING, card(read = ParkedRead(null)).says)
        assertNull(card(read = ParkedRead(null)).bearing)
        assertNull(card(read = ParkedRead(null)).meters)
    }

    @Test
    fun `with a point and a good reading it says how far and points at it, by where the screen points`() {
        val card = card()
        assertEquals(ParkedSays.POINT, card.says)
        assertSame(bike, card.point)
        assertEquals(111, card.meters)
        assertEquals(0f, card.bearing!!, 0.1f)
        assertEquals(270f, parkedArrow(card.bearing, 90f)!!, 0.1f)
        assertEquals(90f, parkedArrow(card.bearing, 270f)!!, 0.1f)
    }

    @Test
    fun `with no compass, no reading, an old one or an unsure one, there is no arrow and only what is known is said`() {
        assertNull(parkedArrow(card().bearing, null))
        assertNull(parkedArrow(null, 10f))
        for (bad in listOf(sight(fix = null), sight(nowMs = 111_000), sight(fix = TripFix(100_000, 10.0, 20.0, 26f)), sight(fix = TripFix(100_000, 10.0, 20.0, null)))) {
            val card = card(sight = bad)
            assertEquals(ParkedSays.POINT, card.says)
            assertNull(card.meters)
            assertNull(card.bearing)
        }
    }

    @Test
    fun `a few metres from the bike, or less than the error of the reading, there is no arrow`() {
        fun at(north: Double, errorM: Float = 5f) = card(sight = sight(fix = TripFix(100_000, 10.001 - north / 111_195.0, 20.0, errorM)))
        assertNull(at(14.0).bearing)
        assertEquals(14, at(14.0).meters)
        assertTrue(at(17.0).bearing != null)
        assertNull(at(20.0, 24f).bearing)
        assertTrue(at(26.0, 24f).bearing != null)
    }

    /** The card for a phone [north] metres from the bike, with the error [errorM], after one that said [wasNear]. */
    private fun from(north: Double, errorM: Float = 5f, wasNear: Boolean = false, compass: CompassSays = CompassSays.GOOD, linked: Boolean = false) = card(
        linked = linked, sight = ParkedSight(TripFix(100_000, 10.001 - north / 111_195.0, 20.0, errorM), 101_000, compass, wasNear),
    )

    @Test
    fun `only a needle that points is gold, one that stands still is a dull neutral`() {
        val still = parkedNeedle(pointing = false, face = Color.White, gold = Color.Yellow, edge = Color.Black, neutral = Color.Gray)
        assertEquals("fill and edge alike", still.first, still.second)
        assertFalse(still.first in listOf(Color.Yellow, Color.White, Color.Gray))
        assertEquals(Color.Yellow to Color.Black, parkedNeedle(pointing = true, face = Color.White, gold = Color.Yellow, edge = Color.Black, neutral = Color.Gray))
    }

    @Test
    fun `the bike is close by up to 15 metres, or the error of the reading when that is more`() {
        assertTrue(from(0.0).near)
        assertTrue(from(14.0).near)
        assertFalse(from(17.0).near)
        assertTrue(from(20.0, 24f).near)
        assertFalse(from(26.0, 24f).near)
    }

    @Test
    fun `once close by it stays so a little past the limit, and no more than that`() {
        assertTrue(from(19.0, wasNear = true).near)
        assertNull("and no arrow meanwhile", from(19.0, wasNear = true).bearing)
        assertFalse(from(21.0, wasNear = true).near)
        assertTrue(from(28.0, 24f, wasNear = true).near)
        assertFalse(from(30.0, 24f, wasNear = true).near)
    }

    @Test
    fun `readings about the limit do not change the drawing each time`() {
        val nearness = ParkedNear()
        val said = listOf(18.0, 14.0, 16.0, 14.0, 19.0, 15.5, 22.0, 18.0, 16.0, 14.0).map { north -> nearness.next { from(north, wasNear = it) }.near }
        assertEquals(listOf(false, true, true, true, true, true, false, false, false, true), said)
    }

    @Test
    fun `a card that says nothing of how far leaves what was close by as it was`() {
        val nearness = ParkedNear()
        val told = mutableListOf<Boolean>()
        fun next(card: ParkedCard) = nearness.next { told += it; card }
        next(from(10.0))
        next(card(looking = true))
        next(card(sight = sight(fix = null)))
        next(from(40.0))
        next(card(looking = true))
        assertEquals(listOf(false, true, true, true, false), told)
    }

    @Test
    fun `never close by with no point, no good reading or a panel or pod connected, whatever was said before`() {
        val bad = listOf(
            sight(fix = null), sight(nowMs = 111_000), sight(fix = TripFix(100_000, 10.001, 20.0, 26f)), sight(fix = TripFix(100_000, 10.001, 20.0, null)),
        )
        for (sight in bad) assertFalse(card(sight = ParkedSight(sight.fix, sight.nowMs, wasNear = true)).near)
        assertFalse(card(read = ParkedRead(null)).near)
        assertFalse(card(looking = true).near)
        assertFalse(from(0.0, linked = true, wasNear = true).near)
        for (moment in listOf(TripMoment.READY, TripMoment.SEARCHING)) assertFalse(card(linked = true, status = TripStatus(moment)).near)
    }

    @Test
    fun `a compass not to be trusted does not make the bike close by, nor take that away`() {
        assertFalse(from(100.0, compass = CompassSays.WRONG).near)
        assertTrue(from(100.0, compass = CompassSays.WRONG).poor)
        assertTrue(from(10.0, compass = CompassSays.WRONG).near)
        assertEquals(ParkedFace.NEAR, parkedFace(from(10.0, compass = CompassSays.WRONG)))
        assertEquals(ParkedFace.NEAR, parkedFace(from(10.0)))
        assertFalse(from(19.0, wasNear = true, compass = CompassSays.WRONG).poor)
    }

    @Test
    fun `connected and recording, the point is kept by itself and neither how far nor which way is told`() {
        for (moment in listOf(TripMoment.READY, TripMoment.MOVING, TripMoment.STANDING)) {
            val card = card(linked = true, status = TripStatus(moment))
            assertEquals(ParkedSays.AUTO, card.says)
            assertNull(card.meters)
            assertNull(card.bearing)
            assertEquals("also with none yet", ParkedSays.AUTO, card(read = ParkedRead(null), linked = true, status = TripStatus(moment)).says)
        }
        assertNull(TripParkedLook.kept(linked = false, recording))
    }

    @Test
    fun `connected with no GPS, the card says that it looks for it`() {
        val card = card(linked = true, status = TripStatus(TripMoment.SEARCHING))
        assertEquals(ParkedSays.SEARCHING, card.says)
        assertNull(card.meters)
        assertNull(card.bearing)
    }

    @Test
    fun `connected with nothing being put there, the card does not say that the point is kept by itself`() {
        val nothing = listOf(
            TripStatus(TripMoment.STANDING, hindrance = TripHindrance.TURN_ON_AGAIN), TripStatus(TripMoment.FAILED), TripStatus(TripMoment.WAITING), off,
            TripStatus(TripMoment.MOVING, placeDropped = true), TripStatus(TripMoment.SEARCHING, placeDropped = true),
        )
        for (status in nothing) {
            val card = card(linked = true, status = status)
            assertEquals("$status", ParkedSays.POINT, card.says)
            assertNull(card.meters)
            assertNull(card.bearing)
            assertEquals(ParkedSays.NOTHING, card(read = ParkedRead(null), linked = true, status = status).says)
        }
    }

    @Test
    fun `a compass that is off is told only where there would be an arrow`() {
        for (off in listOf(CompassSays.DOUBTED, CompassSays.WRONG)) {
            assertTrue(card(sight = sight(compass = off)).poor)
            assertFalse(card(sight = sight(fix = null, compass = off)).poor)
            assertFalse(card(sight = sight(fix = TripFix(100_000, 10.001, 20.0, 5f), compass = off)).poor)
        }
        assertFalse(card().poor)
        assertFalse(card(sight = sight(compass = null)).poor)
    }

    @Test
    fun `far from the bike the compass turns, with a doubted one too, and one not to be trusted gives way to a question mark`() {
        assertEquals(ParkedFace.TURNING, parkedFace(card()))
        assertEquals(ParkedFace.TURNING, parkedFace(card(sight = sight(compass = CompassSays.DOUBTED))))
        assertEquals(ParkedFace.UNSURE, parkedFace(card(sight = sight(compass = CompassSays.WRONG))))
    }

    @Test
    fun `with no way to point at the compass stands still, and points at nothing`() {
        val still = listOf(
            card(sight = sight(fix = null)), card(sight = sight(nowMs = 111_000)), card(sight = sight(compass = null)), card(read = ParkedRead(null)),
            card(read = null), card(linked = true), card(linked = true, sight = sight(fix = null, seeking = true)), card(linked = true, status = TripStatus(TripMoment.STANDING)),
            card(linked = true, status = TripStatus(TripMoment.SEARCHING)),
        )
        for (card in still) assertEquals("${card.says} ${card.compass}", ParkedFace.STILL, parkedFace(card))
    }

    @Test
    fun `while the place of the phone is looked for the light goes round, by itself or by the rider's tap, and gives way to what is found`() {
        assertEquals(ParkedFace.SEEKING, parkedFace(card(sight = sight(fix = null, seeking = true))))
        assertEquals("the last reading is old", ParkedFace.SEEKING, parkedFace(card(sight = sight(nowMs = 111_000, seeking = true))))
        assertEquals(ParkedFace.SEEKING, parkedFace(card(looking = true)))
        assertEquals("the first tap, with no point yet", ParkedFace.SEEKING, parkedFace(card(read = ParkedRead(null), looking = true)))
        assertEquals("found", ParkedFace.TURNING, parkedFace(card(sight = sight(seeking = true))))
        assertEquals("nothing to point at", ParkedFace.STILL, parkedFace(card(read = ParkedRead(null), sight = sight(fix = null, seeking = true))))
    }

    @Test
    fun `while the place of now is asked, the card says so and keeps the old point`() {
        val card = card(looking = true)
        assertEquals(ParkedSays.LOOKING, card.says)
        assertSame(bike, card.point)
        assertNull(card.bearing)
    }

    @Test
    fun `the heading is of the top of the screen lying flat, of the back of the phone held upright, and they agree in between`() {
        // The phone turned `yaw` east of north and tipped up by `tip`, both in degrees; the matrix is from the phone to east, north and up.
        fun phone(yaw: Double, tip: Double): FloatArray {
            val y = Math.toRadians(yaw)
            val t = Math.toRadians(tip)
            val right = doubleArrayOf(cos(y), -sin(y), 0.0)
            val top = doubleArrayOf(sin(y) * cos(t), cos(y) * cos(t), sin(t))
            val out = doubleArrayOf(-sin(y) * sin(t), -cos(y) * sin(t), cos(t))
            return FloatArray(9) { listOf(right, top, out)[it % 3][it / 3].toFloat() }
        }
        for (yaw in listOf(0.0, 90.0, 200.0)) {
            for (tip in listOf(0.0, 45.0, 90.0)) assertEquals("$yaw $tip", yaw.toFloat(), TripParkedLook.heading(phone(yaw, tip), 0)!!, 0.1f)
        }
        // Turned on its side, the top of the screen is another edge of the phone.
        assertEquals(90f, TripParkedLook.heading(phone(0.0, 0.0), 1)!!, 0.1f)
        assertEquals(180f, TripParkedLook.heading(phone(0.0, 0.0), 2)!!, 0.1f)
        assertEquals(270f, TripParkedLook.heading(phone(0.0, 0.0), 3)!!, 0.1f)
        assertNull("tipped the other way by half a right angle, top and back cancel out and point nowhere", TripParkedLook.heading(phone(0.0, -45.0), 0))
    }

    @Test
    fun `the compass is eased the short way round, and left alone while it wavers`() {
        assertEquals(10f, TripParkedLook.eased(null, 10f))
        assertEquals(10f, TripParkedLook.eased(10f, 12.9f))
        assertEquals(20f, TripParkedLook.eased(10f, 30f), 0.01f)
        assertEquals(0f, TripParkedLook.eased(350f, 10f), 0.01f)
        assertEquals(350f, TripParkedLook.eased(10f, 330f), 0.01f)
    }

    @Test
    fun `the four ways of the arrow`() {
        val sides = listOf(0f, 44f, 46f, 134f, 136f, 224f, 226f, 314f, 316f).map(TripParkedLook::side)
        assertEquals(
            listOf(ParkedSide.AHEAD, ParkedSide.AHEAD, ParkedSide.RIGHT, ParkedSide.RIGHT, ParkedSide.BEHIND, ParkedSide.BEHIND, ParkedSide.LEFT, ParkedSide.LEFT, ParkedSide.AHEAD),
            sides,
        )
    }

    @Test
    fun `the distance is in metres or feet while near, then in kilometres or miles`() {
        val km = TripNumbers(miles = false, Locale.US)
        assertEquals("320 m", TripParkedLook.distance(km, 320))
        assertEquals("999 m", TripParkedLook.distance(km, 999))
        assertEquals("1.0 km", TripParkedLook.distance(km, 1_000))
        val miles = TripNumbers(miles = true, Locale.US)
        assertEquals("328 ft", TripParkedLook.distance(miles, 100))
        assertEquals("997 ft", TripParkedLook.distance(miles, 304))
        assertEquals("0.2 mi", TripParkedLook.distance(miles, 305))
    }

    @Test
    fun `the buttons go under the words only when these would have too little room`() {
        assertFalse(TripParkedLook.stacked(348f, 1f))
        assertTrue(TripParkedLook.stacked(348f, 2f))
        assertTrue(TripParkedLook.stacked(256f, 1f))
        assertFalse(TripParkedLook.stacked(280f, 1f))
    }

    @Test
    fun `what keeps the place from being asked`() {
        assertNull(parkedBlocker(useLocation = true, fine = true, locationOn = true))
        assertEquals(ParkedUpdate.NOT_USED, parkedBlocker(useLocation = false, fine = false, locationOn = false))
        assertEquals(ParkedUpdate.NO_PERMISSION, parkedBlocker(useLocation = true, fine = false, locationOn = false))
        assertEquals(ParkedUpdate.LOCATION_OFF, parkedBlocker(useLocation = true, fine = true, locationOn = false))
    }

    @Test
    fun `with no good reading nothing is written, and a file that cannot be written is told`() = runBlocking {
        val kept = ArrayList<TripFix>()
        fun keeps(ok: Boolean): suspend (TripFix) -> Boolean = { kept += it; ok }
        assertEquals(ParkedUpdate.NO_FIX, parkedUpdate({ null }, keeps(true)))
        assertTrue(kept.isEmpty())
        assertEquals(ParkedUpdate.SAVED, parkedUpdate({ here }, keeps(true)))
        assertEquals(ParkedUpdate.NOT_SAVED, parkedUpdate({ here }, keeps(false)))
        assertEquals(listOf(here, here), kept)
    }
}
