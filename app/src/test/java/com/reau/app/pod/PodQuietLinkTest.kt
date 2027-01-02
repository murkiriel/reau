package com.reau.app.pod

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A link that is ready with nothing to show on it ([PodQuietLink]). Nothing is written there, so its end is seen only when Android tells of it. One it does not tell of would leave the pod as if it were there for ever: not
 * looked for when it is switched on again, and the projection on until the battery is flat.
 */
class PodQuietLinkTest {
    private val pod = FakePodTransport(VirtualClock())
    private val log = ArrayList<String>()
    private val link = PodQuietLink(pod) { log += it }

    /** The next question, with its answer 20 ms after it, or none until the time is over; whether the link is to be taken as gone then. */
    private fun PodQuietLink.round(answer: PodSignal?): Boolean {
        assertFalse("a question ends nothing", tick(dueMs))
        return if (answer == null) tick(dueMs) else answered(answer, dueMs - PodQuietLink.ANSWER_MS + 20L)
    }

    /** A quiet link of a phone that has answered once. */
    private fun answering() = PodQuietLink(pod) {}.also {
        it.begin(0L)
        assertFalse(it.round(PodSignal.HEARD))
    }

    private fun gone(vararg answers: PodSignal?): List<Boolean> = answering().run { answers.map { round(it) } }

    @Test
    fun `the first question comes two minutes after the link is quiet, and the others two minutes after each answer`() {
        assertFalse("with no such link nothing is due", link.isDue(Long.MAX_VALUE))
        link.begin(1_000L)
        link.begin(90_000L)
        assertEquals("said at every tick, it counts from the first", 121_000L, link.dueMs)
        assertEquals(false to true, link.isDue(120_999L) to link.isDue(121_000L))
        assertFalse(link.tick(121_000L))
        assertEquals(1, pod.signalAts.size)
        assertEquals("the answer has five seconds", 126_000L, link.dueMs)
        assertFalse(link.answered(PodSignal.HEARD, 121_020L))
        assertEquals(241_020L, link.dueMs)
        assertEquals("nothing else was asked", 1, pod.signalAts.size)
    }

    @Test
    fun `two questions in a row with no answer are a link that is gone, a good answer begins the count again, and one that was not taken is neither`() {
        assertEquals(listOf(false, true), gone(null, null))
        assertEquals("told so, or no word of it", listOf(false, true), gone(PodSignal.NONE, PodSignal.NONE))
        assertEquals(listOf(false, true), gone(PodSignal.NONE, null))
        assertEquals(listOf(false, false, false, true), gone(null, PodSignal.HEARD, null, null))
        assertEquals(listOf(false, false, false, true), gone(null, PodSignal.NOT_ASKED, PodSignal.NOT_ASKED, null))
        assertEquals(List(50) { false }, gone(*Array(50) { PodSignal.NOT_ASKED }))
    }

    @Test
    fun `a phone that never answered ends no link, for however long, and from its first answer on it is one that does`() {
        for (silence in listOf(null, PodSignal.NONE)) {
            link.begin(0L)
            repeat(50) { assertFalse("$silence", link.round(silence)) }
            link.end()
        }
        link.begin(0L)
        assertEquals(listOf(false, false, false), listOf(PodSignal.NOT_ASKED, null, null).map { link.round(it) })
        assertEquals("nothing of the silence before it counts", listOf(false, false, true), listOf(PodSignal.HEARD, null, null).map { link.round(it) })
        link.end()
        link.begin(0L)
        assertEquals("nor is it forgotten with the link", listOf(false, true), listOf<PodSignal?>(null, null).map { link.round(it) })
    }

    @Test
    fun `an answer that nobody waits for is not heard, and neither counts nor clears`() {
        link.begin(0L)
        assertFalse(link.answered(PodSignal.HEARD, 1_000L))
        assertEquals("nor does it say that the phone answers", listOf(false, false, false), List(3) { link.round(null) })
        for (late in PodSignal.entries) {
            val asked = answering()
            assertFalse("$late: before any question", asked.answered(late, asked.dueMs - 1_000L))
            assertFalse("$late", asked.round(null))
            val due = asked.dueMs
            assertFalse("$late: after its time", asked.answered(late, due - 60_000L))
            assertEquals("$late: nor does it move the next question", due, asked.dueMs)
            assertTrue("$late", asked.round(null))
        }
    }

