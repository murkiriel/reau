package com.reau.app.pod

import com.reau.app.aa.NavGuidance
import com.reau.app.dash.nav.DrivingSide
import java.time.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The rules that turn Android Auto's guidance into what the pod shows, with a virtual clock. */
class PodNavAdapterTest {
    private var now = 1_000L
    private var wall = LocalTime.of(14, 5, 10)
    private var options = PodNavOptions()
    private val adapter = PodNavAdapter({ now }, { wall }, { options })

    private fun guidance(
        type: Int = 8, meters: Int = 300, exit: Int = 0, total: Int = 5_000, eta: String = "14:35", seconds: Long = 1_800L,
        next: Int = -1, nextExit: Int = 0, rerouting: Boolean = false,
    ) = NavGuidance(
        active = true, rerouting = rerouting, maneuverType = type, roundaboutExitNumber = exit, distanceToManeuverMeters = meters,
        distanceRemainingMeters = total, timeToArrivalSeconds = seconds, estimatedTimeAtArrival = eta, nextManeuverType = next, nextRoundaboutExit = nextExit,
    )

    private fun nav(g: NavGuidance = guidance()): PodScreen.Nav = adapter.screen(g) as PodScreen.Nav

    // ---- The plain screen ----

    @Test
    fun `a turn right in 300 m with 5 km to go`() {
        val s = nav()
        assertEquals(0x15, s.icon)
        assertEquals(PodDistance(300, PodUnit.METERS), s.distance)
        assertEquals(PodScreen.NO_NEXT, s.next)
        assertEquals(PodBottom.Total(PodDistance(50, PodUnit.KM_TENTHS)), s.bottom)
        assertEquals(false, s.night)
        assertEquals("the ramp of the wire is the default", 6, s.proximity)
        assertEquals(PodNavLayout.FILLER, s.layout)
    }

    @Test
    fun `the distance goes in kilometres from a kilometre on`() {
        assertEquals(PodDistance(15, PodUnit.KM_TENTHS), nav(guidance(meters = 1_500)).distance)
        assertEquals(PodDistance(999, PodUnit.METERS), nav(guidance(meters = 999)).distance)
    }

    @Test
    fun `an unknown distance, after a known one, is the last known one and never zero metres`() {
        nav(guidance(meters = 300))
        now += 2_000
        assertEquals(PodDistance(300, PodUnit.METERS), nav(guidance(meters = -1)).distance)
    }

    @Test
    fun `the imperial setting makes feet and tenths of a mile`() {
        options = options.copy(imperial = true)
        assertEquals(PodDistance(350, PodUnit.FEET), nav(guidance(meters = 100)).distance)
        assertEquals(PodUnit.MILE_TENTHS, nav(guidance(meters = 5_000, total = 80_000)).bottom.let { (it as PodBottom.Total).distance.unit })
    }

    @Test
    fun `night is the setting`() {
        options = options.copy(night = true)
        assertEquals(true, nav().night)
        options = options.copy(night = false)
        assertEquals(false, nav().night)
    }

    @Test
    fun `the roundabout takes the exit and the side of the road`() {
        assertEquals(0x31 + 2, nav(guidance(type = 30, exit = 2)).icon)
        options = options.copy(drivingSide = DrivingSide.LEFT_HAND)
        assertEquals(0x0A + 2, nav(guidance(type = 30, exit = 2)).icon)
    }

    // ---- The bottom line ----

    @Test
    fun `no total distance known is no bottom line`() {
        assertEquals(PodBottom.None, nav(guidance(total = -1)).bottom)
    }

    @Test
    fun `the arrival time from the text, in 24 hours and in 12`() {
        options = options.copy(bottom = PodBottomMode.ARRIVAL_TIME)
        assertEquals(PodBottom.Arrival(14, 35, twelveHour = false), nav().bottom)
        options = options.copy(twelveHour = true)
        assertEquals(PodBottom.Arrival(14, 35, twelveHour = true), nav().bottom)
    }

    @Test
    fun `an arrival that Android Auto says in 12 hours is read`() {
        options = options.copy(bottom = PodBottomMode.ARRIVAL_TIME)
        assertEquals(PodBottom.Arrival(17, 28, false), nav(guidance(eta = "5:28 PM")).bottom)
        assertEquals(PodBottom.Arrival(0, 5, false), nav(guidance(eta = "12:05 AM")).bottom)
        assertEquals(PodBottom.Arrival(12, 30, false), nav(guidance(eta = "12:30 PM")).bottom)
    }

    @Test
    fun `an arrival in the phone's language is read, with no seconds left to count it from`() {
        options = options.copy(bottom = PodBottomMode.ARRIVAL_TIME)
        assertEquals("Korean", PodBottom.Arrival(14, 35, false), nav(guidance(eta = "오후 2:35", seconds = -1L)).bottom)
        assertEquals("Indonesian", PodBottom.Arrival(14, 35, false), nav(guidance(eta = "14.35", seconds = -1L)).bottom)
        options = options.copy(bottom = PodBottomMode.REMAINING_TIME)
        assertEquals("and the time left is counted from it", PodBottom.Remaining(0, 30), nav(guidance(eta = "오후 2:35", seconds = -1L)).bottom)
    }

    @Test
    fun `without the text the arrival is now plus the time left`() {
        options = options.copy(bottom = PodBottomMode.ARRIVAL_TIME)
        // 14:05:10 + 1800 s + 30 s rounding = 14:35:50: the minute is 35.
        assertEquals(PodBottom.Arrival(14, 35, false), nav(guidance(eta = "", seconds = 1_800L)).bottom)
        wall = LocalTime.of(23, 50, 0)
        assertEquals(PodBottom.Arrival(0, 20, false), nav(guidance(eta = "", seconds = 1_800L)).bottom)
    }

    @Test
    fun `no arrival at all is no bottom line`() {
        options = options.copy(bottom = PodBottomMode.ARRIVAL_TIME)
        assertEquals(PodBottom.None, nav(guidance(eta = "", seconds = -1L)).bottom)
        assertEquals(PodBottom.None, nav(guidance(eta = "soon", seconds = -1L)).bottom)
    }

    @Test
    fun `a total distance of zero is a distance, not no distance`() {
        assertEquals(PodBottom.Total(PodDistance(0, PodUnit.METERS)), nav(guidance(total = 0)).bottom)
    }

