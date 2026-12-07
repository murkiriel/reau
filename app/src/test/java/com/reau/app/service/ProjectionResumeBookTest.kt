package com.reau.app.service

import android.content.SharedPreferences
import com.reau.app.data.KeystoreBackedPrefsTest.FakePrefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What [ProjectionResumeBook] keeps on the phone: one mark, written when the rider switches on, renewed once a minute, erased when the projection is over. */
class ProjectionResumeBookTest {
    /** The fake preferences, counting how each edit was ended: `commit` (on the disk when the call returns) or `apply` (a moment later). */
    private class CountingPrefs(private val inner: FakePrefs = FakePrefs()) : SharedPreferences by inner {
        var commits = 0
        var applies = 0
        val map get() = inner.map

        override fun edit(): SharedPreferences.Editor {
            val real = inner.edit()
            return object : SharedPreferences.Editor by real {
                override fun commit(): Boolean = real.commit().also { commits++ }

                override fun apply() {
                    applies++
                    real.apply()
                }
            }
        }
    }

    private val prefs = CountingPrefs()
    private val book = ProjectionResumeBook(prefs)
    private val t0 = 1_000_000_000_000L
    private val minute = 60_000L

    @Test
    fun `nothing is kept before the first Ligar`() {
        assertNull(book.read())
        assertTrue(prefs.map.isEmpty())
    }

    @Test
    fun `Ligar keeps the instant and the mode, and nothing else`() {
        book.begin(t0, card = true)
        val mark = book.read()!!
        assertEquals(t0, mark.lastSeenMs)
        assertTrue(mark.card)
        assertEquals(emptyList<Long>(), mark.resumedAtMs)
        assertEquals(0L, mark.removedAtMs)
        assertEquals("instants and a mode: no name, no place, no network", setOf("seen_at", "card", "dash_up_at"), prefs.map.keys)
    }

    @Test
    fun `a new Ligar starts over, with no resume counted and no removal remembered`() {
        book.begin(t0, card = false)
        book.recordResume(t0 + minute, listOf(t0 + minute))
        book.taskRemoved(t0 + 2 * minute)
        book.begin(t0 + 3 * minute, card = false)
        val mark = book.read()!!
        assertEquals(t0 + 3 * minute, mark.lastSeenMs)
        assertEquals(emptyList<Long>(), mark.resumedAtMs)
        assertEquals(0L, mark.removedAtMs)
    }

    @Test
    fun `the beat renews the instant at most once a minute`() {
        book.begin(t0, card = false)
        assertFalse("the Ligar was the last write", book.beat(t0 + 5_000L, dashUp = true))
        assertFalse(book.beat(t0 + minute - 1, dashUp = true))
        assertEquals(t0, book.read()!!.lastSeenMs)
        assertTrue(book.beat(t0 + minute, dashUp = true))
        assertEquals(t0 + minute, book.read()!!.lastSeenMs)
        assertFalse(book.beat(t0 + minute + 5_000L, dashUp = true))
        assertTrue(book.beat(t0 + 2 * minute + 5_000L, dashUp = true))
        assertEquals(t0 + 2 * minute + 5_000L, book.read()!!.lastSeenMs)
    }

    @Test
    fun `a beat after the mark was erased does not bring it back`() {
        book.begin(t0, card = false)
        book.erase()
        assertFalse(book.beat(t0 + 10 * minute, dashUp = true))
        assertNull(book.read())
        assertTrue(prefs.map.isEmpty())
    }

    @Test
    fun `the first beat of a new process writes at once, whatever the old instant`() {
        book.begin(t0, card = false)
        val fresh = ProjectionResumeBook(prefs)
        assertTrue(fresh.beat(t0 + 1_000L, dashUp = true))
        assertEquals(t0 + 1_000L, fresh.read()!!.lastSeenMs)
    }

    @Test
    fun `a resume keeps its window and renews the instant, and the mode stays`() {
        book.begin(t0, card = true)
        book.recordResume(t0 + 10 * minute, listOf(t0 + 4 * minute, t0 + 10 * minute))
        val mark = book.read()!!
        assertEquals(t0 + 10 * minute, mark.lastSeenMs)
        assertEquals(listOf(t0 + 4 * minute, t0 + 10 * minute), mark.resumedAtMs)
        assertTrue(mark.card)
    }

    // -- only the quick deaths spend the limit (28/11/2026) ------------------------------------------------------------------------------

    /** The looks of the service, one every 5 s, from [from] for [forMs], with the dash connected or not. */
    private fun looks(from: Long, forMs: Long, dashUp: Boolean = true) {
        var at = from
        while (at <= from + forMs) {
            book.beat(at, dashUp)
            at += 5_000L
        }
    }

