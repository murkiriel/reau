package com.reau.app.service

import android.app.Activity
import android.content.Intent
import com.reau.app.aa.AaReceiver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * REau asked back to the front after the wake of Android Auto in the pod's mode ([PodComeBack]): the look before the wake, the ask after it, the ride log's answer 1.5 s later and its
 * cancelling when the run ends; and the watch of the activities ([FrontWatch], [FrontCallbacks]). Fakes for the activity, the clock and the log.
 */
class PodComeBackTest {
    private val events = mutableListOf<String>()
    private var front = true
    private var scheduled: Pair<Long, () -> Unit>? = null
    private var dropped = 0

    private fun back(throwing: Boolean = false) = PodComeBack(
        ask = { events += "ask"; if (throwing) throw SecurityException("no") },
        inFront = { front },
        later = { ms, step -> scheduled = ms to step; { dropped++ } },
        say = { events += "say: $it" },
    )

    @Test
    fun `before the wake the ride log says whether REau has the companion association, and says nothing when it is not given`() {
        var has: Boolean? = true
        fun withAssociation() = PodComeBack(
            ask = { events += "ask" }, inFront = { front }, later = { _, _ -> {} }, say = { events += "say: $it" }, association = { has },
        )
        withAssociation().before()
        assertEquals(listOf("say: ${PodComeBack.COMPANION_YES}"), events)
        events.clear()
        has = false
        withAssociation().before()
        assertEquals(listOf("say: ${PodComeBack.COMPANION_NO}"), events)
        events.clear()
        has = null
        withAssociation().before()
        assertEquals(listOf("say: ${PodComeBack.COMPANION_UNKNOWN}"), events)
        events.clear()
        back().before()
        assertTrue("with no reader nothing is said", events.isEmpty())
    }

    @Test
    fun `the association's line comes before the ask and carries no device`() {
        val comeBack = PodComeBack(ask = { events += "ask" }, inFront = { front }, later = { _, _ -> {} }, say = { events += "say: $it" }, association = { false })
        comeBack.wake()
        assertEquals(listOf("say: ${PodComeBack.COMPANION_NO}", "say: ${PodComeBack.ASKED}", "ask"), events)
    }

    private fun PodComeBack.wake() {
        before()
        after()
    }

    // ── the ask back ────────────────────────────────────────────────────────────────────────────────────────

    @Test
    fun `with REau in front before the wake the ask is made and written, and where REau is comes 1,5 s later`() {
        back().wake()
        assertEquals(listOf("say: ${PodComeBack.ASKED}", "ask"), events)
        assertEquals(1_500L, scheduled?.first)
        assertEquals("nothing is said about where it is before the time", 2, events.size)
    }

    @Test
    fun `REau in front after the time is said so, and behind too`() {
        back().wake()
        front = true
        scheduled!!.second()
        assertEquals("say: ${PodComeBack.IN_FRONT}", events.last())
        front = false
        scheduled!!.second()
        assertEquals("say: ${PodComeBack.BEHIND}", events.last())
    }

    @Test
    fun `where REau is is read when the time is up, not when it was asked`() {
        back().wake()
        front = false
        scheduled!!.second()
        assertEquals("say: ${PodComeBack.BEHIND}", events.last())
    }

    @Test
    fun `an ask that Android refuses is said with the kind of failure, and nothing is scheduled`() {
        back(throwing = true).wake()
        assertEquals("say: ${PodComeBack.REFUSED} (SecurityException)", events.last())
        assertNull(scheduled)
    }

    // ── only if REau was in front before the wake ───────────────────────────────────────────────────────────

    @Test
    fun `with REau not in front before the wake nothing is asked, nothing is scheduled and the line says why`() {
        front = false
        back().wake()
        assertEquals(listOf("say: ${PodComeBack.NOT_IN_FRONT}"), events)
        assertNull(scheduled)
    }