    @Test
    fun `no time left to arrive is now, rounded to the minute`() {
        options = options.copy(bottom = PodBottomMode.ARRIVAL_TIME)
        wall = LocalTime.of(14, 5, 40)
        assertEquals(PodBottom.Arrival(14, 6, false), nav(guidance(eta = "", seconds = 0L)).bottom)
        assertEquals(PodBottom.Arrival(14, 36, false), nav(guidance(eta = "", seconds = 1_800L)).bottom)
    }

    @Test
    fun `an unknown distance has no proximity band`() {
        nav(guidance(meters = 300))
        assertEquals("the band of the distance that is kept", 6, nav(guidance(meters = -1)).proximity)
        assertEquals(4, nav(guidance(meters = 0)).proximity)
    }

    @Test
    fun `the icon that is held is the one of the side of the road`() {
        options = options.copy(drivingSide = DrivingSide.LEFT_HAND)
        assertEquals(0x0A + 2, nav(guidance(type = 31, exit = 2)).icon)
        now += 1_000
        assertEquals(0x0A + 2, nav(guidance(type = 0, meters = 250)).icon)
    }

    @Test
    fun `the time left from the seconds, rounded to the minute`() {
        options = options.copy(bottom = PodBottomMode.REMAINING_TIME)
        assertEquals(PodBottom.Remaining(0, 8), nav(guidance(seconds = 480L)).bottom)
        assertEquals(PodBottom.Remaining(0, 8), nav(guidance(seconds = 505L)).bottom)
        assertEquals(PodBottom.Remaining(0, 9), nav(guidance(seconds = 510L)).bottom)
        assertEquals(PodBottom.Remaining(1, 0), nav(guidance(seconds = 3_600L)).bottom)
        assertEquals(PodBottom.Remaining(2, 35), nav(guidance(seconds = 2 * 3_600L + 35 * 60L)).bottom)
        assertEquals(PodBottom.Remaining(0, 0), nav(guidance(seconds = 0L)).bottom)
    }

    @Test
    fun `the time left from the arrival text when the seconds are not given`() {
        options = options.copy(bottom = PodBottomMode.REMAINING_TIME)
        // 14:05:10 now and an arrival at 14:35 (taken at 14:35:30): 30 min 20 s, 30 min.
        assertEquals(PodBottom.Remaining(0, 30), nav(guidance(eta = "14:35", seconds = -1L)).bottom)
    }

    @Test
    fun `no time left known is no bottom line`() {
        options = options.copy(bottom = PodBottomMode.REMAINING_TIME)
        assertEquals(PodBottom.None, nav(guidance(eta = "", seconds = -1L)).bottom)
    }

    @Test
    fun `the time left never passes 255 hours`() {
        options = options.copy(bottom = PodBottomMode.REMAINING_TIME)
        assertEquals(PodBottom.Remaining(255, 59), nav(guidance(seconds = 999L * 3_600L)).bottom)
    }

    // ---- The proximity band ----

    @Test
    fun `no table is band 0 at any distance`() {
        options = options.copy(proximity = PodProximityTable.OFF)
        for (m in listOf(0, 10, 50, 100, 400, 4_000)) assertEquals(0, nav(guidance(meters = m)).proximity)
    }

    @Test
    fun `the long ramp is the default`() {
        assertEquals(PodProximityTable.LONG_RAMP, PodNavOptions().proximity)
    }

    @Test
    fun `the long ramp`() {
        val cases = listOf(
            0 to 4, 10 to 4, 20 to 4, 21 to 3, 30 to 3, 40 to 3, 41 to 2, 50 to 2, 60 to 2, 61 to 1, 70 to 1, 80 to 1, 81 to 0, 90 to 0, 100 to 0,
            101 to 6, 500 to 6, 501 to 5, 700 to 5, 2_000 to 5, 22_000 to 5,
        )
        for ((m, band) in cases) assertEquals("$m m", band, nav(guidance(meters = m)).proximity)
    }

    @Test
    fun `keep left and right have the band of any other turn`() {
        for (type in listOf(3, 4)) {
            assertEquals(3, nav(guidance(type = type, meters = 30)).proximity)
            assertEquals(0, nav(guidance(type = type, meters = 100)).proximity)
            assertEquals(6, nav(guidance(type = type, meters = 101)).proximity)
        }
    }

    @Test
    fun `the band of the 700 m, 90 m and 10 m seen on the wire`() {
        assertEquals(5, nav(guidance(meters = 700)).proximity)
        assertEquals(0, nav(guidance(meters = 90)).proximity)
        assertEquals(4, nav(guidance(meters = 10)).proximity)
    }

    @Test
    fun `the layout and the generic keep arrows are experiments that are off`() {
        val defaults = PodNavOptions()
        assertEquals(PodNavLayout.FILLER, defaults.layout)
        assertEquals(false, defaults.genericKeepArrows)
        options = options.copy(layout = PodNavLayout.REPEATED)
        assertEquals(PodNavLayout.REPEATED, nav().layout)
    }

    // ---- The small arrow and its gate ----

    @Test
    fun `the small arrow shows from 500 m of the turn`() {
        assertEquals(PodScreen.NO_NEXT, nav(guidance(meters = 501, next = 7)).next)
        assertEquals(0x14, nav(guidance(meters = 500, next = 7)).next)
        assertEquals(0x14, nav(guidance(meters = 100, next = 7)).next)
    }

    @Test
    fun `the small arrow shows when the first distance of the route is 0 m`() {
        assertEquals(0x14, nav(guidance(meters = 0, next = 7)).next)
    }

    @Test
    fun `no maneuver after the next is no small arrow`() {
        assertEquals(PodScreen.NO_NEXT, nav(guidance(meters = 100, next = -1)).next)
        assertEquals(PodScreen.NO_NEXT, nav(guidance(meters = 100, next = 0)).next)
    }

    @Test
    fun `the gate has its hysteresis, on until 530 m`() {
        assertEquals(0x14, nav(guidance(meters = 495, next = 7)).next)
        assertEquals(0x14, nav(guidance(meters = 520, next = 7)).next)
        assertEquals(0x14, nav(guidance(meters = 530, next = 7)).next)
        assertEquals(PodScreen.NO_NEXT, nav(guidance(meters = 531, next = 7)).next)
        assertEquals(PodScreen.NO_NEXT, nav(guidance(meters = 520, next = 7)).next)
        assertEquals(0x14, nav(guidance(meters = 500, next = 7)).next)
    }

