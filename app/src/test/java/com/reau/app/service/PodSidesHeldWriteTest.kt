package com.reau.app.service

import com.reau.app.pod.PodBottom
import com.reau.app.pod.PodDistance
import com.reau.app.pod.PodDrive
import com.reau.app.pod.PodNavAdapter
import com.reau.app.pod.PodNavOptions
import com.reau.app.pod.PodPinDesk
import com.reau.app.pod.PodProtocol
import com.reau.app.pod.PodRig
import com.reau.app.pod.PodScreen
import com.reau.app.pod.PodSession
import com.reau.app.pod.PodState
import com.reau.app.pod.PodUnit
import com.reau.app.pod.PodWriter
import java.io.File
import java.time.LocalTime
import kotlin.concurrent.thread
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The loop of [PodSides] as it runs on the phone: it sleeps what [PodDrive.tick] says, and is only woken by a post. A loop that ticks every few milliseconds (as [PodRig.run] does) hides a
 * write that waits only for the gap after the last one.
 */
class PodSidesHeldWriteTest {
    /** [heldAtOnce] wires a held write to a tick at once (as [PodSides]'s wakeTick would), not to one at the end of the gap. */
    private class Loop(private val heldAtOnce: Boolean = false, writeMs: Long = WRITE_MS) {
        val rig = PodRig(paired = true)
        val clock = rig.clock
        val pod = rig.pod
        val session = rig.session

        /** The times the ticker is posted for, as the handler's queue holds them. */
        private val posts = ArrayList<Long>()

        /** The delay of every write the session said is held. */
        val held = ArrayList<Long>()
        var ticks = 0
        private val drive = PodDrive(session, PodNavAdapter(clock::read, { LocalTime.of(14, 5) }, { PodNavOptions() }), clock::read, { post(it) })
        private val events = PodSideEvents({}, PodPinDesk(), session::submitPin, {}, { wakeNow() }, {}, clock::read, { session.failure })
            .apply {
                wakeWhenHeld = { delayMs ->
                    // A wake of no time at all is what would make a tight loop on the phone.
                    check(delayMs in 1..PodWriter.MIN_GAP_MS) { "a held write said to wait $delayMs ms" }
                    held += delayMs
                    if (heldAtOnce) wakeNow() else post(delayMs)
                }
            }

        init {
            pod.writeDelayMs = writeMs
            check(rig.connect())
            session.events = events
            rig.run(500)
            post(0)
            run(3_000)
        }

        private fun post(delayMs: Long) {
            posts += clock.nowMs + delayMs
        }

        private fun wakeNow() {
            posts.clear()
            post(0)
        }

        /** The handler's queue: nothing happens between a post and the next, but what the pod does. */
        fun run(ms: Long) {
            val end = clock.nowMs + ms
            val limit = ticks + MAX_TICKS
            var turns = 0
            while (true) {
                check(++turns < MAX_TURNS) { "the loop does not get to $end: clock ${clock.nowMs}, state ${session.state}, $ticks ticks" }
                val at = minOf(posts.minOrNull() ?: Long.MAX_VALUE, pod.nextEventMs())
                if (at > end) break
                clock.nowMs = maxOf(clock.nowMs, at)
                pod.step()
                if (posts.any { it <= clock.nowMs }) {
                    // The ticker takes every other post of itself away before it runs.
                    posts.clear()
                    ticks++
                    check(ticks < limit) { "a busy loop at ${clock.nowMs}" }
                    post(drive.tick())
                }
            }
            clock.nowMs = end
        }

        /** Runs until a write is started, and says when. */
        fun nextWriteStart(): Long {
            val before = pod.writeStarts.size
            var waited = 0
            while (pod.writeStarts.size == before) {
                check(++waited < MAX_WAIT_FOR_WRITE_MS) { "no write in ${waited} ms: state ${session.state}, clock ${clock.nowMs}, $ticks ticks" }
                run(1)
            }
            return pod.writeStarts.last()
        }

        /** The time [screen] reached the pod after [from], waiting up to 5 s. */
        fun arrival(screen: PodScreen, from: Long): Long {
            val frame = checkNotNull(PodProtocol.screen(screen))
            run(5_000)
            return checkNotNull(pod.received.firstOrNull { it.atMs >= from && it.bytes.contentEquals(frame) }) { "never written" }.atMs - from
        }

        /** A screen on the pod and its repeat going, the start of which is returned. */
        fun settled(): Long {
            session.show(nav(500))
            run(3_000)
            return nextWriteStart()
        }
    }

    @Test
    fun `a screen asked for while the repeat of a second is being written goes right after the gap`() {
        val loop = Loop()
        val start = loop.settled()
        loop.run(5)
        val asked = loop.clock.nowMs
        loop.session.show(nav(400))
        // The rest of the write in flight, the gap and the write of the new one.
        assertEquals(start + WRITE_MS + PodWriter.MIN_GAP_MS + WRITE_MS - asked, loop.arrival(nav(400), asked))
    }

    @Test
    fun `a screen asked for in the gap after a write goes when the gap ends`() {
        val loop = Loop()
        val start = loop.settled()
        loop.run(WRITE_MS + 30)
        val asked = loop.clock.nowMs
        loop.session.show(nav(400))
        assertEquals(start + WRITE_MS + PodWriter.MIN_GAP_MS + WRITE_MS - asked, loop.arrival(nav(400), asked))
    }

