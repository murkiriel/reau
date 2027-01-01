package com.reau.app.bikes

import com.reau.app.dash.DashPairing
import com.reau.app.data.KeystoreBackedPrefsTest.FakePrefs
import com.reau.app.pod.PodState
import com.reau.app.pod.PodStore
import com.reau.app.pod.TownDevice
import com.reau.app.pod.TownRig
import com.reau.app.pod.townAddress
import com.reau.app.settings.PanelType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Two Tripper Pods in the same garage, both calling: with the switch "Parear mais de uma moto" on, the real session, scan and store go to the one of the motorcycle chosen, and to no other. */
class TwoPodsTest {
    private val prefs = FakePrefs()
    private val book = BikeBook(FakePrefs()).also { it.migrated = true }
    private val kept = BikeLinkStore(FakePrefs())
    private val places = BikePlaces(book, kept, mapOf(PanelType.DASH to DashSlot(DashPairing(FakePrefs())), PanelType.POD to PodSlot(PodStore(prefs)))) {}
    private var on = false
    private val swap = BikeSwap(book, kept, places, SwapWorld({ !on }) { 1_000L })
    private val one = TownDevice(townAddress(1), "RE_DISP").apply { pin = "111111" }
    private val two = TownDevice(townAddress(2), "RE_DISP").apply { pin = "222222" }

    /** One Ligar: a session of its own over the Pod that is in use now. */
    private fun ligar() = TownRig(one, two, prefs = prefs, passedOver = { swap.passedOver[PanelType.POD].orEmpty() }).also { it.session.start() }

    private fun TownRig.ready(limitMs: Long = 60_000L) = runUntil(limitMs) { session.state == PodState.READY }

    private fun pair(device: TownDevice, serial: String): Bike {
        val rig = ligar()
        assertTrue(rig.pinOf(device))
        assertTrue(rig.session.submitPin(device.pin))
        assertTrue(rig.ready())
        assertEquals("the other one was not even tried", listOf(device.address), rig.town.connects)
        return book.connectedPod(serial, device.address, 1)!!.also(swap::came)
    }

    private fun choose(bike: Bike) = swap.choose(bike.number) { book.current = bike.number }

    private fun twoPods(): Pair<Bike, Bike> {
        val first = pair(one, "ZQ7K4XW9P")
        assertTrue(swap.add(PanelType.POD))
        return first to pair(two, "ZQ7K4XW9Q")
    }

    @Test
    fun `the second is added with the first one calling too, and then each connects when it is chosen, with no PIN`() {
        val (first, second) = twoPods()
        for (bike in listOf(first, second, first, second)) {
            choose(bike)
            val rig = ligar()
            assertTrue(rig.ready())
            assertEquals(listOf(bike.key.address), rig.town.connects)
            assertEquals("Android and the Pod already know each other", emptyList<Int>(), rig.recorder.pinAsks)
        }
    }

    @Test
    fun `the one chosen is away and the other is near, and it is waited for`() {
        val (first, _) = twoPods()
        choose(first)
        one.advertising = false
        val rig = ligar()
        rig.run(120_000)
        assertEquals("never the other one", emptyList<String>(), rig.town.connects)
        val later = ligar()
        one.advertising = true
        assertTrue(later.ready())
        assertEquals(listOf(one.address), later.town.connects)
    }

    @Test
    fun `while one is added the one already paired is not taken for it, and given up it connects again`() {
        val first = pair(one, "ZQ7K4XW9P")
        two.advertising = false
        swap.add(PanelType.POD)
        val rig = ligar()
        rig.run(60_000)
        // Given up with the projection on: until it stops it is the new one that is looked for.
        on = true
        choose(first)
        rig.run(60_000)
        assertEquals(emptyList<String>(), rig.town.connects)
        on = false
        swap.settle(on = true)
        val again = ligar()
        assertTrue(again.ready())
        assertEquals(listOf(one.address), again.town.connects)
        assertEquals(emptyList<Int>(), again.recorder.pinAsks)
    }
}
