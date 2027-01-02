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
    fun `a strength the stack could measure is a link, and any other status of it is none`() {
        assertEquals(PodSignal.HEARD, PodGatt.signal(BluetoothGatt.GATT_SUCCESS))
        for (status in listOf(1, 8, 19, 22, 133, 257)) assertEquals("status $status", PodSignal.NONE, PodGatt.signal(status))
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
    fun `a pod named as one is told by RE_DISP in any case, and nothing else is thrown away`() {
        assertTrue(PodGatt.isPreferredName("RE_DISP"))
        assertTrue(PodGatt.isPreferredName("re_disp"))
        assertTrue(PodGatt.isPreferredName("Re_Disp_2"))
        assertFalse(PodGatt.isPreferredName(null))
        assertFalse(PodGatt.isPreferredName(""))
        assertFalse(PodGatt.isPreferredName("RE_0123456789"))
        assertFalse(PodGatt.isPreferredName("Something else"))
        assertEquals(3_000L, PodGatt.OTHERS_GRACE_MS)
    }

    private fun picker() = PodGatt.ScanPicker<String>()

    @Test
    fun `a device named as a pod is taken at once, whatever was seen before it`() {
        val p = picker()
        assertTrue("the first of the others starts the wait", p.offer("a", "Something", "device a", 0))
        assertNull("nothing is taken before the wait is over", p.chosen(100))
        assertFalse(p.offer("b", "RE_DISP", "device b", 200))
        assertEquals("b", p.chosen(200)?.key)
        assertEquals("device b", p.chosen(200)?.device)
        assertEquals("the other one is only counted", 1, p.othersSeen)
        assertFalse(p.offer("c", "re_disp", "device c", 300))
        assertEquals("the first pod named as one stays", "b", p.chosen(300)?.key)
    }

    @Test
    fun `the others are taken only when no pod named as one showed in the window, after the wait`() {
        val p = picker()
        assertTrue(p.offer("a", null, "device a", 1_000))
        assertFalse("a second one does not start the wait again", p.offer("b", "Other", "device b", 1_500))
        assertFalse(p.offer("a", null, "device a", 2_000))
        assertEquals("seen twice, counted once", 2, p.othersSeen)
        assertNull(p.chosen(1_000 + PodGatt.OTHERS_GRACE_MS - 1))
        assertEquals("a", p.chosen(1_000 + PodGatt.OTHERS_GRACE_MS)?.key)
        p.offer("c", "RE_DISP", "device c", 4_100)
        assertEquals("a pod named as one beats those that were taken", "c", p.chosen(4_100)?.key)
    }

    @Test
    fun `nothing is chosen from an empty window, and a new window starts again`() {
        val p = picker()
        assertNull(p.chosen(0))
        assertNull(p.chosen(1_000_000))
        p.offer("a", "RE_DISP", "device a", 0)
        p.offer("b", "x", "device b", 0)
        p.newWindow()
        assertNull(p.chosen(10_000))
        assertEquals(0, p.othersSeen)
        assertTrue("and the wait starts again with the first of the others", p.offer("b", "x", "device b", 20_000))
    }

    @Test
    fun `a device rejected as not a pod is never taken again, in any window`() {
        val p = picker()
        p.offer("a", "RE_DISP", "device a", 0)
        p.offer("b", "x", "device b", 0)
        p.reject("a")
        assertNull("the one that was taken is gone", p.chosen(0))
        assertFalse(p.offer("a", "RE_DISP", "device a", 10))
        assertNull(p.chosen(10))
        p.reject("b")
        p.newWindow()
        assertFalse(p.offer("b", "x", "device b", 20))
        assertEquals(0, p.othersSeen)
        assertNull(p.chosen(100_000))
    }

    @Test
    fun `a characteristic is a pod's only if it takes a write without an answer`() {
        assertTrue(PodGatt.isPodCharacteristic(PodGatt.PROPERTY_WRITE_NO_RESPONSE))
        assertTrue(PodGatt.isPodCharacteristic(PodGatt.PROPERTY_WRITE_NO_RESPONSE or PodGatt.PROPERTY_WRITE or PodGatt.PROPERTY_NOTIFY))
        assertFalse("a write with an answer only: not a pod", PodGatt.isPodCharacteristic(PodGatt.PROPERTY_WRITE))
        assertFalse(PodGatt.isPodCharacteristic(PodGatt.PROPERTY_NOTIFY or PodGatt.PROPERTY_READ))
        assertFalse(PodGatt.isPodCharacteristic(0))
    }

    @Test
    fun `a write to the local server is answered with success when it is whole and on the pod's characteristic, ready or not`() {
        assertTrue(PodGatt.serverAnswerIsSuccess(rightCharacteristic = true, prepared = false, offset = 0))
        assertFalse(PodGatt.serverAnswerIsSuccess(rightCharacteristic = false, prepared = false, offset = 0))
        assertFalse("a prepared write is not whole", PodGatt.serverAnswerIsSuccess(rightCharacteristic = true, prepared = true, offset = 0))
        assertFalse(PodGatt.serverAnswerIsSuccess(rightCharacteristic = true, prepared = false, offset = 4))
        assertEquals("the local copy takes both kinds of write", PodGatt.PROPERTY_WRITE or PodGatt.PROPERTY_WRITE_NO_RESPONSE, PodGatt.SERVER_PROPERTIES)
    }

    @Test
    fun `what the pod wrote to the local server reaches the session only while the link is ready and when it is not empty`() {
        assertTrue(PodGatt.reachesSession(linkReady = true, size = 20))
        assertFalse(PodGatt.reachesSession(linkReady = false, size = 20))
        assertFalse(PodGatt.reachesSession(linkReady = true, size = 0))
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

    @Test
    fun `a write of another device is left out only once the pod wrote by its own address`() {
        assertTrue(PodGatt.fromAnother("AA:01", "AA:02", podWrote = true))
        assertFalse("the pod may have two addresses, and this be the other", PodGatt.fromAnother("AA:01", "AA:02", podWrote = false))
        assertFalse("the pod's own", PodGatt.fromAnother("aa:02", "AA:02", podWrote = true))
        assertFalse("no pod", PodGatt.fromAnother("AA:01", null, podWrote = true))
        assertFalse(PodGatt.fromAnother(null, "AA:02", podWrote = true))
    }

    @Test
    fun `a scan that was taken sees nothing on Android 10 and 11 with the phone's Location off, and a newer one does not ask`() {
        for (sdk in listOf(29, 30)) {
            assertTrue("$sdk", PodGatt.scanSees(sdk) { true })
            assertFalse("$sdk", PodGatt.scanSees(sdk) { false })
        }
        for (sdk in listOf(31, 36)) assertTrue("$sdk", PodGatt.scanSees(sdk) { error("the scan does not say a place there") })
    }
}
