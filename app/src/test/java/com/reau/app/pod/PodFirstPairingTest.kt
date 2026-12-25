package com.reau.app.pod

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The first pairing among several devices that offer the pod's service (23/12/2026): the address is kept only once the device took the PIN it shows; until then it is a candidate, and one that
 * fails is forgotten and goes to the end of the line while the search goes on. A pod already kept is looked for alone, as always.
 */
class PodFirstPairingTest {
    private val wrong = TownDevice(townAddress(1), "RE_1234")
    private val pod = TownDevice(townAddress(2), "RE_DISP")
    private val nameless = TownDevice(townAddress(3), null)

    @Test
    fun `nothing is kept before the PIN is taken, and the pod is kept as paired at that moment`() {
        val rig = TownRig(pod)
        rig.session.start()
        assertTrue(rig.pinOf(pod))
        assertNull("connected, the PIN on its screen: still a candidate", rig.store.address)
        assertTrue(rig.session.submitPin("123456"))
        assertTrue(rig.runUntil { rig.session.state == PodState.READY })
        assertEquals(pod.address, rig.store.address)
        assertTrue(rig.store.paired)
    }

    @Test
    fun `the wrong device first, whose PIN nobody can type - the search goes on by itself and finds the pod`() {
        pod.advertising = false
        val rig = TownRig(wrong, pod)
        rig.session.start()
        assertTrue(rig.pinOf(wrong))
        pod.advertising = true
        assertTrue("after the two minutes of the wrong one's PIN", rig.pinOf(pod, 140_000))
        assertNull(rig.store.address)
        assertNull("the search never ended", rig.session.failure)
        rig.session.submitPin("123456")
        assertTrue(rig.runUntil { rig.session.state == PodState.READY })
        assertEquals(pod.address, rig.store.address)
        assertEquals(listOf(wrong.address, pod.address), rig.town.connects)
    }

    @Test
    fun `a wrong device that drops the link twice, or never comes up, gives its place to the next one`() {
        for ((tries, break_) in listOf<Pair<Int, (TownDevice) -> Unit>>(2 to { it.dropAfterMs = 100 }, 2 to { it.dropAfterMs = 2_000 }, 1 to { it.refuses = true })) {
            val bad = TownDevice(townAddress(1), "RE_1234").also(break_)
            val good = TownDevice(townAddress(3), null)
            val rig = TownRig(bad, good)
            rig.session.start()
            assertTrue(rig.pinOf(good))
            assertEquals(List(tries) { bad.address } + good.address, rig.town.connects)
            assertNull(rig.store.address)
        }
    }

    @Test
    fun `a pod with no RE_DISP name is paired with, alone or beside a wrong device`() {
        val alone = TownRig(nameless)
        alone.session.start()
        assertTrue(alone.pinOf(nameless))
        alone.session.submitPin("123456")
        assertTrue(alone.runUntil { alone.session.state == PodState.READY })
        assertEquals(nameless.address, alone.store.address)
        val other = TownDevice(townAddress(4), null)
        val rig = TownRig(wrong, other)
        rig.session.start()
        assertTrue(rig.pinOf(wrong))
        assertTrue(rig.pinOf(other, 140_000))
        rig.session.submitPin("123456")
        assertTrue(rig.runUntil { rig.session.state == PodState.READY })
        assertEquals(other.address, rig.store.address)
    }

    @Test
    fun `the pod that dropped a link is tried again even when it is the only one, and keeps its preference by name`() {
        pod.dropAfterMs = 1_000
        val rig = TownRig(wrong, pod)
        rig.session.start()
        assertTrue(rig.runUntil { pod.links == 1 && rig.town.connected == null })
        pod.dropAfterMs = null
        assertTrue(rig.pinOf(pod))
        assertEquals("the wrong one was never tried", listOf(pod.address, pod.address), rig.town.connects)
        rig.run(20_000)
        rig.session.submitPin("123456")
        assertTrue(rig.runUntil { rig.session.state == PodState.READY })
    }

    @Test
    fun `a pod with a weak signal is connected to again directly, once, with no scan and nothing kept`() {
        // In the handshake, and with the PIN on its screen; it does not advertise after the drop, so only the direct try finds it.
        for (after in listOf(100L, 5_000L)) {
            val weak = TownDevice(townAddress(5), null).also { it.dropAfterMs = after }
            val rig = TownRig(weak)
            rig.session.start()
            assertTrue(rig.runUntil { weak.links == 1 && rig.town.connected == null })
            weak.dropAfterMs = null
            val states = rig.recorder.states.size
            assertTrue(rig.pinOf(weak))
            assertFalse("no scan in between", PodState.SCANNING in rig.recorder.states.drop(states))
            assertNull(rig.store.address)
            rig.session.submitPin("123456")
            assertTrue(rig.runUntil { rig.session.state == PodState.READY })
            assertEquals(weak.address, rig.store.address)
        }
    }