    @Test
    fun `a resume that stood five minutes with the dash connected leaves the count, at that moment and on the disk`() {
        book.begin(t0, card = false)
        val resumed = t0 + 10 * minute
        book.recordResume(resumed, listOf(resumed))
        looks(resumed, 5 * minute - 5_000L)
        assertFalse("4 min 55 s: still counted", book.takeStood())
        assertEquals(listOf(resumed), book.read()!!.resumedAtMs)
        val commits = prefs.commits
        book.beat(resumed + 5 * minute, dashUp = true)
        assertEquals("5 min connected: out of the count", emptyList<Long>(), book.read()!!.resumedAtMs)
        assertEquals("committed: the system may end the process a second later", commits + 1, prefs.commits)
        assertTrue("said once", book.takeStood())
        assertFalse(book.takeStood())
        looks(resumed + 5 * minute, 5 * minute)
        assertFalse("and never again for the same resume", book.takeStood())
        assertEquals(5 * minute, ProjectionResume.LONG_STAND_MS)
    }

    @Test
    fun `the realme's pattern, a death every five minutes or so, is resumed for the whole ride, and three quick deaths still stop at the third`() {
        // A process that the system ends after 5 min 30 s of each return, for an hour: every resume stood long, so the count never fills.
        book.begin(t0, card = false)
        var now = t0 + 6 * minute
        repeat(10) { round ->
            val verdict = ProjectionResume.decide(book.read(), enabled = true, nowMs = now)
            assertTrue("death ${round + 1}: ${(verdict as? ProjectionResume.Verdict.Drop)?.why}", verdict is ProjectionResume.Verdict.Resume)
            verdict as ProjectionResume.Verdict.Resume
            assertEquals("each one is the first of the window again", 1, verdict.attempt)
            // A new process each time: the book of this process knows nothing of the one before.
            val fresh = ProjectionResumeBook(prefs)
            fresh.recordResume(now, verdict.resumedAtMs)
            var at = now
            while (at <= now + 5 * minute + 30_000L) {
                fresh.beat(at, dashUp = true)
                at += 5_000L
            }
            now += 5 * minute + 40_000L
        }
        // Now the phone turns hostile: killed 20 s after each return.
        val attempts = mutableListOf<Int>()
        var dropped: String? = null
        repeat(4) {
            when (val verdict = ProjectionResume.decide(book.read(), enabled = true, nowMs = now)) {
                is ProjectionResume.Verdict.Resume -> {
                    attempts += verdict.attempt
                    val fresh = ProjectionResumeBook(prefs)
                    fresh.recordResume(now, verdict.resumedAtMs)
                    fresh.beat(now + 5_000L, dashUp = true)
                    fresh.beat(now + 10_000L, dashUp = true)
                }
                is ProjectionResume.Verdict.Drop -> dropped = verdict.why
            }
            now += 20_000L
        }
        assertEquals("the quick ones are counted 1, 2, 3", listOf(1, 2, 3), attempts)
        assertEquals("already 3 resumes in the last 30 min", dropped)
    }

    @Test
    fun `the time without the dash does not count, and neither does a gap in which the process was held`() {
        book.begin(t0, card = false)
        val resumed = t0 + minute
        book.recordResume(resumed, listOf(resumed))
        looks(resumed, 4 * minute)
        looks(resumed + 4 * minute + 5_000L, 10 * minute, dashUp = false)
        assertEquals("14 min up, 4 of them with the dash: still counted", listOf(resumed), book.read()!!.resumedAtMs)
        val back = resumed + 15 * minute
        looks(back, minute - 5_000L)
        assertEquals("the look that finds the dash back starts a new stretch: 4 min + 55 s", listOf(resumed), book.read()!!.resumedAtMs)
        book.beat(back + minute, dashUp = true)
        assertEquals("the minute that was missing", emptyList<Long>(), book.read()!!.resumedAtMs)

        val held = ProjectionResumeBook(prefs)
        held.recordResume(t0 + 60 * minute, listOf(t0 + 60 * minute))
        held.beat(t0 + 60 * minute, dashUp = true)
        held.beat(t0 + 60 * minute + ProjectionResume.STAND_STEP_MAX_MS, dashUp = true)
        held.beat(t0 + 70 * minute, dashUp = true)
        assertEquals("ten minutes between two looks is a process that was held, not ten minutes connected", listOf(t0 + 60 * minute), held.read()!!.resumedAtMs)
        assertEquals(30_000L, ProjectionResume.STAND_STEP_MAX_MS)
    }

