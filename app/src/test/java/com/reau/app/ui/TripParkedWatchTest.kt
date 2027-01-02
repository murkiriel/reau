package com.reau.app.ui

import androidx.compose.runtime.saveable.SaverScope
import com.reau.app.trips.TripFix
import com.reau.app.trips.TripStatus
import com.reau.app.trips.TripParked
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
    fun `stopped, both are let go, and what they said stays for a minute, for who comes back`() {
        watch.start()
        phone.heard!!(fix)
        phone.turn(30f, accuracy = LOW)
        watch.stop()
        assertNull(phone.heard)
        assertNull(phone.turned)
        assertEquals(fix.copy(atMs = phone.now), watch.fix)
        assertEquals("and so does the doubt of the compass", CompassSays.WRONG, watch.says)
        phone.now += ParkedKept.KEPT_MS
        watch.start()
        assertNull(watch.fix)
        assertNull(watch.heading())
        assertEquals("forgotten with the rest", CompassSays.GOOD, watch.says)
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
    fun `the place is looked for from the start until a good reading, and not again when that one is old`() {
        assertFalse(watch.seeking)
        watch.start()
        assertTrue(watch.seeking)
        phone.heard!!(TripFix(1_000, 10.0, 20.0, 300f))
        assertTrue("not a good one", watch.seeking)
        phone.heard!!(fix)
        assertFalse(watch.seeking)
        // Old already, and still within the half minute of the search.
        phone.now += 20_000
        watch.tick()
        assertFalse("a good one grown old does not begin it again: once for each start", watch.seeking)
        watch.start()
        assertFalse("within a minute of it, a new start goes on from there", watch.seeking)
        phone.now += ParkedKept.KEPT_MS
        watch.start()
        assertTrue("and later it is another search", watch.seeking)
        watch.stop()
        assertFalse(watch.seeking)
    }

    @Test
    fun `it is looked for no longer than half a minute, and a new start is another search`() {
        watch.start()
        phone.now += 29_999
        watch.tick()
        assertTrue(watch.seeking)
        phone.now += 1
        watch.tick()
        assertFalse(watch.seeking)
        phone.heard!!(TripFix(phone.now, 10.0, 20.0, 300f))
        assertFalse("a bad reading does not begin it again", watch.seeking)
        watch.stop()
        watch.start()
        assertTrue(watch.seeking)
    }

    @Test
    fun `back from another screen, the card goes on from where the phone was, with no search`() {
        val kept = ParkedKept()
        val first = ParkedWatch(phone, kept)
        first.start()
        phone.heard!!(fix)
        first.stop()
        phone.now += 30_000
        val back = ParkedWatch(phone, kept)
        back.start()
        assertFalse("nothing is looked for", back.seeking)
        assertEquals(fix.copy(atMs = phone.now), back.fix)
        phone.turn(30f)
        assertEquals("the arrow is from true north at once", 40f, back.heading()!!, 0.01f)
        phone.now += 15_000
        back.tick()
        assertEquals("still of now while the GPS says nothing", phone.now, back.fix!!.atMs)
        phone.heard!!(TripFix(phone.now, 10.0, 20.0, 300f))
        assertEquals("a bad reading does not take its place", 5f, back.fix!!.errorM!!, 0f)
        val new = TripFix(phone.now, 11.0, 20.0, 5f)
        phone.heard!!(new)
        assertEquals(new, back.fix)
        phone.now += 20_000
        back.tick()
        assertEquals("the reading of this start is not made of now", new, back.fix)
        assertFalse(back.seeking)
    }

    private val bike = TripParked.of(TripFix(0, 10.001, 20.0, 5f), 1_000, 0)

    /** The card as [watch] has it drawn: its face and where its arrow points. */
    private fun drawn(watch: ParkedWatch): Pair<ParkedFace, Float?> {
        val card = TripParkedLook.card(ParkedRead(bike), looking = false, linked = false, status = TripStatus(), sight = ParkedSight(watch.fix, watch.nowMs, watch.says, seeking = watch.seeking))
        return parkedFace(card) to parkedArrow(card.bearing, watch.heading())
    }

    /** Asked for by the owner on 01/01/2027: it blinked, a dull needle and then a dial with none, before the arrow was back. */
    @Test
    fun `back from another screen the arrow is there at each drawing, from the first one on`() {
        val kept = ParkedKept()
        val first = ParkedWatch(phone, kept)
        first.start()
        phone.heard!!(fix)
        phone.turn(30f)
        val before = drawn(first)
        assertEquals(ParkedFace.TURNING, before.first)
        assertEquals(320f, before.second!!, 0.5f)
        first.stop()
        assertEquals("as it goes away", before, drawn(first))
        phone.now += 30_000
        val back = ParkedWatch(phone, kept)
        back.recall()
        assertEquals("before it is started", before, drawn(back))
        back.start()
        assertEquals("before the compass is heard", before, drawn(back))
        phone.turn(90f)
        assertEquals("and then where the phone points now, not half the way to it", 260f, drawn(back).second!!, 0.5f)
        phone.now += ParkedKept.KEPT_MS
        back.recall()
        assertEquals("nothing is drawn of what is too old", ParkedFace.STILL, drawn(back).first)
    }

    @Test
    fun `a compass not trusted, or trusted with a warning, is still so at the return`() {
        val kept = ParkedKept()
        val first = ParkedWatch(phone, kept)
        first.start()
        phone.heard!!(fix)
        phone.turn(30f, LOW)
        first.stop()
        val unsure = ParkedWatch(phone, kept)
        unsure.recall()
        assertEquals(ParkedFace.UNSURE, drawn(unsure).first)
        unsure.start()
        phone.now += 15_000
        phone.turn(30f, LOW)
        assertEquals("the wait for the low one goes on from before", CompassSays.DOUBTED, unsure.says)
        unsure.stop()
        val doubted = ParkedWatch(phone, kept)
        doubted.start()
        phone.turn(30f, LOW)
        assertEquals("and is not begun again", CompassSays.DOUBTED, doubted.says)
    }

    @Test
    fun `one good reading before going away and one at the return do not make two seconds of them`() {
        val kept = ParkedKept()
        val first = ParkedWatch(phone, kept)
        first.start()
        phone.heard!!(fix)
        phone.turn(30f, LOW)
        phone.turn(30f)
        assertEquals(CompassSays.WRONG, first.says)
        first.stop()
        phone.now += 50_000 // over the 6 s of a fair one too
        val back = ParkedWatch(phone, kept)
        back.start()
        phone.turn(30f)
        assertEquals("the time away is not time well", CompassSays.WRONG, back.says)
        phone.now += 2_000
        phone.turn(30f)
        assertEquals(CompassSays.GOOD, back.says)
    }

    @Test
    fun `with the GPS or the compass refused at the return, nothing of before is drawn`() {
        val kept = ParkedKept()
        val first = ParkedWatch(phone, kept)
        first.start()
        phone.heard!!(fix)
        phone.turn(30f)
        first.stop()
        val silent = ParkedWatch(FakeParkedPhone(gives = false), kept)
        silent.start()
        assertNull(silent.fix)
        assertNull(silent.says)
        val without = ParkedWatch(object : ParkedPhone by phone {
            override fun compass(turned: (CompassReading) -> Unit): (() -> Unit)? = null
        }, kept)
        without.start()
        assertNull(without.says)
        assertNull(without.heading())
    }

    @Test
    fun `the point read is there for the same card alone, until the ride may begin`() {
        val kept = ParkedKept()
        val read = ParkedRead(bike)
        assertNull(kept.pointOf("one"))
        kept.keepPoint("one", read)
        assertEquals(read, kept.pointOf("one"))
        assertNull("another motorcycle, or after a change", kept.pointOf("two"))
        kept.way = ParkedWay(30f, CompassSays.GOOD, CompassTrust())
        kept.forget()
        assertNull(kept.pointOf("one"))
        assertNull(kept.way)
        val card = java.io.File("src/main/java/com/reau/app/ui/TripHomeCard.kt").readText()
        assertTrue("val which = Triple(pod, moto, status.changes)\n" in card)
        assertTrue("produceState(if (linked) null else ParkedKept.shared.pointOf(which), status.changes, linked, asking)" in card)
        assertTrue(".also { if (!linked) ParkedKept.shared.keepPoint(which, it) }" in card)
        assertTrue("    remember(watched) { watched.also { if (it) watch.recall() } }\n    if (watched) {\n" in card)
    }

    @Test
    fun `what was kept is good for a minute, and then it is looked for as the first time`() {
        val kept = ParkedKept()
        kept.keep(fix)
        assertEquals(60_900L, kept.lent(60_900)!!.atMs)
        assertNull(kept.lent(60_901))
        assertNull("of a clock that began again", kept.lent(899))
        assertEquals("ParkedKept", kept.toString())
        phone.now = 50_900
        val back = ParkedWatch(phone, kept)
        back.start()
        assertFalse(back.seeking)
        phone.now = 62_900
        back.tick()
        assertNull("too old by now", back.fix)
        assertTrue("and the search begins", back.seeking)
        phone.now = 70_000
        val late = ParkedWatch(phone, kept)
        late.start()
        assertNull(late.fix)
        assertTrue(late.seeking)
    }

    @Test
    fun `a reading that is not good is not kept for the return`() {
        val kept = ParkedKept()
        val first = ParkedWatch(phone, kept)
        first.start()
        phone.heard!!(TripFix(1_000, 10.0, 20.0, 300f))
        first.stop()
        assertNull(kept.lent(phone.now))
    }

    @Test
    fun `the card of the main screen keeps it for the whole app`() {
        val card = java.io.File("src/main/java/com/reau/app/ui/TripHomeCard.kt").readText()
        assertTrue("ParkedKept.shared)" in card)
        assertTrue("LaunchedEffect(linked, state.useLocation) { if (linked || !state.useLocation) ParkedKept.shared.forget() }\n" in card)
    }

    @Test
    fun `what was kept is forgotten when the ride may begin`() {
        val kept = ParkedKept()
        kept.keep(fix)
        kept.forget()
        assertNull(kept.lent(fix.atMs))
    }

    @Test
    fun `the search after a reading grown old has its whole half a minute`() {
        val kept = ParkedKept()
        kept.keep(fix)
        phone.now = 10_900
        val back = ParkedWatch(phone, kept)
        back.start()
        phone.now = 61_000
        back.tick()
        assertTrue("fifty seconds after the start", back.seeking)
        phone.now += 29_999
        back.tick()
        assertTrue(back.seeking)
        phone.now += 1
        back.tick()
        assertFalse("and no longer", back.seeking)
    }

    @Test
    fun `with no GPS there is no compass either`() {
        val none = FakeParkedPhone(gives = false)
        val silent = ParkedWatch(none)
        silent.start()
        assertNull(none.turned)
        assertFalse("nor a search", silent.seeking)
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
            assertEquals("$accuracy $error", CompassSays.WRONG, watch.says)
            assertNull(watch.heading())
        }
    }

    @Test
    fun `the error it says decides alone, whatever Android's accuracy`() {
        watch.start()
        phone.turn(30f, LOW, 44.9)
        assertEquals(CompassSays.GOOD, watch.says)
        assertEquals(30f, watch.heading()!!, 0.01f)
    }

    @Test
    fun `readings on the edge of the error do not change the drawing, the good one holding while it is of now`() {
        watch.start()
        val bike = TripParked.of(TripFix(0, 10.001, 20.0, 5f), 1_000, 0)
        val faces = (0 until 8).map {
            phone.now = 2_000L * it + 1_000
            phone.heard!!(TripFix(phone.now, 10.0, 20.0, if (it % 2 == 0) 20f else 30f))
            val sight = ParkedSight(watch.fix, watch.nowMs, watch.says)
            parkedFace(TripParkedLook.card(ParkedRead(bike), looking = false, linked = false, status = TripStatus(), sight = sight))
        }
        assertEquals(List(8) { ParkedFace.TURNING }, faces)
    }

    @Test
    fun `a good reading that is old gives way to one that is not good`() {
        watch.start()
        val good = TripFix(1_000, 10.0, 20.0, 5f)
        val bad = TripFix(11_001, 10.0, 20.0, 30f)
        phone.heard!!(good)
        phone.now = 11_000
        phone.heard!!(TripFix(11_000, 10.0, 20.0, 30f))
        assertEquals(good, watch.fix)
        phone.now = 11_001
        phone.heard!!(bad)
        assertEquals(bad, watch.fix)
    }

    @Test
    fun `unreliable, or less, is never only doubted, and a low one after it is waited for from then`() {
        for (accuracy in listOf(0, -1)) {
            val trust = CompassTrust()
            for (ms in listOf(0L, 15_000, 60_000)) assertEquals("$accuracy $ms", CompassSays.WRONG, trust.judge(CompassReading(0f, accuracy, -1f), ms))
            assertEquals(CompassSays.WRONG, trust.judge(CompassReading(0f, LOW, -1f), 61_000))
            assertEquals(CompassSays.WRONG, trust.judge(CompassReading(0f, LOW, -1f), 75_999))
            assertEquals(CompassSays.DOUBTED, trust.judge(CompassReading(0f, LOW, -1f), 76_000))
        }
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
        assertEquals(CompassSays.DOUBTED, watch.says)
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