    @Test
    fun `a device that dropped the link too long after it was found goes behind the others at once`() {
        wrong.dropAfterMs = PodGatt.FOUND_VALID_MS + 1_000
        val rig = TownRig(wrong, nameless)
        rig.session.start()
        assertTrue(rig.pinOf(wrong))
        assertTrue(rig.pinOf(nameless))
        assertEquals(listOf(wrong.address, nameless.address), rig.town.connects)
    }

    @Test
    fun `the direct try is given again after a link that became ready`() {
        nameless.answersPin = false
        nameless.dropAfterMs = 100
        val rig = TownRig(nameless, wrong)
        rig.session.start()
        assertTrue(rig.runUntil { nameless.links == 1 && rig.town.connected == null })
        nameless.dropAfterMs = null
        assertTrue(rig.pinOf(nameless))
        rig.session.submitPin("123456")
        assertTrue(rig.runUntil { rig.session.state == PodState.READY })
        rig.town.drop()
        assertTrue(rig.pinOf(nameless))
        rig.town.drop()
        rig.run(100)
        assertTrue(rig.pinOf(nameless))
        assertEquals("the wrong one was never tried", List(4) { nameless.address }, rig.town.connects)
    }

    @Test
    fun `the Bluetooth turned off and on after a PIN that failed starts a new search, which does not end for that PIN`() {
        val rig = TownRig(pod)
        rig.session.start()
        assertTrue(rig.pinOf(pod))
        pod.advertising = false
        repeat(3) { rig.session.submitPin("999999"); rig.run(100) }
        assertEquals(PodState.SCANNING, rig.session.state)
        rig.session.bluetoothChanged(false)
        rig.session.bluetoothChanged(true)
        rig.run(20_000)
        assertNull("the window with no device ends nothing", rig.session.failure)
        pod.advertising = true
        assertTrue("and the pod is asked its PIN again", rig.pinOf(pod))
        rig.session.submitPin("123456")
        assertTrue(rig.runUntil { rig.session.state == PodState.READY })
    }

    @Test
    fun `a PIN refused and typed again right pairs on the same link`() {
        val rig = TownRig(pod, wrong)
        rig.session.start()
        assertTrue(rig.pinOf(pod))
        rig.session.submitPin("999999")
        rig.run(500)
        assertTrue(rig.askedForPin())
        assertNull(rig.store.address)
        rig.session.submitPin("123456")
        assertTrue(rig.runUntil { rig.session.state == PodState.READY })
        assertEquals(1, pod.links)
        assertEquals(pod.address, rig.store.address)
        assertTrue(rig.store.paired)
    }

    @Test
    fun `three wrong PINs with no other device near end the search with the same reason as before, and a new Ligar takes the pod again`() {
        val rig = TownRig(pod)
        rig.session.start()
        assertTrue(rig.pinOf(pod))
        repeat(3) { rig.session.submitPin("999999"); rig.run(100) }
        assertTrue(rig.runUntil(20_000) { rig.session.state == PodState.GAVE_UP })
        assertEquals(PodFailure.PIN_REFUSED, rig.session.failure)
        assertEquals("not asked again by itself", 1, pod.links)
        assertFalse(rig.store.hasPod)
        rig.session.start()
        assertTrue(rig.pinOf(pod))
        rig.session.submitPin("123456")
        assertTrue(rig.runUntil { rig.session.state == PodState.READY })
    }

    @Test
    fun `a PIN nobody typed, with no other device near, ends the search as before`() {
        val rig = TownRig(pod)
        rig.session.start()
        assertTrue(rig.pinOf(pod))
        assertTrue(rig.runUntil(140_000) { rig.session.state == PodState.GAVE_UP })
        assertEquals(PodFailure.PIN_TIMEOUT, rig.session.failure)
        assertEquals(1, pod.links)
    }

    @Test
    fun `the one whose PIN failed is at the end of the line, not out of it - it is asked again after another one was tried and failed`() {
        val rig = TownRig(nameless, wrong)
        rig.session.start()
        assertTrue(rig.pinOf(nameless))
        wrong.dropAfterMs = 100
        assertTrue(rig.runUntil(140_000) { wrong.links == 1 })
        wrong.advertising = false
        assertTrue(rig.pinOf(nameless))
        rig.session.submitPin("123456")
        assertTrue(rig.runUntil { rig.session.state == PodState.READY })
        assertEquals(nameless.address, rig.store.address)
    }