    @Test
    fun `where REau was is read before the wake, not after it`() {
        // In front before; the settings took the front by the time of the ask, as they do: the ask is made all the same.
        val comeBack = back()
        comeBack.before()
        front = false
        comeBack.after()
        assertTrue("ask" in events)
        // Not in front before, in front by the time of the ask (the rider came back by hand): nothing is asked.
        events.clear()
        front = false
        val other = back()
        other.before()
        front = true
        other.after()
        assertFalse("ask" in events)
        assertEquals(listOf("say: ${PodComeBack.NOT_IN_FRONT}"), events)
    }

    @Test
    fun `each wake looks again, so a later wake does not ask on an earlier look`() {
        val comeBack = back()
        comeBack.wake()
        events.clear()
        front = false
        comeBack.wake()
        assertEquals(listOf("say: ${PodComeBack.NOT_IN_FRONT}"), events)
    }

    // ── the line that waits is dropped when the run ends ────────────────────────────────────────────────────

    @Test
    fun `cancel drops the line that was to say where REau is`() {
        val comeBack = back()
        comeBack.wake()
        assertEquals(0, dropped)
        comeBack.cancel()
        assertEquals(1, dropped)
        comeBack.cancel()
        assertEquals("dropped once, and a second cancel has nothing to drop", 1, dropped)
    }

    @Test
    fun `cancel with nothing waiting is harmless`() {
        back().cancel()
        assertEquals(0, dropped)
        assertTrue(events.isEmpty())
    }

    @Test
    fun `a new wake drops the line of the one before`() {
        val comeBack = back()
        comeBack.wake()
        comeBack.wake()
        assertEquals(1, dropped)
    }

    @Test
    fun `the run ending while the wake waits - the after that follows asks nothing and schedules nothing`() {
        val comeBack = back()
        comeBack.before()
        // The link ends (endPodLink) in the receiver's 0,7 s wait: cancel, then the wake's own after().
        comeBack.cancel()
        comeBack.after()
        assertTrue("nothing is asked and nothing is written", events.isEmpty())
        assertNull("no line of 1,5 s is scheduled", scheduled)
    }

    @Test
    fun `the next wake after a run that ended asks again`() {
        val comeBack = back()
        comeBack.before()
        comeBack.cancel()
        comeBack.after()
        comeBack.wake()
        assertEquals(listOf("say: ${PodComeBack.ASKED}", "ask"), events)
        assertEquals(1_500L, scheduled?.first)
    }

    // ── the options and the lines ───────────────────────────────────────────────────────────────────────────

    @Test
    fun `the pod's options are the base ones with the wake by screen and this look and ask around the wake`() {
        val base = AaReceiver.Options(port = 4242, wakeByScreen = false)
        val comeBack = back()
        val options = PodComeBack.optionsOf(base, comeBack)
        assertSame(comeBack, options.wakeAround)
        assertEquals(PodComeBack.WAKE_BY_SCREEN, options.wakeByScreen)
        assertEquals("the rest of the options is the base's", 4242, options.port)
        assertNull("the dash's options have none", AaReceiver.Options().wakeAround)
    }

    @Test
    fun `the pod wakes by screen and asks back, and the switch for the other way exists`() {
        assertTrue(PodComeBack.WAKE_BY_SCREEN)
    }

    @Test
    fun `the log lines say what was done and carry nothing private`() {
        for (line in listOf(PodComeBack.ASKED, PodComeBack.IN_FRONT, PodComeBack.BEHIND, PodComeBack.REFUSED)) {
            assertTrue(line, line.startsWith("pod: REau asked back in front after the wake"))
        }
        for (line in listOf(PodComeBack.ASKED, PodComeBack.IN_FRONT, PodComeBack.BEHIND, PodComeBack.REFUSED, PodComeBack.NOT_IN_FRONT)) {
            assertFalse(line, Regex("""[0-9a-fA-F]{2}(:[0-9a-fA-F]{2}){5}""").containsMatchIn(line))
        }
        assertTrue(PodComeBack.IN_FRONT.endsWith("it is in front"))
        assertTrue(PodComeBack.BEHIND.endsWith("Android kept it behind"))
        assertEquals("pod: REau was not in front before the wake, not asking it back", PodComeBack.NOT_IN_FRONT)
    }

