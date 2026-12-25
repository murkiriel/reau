package com.reau.app.pod

import com.reau.app.dash.nav.DrivingSide
import com.reau.app.service.BatteryLowWatch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The options of the pod's screens as the ride gives them: each read at each ask, so a change counts at once. */
class PodOptionsSourceTest {
    private var side = DrivingSide.RIGHT_HAND
    private var night = false
    private var is24 = true
    private var imperial = false
    private var offline = false
    private var battery: PodOptionsSource.BatteryReading? = PodOptionsSource.BatteryReading(80, charging = false)
    private val source = PodOptionsSource({ side }, { night }, { is24 }, { imperial }, { offline }, { battery })

    @Test
    fun `every option is what its reader says now`() {
        var o = source.now()
        assertEquals(DrivingSide.RIGHT_HAND, o.drivingSide)
        assertFalse(o.night)
        assertFalse(o.twelveHour)
        assertFalse(o.imperial)
        assertFalse(o.noNetwork)
        assertEquals(80, o.batteryPercent)
        side = DrivingSide.LEFT_HAND
        night = true
        is24 = false
        imperial = true
        offline = true
        battery = PodOptionsSource.BatteryReading(9, charging = false)
        o = source.now()
        assertEquals(DrivingSide.LEFT_HAND, o.drivingSide)
        assertTrue(o.night)
        assertTrue("the phone is in 12 hours", o.twelveHour)
        assertTrue(o.imperial)
        assertTrue(o.noNetwork)
        assertEquals(9, o.batteryPercent)
    }

    @Test
    fun `a charging phone, or one that cannot say, has no battery to act on`() {
        battery = PodOptionsSource.BatteryReading(5, charging = true)
        assertEquals(-1, source.now().batteryPercent)
        battery = null
        assertEquals(-1, source.now().batteryPercent)
    }

    @Test
    fun `with the cable in, the pod acts on the battery only while the watch says it is falling`() {
        val watch = BatteryLowWatch()
        fun look(percent: Int): Int {
            watch.offer(percent, true)
            battery = PodOptionsSource.BatteryReading(percent, charging = true, falling = watch.fallingOnCable)
            return source.now().batteryPercent
        }
        assertEquals("the cable just in", -1, look(12))
        assertEquals("one step is the gauge's wobble", -1, look(11))
        assertEquals("falling", 10, look(10))
        assertEquals("holding after the fall", 10, look(10))
        assertEquals("coming back up", -1, look(12))
        assertEquals("holding", -1, look(12))
    }

    @Test
    fun `the battery is held to 0 to 100`() {
        assertEquals(100, PodOptionsSource.lowBattery(PodOptionsSource.BatteryReading(180, false)))
        assertEquals(0, PodOptionsSource.lowBattery(PodOptionsSource.BatteryReading(-4, false)))
    }

    @Test
    fun `the rest keeps the defaults of the options`() {
        val o = source.now()
        val d = PodNavOptions()
        assertEquals(d.bottom, o.bottom)
        assertEquals(d.proximity, o.proximity)
        assertEquals(d.layout, o.layout)
        assertEquals(d.genericKeepArrows, o.genericKeepArrows)
        assertEquals(null, o.headingDegrees)
    }

    @Test
    fun `the clock format is the phone's own and nothing else`() {
        assertEquals(PodClockFormat.H24, PodClockFormat.ofPhone(true))
        assertEquals(PodClockFormat.H12, PodClockFormat.ofPhone(false))
    }
}