    @Test
    fun `the end of the link, or something to show, takes all of it away`() {
        link.begin(0L)
        assertFalse(link.round(PodSignal.HEARD))
        assertFalse(link.round(null))
        assertFalse(link.tick(link.dueMs))
        link.end()
        assertFalse(link.isDue(Long.MAX_VALUE))
        assertFalse("the answer that was on its way", link.answered(PodSignal.NONE, 400_000L))
        link.begin(500_000L)
        assertEquals("the next link begins from nothing", 620_000L, link.dueMs)
        assertEquals(listOf(false, true), listOf(link.round(null), link.round(null)))
    }

    @Test
    fun `the log has a line for each change of what is said of the link, and not one for each question`() {
        fun said() = log.map { it.removePrefix("pod: nothing to show, and the phone's radio ") }
        link.begin(0L)
        for (answer in listOf(PodSignal.HEARD, PodSignal.HEARD, PodSignal.NOT_ASKED, PodSignal.NOT_ASKED, null, PodSignal.HEARD)) link.round(answer)
        val up = "says the link is up"
        val lines = listOf(up, "could not be asked about the link", "has no answer about the link", up)
        assertEquals(lines, said())
        link.end()
        link.begin(link.dueMs)
        link.round(PodSignal.HEARD)
        assertEquals("and one for each link", lines + up, said())
    }

    // ── in the session ─────────────────────────────────────────────────────

    private val screen = PodScreen.Nav(0x15, PodDistance(120, PodUnit.METERS), 0, false, 0xFF, PodBottom.None)

    /** Ligar with the bike on and no route: the link is ready, and there was nothing to show since. Not [paired], the pod never said that it took its PIN. */
    private fun quiet(paired: Boolean = true): PodRig = PodRig(paired = paired).also { rig ->
        rig.pod.holdsIdleLink = true
        rig.pod.advertisesForMs = 30_000L
        rig.pod.answerPin = paired
        assertTrue(rig.connect(pin = "123456".takeUnless { paired }))
    }

    /** The bike is switched off, and Android says nothing of the link that ends. */
    private fun PodRig.goUntold() {
        pod.silentLoss()
        pod.ignitionOff()
    }

    /** Runs until the next question is asked. */
    private fun PodRig.untilAsked() {
        val before = pod.signalAts.size
        assertTrue(runUntil(3 * 60_000L) { pod.signalAts.size > before })
    }

    /** The same link once the phone has answered for the first time. */
    private fun heard(paired: Boolean = true): PodRig = quiet(paired).also { rig ->
        rig.untilAsked()
        rig.run(1_000)
    }

    @Test
    fun `a quiet link is asked about every two minutes for as long as it is up, and the pod is sent nothing for it`() {
        val rig = quiet()
        val ready = rig.clock.nowMs
        rig.run(1_000)
        val seen = rig.pod.received.size
        rig.run(60 * 60_000L)
        assertTrue(rig.ready() && rig.pod.linked)
        assertEquals(seen, rig.pod.received.size)
        assertEquals(ready + 2 * 60_000L, rig.pod.signalAts.first())
        val gaps = rig.pod.signalAts.zipWithNext { a, b -> b - a }
        assertTrue("$gaps", gaps.size >= 28 && gaps.all { it == 120_020L })
        assertEquals("one line for the hour", 1, rig.log.count { "the phone's radio" in it })
    }

    @Test
    fun `what is due on it is the next question, and then the end of the wait for its answer`() {
        val rig = quiet()
        val due = rig.clock.nowMs + 2 * 60_000L
        rig.pod.signal = null
        rig.run(1_000)
        assertEquals(due, rig.session.nextWakeMs())
        rig.run(due - rig.clock.nowMs)
        assertEquals(listOf(due), rig.pod.signalAts)
        assertEquals(due + 5_000L, rig.session.nextWakeMs())
        rig.run(5_000)
        assertEquals(due + 125_000L, rig.session.nextWakeMs())
    }