    @Test
    fun `a look that finds the dash gone breaks the stretch, so the seconds around it are not counted`() {
        book.begin(t0, card = false)
        val resumed = t0 + minute
        book.recordResume(resumed, listOf(resumed))
        looks(resumed, 4 * minute + 50_000L)
        book.beat(resumed + 4 * minute + 55_000L, dashUp = false)
        book.beat(resumed + 5 * minute, dashUp = true)
        assertEquals("4 min 50 s connected, 10 s around a drop: not yet", listOf(resumed), book.read()!!.resumedAtMs)
        book.beat(resumed + 5 * minute + 5_000L, dashUp = true)
        assertEquals(listOf(resumed), book.read()!!.resumedAtMs)
        book.beat(resumed + 5 * minute + 10_000L, dashUp = true)
        assertEquals("4 min 50 s and the 10 s after the dash came back", emptyList<Long>(), book.read()!!.resumedAtMs)
    }

    @Test
    fun `only this process's own resume leaves the count, the older quick ones stay, and a Ligar has nothing to forgive`() {
        book.begin(t0, card = false)
        looks(t0, 10 * minute)
        assertFalse("the rider's own Ligar is no resume", book.takeStood())
        val first = t0 + 11 * minute
        val second = t0 + 12 * minute
        book.recordResume(second, listOf(first, second))
        looks(second, 5 * minute)
        assertEquals("the one that died within a minute still counts", listOf(first), book.read()!!.resumedAtMs)
        assertTrue(book.takeStood())
        assertEquals("the next quick death is the second of the window", 2, (ProjectionResume.decide(book.read(), true, second + 6 * minute) as ProjectionResume.Verdict.Resume).attempt)
    }

    @Test
    fun `the line says it, and the rule and the Xiaomi's force stop are in the comment`() {
        assertEquals(
            "resume: this one stood 5 min with the dash connected, so it no longer counts toward the limit of 3 (only the quick deaths do)", ProjectionResume.stoodLine(),
        )
        assertTrue(ProjectionResume.stoodLong(5 * minute))
        assertFalse(ProjectionResume.stoodLong(5 * minute - 1))
        val doc = java.io.File("src/main/java/com/reau/app/service/ProjectionResume.kt").readText().substringBefore("object ProjectionResume")
        assertTrue(doc, "Only the QUICK deaths spend that limit" in doc && "force stop" in doc && "nothing the code can do" in doc)
        val service = java.io.File("src/main/java/com/reau/app/service/ProjectionService.kt").readText()
        assertTrue("if (resumeBook.takeStood()) logResume(ProjectionResume.stoodLine())" in service.substringAfter("resumeBook.beat(System.currentTimeMillis()").substringBefore("reader.read()"))
    }

    @Test
    fun `taking the app off the recent apps is remembered only for a projection that is on`() {
        book.taskRemoved(t0)
        assertNull("no mark made of it", book.read())
        assertTrue(prefs.map.isEmpty())
        book.begin(t0 + minute, card = false)
        book.taskRemoved(t0 + 2 * minute)
        assertEquals(t0 + 2 * minute, book.read()!!.removedAtMs)
    }

    @Test
    fun `Ligar counts the dash as seen at that instant, and a beat with the dash up renews it with the next write`() {
        book.begin(t0, card = false)
        assertEquals(t0, book.read()!!.dashUpAtMs)
        assertFalse(book.beat(t0 + 20_000L, dashUp = true))
        assertEquals("not on the disk before the minute is over", t0, book.read()!!.dashUpAtMs)
        assertFalse(book.beat(t0 + 40_000L, dashUp = false))
        assertTrue(book.beat(t0 + minute, dashUp = false))
        val mark = book.read()!!
        assertEquals("the instant of the last sign of life", t0 + minute, mark.lastSeenMs)
        assertEquals("the last instant the dash was up, not the one of the write", t0 + 20_000L, mark.dashUpAtMs)
    }

    @Test
    fun `a dash that stays down keeps its old instant while the sign of life goes on`() {
        book.begin(t0, card = false)
        assertTrue(book.beat(t0 + minute, dashUp = false))
        assertTrue(book.beat(t0 + 10 * minute, dashUp = false))
        val mark = book.read()!!
        assertEquals(t0 + 10 * minute, mark.lastSeenMs)
        assertEquals(t0, mark.dashUpAtMs)
        assertEquals("the verdict follows: gone for 10 min at the last sign of life", 10 * minute, mark.lastSeenMs - mark.dashUpAtMs)
    }

    @Test
    fun `a resume starts the wait for the dash over and writes its count at once`() {
        book.begin(t0, card = false)
        assertTrue(book.beat(t0 + minute, dashUp = true))
        book.recordResume(t0 + 5 * minute, listOf(t0 + 5 * minute))
        assertEquals(t0 + 5 * minute, book.read()!!.dashUpAtMs)
    }

