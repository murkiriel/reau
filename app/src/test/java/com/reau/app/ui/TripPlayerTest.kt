package com.reau.app.ui

import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.saveable.SaverScope
import com.reau.app.trips.TripKind
import com.reau.app.trips.TripPoint
import com.reau.app.trips.TripReading
import com.reau.app.trips.TripReplay
import com.reau.app.trips.TripShape
import com.reau.app.trips.TripStretch
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The replay as the rider handles it: its button, its bar, its end, how often what is written changes, and what the page keeps of it. */
class TripPlayerTest {
    private fun reading(seconds: Int, speedCms: Int? = 1_500) = TripReading(1, -180, keepPoints = true).apply {
        for (s in 0..seconds) add(TripPoint(TripKind.MOVE, s * 1_000, 100_000_000 + s * 1_350, 200_000_000, speedCms))
    }

    private fun replay(seconds: Int): TripReplay = reading(seconds).let { TripReplay.of(it.points, TripShape.of(it.points)!!)!! }

    private val replay = replay(600)
    private val player = TripPlayer(times = 1)

    @Test
    fun `at rest the drawing has no replay, and the button begins it`() {
        assertNull(player.scene(replay))
        assertFalse(player.playing)
        player.advance(replay, 5_000)
        assertEquals("nothing moves it by itself", 0, player.atMs)
        player.toggle(replay)
        assertTrue(player.playing)
        assertEquals("from the first moment on", 0, player.scene(replay)!!.tMs)
        player.advance(replay, 5_000)
        assertEquals(5_000, player.scene(replay)!!.tMs)
        player.toggle(replay)
        player.advance(replay, 5_000)
        assertFalse(player.playing)
        assertEquals("paused it stays, and is still drawn", 5_000, player.scene(replay)!!.tMs)
    }

    @Test
    fun `it goes as fast as it was told to, at once`() {
        player.toggle(replay)
        for ((times, at) in listOf(1 to 100, 10 to 1_100, 60 to 7_100, 30 to 10_100)) {
            player.times = times
            player.advance(replay, 100)
            assertEquals("$times", at, player.atMs)
        }
        assertEquals(listOf(1, 10, 30, 60), TripPlayer.TIMES)
    }

    @Test
    fun `it stops at the end, and the button there begins again`() {
        player.moveTo(599_000)
        player.toggle(replay)
        player.advance(replay, 5_000)
        assertFalse(player.playing)
        assertEquals(600_000 to 600_000, player.atMs to player.saidMs)
        assertEquals("the end is drawn as such", 600_000, player.scene(replay)!!.tMs)
        player.toggle(replay)
        assertEquals(0 to true, player.atMs to player.playing)
    }

    @Test
    fun `a finger on the bar has it, and it goes on from where it was left if it was playing`() {
        player.toggle(replay)
        player.hold(300_000)
        player.advance(replay, 1_000)
        assertEquals("it does not pull against the finger", 300_000 to 300_000, player.atMs to player.saidMs)
        player.release()
        player.advance(replay, 1_000)
        assertEquals(301_000, player.atMs)
        player.pause()
        player.hold(10_000)
        player.release()
        player.advance(replay, 1_000)
        assertEquals("paused, it stays paused", 10_000 to false, player.atMs to player.playing)
        player.hold(0)
        assertNull("back at the start it is at rest", player.scene(replay))
        // The page went away with the finger on the bar.
        player.pause()
        player.toggle(replay)
        player.advance(replay, 1_000)
        assertEquals(1_000, player.atMs)
    }

    @Test
    fun `a gesture that is cut short with the finger still down leaves it to nobody`() = runBlocking {
        player.toggle(replay)
        val gesture = launch(start = CoroutineStart.UNDISPATCHED) {
            player.heldIn {
                player.hold(300_000)
                awaitCancellation()
            }
        }
        player.advance(replay, 1_000)
        assertEquals("the finger has it", 300_000, player.atMs)
        // As when the chart is laid out another way under it: Android says neither that it was lifted nor that it was lost.
        gesture.cancelAndJoin()
        player.advance(replay, 1_000)
        assertEquals("it goes on playing", 301_000, player.atMs)
    }

    @Test
    fun `it glides while it plays and while a finger has it, and not at rest`() {
        val replay = replay(100)
        val player = TripPlayer()
        assertFalse(player.gliding)
        player.toggle(replay)
        assertTrue(player.gliding)
        player.pause()
        assertFalse(player.gliding)
        player.hold(20_000)
        assertTrue("paused, but the finger takes it along", player.gliding)
        player.release()
        assertFalse(player.gliding)
    }

