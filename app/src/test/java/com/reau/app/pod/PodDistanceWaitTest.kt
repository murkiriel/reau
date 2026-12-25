package com.reau.app.pod

import com.reau.app.aa.NavGuidance
import java.time.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** A new maneuver that comes with the distance of the one before: what the pod shows until its own distance comes, with a virtual clock. */
class PodDistanceWaitTest {
    private var now = 1_000L
    private val adapter = PodNavAdapter({ now }, { LocalTime.of(1, 6) }, { PodNavOptions() })

    private fun g(type: Int, meters: Int, exit: Int = 0, road: String = "", rerouting: Boolean = false) = NavGuidance(
        active = true, rerouting = rerouting, maneuverType = type, roundaboutExitNumber = exit, road = road, distanceToManeuverMeters = meters,
        distanceRemainingMeters = 5_000, timeToArrivalSeconds = 600L, estimatedTimeAtArrival = "01:30",
    )

    private fun after(ms: Long, guidance: NavGuidance): PodScreen {
        now += ms
        return adapter.screen(guidance)
    }

    private fun later(ms: Long): PodScreen {
        now += ms
        return adapter.refresh()
    }

    /** The arrow and the metres of a navigation screen. */
    private fun PodScreen.shown(): Pair<Int, Int> = (this as PodScreen.Nav).let { it.icon to it.distance.value }

    private fun arrow(type: Int, exit: Int = 0) = PodManeuverMap.iconFor(type, exit)!!

    /** The last screen of a maneuver (a turn left) at [meters], then another one that says the same distance. */
    private fun switch(meters: Int, type: Int = 8): PodScreen {
        adapter.screen(g(7, meters))
        return after(1_000, g(type, meters))
    }

    // ---- The sequences measured ----

    @Test
    fun `a 0 m of the roundabout before is never drawn on the next arrow, and 370 m comes after 2,9 s`() {
        val before = adapter.screen(g(32, 0, exit = 1))
        assertEquals(before, after(100, g(8, 0)))
        assertEquals(before, later(1_000))
        assertEquals("a position that repeats the 0", before, after(900, g(8, 0).copy(timeToArrivalSeconds = 590L)))
        assertEquals(arrow(8) to 370, after(900, g(8, 370)).shown())
    }

    @Test
    fun `20 m of the maneuver before wait for the 40 m of the new one`() {
        val before = adapter.screen(g(7, 20))
        assertEquals(before, after(100, g(8, 20)))
        assertEquals(arrow(8) to 40, after(900, g(8, 40)).shown())
    }

    @Test
    fun `250 m, then a 0, then 400 m`() {
        val before = adapter.screen(g(7, 250))
        assertEquals(before, after(100, g(8, 250)))
        assertEquals("the 0 is a count not begun", before, after(1_000, g(8, 0)))
        assertEquals(arrow(8) to 400, after(1_000, g(8, 400)).shown())
    }

    @Test
    fun `the third distance comes a little after the third second, and its arrow is not drawn at 0 m just before it`() {
        val before = adapter.screen(g(7, 0))
        assertEquals(before, after(1_000, g(8, 0)))
        assertEquals(before, after(1_020, g(8, 0).copy(timeToArrivalSeconds = 590L)))
        assertEquals(before, after(1_010, g(8, 0).copy(timeToArrivalSeconds = 580L)))
        assertEquals("3.05 s after the change", before, later(1_019))
        assertEquals(arrow(8) to 370, after(1, g(8, 370)).shown())
    }

    // ---- The limit ----

    @Test
    fun `a distance that never comes stops waiting after the limit, with no other guidance`() {
        val before = switch(300)
        assertEquals(before, later(PodDistanceWait.LIMIT_MS - 1))
        assertEquals(arrow(8) to 300, later(1).shown())
        assertEquals("and stays so", arrow(8) to 300, later(1_000).shown())
    }

    @Test
    fun `the limit is a little past the third second, at 0 m and at any other distance`() {
        for (meters in listOf(0, 1, 300)) {
            adapter.reset()
            val before = switch(meters)
            assertEquals("$meters m", before, later(3_099))
            assertEquals(arrow(8) to meters, later(1).shown())
        }
    }

