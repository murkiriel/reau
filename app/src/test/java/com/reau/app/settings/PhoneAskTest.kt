package com.reau.app.settings

import com.reau.app.phone.PhoneCalls
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The phone permissions of "Atender ligação pelo joystick" at Ligar (15/12/2026): the switch is on from the factory but the permissions were asked only when the rider turned it on by hand, so the
 * joystick's answer and end keys did nothing for him. Ligar asks in the dash mode while the switch is on and a permission is missing; the pod and the card never ask; a refusal puts the switch back off.
 */
class PhoneAskTest {
    private val answer = "android.permission.ANSWER_PHONE_CALLS"
    private val state = "android.permission.READ_PHONE_STATE"
    private val notifications = "android.permission.POST_NOTIFICATIONS"
    private val rider = REauSettings(answerCalls = true)

    private fun asks(card: Boolean = false, calls: Boolean = true, granted: Boolean = false, podVoice: Boolean = false, micGranted: Boolean = true) =
        StartAsks.permissions(34, card, true, true, true, podVoice = podVoice, microphoneGranted = micGranted, phoneCalls = calls, phoneGranted = granted)

    @Test
    fun `the two phone permissions are the ones the switch's own question asks`() {
        assertEquals(PhoneCalls.PERMISSIONS.toList(), StartAsks.PHONE)
        assertEquals(listOf(answer, state), StartAsks.PHONE)
    }

    @Test
    fun `Ligar asks for both with the switch on and the permissions missing`() {
        assertEquals(listOf(answer, state), asks())
    }

    @Test
    fun `Ligar asks for the phone after its other questions`() {
        assertEquals(
            listOf(notifications) + StartAsks.LOCATION + answer + state,
            StartAsks.permissions(34, false, false, false, false, phoneCalls = true, phoneGranted = false),
        )
        assertEquals(listOf("android.permission.RECORD_AUDIO", answer, state), asks(podVoice = true, micGranted = false))
    }

    @Test
    fun `Ligar asks nothing of the phone with the switch off or the permissions granted`() {
        assertEquals(emptyList<String>(), asks(calls = false))
        assertEquals(emptyList<String>(), asks(granted = true))
        assertEquals(emptyList<String>(), asks(calls = false, granted = true))
    }

    @Test
    fun `the card mode never asks for the phone`() {
        assertEquals(emptyList<String>(), asks(card = true))
    }

    @Test
    fun `the default asks nothing of the phone, so a caller that does not say keeps the old questions`() {
        assertEquals(emptyList<String>(), StartAsks.permissions(34, false, true, true, true))
        for (sdk in listOf(29, 32, 34)) for (n in listOf(false, true)) for (l in listOf(false, true)) for (known in listOf(false, true)) {
            assertEquals(StartAsks.permissions(sdk, false, n, l, known), StartAsks.permissions(sdk, false, n, l, known, phoneCalls = false, phoneGranted = false))
        }
    }

    @Test
    fun `not asked off the screen`() {
        assertEquals(emptyList<String>(), StartAsks.askable(asks(), onScreen = false))
        assertEquals(listOf(answer, state), StartAsks.askable(asks(), onScreen = true))
    }

    @Test
    fun `only the dash mode with the switch on wants the phone`() {
        assertTrue(PhoneAsk.wanted(rider, debugBuild = true))
        assertTrue(PhoneAsk.wanted(rider, debugBuild = false))
        assertFalse("the switch is off", PhoneAsk.wanted(rider.copy(answerCalls = false), debugBuild = true))
        assertFalse("the Tripper Pod has no joystick", PhoneAsk.wanted(rider.copy(tripperPod = true), debugBuild = true))
        assertFalse("a release has the pod too, which has no joystick", PhoneAsk.wanted(rider.copy(tripperPod = true), debugBuild = false))
    }

    @Test
    fun `the card mode reads no settings for the phone`() {
        var reads = 0
        assertFalse(PhoneAsk.wantedBy(card = true, debugBuild = true) { reads++; rider })
        assertEquals(0, reads)
        assertTrue(PhoneAsk.wantedBy(card = false, debugBuild = true) { reads++; rider })
        assertEquals(1, reads)
    }

    @Test
    fun `the answer of Ligar is the rider's word on both permissions`() {
        assertEquals(true, PhoneAsk.grantedIn(mapOf(answer to true, state to true)))
        assertEquals(false, PhoneAsk.grantedIn(mapOf(answer to true, state to false)))
        assertEquals(false, PhoneAsk.grantedIn(mapOf(answer to false, state to false)))
        assertNull("not asked", PhoneAsk.grantedIn(mapOf(notifications to false)))
        assertNull("a window closed with no answer", PhoneAsk.grantedIn(emptyMap()))
    }

    @Test
    fun `a refusal puts the switch back off and keeps everything else, and the next Ligar asks no more`() {
        val saved = rider.copy(tripperPod = false, detailedLog = true, gemini = true)
        assertEquals(saved, PhoneAsk.afterStartAnswer(saved, granted = true))
        val after = PhoneAsk.afterStartAnswer(saved, granted = false)
        assertEquals(saved.copy(answerCalls = false), after)
        assertFalse(PhoneAsk.wanted(after, debugBuild = true))
        assertEquals(emptyList<String>(), asks(calls = PhoneAsk.wanted(after, debugBuild = true)))
    }

    @Test
    fun `the phone permissions do not open the app's page when Android refuses with no window`() {
        val limit = com.reau.app.ui.AlertRoute.WINDOW_MIN_MS
        assertFalse(StartAsks.openAppPageAfter(mapOf(answer to false, state to false), 5, openedBefore = false))
        assertFalse(StartAsks.openAppPageAfter(mapOf(notifications to true, answer to false, state to true), 5, openedBefore = false))
        assertTrue("another refusal in the same window still does", StartAsks.openAppPageAfter(mapOf(notifications to false, answer to false, state to false), 5, openedBefore = false))
        assertFalse(StartAsks.openAppPageAfter(mapOf(notifications to false, answer to false), limit, openedBefore = false))
    }

    @Test
    fun `the ride log says the state of the permissions and the switch, nothing else`() {
        assertEquals("phone permissions: granted", PhoneAsk.line(answerCalls = true, granted = true))
        assertEquals("phone permissions: granted", PhoneAsk.line(answerCalls = false, granted = true))
        assertTrue(PhoneAsk.line(answerCalls = true, granted = false).startsWith("phone permissions: missing (answer calls on"))
        assertEquals("phone permissions: missing (answer calls off)", PhoneAsk.line(answerCalls = false, granted = false))
    }
}