    @Test
    fun `the activity is brought forward in its task, not started over`() {
        assertTrue(PodComeBack.FLAGS and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
        assertTrue(PodComeBack.FLAGS and Intent.FLAG_ACTIVITY_REORDER_TO_FRONT != 0)
        assertEquals(0, PodComeBack.FLAGS and Intent.FLAG_ACTIVITY_CLEAR_TOP)
        assertEquals(0, PodComeBack.FLAGS and Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
    }

    // ── the watch of the activities ─────────────────────────────────────────────────────────────────────────

    private val reau = Any()
    private val other = Any()
    private val watch = FrontWatch { it === reau || it is Another }

    private class Another

    @Test
    fun `REau is in front between its resume and its pause`() {
        assertFalse("not known to be in front before the first resume", watch.resumed)
        watch.resumed(reau)
        assertTrue(watch.resumed)
        watch.paused(reau)
        assertFalse(watch.resumed)
    }

    @Test
    fun `an activity destroyed while resumed is not in front any more`() {
        watch.resumed(reau)
        watch.destroyed(reau)
        assertFalse(watch.resumed)
    }

    @Test
    fun `another app's or another activity's resume and pause are not REau's`() {
        watch.resumed(other)
        assertFalse(watch.resumed)
        watch.resumed(reau)
        watch.paused(other)
        watch.destroyed(other)
        assertTrue("another activity leaving is not REau leaving", watch.resumed)
    }

    @Test
    fun `a second instance resuming before the first pauses keeps REau in front, and the last one to leave takes it away`() {
        val second = Another()
        watch.resumed(reau)
        watch.resumed(second)
        watch.paused(reau)
        assertTrue("the first leaving does not take away the second's front", watch.resumed)
        watch.paused(second)
        assertFalse(watch.resumed)
    }

    @Test
    fun `REau came back when it is in front by a resume later than the count, not when it was there all along`() {
        watch.resumed(reau)
        val then = watch.resumes
        assertFalse("there all along, as with Android's window beside it in split screen", watch.cameBack(then))
        watch.paused(reau)
        assertFalse(watch.cameBack(then))
        watch.resumed(other)
        assertFalse("another app is in front", watch.cameBack(then))
        watch.resumed(reau)
        assertTrue(watch.cameBack(then))
        assertFalse(watch.cameBack(watch.resumes))
        watch.paused(reau)
        assertFalse("and left again", watch.cameBack(then))
        assertFalse("with no activity yet", FrontNow.cameBack(FrontNow.resumes - 1))
    }

    @Test
    fun `how long REau has been in front is counted from its first resume in a row`() {
        var now = 1_000L
        val timed = FrontWatch({ now }) { it === reau || it is Another }
        assertEquals(0L, timed.frontMs)
        timed.resumed(reau)
        now += 700
        assertEquals(700L, timed.frontMs)
        timed.resumed(Another())
        now += 300
        assertEquals("a second instance over the first", 1_000L, timed.frontMs)
        val last = Another().also(timed::resumed)
        timed.paused(last)
        assertEquals(0L, timed.frontMs)
        now += 5_000
        timed.resumed(reau)
        assertEquals(0L, timed.frontMs)
    }

    @Test
    fun `the application's callbacks hand each activity's resume, pause and destruction to the watch`() {
        val mine = Activity()
        val callbacks = FrontCallbacks(FrontWatch { it === mine }.also { copy -> this.callbackWatch = copy })
        val seen = callbackWatch!!
        callbacks.onActivityResumed(mine)
        assertTrue(seen.resumed)
        callbacks.onActivityPaused(mine)
        assertFalse(seen.resumed)
        callbacks.onActivityResumed(mine)
        callbacks.onActivityDestroyed(mine)
        assertFalse(seen.resumed)
        callbacks.onActivityResumed(Activity())
        assertFalse("another activity", seen.resumed)
        assertNotNull(callbacks)
    }

    private var callbackWatch: FrontWatch? = null

    @Test
    fun `REau's main activity is the one that counts, and not another activity`() {
        assertTrue(FrontNow.isReau(com.reau.app.MainActivity::class.java))
        assertFalse(FrontNow.isReau(Activity::class.java))
        assertFalse(FrontNow.isReau(Any::class.java))
    }
}