    @Test
    fun `the time left of a wait is for the loop, and there is none without a wait or during a recalculation`() {
        adapter.screen(g(7, 300))
        assertNull(adapter.waitLeftMs())
        after(100, g(8, 300))
        now += 500
        assertEquals(2_600L, adapter.waitLeftMs())
        after(100, g(8, 300, rerouting = true))
        assertNull(adapter.waitLeftMs())
    }

    @Test
    fun `a new distance equal to the old one goes at the limit`() {
        switch(300)
        assertEquals(arrow(8) to 300, after(PodDistanceWait.LIMIT_MS, g(8, 300).copy(timeToArrivalSeconds = 590L)).shown())
    }

    @Test
    fun `a 0 m of a new maneuver comes at the limit`() {
        adapter.screen(g(7, 30))
        after(100, g(8, 30))
        after(1_000, g(8, 0))
        assertEquals(arrow(8) to 0, later(PodDistanceWait.LIMIT_MS - 1_000).shown())
    }

    // ---- A distance said again ----

    @Test
    fun `a distance said again ends the wait at once, at 0 m and at the old distance`() {
        val before = switch(300)
        assertEquals(before, later(1_000))
        assertEquals(arrow(8) to 300, adapter.settled().shown())
        assertNull("nothing waits any more", adapter.waitLeftMs())
        assertEquals(arrow(8) to 300, later(1).shown())
        adapter.reset()
        adapter.screen(g(7, 30))
        after(100, g(8, 30))
        after(40, g(8, 0))
        now += 1_000
        assertEquals("the turn is here", arrow(8) to 0, adapter.settled().shown())
    }

    @Test
    fun `a distance said again ends no later wait`() {
        switch(300)
        adapter.settled()
        val before = later(1_000)
        assertEquals("another maneuver waits like the one before", before, after(1_000, g(5, 300)))
        assertEquals(before, later(PodDistanceWait.LIMIT_MS - 1))
    }

    @Test
    fun `a distance said again with nothing waiting changes no screen`() {
        val before = adapter.screen(g(7, 300))
        assertEquals(before, adapter.settled())
        adapter.reset()
        assertEquals(PodScreen.Clock, adapter.settled())
    }

    @Test
    fun `a distance said again during a recalculation is the old route's, and the wait after it goes on`() {
        adapter.screen(g(7, 250))
        val status = after(1_000, g(7, 250, rerouting = true))
        assertEquals(status, adapter.settled())
        assertEquals(status, after(1_000, g(8, 250)))
        assertEquals(status, later(PodDistanceWait.LIMIT_MS - 1))
        assertEquals(arrow(8) to 250, later(1).shown())
    }

    @Test
    fun `the old distance said again between two recalculations does not flash the arrow left behind`() {
        adapter.screen(g(7, 250))
        val status = after(1_000, g(7, 250, rerouting = true))
        after(300, g(7, 250))
        assertEquals(status, adapter.settled())
        assertEquals(status, later(700))
        assertEquals(status, after(1, g(7, 250, rerouting = true)))
        after(300, g(7, 250))
        assertEquals(status, adapter.settled())
        assertEquals("the same route goes on", arrow(7) to 250, later(1_350).shown())
    }

    @Test
    fun `a distance said again for the new route's maneuver at the end of a recalculation shows it`() {
        adapter.screen(g(7, 250))
        after(1_000, g(7, 250, rerouting = true))
        after(300, g(7, 250))
        after(40, g(8, 250))
        assertEquals(arrow(8) to 250, adapter.settled().shown())
    }

    @Test
    fun `the limit counts from each switch, and a second turn at 0 m is not drawn when the first one's time is up`() {
        val before = switch(0)
        assertEquals(before, after(2_900, g(5, 0)))
        assertEquals("the first one's time is up", before, later(200))
        assertEquals(PodDistanceWait.LIMIT_MS - 200, adapter.waitLeftMs())
        assertEquals(arrow(5) to 370, after(700, g(5, 370)).shown())
    }