    @Test
    fun `an unknown distance leaves the gate as it was`() {
        assertEquals(0x14, nav(guidance(meters = 100, next = 7)).next)
        assertEquals(0x14, nav(guidance(meters = -1, next = 7)).next)
        adapter.screen(guidance(meters = 900, next = 7))
        assertEquals(PodScreen.NO_NEXT, nav(guidance(meters = -1, next = 7)).next)
    }

    @Test
    fun `keep left as the small arrow is the slight turn, and the generic one only as an experiment`() {
        assertEquals(0x18, nav(guidance(meters = 100, next = 3)).next)
        assertEquals(0x19, nav(guidance(meters = 100, next = 4)).next)
        options = options.copy(genericKeepArrows = true)
        assertEquals(0x2B, nav(guidance(meters = 100, next = 3)).next)
        assertEquals(0x2C, nav(guidance(meters = 100, next = 4)).next)
    }

    @Test
    fun `the small arrow of a roundabout follows the side of the road and its exit`() {
        options = options.copy(drivingSide = DrivingSide.LEFT_HAND)
        assertEquals(0x0A + 2, nav(guidance(meters = 100, next = 30, nextExit = 2)).next)
    }

    @Test
    fun `a new route starts with the gate off`() {
        nav(guidance(meters = 100, next = 7))
        adapter.screen(NavGuidance.INACTIVE)
        assertEquals(PodScreen.NO_NEXT, nav(guidance(meters = 520, next = 7)).next)
    }

    // ---- Recalculating and the other waits ----

    @Test
    fun `recalculating is the status screen with the recalculating icon`() {
        assertEquals(PodScreen.Status(0x1C, false), adapter.screen(guidance(rerouting = true)))
    }

    @Test
    fun `with no network the status icon is no data`() {
        options = options.copy(noNetwork = true)
        assertEquals(PodScreen.Status(0x42, false), adapter.screen(guidance(rerouting = true)))
    }

    @Test
    fun `a low battery of 1 to 10 percent is the low battery icon, before no data`() {
        options = options.copy(noNetwork = true, night = true)
        for (percent in 1..10) {
            options = options.copy(batteryPercent = percent)
            assertEquals(PodScreen.Status(0x44, true), adapter.screen(guidance(rerouting = true)))
        }
        for (percent in listOf(-1, 0, 11, 50, 100)) {
            options = options.copy(batteryPercent = percent)
            assertEquals("$percent", PodScreen.Status(0x42, true), adapter.screen(guidance(rerouting = true)))
        }
    }

    @Test
    fun `recalculations one after another show the icon of the moment, the lost network's and the low battery's too, and no arrow in between`() {
        val turn = guidance(type = 7, meters = 250)
        nav(turn)
        fun laps(icon: Int) = repeat(3) {
            for (g in listOf(turn.copy(rerouting = true), turn)) {
                assertEquals(PodScreen.Status(icon, false), adapter.screen(g))
                now += 500
                assertEquals(PodScreen.Status(icon, false), adapter.refresh())
            }
        }
        laps(PodManeuverMap.RECALCULATING)
        options = options.copy(noNetwork = true)
        laps(PodManeuverMap.NO_DATA)
        options = options.copy(batteryPercent = 5)
        laps(PodManeuverMap.LOW_BATTERY)
        options = options.copy(noNetwork = false, batteryPercent = 50)
        laps(PodManeuverMap.RECALCULATING)
        assertEquals(900, nav(guidance(type = 8, meters = 900)).distance.value)
    }

    @Test
    fun `a low battery does not hide a turn that is going`() {
        options = options.copy(batteryPercent = 5)
        assertEquals(0x15, nav().icon)
    }

    @Test
    fun `the route going quiet shows the status screen for 8 seconds and then the clock`() {
        nav()
        now += 100
        assertEquals(PodScreen.Status(0x1C, false), adapter.screen(NavGuidance.INACTIVE_BY_STATUS))
        now += 7_899
        assertEquals(PodScreen.Status(0x1C, false), adapter.refresh())
        now += 1
        assertEquals(PodScreen.Status(0x1C, false), adapter.refresh())
        now += 100
        assertEquals(PodScreen.Clock, adapter.refresh())
    }

    @Test
    fun `a recalculation that comes as inactive and goes on shows no clock in between`() {
        nav()
        now += 100
        adapter.screen(NavGuidance.INACTIVE_BY_STATUS)
        now += 3_000
        assertEquals(PodScreen.Status(0x1C, false), adapter.refresh())
        now += 100
        assertEquals(0x14, nav(guidance(type = 7)).icon)
    }

    @Test
    fun `a route that never was is the clock`() {
        assertEquals(PodScreen.Clock, adapter.screen(NavGuidance.INACTIVE))
        now += 60_000
        assertEquals(PodScreen.Clock, adapter.refresh())
    }

    @Test
    fun `a heading with no route is the compass, also after the route`() {
        options = options.copy(headingDegrees = 141f, night = true)
        assertEquals(PodScreen.Compass(PodCompass.SE, true), adapter.screen(NavGuidance.INACTIVE))
        nav()
        adapter.screen(NavGuidance.INACTIVE)
        assertTrue(adapter.refresh() is PodScreen.Status)
        now += PodNavAdapter.WAIT_MS
        assertEquals(PodScreen.Compass(PodCompass.SE, true), adapter.refresh())
    }

    @Test
    fun `the status screen follows the settings at once, since the options are read each time`() {
        adapter.screen(guidance(rerouting = true))
        options = options.copy(night = true)
        assertEquals(PodScreen.Status(0x1C, true), adapter.refresh())
    }

    // ---- The maneuver with no icon ----

    @Test
    fun `a maneuver with no icon keeps the last one for 10 seconds, with the new distance`() {
        nav(guidance(type = 8, meters = 400))
        now += 5_000
        val held = nav(guidance(type = 0, meters = 350))
        assertEquals(0x15, held.icon)
        assertEquals(PodDistance(350, PodUnit.METERS), held.distance)
        now += 5_000
        assertEquals(0x15, nav(guidance(type = 0, meters = 300)).icon)
        now += 1
        assertEquals(PodManeuverMap.UNKNOWN, nav(guidance(type = 0, meters = 290)).icon)
    }

