package com.reau.app.service

import android.net.wifi.WifiManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** The phone's Wi-Fi radio as Android's broadcast tells it, on its way to the projection that runs. */
class WifiRadioTest {
    private val heard = mutableListOf<Boolean>()

    @After
    fun tearDown() {
        WifiRadio.listener = null
        WifiRadio.read(true)
    }

    @Test
    fun `the screens' flow follows what is heard with no projection listening, and a state that says nothing leaves it`() {
        WifiRadio.heard(false)
        assertEquals(false, WifiRadio.radioOn.value)
        WifiRadio.heard(null)
        assertEquals("coming up says nothing yet", false, WifiRadio.radioOn.value)
        WifiRadio.heard(true)
        assertEquals(true, WifiRadio.radioOn.value)
    }

    @Test
    fun `with a projection listening the flow follows too, and the listener hears the same words`() {
        WifiRadio.listener = { heard += it }
        WifiRadio.heard(false)
        assertEquals(false, WifiRadio.radioOn.value)
        WifiRadio.heard(null)
        assertEquals(false, WifiRadio.radioOn.value)
        WifiRadio.heard(true)
        assertEquals(true, WifiRadio.radioOn.value)
        assertEquals(listOf(false, true), heard)
    }

    @Test
    fun `back from the Wi-Fi panel the radio still coming up counts as on, and disabled, disabling and unknown as off`() {
        assertEquals(true, WifiRadio.readOn(WifiManager.WIFI_STATE_ENABLED))
        assertEquals(true, WifiRadio.readOn(WifiManager.WIFI_STATE_ENABLING))
        assertEquals(false, WifiRadio.readOn(WifiManager.WIFI_STATE_DISABLED))
        assertEquals(false, WifiRadio.readOn(WifiManager.WIFI_STATE_DISABLING))
        assertEquals(false, WifiRadio.readOn(WifiManager.WIFI_STATE_UNKNOWN))
    }

    @Test
    fun `what the screen reads from Android moves the flow and never the projection's listener`() {
        WifiRadio.listener = { heard += it }
        WifiRadio.read(false)
        assertEquals(false, WifiRadio.radioOn.value)
        assertEquals(emptyList<Boolean>(), heard)
    }

    @Test
    fun `enabled is on, disabled and disabling are off, and coming up or unknown say nothing yet`() {
        assertEquals(true, WifiRadio.of(WifiManager.WIFI_STATE_ENABLED))
        assertEquals(false, WifiRadio.of(WifiManager.WIFI_STATE_DISABLED))
        assertEquals("off from the moment it starts going down", false, WifiRadio.of(WifiManager.WIFI_STATE_DISABLING))
        assertNull("the enabled that follows says it", WifiRadio.of(WifiManager.WIFI_STATE_ENABLING))
        assertNull(WifiRadio.of(WifiManager.WIFI_STATE_UNKNOWN))
        assertNull(WifiRadio.of(-1))
    }

    @Test
    fun `what is heard reaches the listener, and a state that says nothing does not`() {
        WifiRadio.listener = { heard += it }
        WifiRadio.heard(false)
        WifiRadio.heard(null)
        WifiRadio.heard(true)
        assertEquals(listOf(false, true), heard)
    }

    @Test
    fun `with no projection listening, nothing happens`() {
        WifiRadio.heard(true)
        assertEquals(emptyList<Boolean>(), heard)
    }

    private fun pauses() = CoroutineScope(Dispatchers.Unconfined).launch { WifiRadio.pause(60_000) }

    @Test
    fun `a pause ends as the radio comes on again, and by nothing else that is heard or read of it`() {
        WifiRadio.heard(true)
        val pause = pauses()
        WifiRadio.heard(true)
        assertTrue("it was on already", pause.isActive)
        WifiRadio.heard(false)
        WifiRadio.heard(null)
        WifiRadio.read(true)
        assertTrue("what the screens read also says on while it is coming up", pause.isActive)
        WifiRadio.heard(true)
        assertFalse(pause.isActive)
    }

    @Test
    fun `a pause that begins with the radio off ends too as it comes on, and the next one lasts its time`() {
        WifiRadio.heard(false)
        val pause = pauses()
        WifiRadio.heard(true)
        assertFalse(pause.isActive)
        val next = pauses()
        WifiRadio.heard(true)
        assertTrue(next.isActive)
        next.cancel()
    }

    @Test
    fun `a pause that nothing cuts short ends by itself`() {
        WifiRadio.heard(true)
        runBlocking { WifiRadio.pause(1) }
    }

    @Test
    fun `a projection going away late gives back only its own listener`() {
        val old: (Boolean) -> Unit = { heard += it }
        val next: (Boolean) -> Unit = { heard += !it }
        WifiRadio.listener = old
        WifiRadio.listener = next
        WifiRadio.release(old)
        assertSame(next, WifiRadio.listener)
        WifiRadio.heard(true)
        assertEquals(listOf(false), heard)
        WifiRadio.release(next)
        assertNull(WifiRadio.listener)
    }
}
