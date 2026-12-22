package com.reau.app.pod

import com.reau.app.aa.NavGuidance
import com.reau.app.dash.nav.DrivingSide
import java.io.File
import java.time.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A made-up ride, played second by second through [PodNavAdapter] and [PodProtocol] on a virtual clock, against a reference file: the frames the pod
 * would get, one line per second (`t=<seconds> <the 20 bytes>`, or `t=<seconds> clock` when nothing is sent). Nothing in it is a real route: the numbers are
 * invented to walk through every rule (a roundabout, a recalculation, a maneuver with no icon, night, 12 hours, a lost network, the arrival, the
 * compass).
 *
 * The reference is recorded from the code, never edited by hand: when the ride changes on purpose, record it with
 *
 *     REAU_GRAVAR_POD=1 ./gradlew --offline :app:testDebugUnitTest --tests '*.PodRideReplayTest' --rerun
 *
 * (the run writes the file and fails on purpose), read the difference, and run it again without the variable. On a difference the actual text is left in
 * `build/pod/` to compare.
 */
class PodRideReplayTest {
    private val reference = File("src/test/resources/pod/synthetic-ride.txt")
    private val recording = System.getenv("REAU_GRAVAR_POD") == "1"

    /** The state of the world at second [t] of the ride: what Android Auto says (null: nothing new this second) and the settings. */
    private fun guidanceAt(t: Int): NavGuidance? {
        fun left(from: Int, start: Int, perSecond: Int) = (start - (t - from) * perSecond).coerceAtLeast(0)
        val total = (12_400 - t * 110).coerceAtLeast(0)
        val eta = if (t < 70) "17:41" else "5:41 PM"
        val seconds = (900 - t * 8L).coerceAtLeast(0)
        fun g(type: Int, meters: Int, next: Int = -1, exit: Int = 0, nextExit: Int = 0) = NavGuidance(
            active = true, maneuverType = type, roundaboutExitNumber = exit, distanceToManeuverMeters = meters, distanceRemainingMeters = total,
            timeToArrivalSeconds = seconds, estimatedTimeAtArrival = eta, nextManeuverType = next, nextRoundaboutExit = nextExit,
        )
        return when (t) {
            in 0..2 -> NavGuidance.INACTIVE
            // The departure at 0 m is a departure with no distance yet: no frame.
            3 -> g(1, 0, next = 8)
            in 4..14 -> g(8, left(4, 1_200, 90), next = 7)
            in 15..24 -> g(7, left(15, 600, 55), next = 31, nextExit = 2)
            in 25..34 -> g(31, left(25, 450, 40), exit = 2, next = 3)
            in 35..39 -> g(3, left(35, 260, 40), next = 2)
            40 -> NavGuidance.INACTIVE_BY_STATUS
            in 41..43 -> null
            44 -> g(8, 800, next = -1)
            in 45..49 -> g(8, left(44, 800, 70))
            in 50..61 -> g(0, left(50, 3_000, 20))
            in 62..69 -> g(5, left(62, 2_400, 25), next = 12)
            in 70..79 -> g(24, left(70, 2_000, 30), next = 9)
            in 80..84 -> g(12, left(80, 900, 30))
            in 85..88 -> NavGuidance(active = true, rerouting = true, distanceRemainingMeters = total)
            in 89..92 -> g(41, left(89, 250, 40))
            in 93..94 -> g(39, left(93, 60, 30))
            in 95..100 -> NavGuidance.INACTIVE_BY_STATUS
            // A second, short route that ends at the destination, 4 m away, and then Android Auto goes quiet: no recalculating icon, the compass at once (the first one, lost 30 m away, waited 8 s).
            in 113..115 -> g(39, left(113, 40, 18))
            in 116..118 -> NavGuidance.INACTIVE_BY_STATUS
            // A position that comes alone, after the inactive (active again, no maneuver type, 0 m): not a route, the compass goes on (the simulation of a ride showed the unknown icon at 0 m).
            119 -> NavGuidance(active = true, distanceToManeuverMeters = 0, distanceRemainingMeters = 0)
            else -> null
        }
    }

    private companion object {
        const val RIDE_END = 120
    }