    @Test
    fun `the hold ends with the clock even when no guidance comes`() {
        nav(guidance(type = 8))
        now += 1_000
        adapter.screen(guidance(type = 51))
        now += 9_000
        assertEquals(0x15, (adapter.refresh() as PodScreen.Nav).icon)
        now += 1
        assertEquals(PodManeuverMap.UNKNOWN, (adapter.refresh() as PodScreen.Nav).icon)
    }

    @Test
    fun `a real icon drawn again starts the hold over`() {
        nav(guidance(type = 8))
        now += 9_000
        nav(guidance(type = 7))
        now += 9_000
        adapter.refresh()
        assertEquals(0x14, nav(guidance(type = 51)).icon)
    }

    @Test
    fun `with no icon ever the unknown icon is shown`() {
        assertEquals(PodManeuverMap.UNKNOWN, nav(guidance(type = 0)).icon)
        assertEquals(PodManeuverMap.UNKNOWN, nav(guidance(type = -1)).icon)
    }

    @Test
    fun `recalculating does not count as an icon to hold`() {
        nav(guidance(type = 8))
        now += 20_000
        adapter.screen(guidance(type = 1, rerouting = true))
        assertEquals(PodManeuverMap.UNKNOWN, nav(guidance(type = 0, meters = 250)).icon)
    }

    @Test
    fun `a maneuver with no icon after a recalculation or a route's end does not bring back the arrow of the route left behind`() {
        for (leaving in listOf(guidance(type = 1, rerouting = true), NavGuidance.INACTIVE)) {
            adapter.reset()
            nav(guidance(type = 8, meters = 400))
            now += 1_000
            adapter.screen(leaving)
            now += 1_000
            assertEquals("after $leaving", PodManeuverMap.UNKNOWN, nav(guidance(type = 0, meters = 250)).icon)
            nav(guidance(type = 7, meters = 200))
            assertEquals("the new route's own arrow is held as ever", 0x14, nav(guidance(type = 0, meters = 190)).icon)
        }
    }

    // ---- A route announced with no maneuver yet ----

    private fun announced() = NavGuidance(active = true)

    @Test
    fun `a route announced with no maneuver and no distance is no navigation screen, but the clock`() {
        assertEquals(PodScreen.Clock, adapter.screen(announced()))
        assertEquals(PodScreen.Clock, adapter.refresh())
    }

    @Test
    fun `an unknown maneuver type with no distance is no maneuver either`() {
        assertEquals(PodScreen.Clock, adapter.screen(NavGuidance(active = true, maneuverType = 0)))
        assertEquals(PodScreen.Clock, adapter.screen(NavGuidance(active = true, maneuverType = 51)))
    }

    @Test
    fun `the first real maneuver after the announcement is a full navigation screen`() {
        adapter.screen(announced())
        val s = nav(guidance(type = 8, meters = 300))
        assertEquals(0x15, s.icon)
        assertEquals(PodDistance(300, PodUnit.METERS), s.distance)
    }

    @Test
    fun `a distance with no icon is still a screen (the unknown icon at that distance)`() {
        assertEquals(PodManeuverMap.UNKNOWN, nav(NavGuidance(active = true, distanceToManeuverMeters = 120)).icon)
    }

    @Test
    fun `an icon with no distance is no navigation screen, never an arrow at an invented 0 m`() {
        assertEquals(PodScreen.Clock, adapter.screen(NavGuidance(active = true, maneuverType = 8)))
        assertEquals(PodScreen.Clock, adapter.refresh())
    }

    @Test
    fun `the arrow of the first guidance waits for its distance, and comes with it`() {
        // Waze: the maneuver (a turn left) came first, the 30 m about 16 s later.
        assertEquals(PodScreen.Clock, adapter.screen(NavGuidance(active = true, maneuverType = 7)))
        now += 16_000
        val s = nav(guidance(type = 7, meters = 30, total = 995_000))
        assertEquals(PodManeuverMap.TURN_LEFT, s.icon)
        assertEquals(PodDistance(30, PodUnit.METERS), s.distance)
        assertEquals("the 30 m is in the 20 to 40 band", 3, s.proximity)
    }

    @Test
    fun `a maneuver that stays without distance for as long as it likes is never drawn at 0 m`() {
        // Google Maps: the departure with no meters, repeated every few seconds, for minutes.
        val depart = NavGuidance(active = true, maneuverType = 1, distanceRemainingMeters = 998_181, timeToArrivalSeconds = 45_930L, estimatedTimeAtArrival = "18:46")
        repeat(200) {
            assertEquals("after ${it * 3} s", PodScreen.Clock, adapter.screen(depart))
            now += 3_000
            assertEquals(PodScreen.Clock, adapter.refresh())
        }
        val s = nav(guidance(type = 1, meters = 40))
        assertEquals(PodManeuverMap.DEPART, s.icon)
        assertEquals(PodDistance(40, PodUnit.METERS), s.distance)
    }

    @Test
    fun `before the distance comes, the compass or the status screen that was running goes on`() {
        options = options.copy(headingDegrees = 90f)
        assertTrue(adapter.screen(NavGuidance(active = true, maneuverType = 7)) is PodScreen.Compass)
        adapter.screen(NavGuidance(active = true, rerouting = true))
        assertEquals(PodScreen.Status(0x1C, false), adapter.screen(NavGuidance(active = true, maneuverType = 7)))
    }

    @Test
    fun `a distance of zero is a distance, drawn as 0 m`() {
        val s = nav(NavGuidance(active = true, maneuverType = 8, distanceToManeuverMeters = 0))
        assertEquals(PodDistance(0, PodUnit.METERS), s.distance)
        assertEquals(4, s.proximity)
    }

    @Test
    fun `a departure at 0 m is a departure with no distance, and what was seen before it is not kept`() {
        nav(guidance(type = 7, meters = 464))
        nav(guidance(type = 1, meters = 464))
        assertEquals(PodScreen.Status(0x1C, false), adapter.screen(guidance(type = 1, meters = 0)))
        now += PodNavAdapter.WAIT_MS
        assertEquals("never the distance of the route left behind", PodScreen.Clock, adapter.screen(guidance(type = 1, meters = 0)))
        assertEquals(PodRoute.WAITING_DISTANCE, adapter.routeOf(adapter.refresh()))
    }