    @Test
    fun `turns that keep coming wait twice the limit in all, and no more`() {
        val before = switch(300)
        assertEquals(before, after(2_000, g(5, 300)))
        assertEquals(before, after(2_000, g(8, 300)))
        assertEquals(before, after(1_500, g(5, 300)))
        assertEquals("6,2 s after the first", before, later(699))
        assertEquals(arrow(5) to 300, later(1).shown())
        assertEquals("and the next turn waits like any other", arrow(5) to 300, after(100, g(8, 300)).shown())
        assertEquals(PodDistanceWait.LIMIT_MS, adapter.waitLeftMs())
    }

    @Test
    fun `a turn after a wait that ran out in silence waits the whole time`() {
        switch(300)
        now += PodDistanceWait.LIMIT_MS + 5_000
        adapter.screen(g(5, 300))
        assertEquals(PodDistanceWait.LIMIT_MS, adapter.waitLeftMs())
    }

    @Test
    fun `the last screen is kept for the wait even when it was said long before`() {
        val before = adapter.screen(g(7, 300))
        assertEquals(before, after(PodNavAdapter.HOLD_MS + 5_000, g(8, 300)))
        assertEquals(before, later(1_000))
    }

    // ---- What is another maneuver ----

    @Test
    fun `the same maneuver said again keeps its distance, and the distance goes on`() {
        adapter.screen(g(8, 300, road = "A"))
        assertEquals(arrow(8) to 300, after(1_000, g(8, 300, road = "A")).shown())
        assertEquals(arrow(8) to 300, after(1_000, g(8, 300, road = "A").copy(nextManeuverType = 7)).shown())
        assertEquals(arrow(8) to 280, after(1_000, g(8, 280, road = "A")).shown())
    }

    @Test
    fun `another roundabout exit is another maneuver`() {
        val before = adapter.screen(g(32, 60, exit = 1))
        assertEquals(before, after(1_000, g(32, 60, exit = 2)))
        assertEquals(arrow(32, 2) to 200, after(1_000, g(32, 200, exit = 2)).shown())
    }

    @Test
    fun `two turns of the same kind are told apart by the road, and the arrow stays at its distance until the new one`() {
        adapter.screen(g(8, 0, road = "A"))
        assertEquals(arrow(8) to 0, after(100, g(8, 0, road = "B")).shown())
        assertEquals("a 0 again is not the new count", arrow(8) to 0, after(1_000, g(8, 0, road = "B").copy(timeToArrivalSeconds = 590L)).shown())
        assertEquals(arrow(8) to 350, after(1_000, g(8, 350, road = "B")).shown())
    }

    @Test
    fun `on the road alone, a 0 after the switch is not taken as the new distance`() {
        adapter.screen(g(8, 300, road = "A"))
        after(100, g(8, 300, road = "B"))
        assertEquals(arrow(8) to 300, after(1_000, g(8, 0, road = "B")).shown())
        assertEquals(arrow(8) to 350, after(1_000, g(8, 350, road = "B")).shown())
    }

    @Test
    fun `a road name that only now appears is no other maneuver`() {
        adapter.screen(g(8, 300))
        after(1_000, g(8, 300, road = "A"))
        assertEquals(PodDistance(300, PodUnit.METERS), (after(100, g(8, 300, road = "A")) as PodScreen.Nav).distance)
        assertEquals(arrow(8) to 0, after(1_000, g(8, 0, road = "A")).shown())
    }

    // ---- The order of the messages ----

    @Test
    fun `a distance that changes with the maneuver is its own`() {
        adapter.screen(g(7, 300))
        assertEquals(arrow(8) to 80, after(100, g(8, 80)).shown())
    }

    @Test
    fun `a distance that comes before its maneuver goes with the next one that differs`() {
        adapter.screen(g(7, 20))
        assertEquals(arrow(7) to 400, after(100, g(7, 400)).shown())
        assertEquals(arrow(7) to 400, after(100, g(8, 400)).shown())
        assertEquals(arrow(8) to 390, after(1_000, g(8, 390)).shown())
    }

    // ---- A distance that comes a second before its maneuver ----

    /** A turn left whose distance goes [from] one [to] another by itself, then a turn right that says the last one, [ms] after it. */
    private fun early(from: Int, to: Int, ms: Long): PodScreen {
        adapter.screen(g(7, from))
        after(1_000, g(7, to))
        return after(ms, g(8, to))
    }