    @Test
    fun `the process that dies in the middle leaves nothing behind, and the next opening finds the pod`() {
        pod.advertising = false
        val before = TownRig(wrong, pod)
        before.session.start()
        assertTrue(before.pinOf(wrong))
        // No stop, no goodbye: only the preferences are left.
        assertTrue(before.prefs.map.isEmpty())
        pod.advertising = true
        val after = TownRig(wrong, pod, prefs = before.prefs)
        after.session.start()
        assertTrue(after.pinOf(pod))
        assertEquals(listOf(pod.address), after.town.connects)
    }

    @Test
    fun `a pod that never answers the PIN works as before and is not kept, since nothing proved it`() {
        nameless.answersPin = false
        val rig = TownRig(nameless)
        rig.session.start()
        assertTrue(rig.pinOf(nameless))
        rig.session.submitPin("123456")
        assertTrue(rig.runUntil { rig.session.state == PodState.READY })
        assertEquals(listOf(false), rig.recorder.pairedConfirmed)
        assertFalse(rig.store.hasPod)
        rig.town.drop()
        assertTrue("and it is found again", rig.pinOf(nameless))
    }

    // ---- The PIN answered after the 3 s ----

    /** Gives [device] its PIN and runs past the 3 s, to a link that is ready on a presumption. */
    private fun presumed(rig: TownRig, device: TownDevice, pin: String = "123456") {
        rig.session.start()
        assertTrue(rig.pinOf(device))
        assertTrue(rig.session.submitPin(pin))
        assertTrue(rig.runUntil { rig.session.state == PodState.READY })
        assertTrue(rig.session.pairingPresumed)
        assertFalse(rig.store.hasPod)
    }

    @Test
    fun `a confirmation that comes after the 3 s keeps the pod as paired, and the next link resumes`() {
        // Ready before the answer, and the answer still in the handshake's tail.
        for (delay in listOf(8_000L, PodSession.PIN_REPLY_MS + 100)) {
            val slow = TownDevice(townAddress(5), null).also { it.pinAnswerDelayMs = delay }
            val rig = TownRig(slow, wrong)
            rig.session.start()
            assertTrue(rig.pinOf(slow))
            rig.session.submitPin("123456")
            assertTrue(rig.runUntil { rig.recorder.pairedConfirmed.size == 2 && rig.session.state == PodState.READY })
            assertEquals(listOf(false, true), rig.recorder.pairedConfirmed)
            assertEquals(slow.address, rig.store.address)
            assertTrue(rig.store.paired)
            assertTrue(rig.session.paired)
            assertFalse(rig.session.pairingPresumed)
            assertEquals("no second link for it", 1, slow.links)
            rig.town.drop()
            assertTrue(rig.runUntil { slow.links == 2 && rig.session.state == PodState.READY })
            assertEquals("resumed, not asked again", 1, rig.recorder.pinAsks.size)
        }
    }

    @Test
    fun `a refusal that comes after the 3 s keeps nothing, not even with a yes after it`() {
        nameless.pinAnswerDelayMs = 8_000
        val rig = TownRig(nameless)
        presumed(rig, nameless, "999999")
        rig.run(10_000)
        assertFalse(rig.store.hasPod)
        assertFalse(rig.session.paired)
        assertEquals(listOf(false), rig.recorder.pairedConfirmed)
        rig.session.onReceived(PodProtocol.seal(byteArrayOf(PodProtocol.RX_AUTH.toByte(), 1)))
        assertFalse(rig.store.hasPod)
    }

    @Test
    fun `a link lost before the late confirmation keeps nothing, and no answer outlives its link`() {
        nameless.pinAnswerDelayMs = 8_000
        val rig = TownRig(nameless)
        presumed(rig, nameless)
        rig.town.drop()
        assertTrue(rig.pinOf(nameless))
        rig.session.onReceived(PodProtocol.seal(byteArrayOf(PodProtocol.RX_AUTH.toByte(), 1)))
        assertFalse(rig.store.hasPod)
        assertTrue("the PIN is asked and not yet sent: nothing was answered", rig.askedForPin())
    }

    // ---- The device the rider leaves at its PIN screen (Desligar, then Ligar) ----