    @Test
    fun `a new route's departure at 0 m, with none before, draws nothing`() {
        assertEquals(PodScreen.Clock, adapter.screen(guidance(type = 1, meters = 0)))
    }

    @Test
    fun `a departure with a distance is drawn, and every other maneuver at 0 m too`() {
        assertEquals(PodDistance(40, PodUnit.METERS), nav(guidance(type = 1, meters = 40)).distance)
        // A turn, a roundabout, and the four arrivals.
        for (type in listOf(7, 8, 34, 39, 40, 41, 42)) {
            assertEquals("type $type", PodDistance(0, PodUnit.METERS), nav(guidance(type = type, meters = 0)).distance)
        }
    }

    @Test
    fun `recalculating with nothing of a maneuver is still the status screen`() {
        assertEquals(PodScreen.Status(0x1C, false), adapter.screen(NavGuidance(active = true, rerouting = true)))
    }

    @Test
    fun `a recalculation with nothing of a maneuver still counts as a route going, so its end is a wait on the status screen`() {
        adapter.screen(NavGuidance(active = true, rerouting = true))
        assertTrue(adapter.screen(NavGuidance.INACTIVE) is PodScreen.Status)
    }

    @Test
    fun `once a distance was shown, a passing guidance with neither type nor distance holds the arrow and its distance, then the clock`() {
        nav(guidance(type = 8, meters = 300))
        now += 2_000
        val passing = adapter.screen(announced()) as PodScreen.Nav
        assertEquals("the held arrow", 0x15, passing.icon)
        assertEquals("and its last distance, never 0 m", PodDistance(300, PodUnit.METERS), passing.distance)
        now += PodNavAdapter.HOLD_MS - 2_000
        assertEquals(PodDistance(300, PodUnit.METERS), (adapter.refresh() as PodScreen.Nav).distance)
        now += 1
        assertEquals("no stale arrow for ever", PodScreen.Clock, adapter.refresh())
    }

    @Test
    fun `the same guidance before the first maneuver is the clock, and a route that went quiet for the whole wait starts over`() {
        assertEquals(PodScreen.Clock, adapter.screen(announced()))
        nav(guidance(type = 8))
        adapter.screen(NavGuidance.INACTIVE)
        now += PodNavAdapter.WAIT_MS
        assertEquals("a new route: no maneuver seen", PodScreen.Clock, adapter.screen(announced()))
    }

    @Test
    fun `a route that comes back after a short recalculation with no distance is still the status screen, not an arrow at 0 m`() {
        nav(guidance(type = 8))
        adapter.screen(NavGuidance.INACTIVE_BY_STATUS)
        now += PodNavAdapter.WAIT_MS - 1
        assertEquals(PodScreen.Status(0x1C, false), adapter.screen(announced()))
    }

    @Test
    fun `a recalculation is no maneuver seen, so the announcement after it, before any real maneuver, is still no route`() {
        assertEquals(PodScreen.Status(0x1C, false), adapter.screen(NavGuidance(active = true, rerouting = true)))
        assertEquals("the status screen goes on, never an empty navigation frame", PodScreen.Status(0x1C, false), adapter.screen(announced()))
    }

    // ---- A distance that is not known is never 0 m ----

    private fun noDistance(type: Int = 8) = NavGuidance(active = true, maneuverType = type)

    @Test
    fun `after a recalculation a maneuver with no distance waits, and the first frame is the one with the distance`() {
        nav(guidance(type = 8, meters = 300))
        adapter.screen(NavGuidance.INACTIVE_BY_STATUS)
        now += 1_000
        assertEquals("the recalculation's screen goes on", PodScreen.Status(0x1C, false), adapter.screen(noDistance(7)))
        now += 2_000
        assertEquals(PodScreen.Status(0x1C, false), adapter.screen(noDistance(7)))
        now += PodNavAdapter.WAIT_MS
        assertEquals("then the clock, never an arrow at 0 m", PodScreen.Clock, adapter.screen(noDistance(7)))
        val first = nav(guidance(type = 7, meters = 80))
        assertEquals(PodDistance(80, PodUnit.METERS), first.distance)
    }

    @Test
    fun `a recalculation announced as rerouting forgets the distances too`() {
        nav(guidance(type = 8, meters = 300))
        assertEquals(PodScreen.Status(0x1C, false), adapter.screen(NavGuidance(active = true, rerouting = true)))
        now += 1_000
        assertTrue("not a navigation screen", adapter.screen(noDistance(8)) !is PodScreen.Nav)
    }

    @Test
    fun `a new route right after the arrival starts with no distance seen`() {
        nav(guidance(type = 39, meters = 10))
        adapter.screen(NavGuidance.INACTIVE)
        now += PodNavAdapter.WAIT_MS / 2
        assertTrue("less than the wait after the arrival: no arrow at 0 m", adapter.screen(noDistance(8)) !is PodScreen.Nav)
        now += 1_000
        assertEquals(PodDistance(500, PodUnit.METERS), nav(guidance(type = 8, meters = 500)).distance)
    }

    @Test
    fun `the arrival itself ends the route, so a guidance with no distance right after it, with no inactive between, is no arrow at 0 m`() {
        assertEquals(PodDistance(0, PodUnit.METERS), nav(guidance(type = 39, meters = 0)).distance)
        assertEquals("the arrival at 0 m is a distance", PodDistance(0, PodUnit.METERS), nav(guidance(type = 39, meters = 0)).distance)
        now += 1_000
        assertTrue(adapter.screen(noDistance(8)) !is PodScreen.Nav)
    }

    @Test
    fun `every arrival within 20 m ends the route, one farther away or any other maneuver does not`() {
        for (type in 39..42) {
            adapter.reset()
            nav(guidance(type = type, meters = 20))
            now += 1_000
            assertTrue("type $type at 20 m", adapter.screen(noDistance(type)) !is PodScreen.Nav)
            adapter.reset()
            nav(guidance(type = type, meters = 21))
            now += 1_000
            assertEquals("type $type at 21 m: its distance is kept", PodDistance(21, PodUnit.METERS), (adapter.screen(noDistance(type)) as PodScreen.Nav).distance)
        }
        adapter.reset()
        nav(guidance(type = 8, meters = 5))
        now += 1_000
        assertEquals("a turn 5 m away is no arrival", PodDistance(5, PodUnit.METERS), (adapter.screen(noDistance(8)) as PodScreen.Nav).distance)
    }

