package com.reau.app.trips

import com.reau.app.service.Projection
import java.io.File
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** "Onde estacionei" keeps one place for the motorcycle with the Dash and one for the one with the Pod, and neither touches the other. */
class TripParkedPanelsTest {
    @get:Rule val folder = TemporaryFolder()
    private lateinit var rig: TripRig
    private val store get() = rig.store
    private val dash by lazy { File(rig.dir, "parked.spot") }
    private val pod by lazy { File(rig.dir, "parked-pod.spot") }

    @Before
    fun setUp() {
        rig = TripRig(File(folder.root, "trips"))
        rig.dir.mkdirs()
    }

    /** A place of long ago, seen by the recorder or marked by hand. */
    private fun old(byHand: Boolean = false, atMs: Long = 5): TripParked = TripParked(atMs, -180, 10_000_000, 20_000_000, byHand)

    private fun source(path: String) = File("src/main/java/com/reau/app/$path").readText()

    @Test
    fun `a ride with the Pod writes the Pod's place alone, also at Desligar, when the projection says no panel any more`() {
        store.parked.keep(old())
        val before = dash.readBytes()
        rig.turnOn(TripRig.POD).ride(60).turnOff()
        assertNotNull(store.parkedPod.read())
        assertTrue(store.parkedPod.read()!!.atMs > old().atMs)
        assertArrayEquals(before, dash.readBytes())
    }

    @Test
    fun `the panel is that of the session also when the recorder looks between Desligar and its end`() {
        store.parked.keep(old())
        val before = dash.readBytes()
        // Past a tick, which writes what there is: the last readings wait.
        rig.turnOn(TripRig.POD).ride(65)
        val written = store.parkedPod.read()!!
        rig.now(Projection(stopping = true)).turnOff()
        assertTrue(store.parkedPod.read()!!.atMs > written.atMs)
        assertArrayEquals(before, dash.readBytes())
    }

    @Test
    fun `a ride with the Dash writes the Dash's place alone`() {
        store.parkedPod.keep(old())
        val before = pod.readBytes()
        rig.turnOn(TripRig.DASH).ride(60).turnOff()
        assertTrue(store.parked.read()!!.atMs > old().atMs)
        assertArrayEquals(before, pod.readBytes())
    }

    @Test
    fun `a new connection takes away the place of its own panel alone, also one marked by hand`() {
        store.parked.keep(old(byHand = true))
        store.parkedPod.keep(old(byHand = true))
        rig.turnOn(TripRig.POD_SEARCHING).now(TripRig.POD)
        assertNull(store.parkedPod.read())
        assertNotNull(store.parked.read())
    }

    @Test
    fun `what was marked by hand for one panel holds nothing off the other`() {
        store.parked.keep(old(byHand = true, atMs = rig.clock.wallMs() + 10_000_000))
        rig.turnOn(TripRig.POD).ride(60).stand(20)
        assertNotNull(store.parkedPod.read())
    }

    @Test
    fun `erasing all of them takes both places, and the switch too`() {
        rig.turnOn(TripRig.DASH).ride(60).turnOff()
        store.parkedPod.keep(old(byHand = true))
        assertTrue(store.eraseAsked(null))
        assertFalse(dash.exists() || pod.exists())
        assertTrue("the switch off takes both", "scope.launch { change(app) { it.forgetParked() } }" in source("trips/TripWatch.kt"))
    }

    @Test
    fun `erasing one trip takes the place that is of it, whichever panel's, and leaves the other`() {
        rig.turnOn(TripRig.DASH).ride(60).turnOff()
        val first = store.ids().single()
        rig.clock.pass(2 * TripRules.PAUSE_MS)
        rig.turnOn(TripRig.POD).ride(60).turnOff()
        val second = store.ids().first()
        assertTrue(store.eraseAsked(second))
        assertNull(store.parkedPod.read())
        assertNotNull(store.parked.read())
        store.parkedPod.keep(old(atMs = first + 1))
        assertTrue(store.eraseAsked(first))
        assertNull(store.parked.read())
        assertNull(store.parkedPod.read())
    }