    @Test
    fun `a screen reader takes it ten seconds at a time, as its words say, and no further than the trip goes`() {
        val steps = listOf(1, 1, 1, -1, -1, -1, -1).map {
            player.step(replay, it * TripPlayer.STEP_MS)
            player.atMs to player.saidMs
        }
        assertEquals(listOf(10, 20, 30, 20, 10, 0, 0).map { it * 1_000 to it * 1_000 }, steps)
        player.moveTo(595_000)
        player.step(replay, TripPlayer.STEP_MS)
        assertEquals(600_000, player.atMs)
        player.step(replay(60), -TripPlayer.STEP_MS)
        assertEquals("of a trip that was cut since", 50_000, player.atMs)
    }

    @Test
    fun `what is written changes four times in a second, and is right at a pause`() {
        player.toggle(replay)
        val said = (1..64).map {
            player.advance(replay, 16)
            player.saidMs
        }.distinct()
        assertEquals("16 frames of 16 ms each time", listOf(0, 256, 512, 768, 1_024), said)
        player.advance(replay, 100)
        player.pause()
        assertEquals(1_124 to 1_124, player.atMs to player.saidMs)
    }

    @Test
    fun `the trip being recorded grows, and the replay goes on into what is new`() {
        player.moveTo(600_000)
        val longer = replay(700)
        player.toggle(longer)
        player.advance(longer, 1_000)
        assertEquals(601_000, player.atMs)
    }

    @Test
    fun `the page keeps where it was and how fast, but not that it was playing`() {
        player.toggle(replay)
        player.times = 60
        player.advance(replay, 1_000)
        val kept = with(TripPlayer.Saver) { SaverScope { true }.save(player) }!!
        val again = TripPlayer.Saver.restore(kept)!!
        assertEquals(listOf(60_000, 60_000, 60, false), listOf(again.atMs, again.saidMs, again.times, again.playing))
    }

    @Test
    fun `it goes from frame to frame, and one that took long does not make the bike jump`() = runBlocking {
        val clock = BroadcastFrameClock()
        player.toggle(replay)
        val run = launch(clock, CoroutineStart.UNDISPATCHED) { player.run(smooth = true) { replay } }
        for (ms in listOf(1_000L, 1_016, 1_032, 9_000, 9_016)) {
            clock.sendFrame(ms * 1_000_000)
            yield()
        }
        assertEquals("16, 16, 100 and 16", 148, player.atMs)
        run.cancelAndJoin()
    }

    @Test
    fun `with the animations removed it goes by a jump each second, with no frame asked for`() = runBlocking {
        player.toggle(replay)
        // With no clock of frames here, asking for one would throw.
        val run = launch(start = CoroutineStart.UNDISPATCHED) { player.run(smooth = false) { replay } }
        withTimeout(10_000) { while (player.atMs == 0) kotlinx.coroutines.delay(5) }
        assertEquals(1_000, player.atMs)
        run.cancelAndJoin()
    }

    @Test
    fun `the chart has the stretches with no GPS ready, each where it is in the time of the trip`() {
        val tunnels = TripReading(1, -180, keepPoints = true).apply {
            for ((s, north) in listOf(0 to 0, 1 to 15, 101 to 1_515, 102 to 1_530, 152 to 3_030, 199 to 3_035, 200 to 3_050)) add(TripPoint(TripKind.MOVE, s * 1_000, 100_000_000 + north * 90, 200_000_000, 1_500))
        }
        assertEquals("a stop is none of them", listOf(0.005f to 0.505f, 0.51f to 0.76f), TripPath.of(tunnels).ride!!.lost)
        assertEquals(emptyList<Pair<Float, Float>>(), TripPath.of(reading(600)).ride!!.lost)
    }

    @Test
    fun `the bar and the chart say the same moment, from the first to the last`() {
        val ride = TripRide.of(reading(600), TripShape.of(reading(600).points)!!)!!
        assertEquals(listOf(0f, 0.5f, 1f, 1f, 0f), listOf(0, 300_000, 600_000, 700_000, -5).map(ride::shareOf))
        assertEquals(listOf(0, 150_000, 600_000), listOf(0f, 0.25f, 1f).map(ride::momentOf))
        for (ms in 0..600_000 step 777) assertEquals(ms, ride.momentOf(ride.shareOf(ms)))
        assertEquals("a chart up to the highest", 1_500, ride.top)
        assertEquals("by the clock of where it was", -180, ride.offsetAt(5))
        assertEquals(TripStretch.MOVING, ride.replay.at(5).stretch)
        val silent = reading(600, speedCms = null)
        assertNull("with no speed there is no chart, and still a replay", TripRide.of(silent, TripShape.of(silent.points)!!)!!.top)
        assertNotNull(TripPath.of(silent).ride)
        assertNull(TripPath.of(reading(0)).ride)
    }
}