    // ---- After the arrival there is no recalculating screen ----

    @Test
    fun `after an arrival within 20 m the end of the route is the clock at once, with no recalculating icon`() {
        for (type in 39..42) {
            adapter.reset()
            nav(guidance(type = type, meters = 20))
            now += 1_000
            assertEquals("type $type: the clock, no status screen", PodScreen.Clock, adapter.screen(NavGuidance.INACTIVE))
            assertEquals(PodScreen.Clock, adapter.refresh())
            now += PodNavAdapter.WAIT_MS
            assertEquals(PodScreen.Clock, adapter.refresh())
        }
    }

    @Test
    fun `after an arrival at 0 m the same, also when Android Auto says inactive in the way of a recalculation`() {
        nav(guidance(type = 39, meters = 0))
        now += 200
        assertEquals(PodScreen.Clock, adapter.screen(NavGuidance.INACTIVE_BY_STATUS))
    }

    @Test
    fun `after an arrival the compass comes at once when there is a heading`() {
        options = options.copy(headingDegrees = 141f)
        nav(guidance(type = 39, meters = 5))
        assertEquals(PodScreen.Compass(PodCompass.SE, false), adapter.screen(NavGuidance.INACTIVE))
    }

    @Test
    fun `after an arrival the guidance that loses its distance ends the route with no recalculating icon too`() {
        nav(guidance(type = 40, meters = 0))
        now += 300
        assertEquals(PodScreen.Clock, adapter.screen(noDistance(40)))
    }

    // ---- A route that ends at its destination is an arrival, said or not ----

    /** What an app that never says how far the destination is (Waze) says. */
    private fun untold(type: Int, meters: Int) = NavGuidance(active = true, maneuverType = type, distanceToManeuverMeters = meters)

    @Test
    fun `a route that ends within 200 m of the destination is the clock at once, whatever its last maneuver`() {
        for ((type, meters, total) in listOf(Triple(7, 10, 10), Triple(43, 0, 120), Triple(39, 60, 60), Triple(8, 90, 161), Triple(7, 30, 200), Triple(7, 0, 0))) {
            adapter.reset()
            nav(guidance(type = type, meters = meters, total = total))
            now += 1_000
            assertEquals("type $type, $total m to go", PodScreen.Clock, adapter.screen(NavGuidance.INACTIVE_BY_STATUS))
            now += 1_000
            assertEquals(PodScreen.Clock, adapter.refresh())
        }
    }

    @Test
    fun `farther from the destination the end of the route may be a recalculation`() {
        for (total in listOf(201, 890)) {
            adapter.reset()
            nav(guidance(type = 7, meters = 0, total = total))
            now += 1_000
            assertEquals("$total m to go", PodScreen.Status(0x1C, false), adapter.screen(NavGuidance.INACTIVE_BY_STATUS))
        }
    }

    @Test
    fun `a turn right here is no arrival when the app says that the destination is far`() {
        nav(guidance(type = 7, meters = 300, total = 5_000, eta = ""))
        nav(guidance(type = 7, meters = 30, total = 5_000, eta = ""))
        now += 1_000
        assertEquals(PodScreen.Status(0x1C, false), adapter.screen(NavGuidance.INACTIVE_BY_STATUS))
    }

    @Test
    fun `with an app that never says the destination it is an arrival when the last turn is 50 m away at most`() {
        for ((type, meters, there) in listOf(Triple(7, 10, true), Triple(43, 0, true), Triple(39, 50, true), Triple(7, 51, false), Triple(39, 490, false))) {
            adapter.reset()
            nav(untold(type, 900))
            now += 1_000
            nav(untold(type, meters))
            now += 1_000
            assertEquals("type $type at $meters m", if (there) PodScreen.Clock else PodScreen.Status(0x1C, false), adapter.screen(NavGuidance.INACTIVE_BY_STATUS))
        }
    }

    @Test
    fun `the last turn is the one said, even if it was still waiting for its distance`() {
        nav(untold(7, 300))
        nav(untold(7, 10))
        now += 1_000
        assertEquals("the arrow before", 0x14, nav(untold(8, 10)).icon)
        assertEquals(PodScreen.Clock, adapter.screen(NavGuidance.INACTIVE_BY_STATUS))
    }

    @Test
    fun `a route that has just begun has not said the destination yet, and its end is a recalculation`() {
        val begun = listOf(listOf(40), listOf(40, 40), listOf(40, 45))
        for (said in begun) {
            adapter.reset()
            for (meters in said) {
                nav(untold(8, meters))
                now += 500
            }
            assertEquals("$said", PodScreen.Status(0x1C, false), adapter.screen(NavGuidance.INACTIVE_BY_STATUS))
        }
        val ends = mapOf("the end of the one before" to { adapter.screen(NavGuidance.INACTIVE_BY_STATUS) }, "a reset" to { adapter.reset() })
        for ((what, end) in ends) {
            nav(untold(8, 400))
            nav(untold(8, 40))
            end()
            now += 60_000
            nav(untold(8, 30))
            now += 500
            assertEquals(what, PodScreen.Status(0x1C, false), adapter.screen(NavGuidance.INACTIVE_BY_STATUS))
        }
    }

    @Test
    fun `a last turn whose distance went missing is not known to be near`() {
        nav(untold(7, 300))
        nav(untold(7, 10))
        adapter.screen(untold(8, -1))
        assertEquals(PodScreen.Status(0x1C, false), adapter.screen(NavGuidance.INACTIVE_BY_STATUS))
    }

    @Test
    fun `an app that says when the rider arrives and not how far it is ends its route as before`() {
        nav(untold(7, 300).copy(estimatedTimeAtArrival = "14:35"))
        nav(untold(7, 10).copy(estimatedTimeAtArrival = "14:35"))
        assertEquals(PodScreen.Status(0x1C, false), adapter.screen(NavGuidance.INACTIVE_BY_STATUS))
    }

    @Test
    fun `a route that ends while it is being recalculated is no arrival, near the destination too`() {
        nav(guidance(type = 7, meters = 30, total = 100))
        adapter.screen(guidance(type = 7, meters = 30, total = 100, rerouting = true))
        assertEquals(PodScreen.Status(0x1C, false), adapter.screen(NavGuidance.INACTIVE_BY_STATUS))
    }

