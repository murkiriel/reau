package com.reau.app.ui

import android.os.PowerManager
import com.reau.app.R
import com.reau.app.data.LogFiles
import com.reau.app.settings.REauSettings
import com.reau.app.trips.TripEntry
import com.reau.app.trips.TripHindrance
import com.reau.app.trips.TripLog
import com.reau.app.trips.TripMoment
import com.reau.app.trips.TripSign
import com.reau.app.trips.TripStatus
import com.reau.app.trips.TripTotals
import com.reau.app.trips.TripTrouble
import java.io.File
import java.time.DayOfWeek
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the page of the trips and its shortcut say of each state of the recording. */
class TripLookTest {
    private val moments = TripMoment.entries.map { TripStatus(it) }
    private val hindrances = TripHindrance.entries.map { TripStatus(TripMoment.WAITING, it) }

    @Test
    fun `in a release there is no shortcut, whatever was chosen, and in a debug build it is always there`() {
        for (on in listOf(true, false)) {
            val settings = REauSettings(tripHistory = on)
            assertNull(TripLook.switch(settings, debugBuild = false))
            assertEquals(on, TripLook.switch(settings, debugBuild = true))
        }
    }

    @Test
    fun `a week begins as it does where the phone is from`() {
        assertEquals(listOf(DayOfWeek.SUNDAY, DayOfWeek.SUNDAY, DayOfWeek.MONDAY, DayOfWeek.MONDAY, DayOfWeek.SUNDAY), listOf("BR", "US", "DE", "IT", "IN").map(TripLook::weekStart))
        assertEquals("a phone that does not say", DayOfWeek.MONDAY, TripLook.weekStart(""))
    }

    @Test
    fun `each moment and each thing in the way has its own words`() {
        val said = (moments + hindrances).map { TripLook.state(it, pod = false) }
        assertEquals(said, said.distinct())
        assertFalse(0 in said)
        assertEquals(R.string.trips_state_moving, TripLook.state(TripStatus(TripMoment.MOVING), pod = false))
        assertEquals(R.string.trips_state_standing, TripLook.state(TripStatus(TripMoment.STANDING), pod = false))
        assertEquals(R.string.trips_no_room, TripLook.state(TripStatus(TripMoment.WAITING, TripHindrance.NO_ROOM), pod = false))
        assertEquals("what is in the way comes before the moment", R.string.trips_no_permission, TripLook.state(TripStatus(TripMoment.OFF, TripHindrance.NO_PERMISSION), pod = true))
    }

    @Test
    fun `the panel that is waited for is the one in use`() {
        assertEquals(R.string.trips_state_waiting, TripLook.state(TripStatus(TripMoment.WAITING), pod = false))
        assertEquals(R.string.trips_state_waiting_pod, TripLook.state(TripStatus(TripMoment.WAITING), pod = true))
        for (status in (moments + hindrances).filter { it != TripStatus(TripMoment.WAITING) }) assertEquals("$status", TripLook.state(status, pod = false), TripLook.state(status, pod = true))
    }

    @Test
    fun `a button is offered only for what REau can do`() {
        val ways = hindrances.associate { it.hindrance to TripLook.way(it) }.filterValues { it != null }
        assertEquals(
            mapOf(
                TripHindrance.NO_PERMISSION to TripLook.Way.ASK_PRECISE, TripHindrance.ONLY_APPROXIMATE to TripLook.Way.ASK_PRECISE,
                TripHindrance.LOCATION_NOT_USED to TripLook.Way.USE_LOCATION,
            ),
            ways,
        )
        for (status in moments) assertNull("$status", TripLook.way(status))
    }

