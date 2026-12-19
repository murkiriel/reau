package com.reau.app.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The microphone permission of the assistant's voice switch (the pod's E2): asked only when the switch goes from off to on without the permission, the same whether the Tripper Pod or the dash is
 * the panel, and a refusal puts the switch back off and changes nothing else.
 */
class MicrophoneAskTest {
    private val off = REauSettings(gemini = false)
    private val on = REauSettings(gemini = true)

    @Test
    fun `turning the switch on without the permission asks for it`() {
        assertTrue(MicrophoneAsk.needed(off, on, granted = false))
    }

    @Test
    fun `nothing is asked when the permission is already there`() {
        assertFalse(MicrophoneAsk.needed(off, on, granted = true))
    }

    @Test
    fun `nothing is asked when the switch is not turned on now`() {
        assertFalse("already on", MicrophoneAsk.needed(on, on, granted = false))
        assertFalse("turned off", MicrophoneAsk.needed(on, off, granted = false))
        assertFalse("off and off", MicrophoneAsk.needed(off, off, granted = false))
    }

    @Test
    fun `another setting changing with the switch on asks nothing`() {
        assertFalse(MicrophoneAsk.needed(on, on.copy(detailedLog = !on.detailedLog), granted = false))
        assertFalse(MicrophoneAsk.needed(on, on.copy(tripperPod = true), granted = false))
    }

    @Test
    fun `the pod and the dash ask alike`() {
        for (pod in listOf(false, true)) {
            val before = off.copy(tripperPod = pod)
            val after = on.copy(tripperPod = pod)
            assertTrue("pod=$pod", MicrophoneAsk.needed(before, after, granted = false))
            assertFalse("pod=$pod", MicrophoneAsk.needed(before, after, granted = true))
            assertFalse("pod=$pod", MicrophoneAsk.needed(after, after, granted = false))
        }
    }

    @Test
    fun `a refusal puts the switch back off and keeps everything else`() {
        val rider = on.copy(tripperPod = true, detailedLog = true, answerCalls = true)
        val back = MicrophoneAsk.afterRefusal(rider)
        assertFalse(back.gemini)
        assertEquals(rider.copy(gemini = false), back)
        assertEquals("a refusal when it is off already changes nothing", off, MicrophoneAsk.afterRefusal(off))
    }

    @Test
    fun `after the refusal turning the switch on asks again`() {
        val back = MicrophoneAsk.afterRefusal(on)
        assertTrue(MicrophoneAsk.needed(back, on, granted = false))
    }

    @Test
    fun `Ligar wants the microphone only when the pod is the panel in use and the voice is on`() {
        assertTrue(MicrophoneAsk.podVoiceWanted(on.copy(tripperPod = true), debugBuild = true))
        assertFalse("the dash", MicrophoneAsk.podVoiceWanted(on.copy(tripperPod = false), debugBuild = true))
        assertFalse("the voice is off", MicrophoneAsk.podVoiceWanted(off.copy(tripperPod = true), debugBuild = true))
        assertTrue("a release has the pod too", MicrophoneAsk.podVoiceWanted(on.copy(tripperPod = true), debugBuild = false))
        assertFalse("a release with the dash", MicrophoneAsk.podVoiceWanted(on.copy(tripperPod = false), debugBuild = false))
    }

    @Test
    fun `the answer of Ligar's question changes nothing when granted and puts the voice off when refused`() {
        val rider = on.copy(tripperPod = true, detailedLog = true)
        assertEquals(rider, MicrophoneAsk.afterStartAnswer(rider, granted = true))
        assertEquals(rider.copy(gemini = false), MicrophoneAsk.afterStartAnswer(rider, granted = false))
    }

    @Test
    fun `Ligar reads the settings for the pod's microphone in every build, and the dash mode does not want it`() {
        var reads = 0
        val load = { reads++; on.copy(tripperPod = true) }
        assertTrue("a release", MicrophoneAsk.podVoiceWantedBy(debugBuild = false, load = load))
        assertEquals("a release reads them once", 1, reads)
        assertTrue("the debug build", MicrophoneAsk.podVoiceWantedBy(debugBuild = true, load = load))
        assertEquals(2, reads)
        assertFalse("the dash chosen in a release", MicrophoneAsk.podVoiceWantedBy(debugBuild = false) { on.copy(tripperPod = false) })
        assertFalse("the dash chosen in that build", MicrophoneAsk.podVoiceWantedBy(debugBuild = true) { on.copy(tripperPod = false) })
        assertFalse("the voice off", MicrophoneAsk.podVoiceWantedBy(debugBuild = true) { off.copy(tripperPod = true) })
    }

    @Test
    fun `a refusal at Ligar puts the voice back off so the projection starts without it, and the next Ligar asks no more`() {
        val rider = on.copy(tripperPod = true)
        assertTrue(MicrophoneAsk.podVoiceWanted(rider, debugBuild = true))
        val after = MicrophoneAsk.afterRefusal(rider)
        assertFalse(after.gemini)
        assertFalse("no more asking while the switch is off", MicrophoneAsk.podVoiceWanted(after, debugBuild = true))
    }
}