    @Test
    fun `a position alone after a lost route, with little to go, does not make an arrival of it`() {
        nav(guidance(type = 8, meters = 300))
        adapter.screen(NavGuidance.INACTIVE_BY_STATUS)
        now += 1_000
        assertEquals(PodScreen.Status(0x1C, false), adapter.screen(strayPosition(100)))
        now += 1_000
        assertEquals(PodScreen.Status(0x1C, false), adapter.refresh())
    }

    @Test
    fun `an arrival 30 m away is no arrival, so the end of the route there is still the status screen for the wait`() {
        nav(guidance(type = 39, meters = 30))
        now += 1_000
        assertEquals(PodScreen.Status(0x1C, false), adapter.screen(NavGuidance.INACTIVE))
        now += PodNavAdapter.WAIT_MS - 1
        assertEquals(PodScreen.Status(0x1C, false), adapter.refresh())
        now += 1
        assertEquals(PodScreen.Clock, adapter.refresh())
    }

    @Test
    fun `a route lost in the middle, away from any arrival, is still the status screen for the wait`() {
        nav(guidance(type = 8, meters = 5))
        now += 1_000
        assertEquals("a turn is no arrival, however near", PodScreen.Status(0x1C, false), adapter.screen(NavGuidance.INACTIVE))
        now += PodNavAdapter.WAIT_MS
        assertEquals(PodScreen.Clock, adapter.refresh())
    }

    @Test
    fun `a recalculation after the arrival's screen is the status screen as before`() {
        nav(guidance(type = 39, meters = 10))
        assertEquals(PodScreen.Status(0x1C, false), adapter.screen(NavGuidance(active = true, rerouting = true)))
        adapter.screen(NavGuidance.INACTIVE)
        assertEquals("the arrival was left by a recalculation, so the wait is kept", PodScreen.Status(0x1C, false), adapter.refresh())
    }

    @Test
    fun `a stop on the way, with the route going on and no inactive between, leaves the arrival behind`() {
        nav(guidance(type = 39, meters = 0))
        now += 1_000
        nav(guidance(type = 8, meters = 300))
        now += 1_000
        assertEquals("the distance after the stop is kept", PodDistance(300, PodUnit.METERS), nav(guidance(type = 8, meters = -1)).distance)
        now += 1_000
        assertEquals("the route is lost far from an arrival, so the wait is kept", PodScreen.Status(0x1C, false), adapter.screen(NavGuidance.INACTIVE))
    }

    @Test
    fun `a new route after an arrival, lost in its middle, waits again`() {
        nav(guidance(type = 39, meters = 0))
        adapter.screen(NavGuidance.INACTIVE)
        now += 5_000
        nav(guidance(type = 8, meters = 400))
        now += 1_000
        assertEquals(PodScreen.Status(0x1C, false), adapter.screen(NavGuidance.INACTIVE))
    }

    @Test
    fun `the same maneuver that loses its distance in the middle keeps the last one, and for a bounded time`() {
        nav(guidance(type = 8, meters = 120))
        now += 3_000
        val kept = adapter.screen(noDistance(8)) as PodScreen.Nav
        assertEquals(0x15, kept.icon)
        assertEquals(PodDistance(120, PodUnit.METERS), kept.distance)
        now += PodNavAdapter.HOLD_MS
        assertEquals("the stale distance goes", PodScreen.Clock, adapter.refresh())
        assertEquals(PodDistance(90, PodUnit.METERS), nav(guidance(type = 8, meters = 90)).distance)
    }

    @Test
    fun `the same maneuver that loses its distance still has the rest of the new guidance, the bottom line and the night`() {
        nav(guidance(type = 8, meters = 120, total = 5_000))
        now += 1_000
        options = options.copy(night = true)
        val kept = adapter.screen(NavGuidance(active = true, maneuverType = 8, distanceRemainingMeters = 4_900)) as PodScreen.Nav
        assertEquals(PodDistance(120, PodUnit.METERS), kept.distance)
        assertEquals(PodBottom.Total(PodDistance(49, PodUnit.KM_TENTHS)), kept.bottom)
        assertTrue(kept.night)
    }

    @Test
    fun `another maneuver with no distance, in the middle of a route, sends no new frame, so the pod stays on the previous screen`() {
        val before = nav(guidance(type = 8, meters = 120))
        now += 1_000
        assertEquals(before, adapter.screen(noDistance(7)))
        now += 4_000
        assertEquals(before, adapter.refresh())
        now += PodNavAdapter.HOLD_MS
        assertEquals(PodScreen.Clock, adapter.refresh())
    }

    @Test
    fun `a distance of zero is a distance, kept as a zero, and the zero of the arrival too`() {
        val here = nav(guidance(type = 8, meters = 0))
        assertEquals(PodDistance(0, PodUnit.METERS), here.distance)
        assertEquals(4, here.proximity)
        now += 1_000
        assertEquals(here.distance, (adapter.screen(noDistance(8)) as PodScreen.Nav).distance)
        assertEquals(PodDistance(0, PodUnit.METERS), nav(guidance(type = 40, meters = 0)).distance)
    }

    @Test
    fun `the screens of a route with a distance that comes and goes never have a 0 m that the guidance did not say`() {
        val steps = listOf(
            noDistance(8), guidance(type = 8, meters = 300), noDistance(8), noDistance(7), guidance(type = 7, meters = 40), NavGuidance.INACTIVE_BY_STATUS,
            noDistance(7), noDistance(5), guidance(type = 5, meters = 700), NavGuidance(active = true, rerouting = true), noDistance(5), NavGuidance.INACTIVE,
            noDistance(1), guidance(type = 39, meters = 15), noDistance(8), noDistance(0),
        )
        var said0 = false
        for (g in steps) {
            val screen = adapter.screen(g)
            if (g.active && !g.rerouting) said0 = said0 || g.distanceToManeuverMeters == 0
            if (screen is PodScreen.Nav) assertTrue("$g -> $screen", screen.distance.value != 0 || said0)
            now += 1_500
        }
    }

    @Test
    fun `a reset forgets that a maneuver was seen`() {
        nav(guidance(type = 8))
        adapter.reset()
        assertEquals(PodScreen.Clock, adapter.screen(announced()))
    }