    @Test
    fun `a distance that went up in the last second is the next maneuver's, and its arrow goes in a moment`() {
        val before = early(0, 250, 1_027)
        assertEquals(arrow(7) to 250, before.shown())
        assertEquals("the loop is told", 150L, adapter.waitLeftMs())
        assertEquals("another may be on its way", before, later(149))
        assertEquals(arrow(8) to 250, later(1).shown())
        assertEquals("and stays so", arrow(8) to 250, later(3_000).shown())
    }

    @Test
    fun `the distance that comes with the maneuver goes with it, before the moment is over`() {
        early(0, 250, 1_000)
        assertEquals(arrow(8) to 240, after(40, g(8, 240)).shown())
    }

    @Test
    fun `what else is said in that moment does not make it longer`() {
        val said = g(8, 250).copy(timeToArrivalSeconds = 590L)
        val before = early(0, 250, 1_000)
        assertEquals(before, after(40, said))
        assertEquals(before, later(109))
        assertEquals(arrow(8) to 250, later(1).shown())
        adapter.reset()
        early(0, 250, 1_000)
        assertEquals("nor when nothing looked at the clock since", arrow(8) to 250, after(150, said).shown())
    }

    @Test
    fun `it went up a second and a quarter before at most`() {
        for ((ms, wait) in listOf(1L to 150L, 1_250L to 150L, 1_251L to PodDistanceWait.LIMIT_MS)) {
            adapter.reset()
            val before = early(0, 250, ms)
            assertEquals("$ms ms before", before, later(wait - 1))
            assertEquals("$ms ms before", arrow(8) to 250, later(1).shown())
        }
    }

    @Test
    fun `it went up by more than 20 m`() {
        for ((from, to, wait) in listOf(Triple(0, 21, 150L), Triple(0, 20, PodDistanceWait.LIMIT_MS), Triple(90, 111, 150L), Triple(90, 110, PodDistanceWait.LIMIT_MS))) {
            adapter.reset()
            val before = early(from, to, 1_000)
            assertEquals("$from to $to m", before, later(wait - 1))
            assertEquals("$from to $to m", arrow(8) to to, later(1).shown())
        }
    }

    @Test
    fun `a distance that went down after it went up is the old maneuver's`() {
        adapter.screen(g(7, 0))
        after(1_000, g(7, 250))
        after(500, g(7, 240))
        val before = after(500, g(8, 240))
        assertEquals(before, later(PodDistanceWait.LIMIT_MS - 1))
    }

    @Test
    fun `the same distance in other words makes it no older and no newer`() {
        for ((ms, wait) in listOf(250L to 150L, 251L to PodDistanceWait.LIMIT_MS)) {
            adapter.reset()
            adapter.screen(g(7, 0))
            after(1_000, g(7, 250))
            after(1_000, g(7, 250).copy(timeToArrivalSeconds = 590L))
            val before = after(ms, g(8, 250))
            assertEquals("${1_000 + ms} ms since it went up", before, later(wait - 1))
            assertEquals("${1_000 + ms} ms since it went up", arrow(8) to 250, later(1).shown())
        }
    }

    @Test
    fun `the number that came before, said again after its moment, ends the wait of a 0 with that very message`() {
        early(0, 250, 1_000)
        after(40, g(8, 0))
        assertEquals(arrow(8) to 250, after(460, g(8, 250)).shown())
    }

    @Test
    fun `a 0 after the distance that came before is a count not begun, and waits like any other`() {
        val before = early(0, 250, 1_000)
        assertEquals(before, after(40, g(8, 0)))
        assertEquals(3_060L, adapter.waitLeftMs())
        assertEquals(before, later(PodDistanceWait.LIMIT_MS - 41))
        assertEquals(arrow(8) to 0, later(1).shown())
    }

    @Test
    fun `a distance that ended a wait is the maneuver's own, and the next one waits for another`() {
        adapter.screen(g(7, 0))
        after(1_000, g(8, 0))
        assertEquals(arrow(8) to 250, after(900, g(8, 250)).shown())
        val before = after(1_000, g(5, 250))
        assertEquals(arrow(8) to 250, before.shown())
        assertEquals(before, later(PodDistanceWait.LIMIT_MS - 1))
    }