    @Test
    fun `with no trip left the places seen go, and the ones marked by hand stay`() {
        rig.turnOn(TripRig.DASH).ride(60).turnOff()
        store.parked.keep(old(byHand = true))
        store.parkedPod.keep(old(atMs = 1))
        assertTrue(store.eraseAsked(store.ids().single()))
        assertNotNull(store.parked.read())
        assertNull(store.parkedPod.read())
    }

    @Test
    fun `the place of before goes to the panel chosen then, once`() {
        store.parked.keep(old())
        val line = dash.readText()
        var marks = 0
        store.shareOutParked(pod = true, done = false) { marks++ }
        assertEquals(line, pod.readText())
        assertFalse(dash.exists())
        assertEquals(1, marks)
        store.parked.keep(old(atMs = 7))
        store.parkedPod.forget()
        store.shareOutParked(pod = true, done = true) { marks++ }
        assertTrue(dash.exists())
        assertFalse(pod.exists())
        assertEquals(1, marks)
    }

    @Test
    fun `with the Dash chosen the place of before stays where it is`() {
        store.parked.keep(old())
        var marked = false
        store.shareOutParked(pod = false, done = false) { marked = true }
        assertTrue(marked && dash.exists() && !pod.exists())
    }

    @Test
    fun `ended between the move and the mark, it is done again with nothing lost and nothing twice`() {
        store.parked.keep(old(atMs = 5))
        store.shareOutParked(pod = true, done = false) {}
        val moved = pod.readText()
        store.parked.keep(old(atMs = 9))
        var marked = false
        store.shareOutParked(pod = true, done = false) { marked = true }
        assertTrue(marked)
        assertEquals(moved, pod.readText())
        assertEquals(9L, store.parked.read()!!.atMs)
    }

    @Test
    fun `a move that fails is not marked, so that it is tried again`() {
        store.parked.keep(old())
        val stuck = File(rig.dir, "gone/parked-pod.spot")
        assertFalse(store.parked.moveTo(TripParkedFile(stuck.parentFile!!, stuck.name)))
        assertTrue(dash.exists())
        assertTrue("if (done || pod && !parked.moveTo(parkedPod)) return\n    mark()" in source("trips/TripParked.kt"))
    }

    @Test
    fun `the facts say the panel of the session`() {
        assertTrue(TripFacts().with(TripRig.POD).podMode)
        assertFalse(TripFacts().with(TripRig.DASH).podMode)
    }

    @Test
    fun `it is shared out at the first news of the settings, before anything records, by the panel chosen`() {
        val watch = source("trips/TripWatch.kt")
        val follow = watch.substringAfter("fun follow(context: Context, now: REauSettings) {").substringBefore("\n    }\n")
        assertTrue(follow.indexOf("if (runs == null) shareOutPlace(app, now)\n") in 0 until follow.indexOf("all.follow(now)"))
        assertTrue("shareOutParked(PanelChoice.inUse(now) == PanelType.POD, book.done, book::mark)\n" in watch)
        assertTrue("fun mark() = prefs.edit(commit = true) { putBoolean(DONE, true) }" in source("settings/ParkedShareBook.kt"))
    }

    @Test
    fun `the card shows and updates the place of the panel of the bridge, and is another card for the other`() {
        val card = source("ui/TripHomeCard.kt")
        assertTrue("the motorcycle in use says its panel", "val pod = moto?.let { it.type == PanelType.POD } ?: PodLook.podSide(state.projection, state.podInUse)\n" in card)
        assertTrue("val side = held ?: pod\n" in card && "key(side, moto?.number) { TripHomeCard(state, extras, snackbar, side, says, name)" in card)
        assertTrue("ParkedRead(store.parkedOf(pod).read())" in card)
        assertTrue("it.parkedOf(pod).keep(TripParked.of(" in card)
        assertTrue("rememberParkedUpdate(pod, state.useLocation" in card)
        assertTrue("private fun TripHomeCard(\n    state: MainUiState, extras: MainExtras, snackbar: SnackbarHostState, pod: Boolean," in card)
    }
}
