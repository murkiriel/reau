package com.reau.app.pod

import com.reau.app.data.KeystoreBackedPrefsTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the app keeps of the pod: its address and whether it took the PIN (the clock format is the phone's, not kept here). The address never leaves it in a line of text. */
class PodStoreTest {
    private val mac = testAddress()
    private val prefs = KeystoreBackedPrefsTest.FakePrefs()
    private val store = PodStore(prefs)

    @Test
    fun `a new store knows no pod and is not paired`() {
        assertNull(store.address)
        assertFalse(store.paired)
        assertFalse(store.hasPod)
        assertEquals("no pod known", store.describe())
    }

    @Test
    fun `a pod found is remembered, in capitals, and is not paired until it took the PIN`() {
        store.remember(mac.lowercase())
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
        store.remember(testAddress(23))
        assertEquals(testAddress(23), store.address)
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
        for (bad in listOf("", "not an address", mac.substringBeforeLast(":"), "$mac:33", "GG" + mac.drop(2), mac.replace(":", ""))) {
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
    fun `forgetting the pod drops the address and that it was paired`() {
        store.remember(mac)
        store.markPaired()
        store.forget()
        assertNull(store.address)
        assertFalse(store.paired)
        assertNull("the address is gone from the file", prefs.map["address"])
        assertNull("and so is that it was paired", prefs.map["paired"])
    }

    @Test
    fun `the store has no clock format, the pod's clock follows the phone`() {
        assertFalse("clockFormat" in java.io.File("src/main/java/com/reau/app/pod/PodStore.kt").readText().lines().filterNot { it.trimStart().startsWith("*") }.joinToString("\n"))
        store.remember(mac)
        assertTrue(store.hasPod)
        assertEquals(setOf("address", "paired"), prefs.map.keys)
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

    @Test
    fun `the readings are told whether a pod is kept, when the store opens and at each change`() {
        val told = ArrayList<Boolean>()
        val watched = PodStore(KeystoreBackedPrefsTest.FakePrefs(), told::add)
        assertEquals("told at the opening", listOf(false), told)
        watched.remember(mac)
        watched.forget()
        assertEquals(listOf(false, true, false), told)
        // A store that opens on a pod already kept says so at once.
        val kept = ArrayList<Boolean>()
        PodStore(prefs.also { PodStore(it).remember(mac) }, kept::add)
        assertEquals(listOf(true), kept)
    }

    @Test
    fun `the PIN is not kept, only the address and that it was taken`() {
        store.remember(mac)
        store.markPaired()
        assertEquals(setOf("address", "paired"), prefs.map.keys)
    }
}