    @Test
    fun `an end that Android does not tell of is noticed at the second question, and the pod is looked for and linked to when it is switched on`() {
        for (into in listOf(0L, 60_000L, 119_000L)) {
            val rig = quiet()
            rig.run(into)
            repeat(3) { turn ->
                rig.run(10 * 60_000L)
                val off = rig.clock.nowMs
                rig.goUntold()
                assertTrue(rig.runUntil(5 * 60_000L) { !rig.ready() })
                val took = rig.clock.nowMs - off
                assertTrue("$into, $turn: $took ms", took in 130_000L..250_100L)
                assertEquals("looked for as with any pod at rest", PodState.STANDBY, rig.session.state)
                assertTrue(rig.runUntil(20_000) { rig.session.rest == PodRest.GONE })
                rig.run(40 * 60_000L)
                rig.pod.ignition()
                assertTrue("$into, $turn", rig.runUntil(31_000) { rig.ready() })
            }
            assertEquals("never by the search of a screen that waits", 0, rig.pod.scans)
            assertFalse(PodState.RETRY_WAIT in rig.recorder.states)
        }
    }

    @Test
    fun `a link the phone's radio knows nothing of is closed from this side too, and the log says why`() {
        val rig = heard()
        rig.pod.signal = PodSignal.NONE
        rig.untilAsked()
        rig.run(60_000)
        assertTrue("once is not enough", rig.ready() && rig.pod.linked)
        rig.untilAsked()
        rig.run(30)
        assertEquals("with the answer, and not at the end of the wait", PodState.STANDBY, rig.session.state)
        assertEquals(1 to false, rig.pod.localDisconnects to rig.pod.linked)
        assertEquals(1, rig.log.count { it.endsWith("pod: ending the link (no answer about it, 2 times in a row)") })
    }

    @Test
    fun `one question with no answer does not end a link that is good, however often that is`() {
        val rig = quiet()
        repeat(10) {
            rig.pod.signal = null
            rig.untilAsked()
            rig.run(PodQuietLink.ANSWER_MS)
            rig.pod.signal = PodSignal.HEARD
            rig.untilAsked()
            rig.run(1_000)
        }
        assertTrue(rig.ready() && rig.pod.linked)
        assertEquals(0, rig.pod.localDisconnects)
    }

    @Test
    fun `a phone whose radio never answers keeps its links, and only the Bluetooth ends them`() {
        for (silence in listOf(null, PodSignal.NONE)) {
            val rig = quiet()
            rig.pod.signal = silence
            rig.run(5 * 60 * 60_000L)
            assertTrue("$silence", rig.ready() && rig.pod.linked)
            assertEquals("$silence: said once", 1, rig.log.count { "has no answer about the link" in it })
            rig.pod.bluetoothOn = false
            assertTrue("$silence", rig.runUntil(PodQuietLink.EVERY_MS + PodQuietLink.ANSWER_MS) { rig.session.state == PodState.BLUETOOTH_OFF })
        }
    }

    @Test
    fun `a phone that answered of one link is taken at its word for the next`() {
        val rig = heard()
        rig.pod.dropByPod()
        rig.run(20)
        assertTrue(rig.runUntil(10_000) { rig.ready() })
        rig.run(1_000)
        rig.goUntold()
        assertTrue(rig.runUntil(PodQuietLink.MISSES * (PodQuietLink.EVERY_MS + PodQuietLink.ANSWER_MS) + 100) { !rig.ready() })
    }

    @Test
    fun `a question that Android does not take ends nothing, however many there are`() {
        val rig = quiet()
        rig.pod.signal = PodSignal.NOT_ASKED
        rig.run(60 * 60_000L)
        assertTrue(rig.ready() && rig.pod.linked)
        assertTrue("${rig.pod.signalAts.size}", rig.pod.signalAts.size in 29..30)
    }

    @Test
    fun `the answer about a link that is over is not the next one's`() {
        val rig = heard()
        rig.pod.signal = PodSignal.NONE
        rig.pod.signalDelayMs = 4_000L
        rig.untilAsked()
        rig.pod.dropByPod()
        assertTrue("another link, before the answer comes", rig.runUntil(3_500L) { rig.ready() && rig.pod.linked })
        rig.pod.signal = null
        rig.untilAsked()
        rig.run(PodQuietLink.ANSWER_MS)
        assertTrue("it would be the second of them", rig.ready() && rig.pod.linked)
        assertEquals(0, rig.pod.localDisconnects)
    }