    @Test
    fun `the shortcut says that it is off, that something is in the way, that a trip is under way, or else how many there are`() {
        for (status in moments + hindrances) assertEquals("$status", R.string.trips_tile_off, TripLook.tile(on = false, status))
        assertEquals(R.string.trips_tile_no_room, TripLook.tile(on = true, TripStatus(TripMoment.WAITING, TripHindrance.NO_ROOM)))
        for (status in hindrances.filter { it.hindrance != TripHindrance.NO_ROOM }) assertEquals("$status", R.string.trips_tile_not, TripLook.tile(on = true, status))
        assertEquals(R.string.trips_tile_not, TripLook.tile(on = true, TripStatus(TripMoment.FAILED)))
        for (moment in listOf(TripMoment.SEARCHING, TripMoment.MOVING, TripMoment.STANDING)) {
            assertEquals("$moment", R.string.trips_state_moving, TripLook.tile(on = true, TripStatus(moment, current = 5)))
        }
        for (moment in TripMoment.entries - TripMoment.FAILED) assertNull("$moment", TripLook.tile(on = true, TripStatus(moment)))
    }

    @Test
    fun `each thing that may call attention has its own words`() {
        val said = TripTrouble.entries.map(TripLook::sign)
        assertEquals(said, said.distinct())
        assertFalse(0 in said)
        assertEquals("what the main screen's notice says of the same", R.string.warn_system_closed_title, TripLook.sign(TripTrouble.ENDED))
    }

    @Test
    fun `of the log it is said that nothing called attention, that it is not all, or that there is none`() {
        val spot = LogFiles.Spot(File("ride-1.log"), 0)
        val sign = TripSign(TripTrouble.PHONE_HOT, 1, 0, spot, null)
        assertEquals("while it is read, nothing is said of what is in it", listOf(R.string.trip_log_reading), TripLook.log(null))
        assertEquals(listOf(R.string.trip_log_none), TripLook.log(TripLog()))
        assertEquals(listOf(R.string.trip_log_quiet), TripLook.log(TripLog(listOf(spot), whole = true)))
        assertEquals("quiet in the part that there is", listOf(R.string.trip_log_quiet, R.string.trip_log_part), TripLook.log(TripLog(listOf(spot), whole = false)))
        assertEquals("the signs speak for themselves", emptyList<Int>(), TripLook.log(TripLog(listOf(spot), whole = true, listOf(sign))))
        assertEquals(listOf(R.string.trip_log_part), TripLook.log(TripLog(listOf(spot), whole = false, listOf(sign))))
        assertEquals("the trip's own log is gone, and the next process told how it ended", listOf(R.string.trip_log_part), TripLook.log(TripLog(emptyList(), whole = false, listOf(sign))))
    }

    @Test
    fun `what can go out of REau is over, and can be read`() {
        val trips = listOf(4L, 3L, 2L, 1L).map { TripEntry(it, 0, 0, TripTotals(meters = 900), readable = it != 2L) }
        fun shared(status: TripStatus) = TripsUi(true, status, trips, 0, 0, TripNumbers(miles = false, Locale.ROOT)).toShare.map { it.id }
        assertEquals(listOf(4L, 3L, 1L), shared(TripStatus()))
        assertEquals("not the one being recorded", listOf(3L, 1L), shared(TripStatus(TripMoment.MOVING, current = 4, held = 4)))
        for (moment in listOf(TripMoment.WAITING, TripMoment.FAILED)) assertEquals("nor one that may still go on", listOf(3L, 1L), shared(TripStatus(moment, held = 4)))
    }

    @Test
    fun `the battery saver is told of only where it stops the GPS`() {
        assertTrue(TripLook.saverStopsGps(PowerManager.LOCATION_MODE_GPS_DISABLED_WHEN_SCREEN_OFF))
        assertTrue(TripLook.saverStopsGps(PowerManager.LOCATION_MODE_ALL_DISABLED_WHEN_SCREEN_OFF))
        assertTrue(TripLook.saverStopsGps(PowerManager.LOCATION_MODE_THROTTLE_REQUESTS_WHEN_SCREEN_OFF))
        assertFalse("REau is in the foreground by its service", TripLook.saverStopsGps(PowerManager.LOCATION_MODE_FOREGROUND_ONLY))
        assertFalse(TripLook.saverStopsGps(PowerManager.LOCATION_MODE_NO_CHANGE))
    }
}
