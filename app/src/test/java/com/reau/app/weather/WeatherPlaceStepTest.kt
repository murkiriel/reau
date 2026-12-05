package com.reau.app.weather

import com.reau.app.service.DayNight
import com.reau.app.service.PlaceNow
import com.reau.app.weather.WeatherGate.Verdict as Gate
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The step before the request ([WeatherPlaceStep]): the place is asked of Android only when a request is about to go out (or there is no place),
 * paced, then the gate is asked again with the new place; with none, the place kept goes on; and the log has the two constant lines, never the place.
 */
class WeatherPlaceStepTest {
    private val old = DayNight.Place(-10.1, -50.6)
    private val moved = DayNight.Place(-23.6, -46.6)
    private val mono = 10_000_000L

    private fun snapshot(monoAtMs: Long) = WeatherKeeper.Snapshot(PointForecast(null, emptyList(), emptyList()), fetchedAtMs = 1L, monoAtMs = monoAtMs)

    /** The state of the world: the place kept, which changes when the ask refreshes. */
    private class World(var place: DayNight.Place?, val answer: PlaceNow.Outcome, val newPlace: DayNight.Place? = null, var wanted: Boolean = true) {
        var asks = 0
        val log = mutableListOf<String>()
    }

    private fun resolve(
        world: World,
        step: WeatherPlaceStep = WeatherPlaceStep(),
        kept: WeatherKeeper.Snapshot? = null,
        keptPlace: DayNight.Place? = null,
        monoNowMs: Long = mono,
        backoff: WeatherBackoff = WeatherBackoff(),
        respectBackoff: Boolean = false,
        network: Boolean = true,
    ) = runBlocking {
        step.resolve(
            WeatherGate(WeatherKeeper.REFRESH_MS, respectBackoff, backoff), kept, keptPlace, nowMs = 5L, monoNowMs = monoNowMs, networkUp = { network },
            saved = { world.place },
            ask = { world.asks++; if (world.answer == PlaceNow.Outcome.REFRESHED) world.place = world.newPlace; world.answer },
            stillWanted = { world.wanted },
            log = { world.log += it },
        )
    }

    @Test
    fun `before a request the place is asked, kept, and the gate is asked again with it`() {
        val world = World(old, PlaceNow.Outcome.REFRESHED, moved)
        val out = resolve(world)!!
        assertEquals(1, world.asks)
        assertEquals(moved, out.place)
        assertEquals(Gate.GO, out.verdict)
        assertEquals(listOf("location refreshed before the fetch"), world.log)
    }

    @Test
    fun `with no place the ask can give one, and the verdict turns from no place to go`() {
        val world = World(null, PlaceNow.Outcome.REFRESHED, moved)
        val out = resolve(world)!!
        assertEquals(moved, out.place)
        assertEquals(Gate.GO, out.verdict)
    }

    @Test
    fun `with no fix the place kept goes on, and the log says it was kept`() {
        val world = World(old, PlaceNow.Outcome.KEPT_LAST)
        val out = resolve(world)!!
        assertEquals(old, out.place)
        assertEquals(Gate.GO, out.verdict)
        assertEquals(listOf("location not refreshed: kept the last one"), world.log)
    }

    @Test
    fun `with no fix and no place kept there is still no place`() {
        val world = World(null, PlaceNow.Outcome.KEPT_LAST)
        val out = resolve(world)!!
        assertNull(out.place)
        assertEquals(Gate.NO_PLACE, out.verdict)
    }

    @Test
    fun `not allowed (switch off, no permission) asks Android nothing more and logs nothing`() {
        val world = World(null, PlaceNow.Outcome.NOT_ALLOWED)
        val out = resolve(world)!!
        assertEquals(Gate.NO_PLACE, out.verdict)
        assertTrue(world.log.isEmpty())
    }

