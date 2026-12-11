package com.reau.app.pod

import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCharacteristic
import java.util.UUID
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The decisions of the Bluetooth link to the pod that need no Bluetooth: [PodGatt] and [PodPermissions]. */
class PodGattTest {
    @Test
    fun `the identifiers are the pod's service, its characteristic and the descriptor that turns notifications on`() {
        assertEquals(UUID.fromString("01ff0100-ba5e-f4ee-5ca1-eb1e5e4b1ce0"), PodGatt.SERVICE_UUID)
        assertEquals(UUID.fromString("01ff0101-ba5e-f4ee-5ca1-eb1e5e4b1ce0"), PodGatt.CHARACTERISTIC_UUID)
        assertEquals(UUID.fromString("00002902-0000-1000-8000-00805f9b34fb"), PodGatt.CLIENT_CONFIG_UUID)
    }

    @Test
    fun `the property bits are Android's own, and the statuses the ones the stack reports`() {
        assertEquals(BluetoothGattCharacteristic.PROPERTY_READ, PodGatt.PROPERTY_READ)
        assertEquals(BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE, PodGatt.PROPERTY_WRITE_NO_RESPONSE)
        assertEquals(BluetoothGattCharacteristic.PROPERTY_WRITE, PodGatt.PROPERTY_WRITE)
        assertEquals(BluetoothGattCharacteristic.PROPERTY_NOTIFY, PodGatt.PROPERTY_NOTIFY)
        assertEquals(BluetoothGattCharacteristic.PROPERTY_INDICATE, PodGatt.PROPERTY_INDICATE)
        assertEquals(BluetoothGatt.GATT_SUCCESS, 0)
    }

    @Test
    fun `a write goes without an answer when the characteristic takes that, with one when it only takes that, and none when it takes neither`() {
        assertEquals(PodWriteKind.NO_RESPONSE, PodGatt.writeKind(PodGatt.PROPERTY_WRITE_NO_RESPONSE))
        assertEquals(PodWriteKind.NO_RESPONSE, PodGatt.writeKind(PodGatt.PROPERTY_WRITE_NO_RESPONSE or PodGatt.PROPERTY_WRITE or PodGatt.PROPERTY_NOTIFY))
        assertEquals(PodWriteKind.WITH_RESPONSE, PodGatt.writeKind(PodGatt.PROPERTY_WRITE))
        assertEquals(PodWriteKind.WITH_RESPONSE, PodGatt.writeKind(PodGatt.PROPERTY_WRITE or PodGatt.PROPERTY_NOTIFY))
        assertNull(PodGatt.writeKind(PodGatt.PROPERTY_NOTIFY or PodGatt.PROPERTY_READ))
        assertNull(PodGatt.writeKind(0))
    }

    @Test
    fun `a link the pod ends is the pod's, one the phone asked for is the phone's whatever the number, and the rest is other`() {
        assertEquals(PodDropCause.POD, PodGatt.dropCause(19, phoneAsked = false))
        assertEquals(PodDropCause.LOCAL, PodGatt.dropCause(19, phoneAsked = true))
        assertEquals(PodDropCause.LOCAL, PodGatt.dropCause(0, phoneAsked = true))
        assertEquals(PodDropCause.LOCAL, PodGatt.dropCause(22, phoneAsked = false))
        for (status in listOf(0, 8, 62, 133, 257)) assertEquals("status $status", PodDropCause.OTHER, PodGatt.dropCause(status, phoneAsked = false))
    }

    @Test
    fun `the only descriptor written is the standard one, and only when the characteristic has it`() {
        assertEquals(listOf(PodGatt.CLIENT_CONFIG_UUID), PodGatt.descriptorsToEnable(listOf(UUID.randomUUID(), PodGatt.CLIENT_CONFIG_UUID)))
        assertEquals(emptyList<UUID>(), PodGatt.descriptorsToEnable(emptyList()))
        assertEquals("another descriptor is not written", emptyList<UUID>(), PodGatt.descriptorsToEnable(listOf(UUID.fromString("00002901-0000-1000-8000-00805f9b34fb"))))
        assertEquals(listOf(PodGatt.CLIENT_CONFIG_UUID), PodGatt.descriptorsToEnable(listOf(PodGatt.CLIENT_CONFIG_UUID, PodGatt.CLIENT_CONFIG_UUID)))
    }