    @Test
    fun `the first distance of a route is its maneuver's own`() {
        adapter.screen(g(7, -1))
        after(100, g(7, 250))
        val before = after(1_000, g(8, 250))
        assertEquals(arrow(7) to 250, before.shown())
        assertEquals(before, later(PodDistanceWait.LIMIT_MS - 1))
    }

    @Test
    fun `it is the next maneuver's, not the one after that`() {
        val ends = mapOf("the moment over" to { later(150) }, "said again" to { adapter.settled() })
        for ((what, end) in ends) {
            adapter.reset()
            early(0, 250, 500)
            assertEquals(what, arrow(8) to 250, end().shown())
            val before = after(100, g(5, 250))
            assertEquals(what, arrow(8) to 250, before.shown())
            assertEquals(what, before, later(PodDistanceWait.LIMIT_MS - 1))
        }
    }

    @Test
    fun `it is another exit's or another road's too, and then not of the maneuver after that`() {
        for ((what, next) in mapOf("exit" to g(32, 250, exit = 2, road = "A"), "road" to g(32, 250, exit = 1, road = "B"))) {
            adapter.reset()
            adapter.screen(g(32, 0, exit = 1, road = "A"))
            after(1_000, g(32, 250, exit = 1, road = "A"))
            after(300, next)
            assertEquals(what, 150L, adapter.waitLeftMs())
            later(150)
            after(100, g(8, 250))
            assertEquals(what, PodDistanceWait.LIMIT_MS, adapter.waitLeftMs())
        }
    }

    @Test
    fun `a maneuver that comes in that moment waits for its own`() {
        val before = early(0, 250, 500)
        assertEquals(before, after(100, g(5, 250)))
        assertEquals("its own, whole", PodDistanceWait.LIMIT_MS, adapter.waitLeftMs())
        assertEquals(arrow(5) to 90, after(1_000, g(5, 90)).shown())
    }

    @Test
    fun `it is the next maneuver's too when it goes up after the end of a wait`() {
        val ends = mapOf("the time up" to { later(PodDistanceWait.LIMIT_MS) }, "said again" to { adapter.settled() })
        for ((what, end) in ends) {
            adapter.reset()
            switch(0)
            assertEquals(what, arrow(8) to 0, end().shown())
            after(900, g(8, 90))
            after(1_008, g(7, 90))
            assertEquals(what, 150L, adapter.waitLeftMs())
        }
    }

    @Test
    fun `a recalculation in that moment leaves that distance behind, and the wait after it is a whole one`() {
        early(10, 250, 900)
        val status = after(100, g(8, 250, rerouting = true))
        assertEquals(status, after(2_000, g(8, 250)))
        assertEquals(PodDistanceWait.LIMIT_MS, adapter.waitLeftMs())
        assertEquals(arrow(8) to 600, after(1_000, g(8, 600)).shown())
    }

    @Test
    fun `a recalculation, the end of the route and a reset forget the distance that went up`() {
        adapter.screen(g(7, 0))
        after(1_000, g(7, 250))
        val status = after(200, g(7, 250, rerouting = true))
        assertEquals("the route left behind", status, after(200, g(8, 250)))
        assertEquals(status, later(PodDistanceWait.LIMIT_MS - 1))
        val ends = mapOf("the end" to { after(200, NavGuidance.INACTIVE_BY_STATUS) }, "a reset" to { adapter.reset().let { PodScreen.Clock } })
        for ((what, end) in ends) {
            adapter.reset()
            adapter.screen(g(7, 0))
            after(1_000, g(7, 250))
            end()
            after(200, g(8, 250))
            val before = after(200, g(5, 250))
            assertEquals(what, arrow(8) to 250, before.shown())
            assertEquals(what, before, later(PodDistanceWait.LIMIT_MS - 1))
        }
    }

    // ---- Recalculation, departure, arrival, end of route ----

    @Test
    fun `after a recalculation the distance of the route left behind is not drawn, however long it took`() {
        adapter.screen(g(7, 250))
        val status = after(1_000, g(7, 250, rerouting = true))
        assertEquals(status, after(6_000, g(7, 250)))
        assertEquals(status, after(100, g(8, 250)))
        assertEquals(arrow(8) to 90, after(1_000, g(8, 90)).shown())
    }