    @Test
    fun `a weather still fresh for the place, or one waiting out a failure, asks nothing`() {
        val fresh = World(old, PlaceNow.Outcome.REFRESHED, moved)
        assertEquals(Gate.FRESH_ENOUGH, resolve(fresh, kept = snapshot(mono - 1_000L), keptPlace = old)!!.verdict)
        assertEquals(0, fresh.asks)
        val backoff = WeatherBackoff().also { it.failed(mono) }
        val waiting = World(old, PlaceNow.Outcome.REFRESHED, moved)
        assertEquals(Gate.BACKING_OFF, resolve(waiting, backoff = backoff, respectBackoff = true, monoNowMs = mono + 1_000L)!!.verdict)
        assertEquals(0, waiting.asks)
        assertTrue(fresh.log.isEmpty() && waiting.log.isEmpty())
    }

    @Test
    fun `the weather of ten minutes ago asks, one of a second less does not`() {
        val stale = World(old, PlaceNow.Outcome.KEPT_LAST)
        resolve(stale, kept = snapshot(mono - WeatherKeeper.REFRESH_MS), keptPlace = old)
        assertEquals(1, stale.asks)
        val young = World(old, PlaceNow.Outcome.KEPT_LAST)
        resolve(young, kept = snapshot(mono - WeatherKeeper.REFRESH_MS + 1_000L), keptPlace = old)
        assertEquals(0, young.asks)
    }

    @Test
    fun `the ask is paced, a reset lets the next one go, and the next fetch of ten minutes later asks again`() {
        val step = WeatherPlaceStep()
        val world = World(old, PlaceNow.Outcome.KEPT_LAST)
        resolve(world, step, monoNowMs = mono)
        resolve(world, step, monoNowMs = mono + 60_000L)
        assertEquals("the minute-by-minute look does not ask again", 1, world.asks)
        resolve(world, step, monoNowMs = mono + WeatherKeeper.REFRESH_MS)
        assertEquals("each fetch of ten minutes has its own ask", 2, world.asks)
        step.reset()
        resolve(world, step, monoNowMs = mono + WeatherKeeper.REFRESH_MS + 1L)
        assertEquals(3, world.asks)
    }

    @Test
    fun `the weather switched off while the place was on its way stops everything`() {
        val world = World(old, PlaceNow.Outcome.REFRESHED, moved, wanted = false)
        assertNull(resolve(world))
    }

    @Test
    fun `the log never carries the place`() {
        val world = World(old, PlaceNow.Outcome.REFRESHED, moved)
        resolve(world)
        world.log.forEach { line -> assertTrue(line, listOf("-23", "-46", "-10", "-50").none { it in line }) }
    }

    @Test
    fun `with no network nothing is asked of Android and no turn is spent`() {
        val step = WeatherPlaceStep()
        val world = World(old, PlaceNow.Outcome.REFRESHED, moved)
        val out = resolve(world, step, network = false)!!
        assertEquals("a tunnel: the fetch could not go out anyway", 0, world.asks)
        assertEquals(old, out.place)
        assertTrue(world.log.isEmpty())
        resolve(world, step, monoNowMs = mono + 1_000L)
        assertEquals("the first look with a network asks at once", 1, world.asks)
    }

    @Test
    fun `an ask that was not allowed does not spend the turn, so the permission just given is used at once`() {
        val step = WeatherPlaceStep()
        val denied = World(null, PlaceNow.Outcome.NOT_ALLOWED)
        resolve(denied, step)
        resolve(denied, step, monoNowMs = mono + 1_000L)
        assertEquals("asked again at the next look: Android was never touched", 2, denied.asks)
        val granted = World(null, PlaceNow.Outcome.REFRESHED, moved)
        val out = resolve(granted, step, monoNowMs = mono + 2_000L)!!
        assertEquals(moved, out.place)
    }

    @Test
    fun `an ask that went to Android and found nothing does spend the turn`() {
        val step = WeatherPlaceStep()
        val world = World(old, PlaceNow.Outcome.KEPT_LAST)
        resolve(world, step)
        resolve(world, step, monoNowMs = mono + 1_000L)
        assertEquals(1, world.asks)
    }
}