    @Test
    fun `the count of a resume is committed, so that a kill a moment later cannot lose it, and the beat is only applied`() {
        book.begin(t0, card = false)
        val appliesBefore = prefs.applies
        book.recordResume(t0 + minute, listOf(t0 + minute))
        assertEquals("one commit for the count", 1, prefs.commits)
        assertEquals("and no apply left behind", appliesBefore, prefs.applies)
        assertTrue(book.beat(t0 + 2 * minute, dashUp = true))
        assertEquals("a beat is not a commit", 1, prefs.commits)
        assertEquals(appliesBefore + 1, prefs.applies)
    }

    @Test
    fun `reopening the app takes away the removal from the recent apps, and only that`() {
        book.reopened()
        assertNull("no mark made of it", book.read())
        assertTrue(prefs.map.isEmpty())
        book.begin(t0, card = true)
        book.recordResume(t0 + minute, listOf(t0 + minute))
        book.taskRemoved(t0 + 2 * minute)
        assertEquals(t0 + 2 * minute, book.read()!!.removedAtMs)
        book.reopened()
        val mark = book.read()!!
        assertEquals(0L, mark.removedAtMs)
        assertEquals(listOf(t0 + minute), mark.resumedAtMs)
        assertTrue(mark.card)
    }

    @Test
    fun `erase takes away everything, the count too, so the next Ligar is a new ride`() {
        book.begin(t0, card = false)
        book.recordResume(t0, listOf(t0))
        book.taskRemoved(t0)
        book.erase()
        assertNull(book.read())
        assertTrue(prefs.map.isEmpty())
    }

    @Test
    fun `a mark without a usable instant, or with a broken list, reads as safely as it can`() {
        prefs.edit().putLong("seen_at", 0L).apply()
        assertNull("no instant, no mark", book.read())
        prefs.edit().putLong("seen_at", t0).putString("resumed_at", "12,x,,34, 5").apply()
        assertEquals("the numbers it can read", listOf(12L, 34L), book.read()!!.resumedAtMs)
        assertNotNull(book.read())
    }

    @Test
    fun `the removal from the recent apps is committed, so that a manager that ends the process a moment later cannot lose it`() {
        book.begin(t0, card = false)
        val commitsBefore = prefs.commits
        val appliesBefore = prefs.applies
        book.taskRemoved(t0 + minute)
        assertEquals("one commit for the removal", commitsBefore + 1, prefs.commits)
        assertEquals("and no apply left behind", appliesBefore, prefs.applies)
    }

    @Test
    fun `the low battery notice given is kept with the mark, through a resume, and the next Ligar or the erasing take it away`() {
        assertFalse("no mark, nothing told", book.batteryTold())
        book.recordBatteryTold()
        assertTrue("nothing is written without a mark", prefs.map.isEmpty())
        book.begin(t0, card = false)
        assertFalse(book.batteryTold())
        book.recordBatteryTold()
        assertTrue(book.batteryTold())
        // The system ends the process and the service comes back: the same ride, so the notice is still given.
        book.recordResume(t0 + 5 * minute, listOf(t0 + 5 * minute))
        assertTrue("kept by a resume", book.batteryTold())
        assertTrue("and by a beat", book.beat(t0 + 7 * minute, dashUp = true) && book.batteryTold())
        // The rider's next Ligar is a new trip.
        book.begin(t0 + 20 * minute, card = false)
        assertFalse("a new Ligar starts without it", book.batteryTold())
        book.recordBatteryTold()
        book.erase()
        assertFalse("the Desligar erases it with the mark", book.batteryTold())
        book.recordBatteryTold()
        assertTrue("a late look after the erasing brings nothing back", prefs.map.isEmpty())
    }

    @Test
    fun `the low battery notice given is committed, because the system may close the process again within seconds`() {
        book.begin(t0, card = false)
        val commitsBefore = prefs.commits
        book.recordBatteryTold()
        assertEquals(commitsBefore + 1, prefs.commits)
    }

    @Test
    fun `the notice armed again takes its mark away, with a commit, and writes nothing when there was none`() {
        book.clearBatteryTold()
        assertTrue("no mark, no key: nothing written", prefs.map.isEmpty())
        book.begin(t0, card = false)
        book.clearBatteryTold()
        assertFalse(book.batteryTold())
        book.recordBatteryTold()
        val commitsBefore = prefs.commits
        book.clearBatteryTold()
        assertFalse(book.batteryTold())
        assertEquals(commitsBefore + 1, prefs.commits)
    }
}