    @Test
    fun `notifications are asked for only when the characteristic has the descriptor, and a pod with none is not waited for`() {
        assertTrue(PodGatt.shouldEnableNotifications(listOf(PodGatt.CLIENT_CONFIG_UUID)))
        assertFalse(PodGatt.shouldEnableNotifications(emptyList()))
        assertFalse(PodGatt.shouldEnableNotifications(listOf(UUID.fromString("00002901-0000-1000-8000-00805f9b34fb"))))
        val noDescriptor = PodGatt.StartGate(discoveredAtMs = 0)
        noDescriptor.descriptorsDone = true
        assertTrue("a characteristic with no descriptor is ready after the calm alone", noDescriptor.ready(PodGatt.SETTLE_MS))
    }

    @Test
    fun `the connection to the pod is the last step, after the server has the service`() {
        val steps = PodGatt.connectSteps()
        assertEquals(
            listOf(PodGatt.ConnectStep.OPEN_SERVER, PodGatt.ConnectStep.ADD_SERVICE, PodGatt.ConnectStep.AWAIT_SERVICE_ADDED, PodGatt.ConnectStep.CONNECT), steps,
        )
        assertEquals(PodGatt.ConnectStep.CONNECT, steps.last())
        assertTrue(steps.indexOf(PodGatt.ConnectStep.AWAIT_SERVICE_ADDED) < steps.indexOf(PodGatt.ConnectStep.CONNECT))
        assertEquals("each step once", steps.size, steps.toSet().size)
    }

    @Test
    fun `the service is added only on a success status, and only the pod's service`() {
        assertTrue(PodGatt.serviceAdded(0, PodGatt.SERVICE_UUID))
        assertFalse(PodGatt.serviceAdded(257, PodGatt.SERVICE_UUID))
        assertFalse(PodGatt.serviceAdded(133, PodGatt.SERVICE_UUID))
        assertFalse(PodGatt.serviceAdded(0, UUID.randomUUID()))
        assertFalse(PodGatt.serviceAdded(0, null))
        assertEquals(3_000L, PodGatt.SERVER_WAIT_MS)
    }

    @Test
    fun `a device found by a scan can be connected to for about 30 seconds`() {
        assertTrue(PodGatt.foundIsFresh(1_000, 1_000))
        assertTrue(PodGatt.foundIsFresh(1_000, 31_000))
        assertFalse(PodGatt.foundIsFresh(1_000, 31_001))
        assertFalse("nothing found", PodGatt.foundIsFresh(null, 5))
        assertFalse("a clock that went back", PodGatt.foundIsFresh(1_000, 999))
        assertEquals(30_000L, PodGatt.FOUND_VALID_MS)
    }

    @Test
    fun `the value written turns on notifications, or indications when the characteristic only offers those`() {
        assertArrayEquals(byteArrayOf(1, 0), PodGatt.enableValue(PodGatt.PROPERTY_NOTIFY))
        assertArrayEquals(byteArrayOf(1, 0), PodGatt.enableValue(0))
        assertArrayEquals(byteArrayOf(1, 0), PodGatt.enableValue(PodGatt.PROPERTY_NOTIFY or PodGatt.PROPERTY_INDICATE))
        assertArrayEquals(byteArrayOf(2, 0), PodGatt.enableValue(PodGatt.PROPERTY_INDICATE))
    }

    @Test
    fun `a device with a name of another RE device is not the pod, one with no name or another name is kept`() {
        assertTrue(PodGatt.mayBePod(null))
        assertTrue(PodGatt.mayBePod(""))
        assertTrue(PodGatt.mayBePod("  "))
        assertTrue(PodGatt.mayBePod("RE_DISP"))
        assertTrue(PodGatt.mayBePod("RE_DISP2"))
        assertTrue(PodGatt.mayBePod("Something else"))
        assertFalse(PodGatt.mayBePod("RE_0123456789"))
        assertFalse(PodGatt.mayBePod("RE_"))
    }

