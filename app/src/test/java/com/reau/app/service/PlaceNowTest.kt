package com.reau.app.service

import android.location.LocationManager
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The place asked of Android just before the weather is fetched ([PlaceNow.refresh]): it is asked only where the rule of the place allows
 * ([com.reau.app.settings.LocationUse.mayReadPlace]), it is kept rounded to a tenth of a degree, and with no fix in time (or an error, or the
 * rider switching it off meanwhile) nothing is kept and the place that was stays.
 */
class PlaceNowTest {
    private fun refresh(
        use: Boolean = true,
        fine: Boolean = true,
        coarse: Boolean = true,
        timeoutMs: Long = 5_000L,
        stillWanted: () -> Boolean = { true },
        saved: MutableList<DayNight.Place> = mutableListOf(),
        asked: IntArray = intArrayOf(0),
        source: suspend () -> DayNight.Place?,
    ): PlaceNow.Outcome = runBlocking {
        PlaceNow.refresh(use, fine, coarse, timeoutMs, stillWanted, { asked[0]++; source() }, { saved += it })
    }

    @Test
    fun `a fix is kept rounded to a tenth of a degree`() {
        val saved = mutableListOf<DayNight.Place>()
        assertEquals(PlaceNow.Outcome.REFRESHED, refresh(saved = saved) { DayNight.Place(-23.5505, -46.6333) })
        assertEquals(listOf(DayNight.Place(-23.6, -46.6)), saved)
    }

    @Test
    fun `with the switch off, or with no permission, Android is not even asked`() {
        for ((use, fine, coarse) in listOf(Triple(false, true, true), Triple(true, false, false), Triple(false, false, false))) {
            val asked = intArrayOf(0)
            val saved = mutableListOf<DayNight.Place>()
            assertEquals(PlaceNow.Outcome.NOT_ALLOWED, refresh(use, fine, coarse, saved = saved, asked = asked) { DayNight.Place(1.0, 2.0) })
            assertEquals("asked of Android with use=$use fine=$fine coarse=$coarse", 0, asked[0])
            assertTrue(saved.isEmpty())
        }
    }

    @Test
    fun `either permission is enough`() {
        assertEquals(PlaceNow.Outcome.REFRESHED, refresh(fine = false, coarse = true) { DayNight.Place(1.0, 2.0) })
        assertEquals(PlaceNow.Outcome.REFRESHED, refresh(fine = true, coarse = false) { DayNight.Place(1.0, 2.0) })
    }

    @Test
    fun `no fix keeps the last place`() {
        val saved = mutableListOf<DayNight.Place>()
        assertEquals(PlaceNow.Outcome.KEPT_LAST, refresh(saved = saved) { null })
        assertTrue(saved.isEmpty())
    }

    @Test
    fun `an error from Android (no location in the background, a provider gone) keeps the last place`() {
        val saved = mutableListOf<DayNight.Place>()
        assertEquals(PlaceNow.Outcome.KEPT_LAST, refresh(saved = saved) { throw SecurityException("no background location") })
        assertTrue(saved.isEmpty())
    }

    @Test
    fun `a fix that does not come in time keeps the last place and the ask ends at the deadline`() {
        val saved = mutableListOf<DayNight.Place>()
        val never = CompletableDeferred<DayNight.Place?>()
        val start = System.nanoTime()
        assertEquals(PlaceNow.Outcome.KEPT_LAST, refresh(timeoutMs = 100L, saved = saved) { never.await() })
        val tookMs = (System.nanoTime() - start) / 1_000_000
        assertTrue("took $tookMs ms", tookMs in 90..4_000)
        assertTrue(saved.isEmpty())
    }

    @Test
    fun `a fix that is not a number is not kept`() {
        val saved = mutableListOf<DayNight.Place>()
        assertEquals(PlaceNow.Outcome.KEPT_LAST, refresh(saved = saved) { DayNight.Place(Double.NaN, 2.0) })
        assertEquals(PlaceNow.Outcome.KEPT_LAST, refresh(saved = saved) { DayNight.Place(1.0, Double.POSITIVE_INFINITY) })
        assertTrue(saved.isEmpty())
    }

    @Test
    fun `a fix that arrives after the rider switched the location or the weather off is not kept`() {
        val saved = mutableListOf<DayNight.Place>()
        assertEquals(PlaceNow.Outcome.KEPT_LAST, refresh(stillWanted = { false }, saved = saved) { DayNight.Place(1.0, 2.0) })
        assertTrue(saved.isEmpty())
    }

    @Test
    fun `the deadline is fifteen seconds, short of the weather's own network waits`() {
        assertEquals(15_000L, PlaceNow.ASK_TIMEOUT_MS)
    }

    @Test
    fun `the provider is the fused one from Android 12, then the network one, and the GPS only with the precise permission`() {
        val all: (String) -> Boolean = { true }
        assertEquals(LocationManager.FUSED_PROVIDER, PlaceNow.provider(31, true, all))
        assertEquals("before Android 12 there is no fused provider", LocationManager.NETWORK_PROVIDER, PlaceNow.provider(30, true, all))
        assertEquals(LocationManager.NETWORK_PROVIDER, PlaceNow.provider(29, false, all))
        assertEquals(LocationManager.NETWORK_PROVIDER, PlaceNow.provider(34, true) { it == LocationManager.NETWORK_PROVIDER || it == LocationManager.GPS_PROVIDER })
        assertEquals(LocationManager.GPS_PROVIDER, PlaceNow.provider(34, true) { it == LocationManager.GPS_PROVIDER })
        assertNull("the GPS is out of reach with only the approximate permission", PlaceNow.provider(34, false) { it == LocationManager.GPS_PROVIDER })
        assertNull("the phone's location is off", PlaceNow.provider(34, true) { false })
    }
}
