package com.reau.app.dash

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The band and channel hint of the dash's request (debug build only): the switch, the channels, the SDK, and the one retry without it. */
class WifiHintTest {
    @After
    fun forget() {
        WifiHint.lastDashMhz = null
    }

    private fun decide(
        debug: Boolean = true, switch: String? = null, sdk: Int = 34, last: Int? = null, max: Int = 5, refused: Boolean = false,
    ) = WifiHint.decide(debug, switch, sdk, last, max, refused)

    @Test
    fun `the switch is on without a file, on, or with anything else in it`() {
        assertTrue(WifiHint.switchOn(null))
        assertTrue(WifiHint.switchOn("on\n"))
        assertTrue(WifiHint.switchOn(""))
        assertTrue(WifiHint.switchOn("garbage"))
    }

    @Test
    fun `the switch is off for off, whatever the case or the spaces`() {
        assertFalse(WifiHint.switchOn("off"))
        assertFalse(WifiHint.switchOn("off\n"))
        assertFalse(WifiHint.switchOn("  OFF "))
    }

    @Test
    fun `the channels are the last one, the most heard, then the rest of the band`() {
        assertEquals(listOf(2437, 2452, 2412, 2457, 2417, 2422), WifiHint.channels(2437, 6))
        assertEquals(listOf(2452, 2412, 2457, 2417), WifiHint.channels(null, 4))
    }

    @Test
    fun `a channel is never twice and the whole band is 13 channels`() {
        assertEquals(listOf(2412, 2452, 2457, 2417), WifiHint.channels(2412, 4))
        val all = WifiHint.channels(2452, 99)
        assertEquals(13, all.size)
        assertEquals(all.distinct(), all)
        assertTrue(all.all { it in 2412..2472 })
    }

    @Test
    fun `a last channel outside 2_4 GHz is not asked for`() {
        assertEquals(listOf(2452, 2412, 2457), WifiHint.channels(5180, 3))
    }

    @Test
    fun `the system's limit cuts the list, and none means none`() {
        assertEquals(listOf(2452), WifiHint.channels(null, 1))
        assertTrue(WifiHint.channels(2437, 0).isEmpty())
        assertTrue(WifiHint.channels(2437, -1).isEmpty())
    }

    @Test
    fun `in a debug build with the switch on the band and the channels are asked for`() {
        val d = decide(last = 2437, max = 4)
        assertEquals(listOf(2437, 2452, 2412, 2457), d.plan?.channels)
        assertEquals("wifi hint: on band=2.4 channels=[2437,2452,2412,2457]", d.line)
    }

    @Test
    fun `a release build never asks for the hint, whatever the switch says`() {
        val d = decide(debug = false, switch = "on")
        assertNull(d.plan)
        assertEquals("wifi hint: off (release)", d.line)
    }

    @Test
    fun `the switch off keeps the hint out of a debug build`() {
        val d = decide(switch = "off")
        assertNull(d.plan)
        assertEquals("wifi hint: off (debug switch)", d.line)
    }

    @Test
    fun `before Android 12 there is no hint, from 12 to 13 only the band, from 14 the channels too`() {
        assertNull(decide(sdk = 30).plan)
        assertEquals(emptyList<Int>(), decide(sdk = 31).plan?.channels)
        assertEquals("wifi hint: on band=2.4 channels=[]", decide(sdk = 33).line)
        assertEquals(listOf(2452, 2412, 2457, 2417, 2422), decide(sdk = 34).plan?.channels)
        assertEquals(listOf(2452, 2412, 2457, 2417, 2422), decide(sdk = 36).plan?.channels)
    }

    @Test
    fun `after a refusal in the attempt the next requests go without the hint`() {
        val d = decide(refused = true)
        assertNull(d.plan)
        assertEquals("wifi hint: off (refused earlier in this attempt)", d.line)
    }

    @Test
    fun `a quick unavailable of a request with the hint is asked again without it, once`() {
        assertTrue(WifiHint.retryWithoutDue(hinted = true, alreadyRefused = false, tookMs = 300))
        assertFalse(WifiHint.retryWithoutDue(hinted = true, alreadyRefused = true, tookMs = 300))
    }

    @Test
    fun `an unavailable without the hint, or one that waited out the timeout, is not a refusal of the hint`() {
        assertFalse(WifiHint.retryWithoutDue(hinted = false, alreadyRefused = false, tookMs = 300))
        assertFalse(WifiHint.retryWithoutDue(hinted = true, alreadyRefused = false, tookMs = WifiHint.QUICK_REFUSAL_MS))
        assertFalse(WifiHint.retryWithoutDue(hinted = true, alreadyRefused = false, tookMs = 30_000))
        assertTrue(WifiHint.retryWithoutDue(hinted = true, alreadyRefused = false, tookMs = WifiHint.QUICK_REFUSAL_MS - 1))
    }

    @Test
    fun `the refused line says what happens next`() {
        assertEquals("wifi hint: refused, asking again without it", WifiHint.REFUSED_LINE)
    }

    @Test
    fun `the newest sighting of the dash gives the last channel, other networks do not`() {
        val seen = listOf(
            ScanSeen("RE_AAAA", -60, 2412, 1_000),
            ScanSeen("RE_AAAA", -55, 2457, 5_000),
            ScanSeen("Casa", -40, 2437, 9_000),
        )
        WifiHint.noteSighting(seen, "RE_", prefix = true)
        assertEquals(2457, WifiHint.lastDashMhz)
        WifiHint.noteSighting(listOf(ScanSeen("Casa", -40, 2462, 9_000)), "RE_", prefix = true)
        assertEquals(2457, WifiHint.lastDashMhz)
        WifiHint.noteSighting(null, "RE_", prefix = true)
        assertEquals(2457, WifiHint.lastDashMhz)
    }
}