    /** A first run that reaches [left]'s PIN screen and is switched off there; then a new Ligar over the same phone. */
    private fun leftThenAgain(left: TownDevice, vararg devices: TownDevice): TownRig {
        val before = TownRig(*devices)
        before.session.start()
        assertTrue(before.pinOf(left))
        before.run(20_000)
        before.session.stop()
        return TownRig(*devices, prefs = before.prefs, clock = before.clock, left = before.left).also { it.session.start() }
    }

    @Test
    fun `the device left at its PIN screen gives its place to the pod that only shows later`() {
        pod.advertising = false
        val rig = leftThenAgain(wrong, wrong, pod)
        rig.run(30_000)
        assertTrue("the wrong one is not taken meanwhile", rig.town.connects.isEmpty())
        pod.advertising = true
        assertTrue(rig.pinOf(pod, 10_000))
        assertEquals(listOf(pod.address), rig.town.connects)
    }

    @Test
    fun `with both around the other one is taken at once, even when neither has a pod's name`() {
        val other = TownDevice(townAddress(4), null)
        val before = TownRig(nameless, other)
        other.advertising = false
        before.session.start()
        assertTrue(before.pinOf(nameless))
        before.session.stop()
        other.advertising = true
        val rig = TownRig(nameless, other, prefs = before.prefs, clock = before.clock, left = before.left)
        rig.session.start()
        assertTrue(rig.pinOf(other, 5_000))
        assertEquals(listOf(other.address), rig.town.connects)
    }

    @Test
    fun `the pod alone, switched off at its PIN screen, is taken in the first window after the wait for another`() {
        val rig = leftThenAgain(pod, pod)
        rig.run(PodGatt.OTHERS_GRACE_MS - 500)
        assertTrue("it waits for another one first", rig.town.connects.isEmpty())
        assertTrue(rig.pinOf(pod, 2_000))
        rig.session.submitPin("123456")
        assertTrue(rig.runUntil { rig.session.state == PodState.READY })
        assertEquals(pod.address, rig.store.address)
    }

    @Test
    fun `two named as a pod - the one not left goes first, and a device with no pod's name does not pass the one left`() {
        val second = TownDevice(townAddress(6), "RE_DISP")
        second.advertising = false
        val before = TownRig(pod, second)
        before.session.start()
        assertTrue(before.pinOf(pod))
        before.session.stop()
        second.advertising = true
        val rig = TownRig(pod, second, prefs = before.prefs, clock = before.clock, left = before.left)
        rig.session.start()
        assertTrue(rig.pinOf(second, 2_000))
        assertEquals(listOf(second.address), rig.town.connects)
        val beside = leftThenAgain(pod, nameless.also { it.advertising = false }, pod)
        nameless.advertising = true
        assertTrue(beside.pinOf(pod, 5_000))
        assertEquals(listOf(pod.address), beside.town.connects)
    }

    @Test
    fun `the one left is also behind another named as a pod that dropped a link, which waits its turn too`() {
        val p = PodGatt.ScanPicker<String>()
        p.failed("other", atPin = false)
        p.left("mine", 0)
        assertEquals("other", window(p, "mine" to "RE_DISP", "other" to "RE_DISP"))
        assertEquals("alone, the one left is taken", "mine", window(p, "mine" to "RE_DISP", "o1" to null))
    }

    @Test
    fun `the only device with no pod's name is tried again after the hold, and pairs`() {
        val rig = leftThenAgain(nameless, nameless)
        rig.run(PodGatt.LEFT_HOLD_MS - 1_000)
        assertTrue(rig.town.connects.isEmpty())
        assertNull(rig.session.failure)
        assertTrue(rig.pinOf(nameless, 30_000))
        rig.session.submitPin("123456")
        assertTrue(rig.runUntil { rig.session.state == PodState.READY })
        assertEquals(nameless.address, rig.store.address)
    }

    @Test
    fun `a name that shows late counts from then on, for the one left`() {
        val late = TownDevice(townAddress(7), null)
        val rig = leftThenAgain(late, late)
        rig.run(5_000)
        assertTrue(rig.town.connects.isEmpty())
        late.name = "RE_DISP"
        assertTrue(rig.pinOf(late, 5_000))
    }

    @Test
    fun `a pod switched off after the PIN screen, or one kept, is not left aside`() {
        // Never answered the PIN and works on a presumption: a new Ligar takes it at once.
        nameless.answersPin = false
        val first = TownRig(nameless)
        first.session.start()
        assertTrue(first.pinOf(nameless))
        first.session.submitPin("123456")
        assertTrue(first.runUntil { first.session.state == PodState.READY })
        first.session.stop()
        val again = TownRig(nameless, clock = first.clock, left = first.left)
        again.session.start()
        assertTrue(again.pinOf(nameless, 5_000))
        // Kept and not paired, switched off at its PIN screen.
        val kept = TownRig(wrong, pod, nameless, prefs = kept(paired = false))
        kept.session.start()
        assertTrue(kept.pinOf(nameless))
        kept.session.stop()
        val after = TownRig(nameless, prefs = kept.prefs, clock = kept.clock, left = kept.left)
        after.session.start()
        assertTrue(after.pinOf(nameless, 5_000))
    }

