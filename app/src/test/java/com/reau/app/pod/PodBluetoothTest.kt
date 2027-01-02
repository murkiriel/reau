package com.reau.app.pod

import android.bluetooth.BluetoothAdapter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** When Ligar asks Android's window to turn the Bluetooth on, and how the system's state numbers are read. */
class PodBluetoothTest {
    @Test
    fun `Ligar asks only in the pod mode, with an adapter that is off`() {
        assertTrue("pod, off", PodBluetooth.askWanted(pod = true, adapterPresent = true, enabled = false))
        assertFalse("the dash mode never asks, off or not", PodBluetooth.askWanted(pod = false, adapterPresent = true, enabled = false))
        assertFalse("on: nothing to ask", PodBluetooth.askWanted(pod = true, adapterPresent = true, enabled = true))
        assertFalse("no adapter: nothing to turn on", PodBluetooth.askWanted(pod = true, adapterPresent = false, enabled = false))
        assertFalse("none of it", PodBluetooth.askWanted(pod = false, adapterPresent = false, enabled = true))
    }

    @Test
    fun `off is known only with an adapter that says so`() {
        assertTrue(PodBluetooth.isOff(false))
        assertFalse(PodBluetooth.isOff(true))
        assertFalse("no adapter", PodBluetooth.isOff(null))
    }

    @Test
    fun `the window needs the connect permission from Android 12 only`() {
        assertTrue(PodBluetooth.windowAllowed(sdk = 29, connectGranted = false))
        assertTrue(PodBluetooth.windowAllowed(sdk = 30, connectGranted = false))
        assertFalse(PodBluetooth.windowAllowed(sdk = 31, connectGranted = false))
        assertFalse(PodBluetooth.windowAllowed(sdk = 36, connectGranted = false))
        assertTrue(PodBluetooth.windowAllowed(sdk = 31, connectGranted = true))
        assertTrue(PodBluetooth.windowAllowed(sdk = 36, connectGranted = true))
    }

    @Test
    fun `the adapter's states, on when fully on, off from the moment it goes down, nothing while it comes up`() {
        assertEquals(true, PodBluetooth.of(BluetoothAdapter.STATE_ON))
        assertEquals(false, PodBluetooth.of(BluetoothAdapter.STATE_OFF))
        assertEquals(false, PodBluetooth.of(BluetoothAdapter.STATE_TURNING_OFF))
        assertNull(PodBluetooth.of(BluetoothAdapter.STATE_TURNING_ON))
        assertNull(PodBluetooth.of(BluetoothAdapter.ERROR))
    }

    @Test
    fun `the window is the system's own request to enable, and the watch hears the state broadcast only`() {
        val source = java.io.File("src/main/java/com/reau/app/pod/PodBluetooth.kt").readText()
        assertTrue("Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)" in source)
        assertTrue("hearFromAndroid(context, mine, BluetoothAdapter.ACTION_STATE_CHANGED, handler)" in source)
        assertFalse("one of the Bluetooth never comes to a receiver that is not exported", "RECEIVER_NOT_EXPORTED" in source)
        assertFalse("the pod's package does not log", "RideDiagnostics" in source)
    }
}
