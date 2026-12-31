package com.reau.app.trips

import android.os.Process
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.reau.app.GrantedBeforeLaunch
import com.reau.app.settings.REauSettings
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * What the tests on a computer cannot run of the trips' recorder: Android's own thread behind [HandlerTurns] (its order, its priority, what its closing does and drops) and what the real phone answers to
 * [AndroidTripPhone]. It records no trip and touches no file of the trips.
 */
@RunWith(AndroidJUnit4::class)
class TripThreadOnDeviceTest {
    @get:Rule val granted = GrantedBeforeLaunch()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val turns = HandlerTurns()

    @After
    fun tearDown() = turns.close(WAIT_MS)

    /** Comes back when everything put before it is done. */
    private fun await() {
        val done = CountDownLatch(1)
        assertTrue(turns.put { done.countDown() })
        assertTrue(done.await(WAIT_MS, TimeUnit.MILLISECONDS))
    }

    @Test
    fun theTurnsAreTakenInOrderOnOneThreadOfLowPriority() {
        val order = CopyOnWriteArrayList<Int>()
        val threads = CopyOnWriteArrayList<Int>()
        for (turn in 1..50) {
            turns.put {
                order += turn
                threads += Process.myTid()
            }
        }
        await()
        assertEquals((1..50).toList(), order)
        assertEquals(1, threads.distinct().size)
        assertEquals(Process.THREAD_PRIORITY_BACKGROUND, Process.getThreadPriority(threads.first()))
        assertEquals("the readings of the GPS come on it too", turns.looper.thread.name, "trip-recorder")
    }

    @Test
    fun closingDoesWhatIsDueDropsWhatWasForLaterAndTakesNothingMore() {
        val done = CopyOnWriteArrayList<String>()
        val gate = CountDownLatch(1)
        turns.put { gate.await(WAIT_MS, TimeUnit.MILLISECONDS) }
        turns.put(afterMs = LATER_MS) { done += "later" }
        turns.put { done += "due" }
        Thread { Thread.sleep(SHORT_MS); gate.countDown() }.start()
        turns.close(WAIT_MS)
        assertEquals("it comes back with what was due done", listOf("due"), done)
        assertFalse(turns.looper.thread.isAlive)
        assertFalse(turns.put { done += "after" })
        turns.close(WAIT_MS)
        assertEquals(listOf("due"), done)
    }

    @Test
    fun thePhoneAnswersWithItsPermissionItsRoomItsClocksAndItsGps() {
        val phone = AndroidTripPhone(context, turns.looper, { REauSettings(tripHistory = true, tripHistoryAnswered = true, useLocation = true) }) {}
        val facts = phone.facts()
        assertEquals("the permission was given before this test", PlaceAccess.PRECISE, facts.place)
        assertTrue(facts.wanted && facts.useLocation)
        assertFalse("REau is off", phone.isOn())
        assertTrue(phone.freeBytes() > 0)
        val before = phone.sinceStartMs()
        SystemClock.sleep(SHORT_MS)
        assertTrue(phone.sinceStartMs() - before in SHORT_MS..WAIT_MS)
        assertNotNull(phone.offsetMin(phone.wallMs()))
        // A device with no GPS at all (some emulators) answers false, and that is not an error.
        if (phone.startGps()) phone.stopGps()
    }

    private companion object {
        const val SHORT_MS = 200L
        const val LATER_MS = 2_000L
        const val WAIT_MS = 10_000L
    }
}