    @Test
    fun `screens that change all the time keep one write at a time and the gap between them`() {
        val loop = Loop()
        val from = loop.pod.writeStarts.size
        for (i in 1..400) {
            loop.session.show(nav(i))
            loop.run(37)
        }
        val gaps = loop.pod.writeStarts.drop(from).zipWithNext { a, b -> b - (a + WRITE_MS) }
        assertTrue("least gap ${gaps.min()}", gaps.min() >= PodWriter.MIN_GAP_MS)
        assertTrue("most gap ${gaps.max()}", gaps.max() <= PodWriter.MIN_GAP_MS + 37)
    }

    @Test
    fun `with nothing new the repeat stays at one a second and nothing is woken for it`() {
        val loop = Loop()
        loop.settled()
        val writes = loop.pod.writeStarts.size
        val ticks = loop.ticks
        loop.held.clear()
        loop.run(60_000)
        assertEquals(60, loop.pod.writeStarts.size - writes)
        assertTrue("ticks ${loop.ticks - ticks}", loop.ticks - ticks <= 61)
        assertEquals(emptyList<Long>(), loop.held)
    }

    @Test
    fun `several screens in one gap wake the loop once, at its end`() {
        val loop = Loop()
        loop.settled()
        loop.run(WRITE_MS + 10)
        loop.held.clear()
        val ticks = loop.ticks
        loop.session.show(nav(400))
        loop.run(10)
        loop.session.show(nav(300))
        loop.run(10)
        loop.session.show(nav(200))
        assertEquals(listOf(PodWriter.MIN_GAP_MS - 10), loop.held)
        loop.run(PodWriter.MIN_GAP_MS - 31)
        assertEquals("no tick before the gap ends", ticks, loop.ticks)
        loop.run(1)
        assertEquals(ticks + 1, loop.ticks)
    }

    @Test
    fun `even a wake that ticks at once does not repeat itself through the gap`() {
        // A tick runs the writer too: a session that said the same held write on every look would be ticked without end by such a wake.
        val loop = Loop(heldAtOnce = true)
        loop.settled()
        loop.run(WRITE_MS + 10)
        val ticks = loop.ticks
        loop.session.show(nav(400))
        assertEquals("nothing ticks in the offer itself", ticks, loop.ticks)
        loop.run(PodWriter.MIN_GAP_MS - 11)
        assertEquals("one tick at once, and no more until the gap ends", ticks + 1, loop.ticks)
    }

    @Test
    fun `a session that stopped or lost its link wakes nothing`() {
        for (end in listOf<(Loop) -> Unit>({ it.session.stop() }, { it.pod.loseLink() })) {
            val loop = Loop()
            loop.settled()
            loop.session.show(nav(400))
            end(loop)
            loop.held.clear()
            loop.run(500)
            assertEquals(emptyList<Long>(), loop.held)
        }
    }

    @Test
    fun `a write that fails is not tried again any sooner than before`() {
        val loop = Loop()
        loop.settled()
        loop.pod.failWrites = true
        loop.run(10)
        loop.session.show(nav(400))
        loop.held.clear()
        val writes = loop.pod.writeStarts.size
        loop.run(500)
        assertEquals(emptyList<Long>(), loop.held)
        assertEquals("no retry before the loop's own pause", writes, loop.pod.writeStarts.size)
        assertEquals(PodState.READY, loop.session.state)
    }

    @Test
    fun `a write that is never confirmed ends the link by the watchdog, with no busy loop`() {
        val loop = Loop()
        loop.settled()
        loop.run(BETWEEN_WRITES_MS)
        loop.pod.ackWrites = false
        val start = loop.nextWriteStart()
        loop.session.show(nav(400))
        val ticks = loop.ticks
        loop.run(PodSession.WATCHDOG_MS + 100)
        assertEquals(1, loop.pod.localDisconnects)
        assertEquals("nothing went after the write that hangs", start, loop.pod.writeStarts.last())
        assertTrue("ticks ${loop.ticks - ticks}", loop.ticks - ticks <= 10)
    }

    @Test
    fun `a confirmation that comes on another thread wakes the loop too`() {
        val loop = Loop()
        loop.settled()
        loop.run(BETWEEN_WRITES_MS)
        loop.pod.ackWrites = false
        loop.nextWriteStart()
        loop.run(30)
        loop.session.show(nav(400))
        loop.held.clear()
        thread { loop.session.onWritten(true) }.join()
        assertEquals(listOf(PodWriter.MIN_GAP_MS), loop.held)
    }

    @Test
    fun `PodSides brings the tick to the end of the gap, not at once, and only while the pod mode is on`() {
        val source = File("src/main/java/com/reau/app/service/PodSides.kt").readText()
        assertTrue(".apply { wakeWhenHeld = { delayMs -> if (podOn) scheduleTick(delayMs) } }" in source)
    }

    private companion object {
        const val WRITE_MS = 20L
        const val MAX_TICKS = 1_000
        const val MAX_TURNS = 10_000
        const val MAX_WAIT_FOR_WRITE_MS = 3_000
        const val BETWEEN_WRITES_MS = 500L

        fun nav(meters: Int) = PodScreen.Nav(1, PodDistance(meters, PodUnit.METERS), 0, false, PodScreen.NO_NEXT, PodBottom.None)
    }
}
