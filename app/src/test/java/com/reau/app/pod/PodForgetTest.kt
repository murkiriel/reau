package com.reau.app.pod

import com.reau.app.data.KeystoreBackedPrefsTest
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** "Esquecer o Pod": the pod kept and what it said go; the dash's pairing, which lives in its own store, is not touched (the rider has two bikes and both stay saved). */
class PodForgetTest {
    private val mac = testAddress()
    private val serial = "ZQ7K4XW9P"
    private val readings = PodReadings()
    private val podPrefs = KeystoreBackedPrefsTest.FakePrefs()
    private val store = PodStore(podPrefs, readings::setSaved)
    private val lines = ArrayList<String>()

    private fun known() {
        store.remember(mac)
        store.markPaired()
        readings.setVersion("07.05.01")
        readings.setSerial(serial)
    }

    @Test
    fun `forgetting drops the address, that it was paired and what the pod said, and the shortcut goes off`() {
        known()
        assertTrue(store.paired)
        assertTrue(readings.state.value.active)
        PodForget.forget(store, readings, lines::add)
        assertNull(store.address)
        assertFalse(store.paired)
        assertTrue("nothing of the pod is left on disk", podPrefs.map.isEmpty())
        assertEquals(PodFacts(), readings.state.value)
        assertFalse("with no pod kept and none heard, the shortcut is off", readings.state.value.active)
    }

    @Test
    fun `the next connection after forgetting is a new pairing`() {
        known()
        PodForget.forget(store, readings, lines::add)
        assertFalse("a store with no pod does not resume (21 00), it asks for the PIN (21 01)", PodStore(podPrefs).paired)
    }

    @Test
    fun `another store, the dash's kind, is left as it was`() {
        val dash = KeystoreBackedPrefsTest.FakePrefs()
        dash.map["ssid"] = "RE_TEST_1234"
        dash.map["password"] = "12345678"
        val before = dash.map.toMap()
        known()
        PodForget.forget(store, readings, lines::add)
        assertEquals(before, dash.map)
    }

    @Test
    fun `forgetting a pod that was never kept is harmless`() {
        PodForget.forget(store, readings, lines::add)
        assertNull(store.address)
        assertEquals(PodFacts(), readings.state.value)
    }

    @Test
    fun `the line it writes says neither the address nor the serial`() {
        known()
        PodForget.forget(store, readings, lines::add)
        assertEquals(listOf("the rider forgot the pod"), lines)
        assertTrue(lines.none { serial in it || mac in it })
    }

    @Test
    fun `the forgetting reaches only the pod's own things, read from the source`() {
        val code = File("src/main/java/com/reau/app/pod/PodForget.kt").readText().lines().filterNot { it.trimStart().startsWith("*") || it.trimStart().startsWith("/**") }.joinToString("\n")
        for (dashThing in listOf("DashPairing", "DashReadings", "DashWifi", "SettingsStore", "ssid")) assertFalse(dashThing, dashThing in code)
        val activity = File("src/main/java/com/reau/app/MainActivity.kt").readText()
        val action = File("src/main/java/com/reau/app/service/PodForgetAction.kt").readText()
        assertFalse("forgetting the pod does not forget the dash", "pairingStore" in action || "forgetDash" in action || "DashReadings" in action || "DashPairing" in action)
        assertTrue("onForgetPod = { com.reau.app.service.PodForgetAction.run(this) }," in activity)
        val forgetDash = activity.substringAfter("private fun forgetDash(").substringBefore("private val forgetScope")
        assertFalse("forgetting the dash does not forget the pod", "Pod" in forgetDash || "pod" in forgetDash)
    }
}