    @Test
    fun `an answer that comes right behind the end of its link ends nothing more`() {
        val rig = heard()
        rig.pod.signal = null
        rig.untilAsked()
        rig.untilAsked()
        rig.pod.silentLoss()
        rig.session.onDisconnected(PodDropCause.POD)
        rig.session.onSignal(PodSignal.NONE)
        assertEquals("the pause after a link the pod ended", PodSession.RETRY_POD_MS, rig.session.nextWakeMs() - rig.clock.nowMs)
        assertFalse(rig.log.any { "pod: ending the link" in it })
    }

    @Test
    fun `nothing is asked with a route or a call, and one that begins while an answer is waited for is not cut by it, then or when it is over`() {
        for ((show, over) in listOf<Pair<PodRig.() -> Unit, PodRig.() -> Unit>>(
            { rig: PodRig -> rig.session.show(screen) } to { rig: PodRig -> rig.session.show(PodScreen.Clock) },
            { rig: PodRig -> rig.session.setCallRinging(true) } to { rig: PodRig -> rig.session.setCallRinging(false) },
        )) {
            val busy = quiet()
            busy.show()
            busy.run(10 * 60_000L)
            assertTrue(busy.ready() && busy.pod.signalAts.isEmpty())
            val rig = heard()
            rig.pod.signal = null
            rig.untilAsked()
            rig.untilAsked()
            rig.show()
            rig.run(10 * 60_000L)
            assertTrue(rig.ready() && rig.pod.linked)
            rig.over()
            rig.run(4_000)
            assertTrue("the pod has not ended it yet", rig.ready() && rig.pod.linked)
            assertEquals(3 to 0, rig.pod.signalAts.size to rig.pod.localDisconnects)
        }
        val rig = quiet()
        rig.run(5 * 60_000L)
        rig.session.show(screen)
        rig.run(200)
        assertArrayEquals("and the first screen goes at once", PodProtocol.screen(screen), rig.pod.screen)
    }

    @Test
    fun `a session that is not on asks nothing, before Ligar or after Desligar`() {
        val rig = PodRig(paired = true)
        rig.run(10 * 60_000L)
        assertTrue(rig.connect())
        rig.run(60_000)
        rig.session.stop()
        assertEquals(Long.MAX_VALUE, rig.session.nextWakeMs())
        rig.run(10 * 60_000L)
        assertEquals(PodState.IDLE, rig.session.state)
        assertTrue(rig.pod.signalAts.isEmpty())
    }

    @Test
    fun `the Bluetooth that went off with its broadcast lost is noticed on a quiet link too, and nothing is asked of it`() {
        val rig = quiet()
        // Nothing is on its way any more: a write that is never over ends a link by itself.
        rig.run(1_000)
        rig.pod.bluetoothOn = false
        rig.goUntold()
        assertTrue(rig.runUntil(PodQuietLink.EVERY_MS) { rig.session.state == PodState.BLUETOOTH_OFF })
        assertTrue(rig.pod.signalAts.isEmpty())
        assertFalse(rig.log.any { "pod: ending the link" in it })
        rig.pod.bluetoothOn = true
        rig.pod.ignition()
        assertTrue(rig.runUntil(15_000) { rig.ready() })
    }

    @Test
    fun `a pod not known to be paired goes back to its clock when its quiet link is gone, and shows no PIN for it`() {
        val rig = heard(paired = false)
        assertTrue(rig.session.pairingPresumed)
        val (connects, seen) = rig.pod.connectCalls to rig.pod.received.size
        rig.pod.silentLoss()
        rig.pod.advertisesForMs = null
        rig.pod.ignition()
        assertTrue(rig.runUntil(5 * 60_000L) { !rig.ready() })
        rig.run(60 * 60_000L)
        assertEquals(PodState.STANDBY to PodRest.CLOCK, rig.session.state to rig.session.rest)
        assertEquals("with no link of its own accord, and nothing sent", connects to seen, rig.pod.connectCalls to rig.pod.received.size)
        assertEquals(1, rig.recorder.pinAsks.size)
    }
}
