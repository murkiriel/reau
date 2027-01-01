package com.reau.app.trips

import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.FutureTask
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Turns on a thread of Java, with the ways of the app's: in order, one at a time, and on closing what was for later is dropped. */
internal class JavaTurns : TripTurns {
    lateinit var thread: Thread
    private val pool = ScheduledThreadPoolExecutor(1) { work -> Thread(work, "the turns").also { thread = it } }.apply { executeExistingDelayedTasksAfterShutdownPolicy = false }

    override fun put(afterMs: Long, work: () -> Unit) = try {
        pool.schedule(work, afterMs, TimeUnit.MILLISECONDS)
        true
    } catch (_: RejectedExecutionException) {
        false
    }

    override fun close(waitMs: Long) {
        pool.shutdown()
        pool.awaitTermination(waitMs, TimeUnit.MILLISECONDS)
        // The pool is over a moment before its thread is.
        if (::thread.isInitialized) thread.join(waitMs)
    }
}

/** A recording on a real thread, with the real recorder and real files: only the phone and Android's own thread are the test's. */
class TripThreadTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var rig: TripRig
    private val turns = JavaTurns()
    private val threads = ConcurrentHashMap.newKeySet<String>()
    private val looks = CountDownLatch(FEW)

    /** Set while a test wants the recorder to stop at its next look at the phone. */
    @Volatile private var held: CountDownLatch? = null

    /** The same for a mark that has begun: it stops at the phone's offset, before it is written; [begun] says that it is there. */
    @Volatile private var slow: CountDownLatch? = null
    private val begun = CountDownLatch(1)

    @Before
    fun setUp() {
        rig = TripRig(File(tmp.root, "trips"))
        rig.phone.projection = TripRig.DASH
    }

    @After
    fun tearDown() = turns.close(WAIT_MS)

    private fun open(periodMs: Long = 5, markWaitMs: Long = 5_000): TripThread {
        val phone = object : TripPhone by rig.phone {
            override fun facts(): TripFacts {
                threads += Thread.currentThread().name
                held?.await(WAIT_MS, TimeUnit.MILLISECONDS)
                looks.countDown()
                return rig.phone.facts()
            }

            override fun offsetMin(wallMs: Long): Int {
                slow?.let {
                    begun.countDown()
                    it.await(WAIT_MS, TimeUnit.MILLISECONDS)
                }
                return rig.phone.offsetMin(wallMs)
            }

            override fun startGps(): Boolean {
                threads += Thread.currentThread().name
                return rig.phone.startGps()
            }
        }
        recorder = TripRecorder(rig.store, phone, rig.status) { rig.log += it }
        return TripThread(turns, recorder, periodMs, markWaitMs)
    }

    private lateinit var recorder: TripRecorder

    /** A bike rides for [seconds] past the recorder, on the recorder's thread as the GPS of the app does it. */
    private fun ride(seconds: Int) {
        val done = CountDownLatch(1)
        assertTrue(turns.put { repeat(seconds) { recorder.take(rig.passing()) }; done.countDown() })
        assertTrue(done.await(WAIT_MS, TimeUnit.MILLISECONDS))
    }

    @Test
    fun `it begins at once, looks around by itself again and again, and all of it is on one thread`() {
        val run = open()
        assertTrue("it read the phone $FEW times", looks.await(WAIT_MS, TimeUnit.MILLISECONDS))
        ride(60)
        assertNotNull(run.movedMs)
        run.look()
        assertEquals(true, run.erase(null))
        run.end()
        assertEquals(setOf("the turns"), threads)
    }

    @Test
    fun `when the end comes back the trip is closed, the GPS is let go and nothing goes on`() {
        val run = open(periodMs = 60_000)
        ride(120)
        assertTrue(rig.phone.gps)
        run.end()
        assertFalse(rig.phone.gps)
        assertFalse(turns.thread.isAlive)
        val trip = rig.trips.single()
        assertTrue("its totals are at the top of the file", rig.store.isSettled(trip.id))
        assertTrue("${trip.totals.meters} m", trip.totals.meters > 1_500)
        assertNull(rig.status.value.current)
        val before = looks.count
        run.look()
        assertEquals("over is over", before, looks.count)
    }

    @Test
    fun `an erasing waits for its turn and says what it did, and after the end it is somebody else's`() {
        val run = open(periodMs = 60_000)
        ride(120)
        val id = checkNotNull(rig.status.value.current)
        assertEquals(true, run.erase(id))
        assertFalse(rig.store.fileOf(id).exists())
        ride(120)
        run.end()
        val next = rig.trips.single().id
        assertNull(run.erase(next))
        assertTrue("it is still there for whoever erases it", rig.store.fileOf(next).exists())
    }

    @Test
    fun `an erasing that comes while the recording ends finds it all written`() {
        val run = open(periodMs = 60_000)
        ride(120)
        val gate = CountDownLatch(1).also { held = it }
        run.look()
        val ending = Thread { run.end() }.apply { start() }
        // With a limit: a test that waits for ever holds back all the others.
        val late = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(WAIT_MS)
        while (turns.put(WAIT_MS) {}) {
            assertTrue("the end closes the turns", System.nanoTime() < late)
            Thread.sleep(1)
        }
        assertTrue("it is still at it", ending.isAlive)
        val erasing = FutureTask { run.erase(null) }.also { Thread(it).start() }
        assertThrows("it waits for the end", TimeoutException::class.java) { erasing.get(A_WHILE_MS, TimeUnit.MILLISECONDS) }
        gate.countDown()
        assertNull(erasing.get(WAIT_MS, TimeUnit.MILLISECONDS))
        assertTrue("nothing is written after the erasing", rig.store.isSettled(rig.trips.single().id))
        ending.join(WAIT_MS)
    }

    @Test
    fun `a mark that was answered as not kept is not written when its turn comes`() {
        val run = open(periodMs = 60_000, markWaitMs = A_WHILE_MS)
        ride(60)
        val gate = CountDownLatch(1).also { held = it }
        run.look()
        assertEquals(TripMarked.NOT_KEPT, run.mark().how)
        gate.countDown()
        ride(1)
        assertTrue(rig.store.marks.all().isEmpty())
        assertEquals("one that gets its turn is kept", TripMarked.MARKED, run.mark().how)
        run.end()
    }

    @Test
    fun `a mark that has begun when the wait is over is answered by what it did`() {
        val run = open(periodMs = 60_000, markWaitMs = A_WHILE_MS)
        ride(60)
        val gate = CountDownLatch(1).also { slow = it }
        val marking = FutureTask { run.mark() }.also { Thread(it).start() }
        assertTrue(begun.await(WAIT_MS, TimeUnit.MILLISECONDS))
        assertThrows("it waits past its time", TimeoutException::class.java) { marking.get(3 * A_WHILE_MS, TimeUnit.MILLISECONDS) }
        gate.countDown()
        assertEquals(TripMarked.MARKED, marking.get(WAIT_MS, TimeUnit.MILLISECONDS).how)
        assertEquals(1, rig.store.marks.all().size)
        run.end()
    }

    private companion object {
        /** Readings of the phone: a look takes two, so the beginning and one tick are four, and only ticks that go on make these. */
        const val FEW = 10
        const val WAIT_MS = 20_000L
        const val A_WHILE_MS = 300L
    }
}