    // ---- A pod kept from before ----

    private fun kept(paired: Boolean) = TownRig(wrong, pod, nameless).prefs.also { prefs ->
        PodStore(prefs).run { remember(nameless.address); if (paired) markPaired() }
    }

    @Test
    fun `a paired pod is looked for alone and resumed, whatever is around it`() {
        val rig = TownRig(wrong, pod, nameless, prefs = kept(paired = true))
        rig.session.start()
        assertTrue(rig.runUntil { rig.session.state == PodState.READY })
        assertEquals(listOf(nameless.address), rig.town.connects)
        assertEquals(0x21 to 0, nameless.received.first().let { it.opcode to it.second })
        assertTrue(rig.recorder.pinAsks.isEmpty())
        rig.town.drop()
        assertTrue(rig.runUntil { nameless.links == 2 && rig.session.state == PodState.READY })
        assertEquals("the same address, never forgotten", nameless.address, rig.store.address)
    }

    @Test
    fun `a pod kept and not paired is still the only one looked for, and its PIN that fails ends the search at once, as before`() {
        val rig = TownRig(wrong, pod, nameless, prefs = kept(paired = false))
        rig.session.start()
        assertTrue(rig.pinOf(nameless))
        repeat(3) { rig.session.submitPin("999999"); rig.run(100) }
        assertEquals(PodState.GAVE_UP, rig.session.state)
        assertEquals(PodFailure.PIN_REFUSED, rig.session.failure)
        assertEquals(nameless.address, rig.store.address)
        assertEquals(listOf(nameless.address), rig.town.connects)
    }

    // ---- The line of the candidates ----

    private val grace = PodGatt.OTHERS_GRACE_MS

    private fun window(p: PodGatt.ScanPicker<String>, vararg seen: Pair<String, String?>): String? {
        p.newWindow()
        for ((key, name) in seen) p.offer(key, name, key, 0)
        return p.chosen(grace)?.key
    }

    @Test
    fun `the line - names of a pod first, fewer drops first, a PIN that failed last of all`() {
        val p = PodGatt.ScanPicker<String>()
        assertEquals("n1", window(p, "o1" to null, "n1" to "RE_DISP", "n2" to "RE_DISP"))
        p.failed("n1", atPin = false)
        assertEquals("the other named one, at once", "n2", window(p, "n1" to "RE_DISP", "n2" to "RE_DISP"))
        assertEquals("a drop does not take the name's preference away", "n1", window(p, "o1" to null, "n1" to "RE_DISP"))
        p.failed("o1", atPin = false)
        assertEquals("o2", window(p, "o1" to null, "o2" to null))
        p.failed("o2", atPin = false)
        p.failed("o2", atPin = false)
        assertEquals("o1", window(p, "o2" to null, "o1" to null))
        p.failed("n1", atPin = true)
        p.trying("x")
        assertEquals("a PIN that failed goes behind the ones with no name", "o1", window(p, "n1" to "RE_DISP", "o1" to null))
        assertEquals("n1", window(p, "n1" to "RE_DISP"))
    }

    @Test
    fun `a device that failed waits the three seconds for another one, and after its PIN failed it is not taken until another one is tried`() {
        val p = PodGatt.ScanPicker<String>()
        p.failed("n1", atPin = false)
        p.newWindow()
        assertTrue("it starts the wait", p.offer("n1", "RE_DISP", "n1", 1_000))
        assertNull(p.chosen(1_000 + grace - 1))
        assertEquals("n1", p.chosen(1_000 + grace)?.key)
        p.failed("n1", atPin = true)
        assertNull("not in this window nor in the next", window(p, "n1" to "RE_DISP"))
        assertEquals("o1", window(p, "n1" to "RE_DISP", "o1" to null))
        p.trying("o1")
        assertEquals("n1", window(p, "n1" to "RE_DISP"))
        p.failed("n1", atPin = true)
        p.newSearch()
        p.newWindow()
        p.offer("n1", "RE_DISP", "n1", 0)
        assertEquals("a new Ligar starts from zero", "n1", p.chosen(0)?.key)
    }
}
