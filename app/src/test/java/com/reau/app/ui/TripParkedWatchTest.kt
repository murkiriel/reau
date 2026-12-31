package com.reau.app.ui

import com.reau.app.trips.TripFix
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The GPS and the compass of the card, with a phone of the test's own, when its compass is trusted, and the wait after the rider's tap. */
class TripParkedWatchTest {
    private class FakeParkedPhone(private val gives: Boolean = true) : ParkedPhone {
        var heard: ((TripFix) -> Unit)? = null
        var turned: ((CompassReading) -> Unit)? = null
        var now = 1_000L

        override fun listen(periodMs: Long, heard: (TripFix) -> Unit): (() -> Unit)? {
            if (!gives) return null
            this.heard = heard
            return { this.heard = null }
        }

        override fun compass(turned: (CompassReading) -> Unit): () -> Unit {
            this.turned = turned
            return { this.turned = null }
        }

        override fun declination(fix: TripFix) = 10f

        override fun nowMs() = now

        fun turn(heading: Float?, accuracy: Int = HIGH, errorDegrees: Double? = null) =
            turned!!(CompassReading(heading, accuracy, errorDegrees?.let { Math.toRadians(it).toFloat() } ?: -1f))
    }

    private val phone = FakeParkedPhone()
    private val watch = ParkedWatch(phone)
    private val fix = TripFix(900, 10.0, 20.0, 5f)

    @Test
    fun `from the start both are heard, and the heading is from true north`() {
        watch.start()
        phone.heard!!(fix)
        phone.turn(30f)
        assertEquals(fix, watch.fix)
        assertEquals(1_000L, watch.nowMs)
        assertEquals(40f, watch.heading()!!, 0.01f)
        phone.now = 3_000
        watch.tick()
        assertEquals(3_000L, watch.nowMs)
    }

    @Test
    fun `stopped, both are let go and nothing of them stays`() {
        watch.start()
        phone.heard!!(fix)
        phone.turn(30f, accuracy = LOW)
        watch.stop()
        assertNull(phone.heard)
        assertNull(phone.turned)
        assertNull(watch.fix)
        assertNull(watch.heading())
        assertFalse(watch.poor)
    }

    @Test
    fun `with no GPS there is no compass either`() {
        val none = FakeParkedPhone(gives = false)
        ParkedWatch(none).start()
        assertNull(none.turned)
    }

    @Test
    fun `a compass that points nowhere takes the arrow away, and does not leave the last way`() {
        watch.start()
        phone.turn(30f)
        phone.turn(null)
        assertNull(watch.heading())
        phone.turn(100f)
        assertEquals("and starts again from where it is", 100f, watch.heading()!!, 0.01f)
    }

    @Test
    fun `unreliable, low or with a wide error of its own saying, there is no heading`() {
        for ((accuracy, error) in listOf(0 to null, LOW to null, HIGH to 46.0)) {
            watch.start()
            phone.turn(30f, accuracy, error)
            assertTrue("$accuracy $error", watch.poor)
            assertNull(watch.heading())
        }
        watch.start()
        phone.turn(30f, MEDIUM, 44.9)
        assertFalse(watch.poor)
    }

    @Test
    fun `once off it comes back only after being clearly good for a while, so that it does not blink`() {
        val trust = CompassTrust()
        fun poor(accuracy: Int, errorDegrees: Double?, nowMs: Long) =
            trust.poor(CompassReading(0f, accuracy, errorDegrees?.let { Math.toRadians(it).toFloat() }), nowMs)
        assertTrue(poor(LOW, null, 0))
        assertTrue(poor(MEDIUM, null, 100))
        assertTrue(poor(MEDIUM, null, 2_099))
        assertTrue("low again starts the count over", poor(LOW, null, 2_100))
        assertTrue(poor(MEDIUM, 40.0, 2_200))
        assertTrue("not clearly good", poor(MEDIUM, 40.0, 10_000))
        assertTrue(poor(MEDIUM, 34.0, 10_100))
        assertFalse(poor(MEDIUM, 34.0, 12_100))
        assertFalse("good, it may waver under the limit", poor(MEDIUM, 40.0, 12_200))
    }

    @Test
    fun `a wait that runs its course writes, says how it went and is not told of as ended`() = runBlocking {
        val wait = ParkedWait()
        wait.start()
        assertTrue(wait.looking)
        assertEquals(ParkedUpdate.SAVED, wait.run({ fix }) { true })
        assertFalse(wait.looking)
        assertFalse(wait.screenGone())
        assertFalse(wait.take())
    }

    @Test
    fun `the screen gone during the wait ends it, and it is told of once`() {
        val wait = ParkedWait()
        wait.start()
        assertTrue(wait.screenGone())
        assertFalse(wait.looking)
        assertTrue(wait.take())
        assertFalse(wait.take())
    }

    @Test
    fun `with the writing begun the screen going ends nothing, and nothing is told of as ended`() = runBlocking {
        val wait = ParkedWait()
        val written = CompletableDeferred<Boolean>()
        wait.start()
        val how = async(start = CoroutineStart.UNDISPATCHED) { wait.run({ fix }) { written.await() } }
        assertTrue(wait.writing)
        assertFalse(wait.screenGone())
        written.complete(true)
        assertEquals(ParkedUpdate.SAVED, how.await())
        assertFalse(wait.take())
    }

    private companion object {
        const val LOW = 1
        const val MEDIUM = 2
        const val HIGH = 3
    }
}
