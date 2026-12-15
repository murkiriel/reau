package com.reau.app.pod

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The line the pod mode writes every 5 s: what the window sent, the link, the last maneuver, a ringing call, and the totals; and nothing that names the pod. */
class PodStatsTest {
    private fun nav(icon: Int = 0x14, distance: PodDistance = PodDistance(30, PodUnit.METERS)) = PodScreen.Nav(icon, distance, 0, false, 0xFF, PodBottom.None)

    @Test
    fun `the line comes every 5 seconds and not before`() {
        val stats = PodStats()
        stats.restart(1_000, PodCounters())
        assertNull(stats.line(5_999, PodCounters(), PodState.READY, null, false))
        assertTrue(stats.line(6_000, PodCounters(), PodState.READY, null, false) != null)
        assertNull("the window starts over", stats.line(10_999, PodCounters(), PodState.READY, null, false))
        assertTrue(stats.line(11_000, PodCounters(), PodState.READY, null, false) != null)
    }

    @Test
    fun `no line before a run begins`() {
        assertNull(PodStats().line(100_000, PodCounters(), PodState.READY, null, false))
    }

    @Test
    fun `the window is the difference since the last line and the totals count from the start of the run`() {
        val stats = PodStats()
        stats.restart(0, PodCounters(frames = 100, refused = 1, dropped = 2, failed = 3))
        val first = stats.line(5_000, PodCounters(frames = 105, refused = 1, dropped = 3, failed = 3), PodState.READY, nav(), false)
        assertEquals("pod-stats 5.0s: link=READY frames=5 refused=0 dropped=1 failed=0 maneuver=0x14 dist=30m ringing=no | total frames=5 refused=0 dropped=1 failed=0", first)
        val second = stats.line(10_100, PodCounters(frames = 111, refused = 2, dropped = 3, failed = 4), PodState.RETRY_WAIT, nav(0x15, PodDistance(24, PodUnit.KM_TENTHS)), true)
        assertEquals("pod-stats 5.1s: link=RETRY_WAIT frames=6 refused=1 dropped=0 failed=1 maneuver=0x15 dist=2.4km ringing=yes | total frames=11 refused=1 dropped=1 failed=1", second)
    }

    @Test
    fun `before any maneuver the line says none`() {
        val stats = PodStats()
        stats.restart(0, PodCounters())
        val line = stats.line(5_000, PodCounters(), PodState.SCANNING, null, false)!!
        assertTrue(line, "maneuver=none dist=-" in line)
    }

    @Test
    fun `the distance is told in the unit the pod was given`() {
        assertEquals("999m", PodStats.distance(nav(distance = PodDistance(999, PodUnit.METERS))))
        assertEquals("22.9km", PodStats.distance(nav(distance = PodDistance(229, PodUnit.KM_TENTHS))))
        assertEquals("0.3mi", PodStats.distance(nav(distance = PodDistance(3, PodUnit.MILE_TENTHS))))
        assertEquals("98ft", PodStats.distance(nav(distance = PodDistance(98, PodUnit.FEET))))
        assertEquals("-", PodStats.distance(null))
        assertEquals("0x0A", PodStats.maneuver(nav(icon = 0x0A)))
    }

    @Test
    fun `the line has the fields of the reader and nothing else`() {
        val stats = PodStats()
        stats.restart(0, PodCounters())
        val line = stats.line(5_000, PodCounters(frames = 5), PodState.READY, nav(), false)!!
        val shape = Regex("""pod-stats [\d.]+s: link=\w+ frames=\d+ refused=\d+ dropped=\d+ failed=\d+ maneuver=\S+ dist=\S+ ringing=(yes|no) \| total frames=\d+ refused=\d+ dropped=\d+ failed=\d+""")
        assertTrue(line, shape.matches(line))
    }
}