    @Test
    fun `a maneuver that changes during the recalculation waits too`() {
        adapter.screen(g(7, 250))
        val status = after(1_000, g(7, 250, rerouting = true))
        assertEquals(status, after(1_000, g(8, 250, rerouting = true)))
        assertEquals(status, after(1_000, g(8, 250)))
        assertEquals(arrow(8) to 250, later(PodDistanceWait.LIMIT_MS).shown())
    }

    @Test
    fun `the departure at 0 m gives no 0 m to the first maneuver`() {
        assertEquals(PodScreen.Clock, adapter.screen(g(1, 0)))
        assertEquals(PodScreen.Clock, after(1_500, g(8, 0)))
        assertEquals(arrow(8) to 120, after(1_000, g(8, 120)).shown())
    }

    @Test
    fun `an arrival waits for its distance like any maneuver`() {
        for (meters in listOf(0, 20, 21)) {
            adapter.reset()
            val before = adapter.screen(g(8, meters))
            assertEquals("$meters m", before, after(100, g(39, meters)))
            assertEquals(arrow(39) to 150, after(1_000, g(39, 150)).shown())
        }
    }

    @Test
    fun `the maneuver after a stop on the way is drawn at once, not after the clock`() {
        for (meters in listOf(0, 20)) {
            adapter.reset()
            adapter.screen(g(39, meters))
            assertEquals("$meters m", arrow(8) to meters, after(100, g(8, meters)).shown())
            assertEquals(arrow(8) to 120, after(1_000, g(8, 120)).shown())
        }
        adapter.reset()
        val before = adapter.screen(g(39, 21))
        assertEquals("an arrival farther off leaves its screen", before, after(100, g(8, 21)))
    }

    @Test
    fun `a maneuver that comes while a stop on the way still waits keeps the last arrow`() {
        val before = adapter.screen(g(7, 0))
        assertEquals(before, after(100, g(39, 0)))
        assertEquals(before, after(500, g(8, 0)))
        assertEquals(arrow(8) to 90, after(500, g(8, 90)).shown())
    }

    @Test
    fun `a route that ends while a near arrival waits ends at the destination`() {
        for (type in 39..42) {
            for (meters in listOf(0, 20)) {
                adapter.reset()
                adapter.screen(g(8, meters))
                after(100, g(type, meters))
                assertEquals("type $type at $meters m", PodScreen.Clock, after(100, NavGuidance.INACTIVE_BY_STATUS))
            }
        }
    }

    @Test
    fun `a route that ends while a far arrival or another maneuver waits is a lost route`() {
        for ((type, meters) in listOf(39 to 21, 7 to 0)) {
            adapter.reset()
            adapter.screen(g(8, meters))
            after(100, g(type, meters))
            assertEquals("type $type at $meters m", PodManeuverMap.RECALCULATING, (after(100, NavGuidance.INACTIVE_BY_STATUS) as PodScreen.Status).icon)
        }
    }

    @Test
    fun `a route that ends while the arrival after a recalculation waits leaves the recalculating screen`() {
        adapter.screen(g(8, 0))
        after(1_000, g(8, 0, rerouting = true))
        after(1_000, g(39, 0))
        assertEquals(PodScreen.Clock, after(100, NavGuidance.INACTIVE_BY_STATUS))
    }

    @Test
    fun `a turn, 0 m, the arrival and the end of the route leave no recalculating screen at the destination`() {
        adapter.screen(g(8, 10))
        after(1_000, g(8, 0))
        var last: PodScreen = adapter.refresh()
        for (type in 39..42) {
            last = after(100, g(type, 0))
        }
        assertEquals("still the turn", arrow(8) to 0, last.shown())
        assertEquals(PodScreen.Clock, after(100, NavGuidance.INACTIVE_BY_STATUS))
    }

    /** Seen on a phone for four minutes: Android Auto went back to the route and recalculated it again every second, with no maneuver and no distance in between. */
    @Test
    fun `recalculations that alternate every second leave the recalculating screen still, until the new route comes`() {
        adapter.screen(g(7, 250))
        val status = after(1_000, g(7, 250, rerouting = true))
        assertEquals(PodManeuverMap.RECALCULATING, (status as PodScreen.Status).icon)
        repeat(300) {
            assertEquals("back to the route, $it", status, after(300, g(7, 250)))
            assertEquals("and nothing else, $it", status, later(699))
            assertEquals("again, $it", status, after(1, g(7, 250, rerouting = true)))
        }
        assertEquals(status, after(300, g(7, 250)))
        assertEquals("the new maneuver, not yet its distance", status, after(38, g(8, 250)))
        assertEquals(arrow(8) to 900, after(12, g(8, 900)).shown())
    }

