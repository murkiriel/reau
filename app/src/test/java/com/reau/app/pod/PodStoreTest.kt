package com.reau.app.pod

import com.reau.app.data.KeystoreBackedPrefsTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the app keeps of the pod: its address, whether it took the PIN, the clock format. The address never leaves it in a line of text. */
class PodStoreTest {
    private val mac = "AA:BB:CC:00:11:22"
    private val prefs = KeystoreBackedPrefsTest.FakePrefs()
    private val store = PodStore(prefs)

    @Test
    fun `a new store knows no pod, is not paired and sets the clock in 24 hours`() {
        assertNull(store.address)
        assertFalse(store.paired)
        assertEquals(PodClockFormat.H24, store.clockFormat)
        assertEquals("no pod known", store.describe())
    }

    @Test
    fun `a pod found is remembered, in capitals, and is not paired until it took the PIN`() {
        store.remember("aa:bb:cc:00:11:22")
        assertEquals(mac, store.address)
        assertFalse(store.paired)
        store.markPaired()
        assertTrue(store.paired)
        assertEquals(mac, PodStore(prefs).address)
        assertTrue("it is kept for the next run", PodStore(prefs).paired)
    }

    @Test
    fun `finding the same pod again keeps that it is paired, finding another one starts it as not paired`() {
        store.remember(mac)
        store.markPaired()
        store.remember(mac)
        assertTrue(store.paired)
        store.remember("AA:BB:CC:00:11:23")
        assertEquals("AA:BB:CC:00:11:23", store.address)
        assertFalse("another pod has never been given the PIN", store.paired)
    }

    @Test
    fun `a paired mark with no pod is nothing, and so is marking one`() {
        store.markPaired()
        assertFalse(store.paired)
        assertNull(prefs.map["paired"])
    }

    @Test
    fun `what is not an address is not kept, and a bad value on disk reads as no pod`() {
        for (bad in listOf("", "not an address", "AA:BB:CC:00:11", "AA:BB:CC:00:11:22:33", "GG:BB:CC:00:11:22", "AABBCC001122")) {
            store.remember(bad)
            assertNull(bad, store.address)
            assertNull("nothing of it is kept: $bad", prefs.map["address"])
        }
        prefs.map["address"] = "garbage"
        prefs.map["paired"] = true
        assertNull(store.address)
        assertFalse("paired means a pod that is known", store.paired)
    }

    @Test
    fun `forgetting the pod drops the address and that it was paired, and keeps the clock format`() {
        store.remember(mac)
        store.markPaired()
        store.clockFormat = PodClockFormat.H12
        store.forget()
        assertNull(store.address)
        assertFalse(store.paired)
        assertNull("the address is gone from the file", prefs.map["address"])
        assertNull("and so is that it was paired", prefs.map["paired"])
        assertEquals(PodClockFormat.H12, store.clockFormat)
    }

    @Test
    fun `the clock format is kept`() {
        store.clockFormat = PodClockFormat.H12
        assertEquals(PodClockFormat.H12, PodStore(prefs).clockFormat)
        store.clockFormat = PodClockFormat.H24
        assertEquals(PodClockFormat.H24, PodStore(prefs).clockFormat)
    }

    @Test
    fun `what a line may say of the pod never has its address`() {
        assertEquals("no pod known", store.describe())
        store.remember(mac)
        assertEquals("a pod (not paired)", store.describe())
        store.markPaired()
        assertEquals("a pod (paired)", store.describe())
        for (text in listOf(store.describe(), store.toString())) {
            assertFalse(text, mac in text || mac.lowercase() in text || "AA:BB" in text || "aabbcc" in text.lowercase())
        }
    }

    @Test
    fun `the address is kept in the encrypted preferences of the dash's kind, not in the settings file`() {
        val source = java.io.File("src/main/java/com/reau/app/pod/PodStore.kt").readText()
        assertTrue(source, "KeystoreBackedPrefs.open(context.applicationContext, FILE)" in source)
        assertTrue(source, "private const val FILE = \"pod_link\"" in source)
    }
}