    // ---- A position that comes alone after the end of the route ----

    /** What the receiver delivers for a position message right after "inactive": active again, no type, the step's distance (0 m in the trace of the simulation), no icon. */
    private fun strayPosition(meters: Int = 0) = NavGuidance(active = true, distanceToManeuverMeters = meters, distanceRemainingMeters = meters)

    @Test
    fun `a position alone after the arrival and the inactive is no route and never the unknown icon at 0 m`() {
        nav(guidance(type = 39, meters = 0))
        now += 3_000
        assertEquals(PodScreen.Clock, adapter.screen(NavGuidance.INACTIVE_BY_STATUS))
        now += 1
        assertEquals(PodScreen.Clock, adapter.screen(strayPosition()))
        // The icon that was held (10 s) ends and nothing comes of it: no navigation screen at any time after.
        repeat(15) {
            now += 1_000
            assertEquals(PodScreen.Clock, adapter.refresh())
        }
        assertEquals(PodScreen.Clock, adapter.screen(strayPosition()))
    }

    @Test
    fun `with a heading the stray position leaves the compass`() {
        options = options.copy(headingDegrees = 141f)
        nav(guidance(type = 39, meters = 0))
        adapter.screen(NavGuidance.INACTIVE_BY_STATUS)
        assertEquals(PodScreen.Compass(PodCompass.SE, false), adapter.screen(strayPosition()))
    }

    @Test
    fun `a position alone after a route lost far from the arrival does not start the status screen over`() {
        nav(guidance(type = 8, meters = 300))
        now += 1_000
        adapter.screen(NavGuidance.INACTIVE_BY_STATUS)
        now += 6_000
        assertEquals(PodScreen.Status(0x1C, false), adapter.screen(strayPosition(300)))
        now += 2_001
        assertEquals("the wait ends 8 s after the inactive, as if the position had not come", PodScreen.Clock, adapter.refresh())
        assertEquals(PodScreen.Clock, adapter.screen(strayPosition(300)))
    }

    @Test
    fun `a new route after the end, with its maneuver type, is a screen at once, also after a stray position`() {
        nav(guidance(type = 39, meters = 0))
        adapter.screen(NavGuidance.INACTIVE_BY_STATUS)
        now += 100
        adapter.screen(strayPosition())
        now += 100
        val s = nav(guidance(type = 8, meters = 450))
        assertEquals(0x15, s.icon)
        assertEquals(PodDistance(450, PodUnit.METERS), s.distance)
        // And the new route is a route going: a guidance of it with no type is what the middle of a route always was (the held icon, the new distance).
        now += 1_000
        val inTheMiddle = nav(NavGuidance(active = true, distanceToManeuverMeters = 400))
        assertEquals(0x15, inTheMiddle.icon)
        assertEquals(PodDistance(400, PodUnit.METERS), inTheMiddle.distance)
    }

    @Test
    fun `a new route after the end comes in the order of the records, status then state then position, and is never the unknown icon`() {
        nav(guidance(type = 39, meters = 0))
        now += 3_000
        adapter.screen(NavGuidance.INACTIVE_BY_STATUS)
        now += 500
        // 1. The cluster status ACTIVE: no type, no distance. 2. The state, with the type and no distance yet. 3. The position, with the distance (the receiver keeps the type).
        assertEquals(PodScreen.Clock, adapter.screen(NavGuidance(active = true)))
        now += 50
        assertEquals("the type alone is no screen at an invented 0 m, as it always was", PodScreen.Clock, adapter.screen(NavGuidance(active = true, maneuverType = 8)))
        now += 50
        val s = adapter.screen(NavGuidance(active = true, maneuverType = 8, distanceToManeuverMeters = 450, distanceRemainingMeters = 5_000)) as PodScreen.Nav
        assertEquals(0x15, s.icon)
        assertEquals(PodDistance(450, PodUnit.METERS), s.distance)
        now += 1_000
        assertEquals("the guidance of the route going on, a new position with the type", 0x15, nav(guidance(type = 8, meters = 400)).icon)
    }

    @Test
    fun `a new route with a maneuver type that has no icon is still a navigation screen, as before`() {
        nav(guidance(type = 39, meters = 0))
        adapter.screen(NavGuidance.INACTIVE_BY_STATUS)
        now += 100
        assertTrue(adapter.screen(guidance(type = 0, meters = 450)) is PodScreen.Nav)
    }

    @Test
    fun `a recalculation after the end is the status screen, and the positions with no type after it are the route again`() {
        nav(guidance(type = 8, meters = 300))
        adapter.screen(NavGuidance.INACTIVE_BY_STATUS)
        now += 500
        assertEquals(PodScreen.Status(0x1C, false), adapter.screen(NavGuidance(active = true, rerouting = true)))
        now += 500
        assertTrue(adapter.screen(NavGuidance(active = true, maneuverType = -1, distanceToManeuverMeters = 120)) is PodScreen.Nav)
    }

    @Test
    fun `a maneuver with no type in the middle of a route that is going is as before, the held icon and then the unknown one`() {
        nav(guidance(type = 8, meters = 400))
        now += 2_000
        val held = nav(NavGuidance(active = true, distanceToManeuverMeters = 350))
        assertEquals(0x15, held.icon)
        assertEquals(PodDistance(350, PodUnit.METERS), held.distance)
        now += 9_000
        assertEquals(PodManeuverMap.UNKNOWN, nav(NavGuidance(active = true, distanceToManeuverMeters = 300)).icon)
    }

    @Test
    fun `a reset forgets that the route ended, so a distance with no type on a new ride is as before`() {
        nav(guidance(type = 39, meters = 0))
        adapter.screen(NavGuidance.INACTIVE)
        adapter.reset()
        assertEquals(PodManeuverMap.UNKNOWN, nav(strayPosition(120)).icon)
    }

    // ---- The driving side, per type ----

    @Test
    fun `every type 0 to 51 gives a screen and the icon of the table`() {
        for (type in 0..51) {
            // Each type at its own distance: a new maneuver at the old one's distance waits for its own.
            val s = nav(guidance(type = type, exit = 2, meters = 300 + type))
            val icon = PodManeuverMap.iconFor(type, 2)
            if (icon != null) assertEquals("type $type", icon, s.icon)
        }
    }
}