    @Test
    fun `a write to the local server counts only while a link is up, from the start of the value and not empty`() {
        assertTrue(PodGatt.acceptServerWrite(linkUp = true, offset = 0, size = 20))
        assertFalse(PodGatt.acceptServerWrite(linkUp = false, offset = 0, size = 20))
        assertFalse(PodGatt.acceptServerWrite(linkUp = true, offset = 4, size = 20))
        assertFalse(PodGatt.acceptServerWrite(linkUp = true, offset = 0, size = 0))
        assertEquals("the local copy takes both kinds of write", PodGatt.PROPERTY_WRITE or PodGatt.PROPERTY_WRITE_NO_RESPONSE, PodGatt.SERVER_PROPERTIES)
    }

    @Test
    fun `the lab reads the properties and the statuses in words`() {
        assertEquals("none", PodGatt.describeProperties(0))
        assertEquals("WRITE_NO_RESPONSE|WRITE|NOTIFY", PodGatt.describeProperties(PodGatt.PROPERTY_WRITE_NO_RESPONSE or PodGatt.PROPERTY_WRITE or PodGatt.PROPERTY_NOTIFY))
        assertEquals("READ|INDICATE", PodGatt.describeProperties(PodGatt.PROPERTY_READ or PodGatt.PROPERTY_INDICATE))
        assertEquals("0 (ok)", PodGatt.describeStatus(0))
        assertEquals("19 (the pod ended the link)", PodGatt.describeStatus(19))
        assertEquals("133 (generic error)", PodGatt.describeStatus(133))
        assertEquals("77", PodGatt.describeStatus(77))
    }

    @Test
    fun `the link is ready after 200 ms and the descriptors, or after 600 ms whatever the descriptors do`() {
        val gate = PodGatt.StartGate(discoveredAtMs = 1_000)
        assertFalse("nothing at the start", gate.ready(1_000))
        assertFalse("the descriptors are not done: not at 200 ms", gate.ready(1_200))
        assertFalse(gate.ready(1_599))
        assertTrue("a descriptor that never answers holds nothing for more than 600 ms", gate.ready(1_600))
        val quick = PodGatt.StartGate(1_000)
        quick.descriptorsDone = true
        assertFalse("the calm of 200 ms is kept even with the descriptors done", quick.ready(1_199))
        assertTrue(quick.ready(1_200))
        assertEquals(1_200, quick.nextCheckMs())
        assertEquals(1_600, PodGatt.StartGate(1_000).nextCheckMs())
    }

    @Test
    fun `the numbers of the calm and the wait are the observed ones`() {
        assertEquals(200L, PodGatt.SETTLE_MS)
        assertEquals(600L, PodGatt.DESCRIPTOR_WAIT_MS)
    }

    @Test
    fun `from Android 12 the two nearby-devices permissions are asked, below it the location`() {
        assertEquals(listOf("android.permission.BLUETOOTH_SCAN", "android.permission.BLUETOOTH_CONNECT"), PodPermissions.required(31))
        assertEquals(listOf("android.permission.BLUETOOTH_SCAN", "android.permission.BLUETOOTH_CONNECT"), PodPermissions.required(36))
        assertEquals(listOf("android.permission.ACCESS_FINE_LOCATION"), PodPermissions.required(29))
        assertEquals(listOf("android.permission.ACCESS_FINE_LOCATION"), PodPermissions.required(30))
    }

    @Test
    fun `what is missing is what is required and not granted, and only the old Androids need the location switch`() {
        assertEquals(listOf(PodPermissions.CONNECT), PodPermissions.missing(33) { it == PodPermissions.SCAN })
        assertEquals(emptyList<String>(), PodPermissions.missing(33) { true })
        assertEquals(PodPermissions.required(33), PodPermissions.missing(33) { false })
        assertEquals(listOf(PodPermissions.FINE_LOCATION), PodPermissions.missing(30) { false })
        assertTrue(PodPermissions.needsLocationSwitch(30))
        assertTrue(PodPermissions.needsLocationSwitch(29))
        assertFalse(PodPermissions.needsLocationSwitch(31))
        assertFalse(PodPermissions.needsLocationSwitch(34))
    }
}