    private fun optionsAt(t: Int) = PodNavOptions(
        drivingSide = if (t in 25..34) DrivingSide.LEFT_HAND else DrivingSide.RIGHT_HAND,
        night = t >= 60,
        twelveHour = t >= 70,
        bottom = when {
            t < 50 -> PodBottomMode.TOTAL_DISTANCE
            t < 70 -> PodBottomMode.ARRIVAL_TIME
            else -> PodBottomMode.REMAINING_TIME
        },
        proximity = if (t < 90) PodProximityTable.OFF else PodProximityTable.LONG_RAMP,
        noNetwork = t in 85..88,
        batteryPercent = if (t in 97..99) 9 else 55,
        headingDegrees = if (t >= 108) 235f else null,
    )

    private fun ride(): List<String> {
        var nowMs = 0L
        var options = optionsAt(0)
        val start = LocalTime.of(17, 0)
        val adapter = PodNavAdapter({ nowMs }, { start.plusSeconds(nowMs / 1_000) }, { options })
        return (0..RIDE_END).map { t ->
            nowMs = t * 1_000L
            options = optionsAt(t)
            val guidance = guidanceAt(t)
            val screen = if (guidance != null) adapter.screen(guidance) else adapter.refresh()
            val frame = PodProtocol.screen(screen)
            "t=$t " + (frame?.joinToString(" ") { "%02X".format(it) } ?: "clock")
        }
    }

    private fun textOf(lines: List<String>): String = buildString {
        append("# Reference of PodRideReplayTest: the frames of a made-up ride, one line a second. Recorded from the code, never edited by hand.\n")
        lines.forEach { append(it).append('\n') }
    }

    @Test
    fun `the made-up ride gives the frames of the reference`() {
        val actual = textOf(ride())
        if (recording) {
            reference.absoluteFile.parentFile?.mkdirs()
            reference.writeText(actual)
            throw AssertionError("recorded ${reference.path}; run again without REAU_GRAVAR_POD")
        }
        val expected = reference.readText()
        if (expected != actual) {
            File("build/pod").mkdirs()
            File("build/pod/synthetic-ride.txt").writeText(actual)
        }
        assertEquals("the ride differs from the reference (the actual text is in build/pod/)", expected, actual)
    }

    @Test
    fun `every line of the ride is the clock or a valid frame`() {
        for (line in ride()) {
            val body = line.substringAfter(' ')
            if (body == "clock") continue
            val bytes = body.split(' ').map { it.toInt(16).toByte() }.toByteArray()
            assertEquals(line, 20, bytes.size)
            assertTrue(line, PodProtocol.isValid(bytes))
        }
    }

    @Test
    fun `the arrival within 20 m goes straight to the compass, and the one 30 m away still waits for the recalculating icon`() {
        val lines = ride()
        fun icon(t: Int) = lines[t].split(' ')[3]
        assertEquals("the last frame of the short route: the arrival, 4 m away", "00", icon(115))
        assertTrue("the compass the second Android Auto goes quiet: ${lines[116]}", lines[116].contains("10 11 41"))
        assertTrue("no recalculating icon from there to the end", (116..RIDE_END).none { !lines[it].endsWith("clock") && icon(it) == "1C" })
        assertEquals("the first route, lost 30 m from the arrival, waits as before", "1C", icon(95))
        assertEquals("1C", icon(102))
        assertTrue(lines[103].endsWith("clock"))
    }

    @Test
    fun `a position alone after the end of the last route leaves the compass, with no navigation frame`() {
        val lines = ride()
        assertTrue("the compass at the end: ${lines[119]}", lines[119].contains("10 11 41"))
        assertEquals(lines[118], lines[119].replaceFirst("t=119", "t=118"))
    }

    @Test
    fun `the ride starts on the clock, goes through every kind of screen and ends on the compass`() {
        val lines = ride()
        assertEquals("t=0 clock", lines.first())
        val kinds = lines.filter { !it.endsWith("clock") }.map { it.split(' ')[3] }.toSet()
        assertTrue("the compass", "41" in kinds)
        assertTrue("recalculating", "1C" in kinds)
        assertTrue("the low battery", "44" in kinds)
        assertTrue("no data", "42" in kinds)
        assertTrue("an arrival", "00" in kinds || "01" in kinds)
        assertTrue("the unknown icon", "FF" in kinds)
        assertTrue(lines.last().contains("10 11 41"))
    }
}
