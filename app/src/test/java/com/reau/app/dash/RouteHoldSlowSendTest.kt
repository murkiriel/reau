package com.reau.app.dash

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * A slow send inside [RouteHold] (ride of 05/12/2026: 427 ms) makes nobody wait but another send. The ones that only read or change the state (the video thread asks
 * [RouteHold.isHeld] at every packet) go on at once; the sends and the "navigation off" stay in order, one at a time, as they were. No clock decides anything here: the
 * send is held by a latch and the waits are for conditions (a thread that is blocked, a thread that is done), with a long limit that only a failure reaches.
 */
class RouteHoldSlowSendTest {
    private val hold = RouteHold()
    private val order = CopyOnWriteArrayList<String>()
    private val threads = mutableListOf<Thread>()

    @After
    fun tearDown() {
        threads.forEach { it.join(LIMIT_MS) }
    }

    private fun start(name: String, body: () -> Unit): Thread = Thread(body, name).also {
        it.isDaemon = true
        threads += it
        it.start()
    }

    private fun waitFor(what: String, until: () -> Boolean) {
        val end = System.nanoTime() + LIMIT_MS * 1_000_000L
        while (!until()) {
            assertTrue("timed out waiting for $what", System.nanoTime() < end)
            Thread.yield()
        }
    }

    /** A card whose send has begun and is held there until [release] counts down; returns the thread, once the send is under way. */
    private fun slowCard(release: CountDownLatch): Thread {
        val inside = CountDownLatch(1)
        val t = start("slow-card") {
            hold.sendUnlessHeld {
                inside.countDown()
                assertTrue("the slow send was never let go", release.await(LIMIT_MS, TimeUnit.MILLISECONDS))
                order += "card"
            }
        }
        assertTrue("the slow send never began", inside.await(LIMIT_MS, TimeUnit.MILLISECONDS))
        return t
    }

    /** Runs [body] on a thread of its own and fails when it does not end while the slow send is still held: the proof that it does not wait for the send. */
    private fun mustNotWait(what: String, body: () -> Unit) {
        val done = CountDownLatch(1)
        start("reader-$what") { body(); done.countDown() }
        assertTrue("$what waited for the send that was under way", done.await(LIMIT_MS, TimeUnit.MILLISECONDS))
    }

    @Test
    fun `while a card is being sent, every read and every change of state that sends nothing goes on at once`() {
        val release = CountDownLatch(1)
        val card = slowCard(release)
        mustNotWait("isHeld") { assertFalse(hold.isHeld) }
        mustNotWait("isRecovering") { assertFalse(hold.isRecovering) }
        mustNotWait("active") { assertFalse(hold.active(1_000)) }
        mustNotWait("inactive") { hold.inactive(2_000) }
        mustNotWait("release") { assertFalse(hold.release()) }
        mustNotWait("releaseAfterQuiet") { assertEquals(RouteHold.Release.NotHeld, hold.releaseAfterQuiet(3_000, 1_000)) }
        mustNotWait("recoveryEnd") { hold.recoveryEnd() }
        mustNotWait("reset") { hold.reset() }
        assertTrue("the card is still under way", card.isAlive)
        release.countDown()
        card.join(LIMIT_MS)
        assertEquals(listOf("card"), order)
    }

    @Test
    fun `while the navigation off is being sent, the readers go on and see the hold`() {
        val release = CountDownLatch(1)
        val inside = CountDownLatch(1)
        hold.active(0) // the exit comes with a guidance on: only a new one, after a long gap, ends it
        val exit = start("exit") {
            hold.hold(nowMs = 0) {
                inside.countDown()
                assertTrue("the slow send was never let go", release.await(LIMIT_MS, TimeUnit.MILLISECONDS))
                order += "nav off"
                true
            }
        }
        assertTrue(inside.await(LIMIT_MS, TimeUnit.MILLISECONDS))
        mustNotWait("isHeld") { assertTrue("the hold is on while its send runs", hold.isHeld) }
        mustNotWait("active") { assertFalse("a guidance that never went inactive is the old one", hold.active(1_000)) }
        release.countDown()
        exit.join(LIMIT_MS)
        assertEquals(listOf("nav off"), order)
    }

    @Test
    fun `a card made before the exit goes before the navigation off, never after it`() {
        val release = CountDownLatch(1)
        val card = slowCard(release)
        val exit = start("exit") { hold.hold(nowMs = 0) { order += "nav off"; true } }
        waitFor("the exit to wait for the card") { exit.state == Thread.State.BLOCKED }
        assertEquals("the navigation off waits for the card on its way", emptyList<String>(), order.toList())
        release.countDown()
        card.join(LIMIT_MS)
        exit.join(LIMIT_MS)
        assertEquals(listOf("card", "nav off"), order)
        assertFalse("and the next card is held", hold.sendUnlessHeld { order += "late card" })
        assertEquals(listOf("card", "nav off"), order)
    }

    @Test
    fun `a card that waits behind the navigation off does not go after it`() {
        val release = CountDownLatch(1)
        val inside = CountDownLatch(1)
        val exit = start("exit") {
            hold.hold(nowMs = 0) {
                inside.countDown()
                assertTrue("the slow send was never let go", release.await(LIMIT_MS, TimeUnit.MILLISECONDS))
                order += "nav off"
                true
            }
        }
        assertTrue(inside.await(LIMIT_MS, TimeUnit.MILLISECONDS))
        val card = start("card") { hold.sendUnlessHeld { order += "card" } }
        waitFor("the card to wait for the exit") { card.state == Thread.State.BLOCKED }
        release.countDown()
        exit.join(LIMIT_MS)
        card.join(LIMIT_MS)
        assertEquals(listOf("nav off"), order)
    }

    @Test
    fun `the recovery's own sends stay in order with the card too`() {
        val release = CountDownLatch(1)
        val card = slowCard(release)
        val recovery = start("recovery") { hold.recoveryBegin { order += "projection off"; true } }
        waitFor("the recovery to wait for the card") { recovery.state == Thread.State.BLOCKED }
        mustNotWait("isRecovering") { assertFalse("the recovery has not begun", hold.isRecovering) }
        release.countDown()
        card.join(LIMIT_MS)
        recovery.join(LIMIT_MS)
        assertEquals(listOf("card", "projection off"), order)
        assertTrue(hold.isRecovering)
        assertFalse("no card while it recovers", hold.sendUnlessHeld { order += "late card" })
        assertTrue(hold.sendUnlessExitHeld { order += "projection on"; true })
        assertEquals(listOf("card", "projection off", "projection on"), order)
    }

    @Test
    fun `the recovery's later sends wait for a card on its way, and are not made when the exit came first`() {
        val release = CountDownLatch(1)
        val card = slowCard(release)
        val later = start("later") { hold.sendUnlessExitHeld { order += "projection on"; true } }
        waitFor("the recovery's send to wait for the card") { later.state == Thread.State.BLOCKED }
        assertEquals(emptyList<String>(), order.toList())
        release.countDown()
        card.join(LIMIT_MS)
        later.join(LIMIT_MS)
        assertEquals(listOf("card", "projection on"), order)
        hold.hold(nowMs = 0) { order += "nav off"; true }
        assertFalse("after the exit nothing of the recovery goes", hold.sendUnlessExitHeld { order += "again"; true })
        assertEquals(listOf("card", "projection on", "nav off"), order)
    }

    private companion object {
        /** Only a failure reaches it: every wait in this class is for a condition. */
        const val LIMIT_MS = 20_000L
    }
}
