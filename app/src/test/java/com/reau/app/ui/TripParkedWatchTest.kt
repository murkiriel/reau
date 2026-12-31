package com.reau.app.ui

import androidx.compose.runtime.saveable.SaverScope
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
    fun `the compass is said to be there only while the phone gives one`() {
        assertNull(watch.says)
        watch.start()
        assertEquals(CompassSays.GOOD, watch.says)
        phone.turn(30f, accuracy = LOW)
        assertEquals(CompassSays.WRONG, watch.says)
        watch.stop()
        assertNull(watch.says)
        val without = ParkedWatch(object : ParkedPhone by phone {
            override fun compass(turned: (CompassReading) -> Unit): (() -> Unit)? = null
        })
        without.start()
        assertNull(without.says)
        assertNull(without.heading())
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
    fun `an error of its own over the limit, or unreliable and low with none, takes the heading`() {
        for ((accuracy, error) in listOf(0 to null, LOW to null, HIGH to 46.0)) {
            watch.start()
            phone.turn(30f, accuracy, error)
            assertTrue("$accuracy $error", watch.poor)
            assertNull(watch.heading())
        }
    }

    @Test
    fun `the error it says decides alone, whatever Android's accuracy`() {
        watch.start()
        phone.turn(30f, LOW, 44.9)
        assertFalse(watch.poor)
        assertEquals(30f, watch.heading()!!, 0.01f)
    }

    private val trust = CompassTrust()

    private fun judge(accuracy: Int, errorDegrees: Double?, nowMs: Long) =
        trust.judge(CompassReading(0f, accuracy, errorDegrees?.let { Math.toRadians(it).toFloat() }), nowMs)

    @Test
    fun `always low with no error said, the arrow is back after a while, with the warning`() {
        assertEquals(CompassSays.WRONG, judge(LOW, null, 0))
        assertEquals(CompassSays.WRONG, judge(LOW, null, 14_999))
        assertEquals(CompassSays.DOUBTED, judge(LOW, null, 15_000))
        assertEquals("and stays", CompassSays.DOUBTED, judge(LOW, null, 60_000))
    }

    @Test
    fun `a short good spell does not start the wait over, and a wrong error never ends it`() {
        judge(LOW, null, 0)
        judge(MEDIUM, null, 14_000)
        assertEquals(CompassSays.DOUBTED, judge(LOW, null, 15_000))
        assertEquals(CompassSays.WRONG, judge(HIGH, 46.0, 16_000))
        assertEquals(CompassSays.WRONG, judge(HIGH, 90.0, 60_000))
        assertEquals("the wait is for the unsure alone", CompassSays.WRONG, judge(LOW, null, 61_000))
    }

    @Test
    fun `the arrow of the doubted compass is drawn`() {
        watch.start()
        phone.turn(30f, LOW)
        phone.now += 15_000
        phone.turn(30f, LOW)
        assertTrue(watch.poor)
        assertEquals(30f, watch.heading()!!, 0.01f)
    }

    @Test
    fun `clearly good for two seconds it is trusted again, and not before, so that it does not blink`() {
        judge(HIGH, 50.0, 0)
        assertEquals(CompassSays.WRONG, judge(HIGH, 34.0, 100))
        assertEquals(CompassSays.WRONG, judge(HIGH, 34.0, 2_099))
        assertEquals(CompassSays.GOOD, judge(HIGH, 34.0, 2_100))
        assertEquals("good, it may waver under the limit", CompassSays.GOOD, judge(HIGH, 44.9, 2_200))
    }

    @Test
    fun `between the two limits after one stumble, it is trusted again after longer`() {
        judge(HIGH, 50.0, 0)
        assertEquals(CompassSays.WRONG, judge(HIGH, 40.0, 100))
        assertEquals(CompassSays.WRONG, judge(HIGH, 40.0, 6_099))
        assertEquals(CompassSays.GOOD, judge(HIGH, 40.0, 6_100))
    }

    @Test
    fun `with no error said, two seconds of good accuracy bring it back`() {
        judge(LOW, null, 0)
        judge(MEDIUM, null, 100)
        judge(LOW, null, 1_000)
        assertEquals("low again starts the count over", CompassSays.WRONG, judge(MEDIUM, null, 2_500))
        assertEquals(CompassSays.GOOD, judge(MEDIUM, null, 4_500))
        assertEquals("and a new low is waited for anew", CompassSays.WRONG, judge(LOW, null, 20_000))
    }

    /** What the page's saved state keeps of a wait, and the wait made of it. */
    private fun savedAndRestored(wait: ParkedWait): ParkedWait =
        ParkedWaitSaver.restore(with(ParkedWaitSaver) { SaverScope { true }.save(wait) }!!)!!

    @Test
    fun `a change of page during the wait is told of at the return, though the state is saved before the wait is ended`() {
        val wait = ParkedWait()
        wait.start()
        val back = savedAndRestored(wait)
        assertFalse(back.looking)
        assertTrue(back.take())
    }

    @Test
    fun `with nothing under way, or the writing begun, the saved state tells of nothing`() = runBlocking {
        assertFalse(savedAndRestored(ParkedWait()).take())
        val wait = ParkedWait()
        val written = CompletableDeferred<Boolean>()
        wait.start()
        val how = async(start = CoroutineStart.UNDISPATCHED) { wait.run({ fix }) { written.await() } }
        assertFalse(savedAndRestored(wait).take())
        written.complete(true)
        how.await()
        assertFalse(savedAndRestored(wait).take())
    }

    @Test
    fun `an ended wait not yet told of is kept`() {
        val wait = ParkedWait()
        wait.start()
        wait.screenGone()
        assertTrue(savedAndRestored(wait).take())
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