    @Test
    fun `a recalculation that ends with nothing new gives the arrow back soon, counted from the last end`() {
        adapter.screen(g(7, 250))
        val status = after(1_000, g(7, 250, rerouting = true))
        repeat(3) {
            after(1_000, g(7, 250, rerouting = true))
            after(1_100, g(7, 250))
        }
        assertEquals("the loop is told", 1_350L, adapter.waitLeftMs())
        assertEquals(status, later(1_349))
        assertEquals("the same route goes on", arrow(7) to 250, later(1).shown())
    }

    @Test
    fun `after a recalculation another maneuver at the same distance waits the whole time`() {
        for (other in listOf(g(8, 250), g(7, 250, road = "B"))) {
            adapter.reset()
            adapter.screen(g(7, 250, road = "A"))
            val status = after(1_000, g(7, 250, road = "A", rerouting = true))
            assertEquals(status, after(300, g(7, 250, road = "A")))
            assertEquals(status, after(40, other.copy(road = other.road.ifEmpty { "A" })))
            assertEquals(status, later(PodDistanceWait.LIMIT_MS - 1))
            assertEquals(250, later(1).shown().second)
        }
    }

    @Test
    fun `a recalculation that keeps the route gives the arrow back with its next distance`() {
        adapter.screen(g(7, 250))
        val status = after(1_000, g(7, 250, rerouting = true))
        assertEquals(status, after(300, g(7, 250)))
        assertEquals(arrow(7) to 240, after(700, g(7, 240)).shown())
        assertEquals("and the next turn waits for its own, like any other", arrow(7) to 240, after(1_000, g(8, 240)).shown())
    }

    @Test
    fun `a recalculation in the moment of a maneuver whose distance had come ahead waits like any other`() {
        early(0, 250, 1_000)
        val status = after(100, g(8, 250, rerouting = true))
        assertEquals(status, after(300, g(8, 250)))
        assertEquals(status, later(PodDistanceWait.LIMIT_MS - 1))
        assertEquals(arrow(8) to 250, later(1).shown())
    }

    @Test
    fun `a reset during a recalculation leaves nothing to wait for`() {
        adapter.screen(g(7, 250))
        after(1_000, g(7, 250, rerouting = true))
        adapter.reset()
        assertEquals(arrow(7) to 250, after(100, g(7, 250)).shown())
    }

    @Test
    fun `the second of two turns in a row, really at the same distance, is drawn when Android Auto says it again`() {
        val before = adapter.screen(g(7, 0))
        assertEquals(before, after(100, g(8, 0)))
        now += 1_000
        assertEquals(arrow(8) to 0, adapter.settled().shown())
        assertEquals("and the third waits for its own", arrow(8) to 0, after(1_000, g(5, 0)).shown())
    }

    @Test
    fun `the end of the route ends the wait`() {
        switch(300)
        after(100, NavGuidance.INACTIVE_BY_STATUS)
        assertEquals(arrow(5) to 300, after(100, g(5, 300)).shown())
    }

    @Test
    fun `a reset ends the wait and forgets the maneuver before`() {
        switch(300)
        adapter.reset()
        assertEquals(PodScreen.Clock, later(PodDistanceWait.LIMIT_MS))
        assertEquals(arrow(5) to 300, adapter.screen(g(5, 300)).shown())
    }

    @Test
    fun `a reset in the middle of a wait leaves nothing of it`() {
        switch(300)
        adapter.reset()
        assertEquals(arrow(5) to 300, adapter.screen(g(5, 300)).shown())
    }

    @Test
    fun `the old turn messages, type first and distance after, wait the same way`() {
        val before = adapter.screen(g(7, 40))
        // The old path only changes the type, the exit and the road; the distance comes in its own message.
        assertEquals(before, after(100, g(8, 40, road = "B")))
        assertEquals(arrow(8) to 500, after(500, g(8, 500, road = "B")).shown())
    }
}
