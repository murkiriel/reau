package com.reau.app.trips

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Locale
import java.util.zip.ZipInputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** "Onde estacionei": which point is kept as where the bike was left, when it goes, and when the page offers it. */
class TripParkedTest {
    @get:Rule val folder = TemporaryFolder()
    private lateinit var rig: TripRig
    private val store get() = rig.store

    @Before
    fun setUp() {
        rig = TripRig(File(folder.root, "trips"))
    }

    /** The place of the panel of the session. */
    private fun kept() = store.parkedOf(rig.phone.projection.podMode).read()

    private fun place(fix: TripFix) = "%.7f,%.7f".format(Locale.ROOT, fix.lat, fix.lon).let { "geo:$it?q=$it" }

    /** Rides with the dash, stops, and says where; the dash is still connected. */
    private fun rideAndStop(seconds: Int = 120): String {
        rig.turnOn(TripRig.DASH).ride(seconds).stand(20)
        return place(rig.reading())
    }

    /** One whole ride, over, and time enough after it for the next to be another; where it ended. */
    private fun trip(seconds: Int = 120): String = rideAndStop(seconds).also {
        rig.turnOff()
        rig.clock.pass(2 * TripRules.PAUSE_MS)
    }

    private fun withPanel() = TripFacts().with(rig.phone.projection).linked

    private fun shown() = kept()?.takeIf { !withPanel() }

    @Test
    fun `with nothing ever recorded there is nothing`() {
        assertNull(kept())
        rig.turnOn().ride(60).turnOff()
        assertNull("no panel ever connected", kept())
    }

    @Test
    fun `it is the last reading with the panel, offered as soon as the panel is gone and not while it is there`() {
        val bike = rideAndStop()
        assertNull("still with the bike", shown())
        rig.now(TripRig.DASH_LOST)
        assertEquals(bike, shown()!!.place)
        rig.stand(240)
        assertEquals("the trip is not over, and the place is offered all the same", bike, shown()!!.place)
        rig.now(TripRig.DASH)
        assertNull(shown())
    }

    @Test
    fun `the page hears of the place when it is written with the panel gone`() {
        rideAndStop()
        val before = rig.status.value.changes
        rig.now(TripRig.DASH_LOST)
        assertEquals(before + 1, rig.status.value.changes)
    }

    @Test
    fun `a bus taken right after the bike is switched off does not move it`() {
        val bike = rideAndStop()
        rig.now(TripRig.DASH_LOST).ride(180, mps = 1.3).ride(900, mps = 10.0).stand(600).turnOff()
        assertEquals(bike, shown()!!.place)
    }

    @Test
    fun `it is written when the bike stops, when the panel goes, at Desligar and now and then, not at each reading`() {
        rig.turnOn(TripRig.DASH).ride(1)
        val first = place(rig.reading())
        assertEquals("the first good reading after a connection, at once", first, kept()!!.place)
        rig.ride(29)
        assertEquals("nothing new in the first half minute", first, kept()!!.place)
        rig.ride(40)
        assertNotEquals("after a minute, for an app that the phone ends", first, kept()!!.place)
        val before = kept()!!.place
        rig.ride(20)
        assertEquals("not at each reading", before, kept()!!.place)
        rig.stand(10)
        assertEquals("at once when it stops", place(rig.reading()), kept()!!.place)
        rig.ride(15)
        val going = place(rig.reading())
        assertNotEquals(going, kept()!!.place)
        rig.turnOff()
        assertEquals("at Desligar, with the panel still there", going, kept()!!.place)
    }

    @Test
    fun `an app that the phone ends after a stop leaves the place`() {
        val bike = rideAndStop()
        rig.killed()
        assertEquals(bike, shown()!!.place)
    }

    @Test
    fun `with the Pod on its clock the place stays where the link was`() {
        rig.turnOn(TripRig.POD).ride(120).stand(20)
        val bike = place(rig.reading())
        rig.now(TripRig.POD_ON_CLOCK).ride(300)
        assertEquals(bike, shown()!!.place)
    }

    @Test
    fun `a ride with no good reading after another offers nothing, and not where the one before ended`() {
        trip()
        rig.turnOn(TripRig.DASH).ride(120, errorM = 60f).now(TripRig.DASH_LOST)
        assertNull(kept())
        rig.turnOff()
        assertNull(shown())
    }

    @Test
    fun `REau turned on or opened again with the panel there is a new connection`() {
        rideAndStop()
        rig.killed()
        assertNotNull(kept())
        rig.turnOn(TripRig.DASH)
        assertNull(kept())
        rig.stand(5).now(TripRig.DASH_LOST)
        assertNotNull("the first good reading makes it again", kept())
    }

    @Test
    fun `a panel that goes and comes back is a new connection, and before it comes the place is kept`() {
        val bike = rideAndStop()
        rig.now(TripRig.DASH_LOST).now(TripRig.SEARCHING)
        assertEquals(bike, shown()!!.place)
        rig.clock.pass(121_000)
        rig.now(TripRig.DASH)
        assertNull(kept())
        rig.stand(30).now(TripRig.DASH_LOST)
        assertEquals(bike, shown()!!.place)
    }

    @Test
    fun `a Pod that comes already on its clock is a new connection`() {
        rig.turnOn(TripRig.POD).ride(120).stand(20).turnOff()
        rig.clock.pass(2 * TripRules.PAUSE_MS)
        rig.turnOn(TripRig.POD_SEARCHING)
        assertNotNull(kept())
        rig.now(TripRig.POD_ON_CLOCK)
        assertNull(kept())
    }

    @Test
    fun `a Pod that leaves its clock for the link is a new connection`() {
        rig.turnOn(TripRig.POD).ride(120).stand(20).now(TripRig.POD_ON_CLOCK)
        assertNotNull("to its clock it is none", kept())
        rig.clock.pass(121_000)
        rig.now(TripRig.POD)
        assertNull(kept())
    }

    @Test
    fun `what was erased is kept again from the next connection on`() {
        rideAndStop()
        assertTrue(rig.recorder.erase(store.ids().single()))
        rig.now(TripRig.DASH_LOST).now(TripRig.DASH).stand(5).now(TripRig.DASH_LOST)
        assertNotNull(kept())
    }

    @Test
    fun `a link that flickers, or a bike switched off and on within two minutes, keeps the place, also with no good reading after it`() {
        val bike = rideAndStop()
        repeat(2) {
            rig.now(TripRig.DASH_LOST)
            rig.clock.pass(120_000)
            rig.now(TripRig.DASH).ride(30, errorM = 60f)
        }
        rig.now(TripRig.DASH_LOST)
        assertEquals(bike, shown()!!.place)
        rig.clock.pass(121_000)
        rig.now(TripRig.DASH)
        assertNull("for longer than that, it is another", kept())
    }

    @Test
    fun `the Pod's clock that flickers keeps the place, and one gone for long does not`() {
        rig.turnOn(TripRig.POD).ride(120).stand(20).now(TripRig.POD_ON_CLOCK)
        rig.clock.pass(300_000)
        rig.now(TripRig.POD_SEARCHING)
        rig.clock.pass(10_000)
        rig.now(TripRig.POD_ON_CLOCK)
        assertNotNull(kept())
        rig.now(TripRig.POD_SEARCHING)
        rig.clock.pass(121_000)
        rig.now(TripRig.POD_ON_CLOCK)
        assertNull(kept())
    }

    @Test
    fun `a Pod that comes on its clock a moment after its link went keeps the place`() {
        rig.turnOn(TripRig.POD).ride(120).stand(20).now(TripRig.POD_SEARCHING).now(TripRig.POD_ON_CLOCK)
        assertNotNull(kept())
    }

    @Test
    fun `an app that the phone ends just after a connection leaves where the bike is`() {
        trip()
        rig.turnOn(TripRig.DASH).ride(30).killed()
        assertNotNull(kept())
        rig.turnOn(TripRig.DASH).ride(30).now(TripRig.DASH_LOST)
        rig.clock.pass(121_000)
        rig.now(TripRig.DASH).ride(1)
        assertEquals("also after one that comes later", place(rig.reading()), kept()!!.place)
    }

    @Test
    fun `a connection while the recording rests from a failure is seen all the same`() {
        rig.phone.refuses = true
        rig.turnOn(TripRig.DASH)
        assertEquals(TripMoment.FAILED, rig.moment)
        assertTrue(store.parked.keep(TripParked(1, 0, 1, 1)))
        rig.now(TripRig.DASH_LOST)
        rig.clock.pass(121_000)
        rig.now(TripRig.DASH)
        assertEquals(TripMoment.FAILED, rig.moment)
        assertNull(kept())
    }

    @Test
    fun `the time of day set wrong does not bring an older place`() {
        trip()
        rig.clock.set(-30L * 86_400_000)
        val bike = trip()
        rig.clock.set(30L * 86_400_000)
        assertEquals(bike, shown()!!.place)
    }

    @Test
    fun `it does not depend on what became of the trips' files`() {
        val bike = trip()
        val file = store.fileOf(store.ids().first())
        file.writeBytes(ByteArray(file.length().toInt()))
        assertEquals(bike, kept()!!.place)
    }

    @Test
    fun `with the phone's Location off in the middle of a ride, no place is offered afterwards`() {
        trip()
        rig.turnOn(TripRig.DASH).ride(90)
        rig.phone.settings = TripFacts(wanted = true, phoneLocation = false)
        rig.recorder.look()
        rig.ride(30)
        assertNull(kept())
        rig.now(TripRig.DASH_LOST)
        assertNull(shown())
    }

    @Test
    fun `the GPS lost under a roof leaves the last good reading`() {
        rig.turnOn(TripRig.DASH).ride(120)
        val good = place(rig.reading())
        rig.ride(120, errorM = 60f).now(TripRig.DASH_LOST)
        assertEquals(good, shown()!!.place)
    }

    @Test
    fun `the switch turned off takes the place with it`() {
        rideAndStop()
        rig.now(TripRig.DASH_LOST)
        assertNotNull(kept())
        rig.phone.settings = TripFacts(wanted = false)
        rig.recorder.end()
        assertNull(kept())
    }

    @Test
    fun `its own switch turned off takes the place at once, and no reading brings it back while it is off`() {
        rideAndStop()
        rig.now(TripRig.DASH_LOST)
        assertNotNull(kept())
        val before = rig.status.value.changes
        rig.phone.settings = TripFacts(wanted = true, keepsSpot = false)
        rig.recorder.look()
        assertNull(kept())
        assertEquals("the screens hear of it", before + 1, rig.status.value.changes)
        rig.now(TripRig.DASH).ride(120)
        // Reading by reading, with no look of the recorder in between, which would take away what one of them wrote.
        repeat(9) {
            rig.recorder.take(rig.passing(0.0))
            assertNull("the panel is back, and the bike rode and stops", kept())
        }
        rig.turnOff()
        assertNull(kept())
        assertTrue("the trips go on being recorded", store.ids().isNotEmpty())
    }

    @Test
    fun `its own switch off before Desligar leaves no place, also when nobody looked in between`() {
        rideAndStop()
        rig.phone.settings = TripFacts(wanted = true, keepsSpot = false)
        rig.recorder.end()
        assertNull(kept())
    }

    @Test
    fun `it takes what was marked by hand too, as the trips' switch does`() {
        rig.turnOn(TripRig.DASH_LOST)
        store.parked.keep(TripParked.of(rig.reading(), rig.clock.wallMs(), -180, byHand = true))
        rig.phone.settings = TripFacts(wanted = true, keepsSpot = false)
        rig.recorder.look()
        assertNull(kept())
    }

    @Test
    fun `its own switch turned on again with the panel there, the next good reading is written at once`() {
        rideAndStop()
        assertNotNull("written, so that nothing is waited for at once any more", kept())
        rig.phone.settings = TripFacts(wanted = true, keepsSpot = false)
        rig.recorder.look()
        rig.ride(30)
        rig.phone.settings = TripFacts(wanted = true)
        rig.recorder.look()
        assertNull("no reading since", kept())
        rig.ride(1)
        assertNotNull(kept())
    }

    @Test
    fun `erasing the trip it is of takes it, and no older one stands in`() {
        trip()
        val older = store.ids().single()
        trip()
        val last = store.ids().first()
        val bike = kept()!!.place
        assertTrue(store.eraseAsked(older))
        assertEquals("not of that one", bike, kept()!!.place)
        trip()
        assertTrue(store.eraseAsked(store.ids().first()))
        assertNull(kept())
        assertTrue(last in store.ids())
    }

    @Test
    fun `erasing all of them, or the last there is, takes it`() {
        trip()
        assertTrue(store.eraseAsked(null))
        assertNull(kept())
        trip()
        // Of a time that is of no trip, as after one too short to be kept.
        assertTrue(store.parked.keep(TripParked(rig.clock.wallMs(), 0, 1, 1)))
        assertTrue(store.eraseAsked(store.ids().single()))
        assertNull(kept())
    }

    @Test
    fun `what was erased while the panel was there is not written again, until the bike makes another trip`() {
        rideAndStop()
        assertTrue(rig.recorder.erase(store.ids().single()))
        rig.stand(70).now(TripRig.DASH_LOST)
        assertNull(kept())
        rig.now(TripRig.DASH).ride(120).stand(20)
        assertNotNull(kept())
        assertTrue(rig.recorder.erase(null))
        rig.turnOff()
        assertNull(kept())
    }

    @Test
    fun `joining and separating do not move it, and it goes with the trip that has its time`() {
        trip(300)
        val bike = trip(300)
        val (second, first) = store.ids()
        assertTrue(TripEditor(store, held = null).edit(TripEdit.Join(first, second)))
        assertEquals(bike, kept()!!.place)
        assertTrue(TripEditor(store, held = null).edit(TripEdit.Separate(first, fromStart = true)))
        assertEquals(bike, kept()!!.place)
        assertTrue(store.eraseAsked(first))
        assertEquals(bike, kept()!!.place)
        assertTrue(store.eraseAsked(second))
        assertNull(kept())
    }

    @Test
    fun `the copy to keep the trips does not take it`() {
        trip()
        val copy = ByteArrayOutputStream().also { TripCopy(store).write(it) }.toByteArray()
        val names = ZipInputStream(ByteArrayInputStream(copy)).use { zip -> generateSequence { zip.nextEntry }.map { it.name }.toList() }
        assertTrue(names.toString(), names.isNotEmpty() && names.none { "parked" in it })
        assertTrue(store.eraseAll())
        assertEquals(1, TripCopy(store).read({ ByteArrayInputStream(copy) }).added)
        assertNull(kept())
    }

    @Test
    fun `a damaged file, or one of a later version, offers nothing`() {
        val whole = "1 100000000 -200000000 1774105200000 -180\n"
        assertNotNull(TripParked.read(whole))
        for (text in listOf("", whole.dropLast(1), whole.dropLast(3), "3" + whole.drop(1), "\u0000".repeat(40), "1 910000000 0 1 0\n", "1 0 1810000000 1 0\n", whole + "x")) {
            assertNull(text, TripParked.read(text))
        }
        trip()
        val file = File(rig.dir, "parked.spot")
        assertEquals(kept()!!.line(), file.readText())
        file.writeText(whole.dropLast(5))
        assertNull(kept())
    }

    @Test
    fun `the place is written the same way in every language, and says nothing as a text`() {
        val had = Locale.getDefault()
        val parked = TripParked(1, 0, 100_000_000, -200_000_000)
        try {
            Locale.setDefault(Locale.forLanguageTag("ar-EG-u-nu-arab"))
            // Put together here, or PrivacyGuardTest would take it for a place of somebody's.
            val zeros = "0".repeat(7)
            assertEquals("geo:10.$zeros,-20.$zeros?q=10.$zeros,-20.$zeros", parked.place)
        } finally {
            Locale.setDefault(had)
        }
        assertEquals("TripParked", parked.toString())
    }

    @Test
    fun `its time is on the timeline of the trip, whatever the time of day is set to on the way`() {
        rig.turnOn(TripRig.DASH).ride(60)
        rig.clock.set(-86_400_000)
        rig.ride(60).stand(20).turnOff()
        val trip = rig.trips.single()
        assertNotEquals(0, trip.totals.totalMs)
        assertTrue(kept()!!.atMs >= trip.endMs && kept()!!.atMs - trip.endMs < 60_000)
    }

    /** What the rider marks on the main screen: the place of a reading, by the phone's clock. */
    private fun mark(): TripParked = TripParked.of(rig.reading(), rig.clock.wallMs(), 0, byHand = true).also { assertTrue(store.parked.keep(it)) }

    @Test
    fun `a file of version 1, as the phones have it, is read, and one marked by hand is told apart`() {
        val seen = TripParked.read("1 100000000 200000000 5 -180\n")!!
        assertFalse(seen.byHand)
        assertEquals("1 100000000 200000000 5 -180\n", seen.line())
        val hand = TripParked.read("2 100000000 200000000 5 -180\n")!!
        assertTrue(hand.byHand)
        assertEquals("2 100000000 200000000 5 -180\n", hand.line())
        assertEquals(seen.place, hand.place)
        assertNull(TripParked.read("3 100000000 200000000 5 -180\n"))
    }

    @Test
    fun `how far and which way it is from a reading`() {
        val here = TripFix(0, 10.0, 20.0, 5f)
        val north = TripParked.of(TripFix(0, 10.001, 20.0, 5f), 1, 0)
        assertEquals(111.2, north.metersFrom(here), 0.5)
        assertEquals(0.0, north.bearingFrom(here), 0.01)
        assertEquals(90.0, TripParked.of(TripFix(0, 10.0, 20.001, 5f), 1, 0).bearingFrom(here), 0.1)
        assertEquals(180.0, TripParked.of(TripFix(0, 9.999, 20.0, 5f), 1, 0).bearingFrom(here), 0.01)
        assertEquals(270.0, TripParked.of(TripFix(0, 10.0, 19.999, 5f), 1, 0).bearingFrom(here), 0.1)
    }

    @Test
    fun `marked by hand, it is of no trip, and erasing the trips one by one leaves it, also the last one`() {
        trip()
        trip()
        rig.clock.pass(3_600_000)
        mark()
        for (id in store.ids()) assertTrue(store.eraseAsked(id))
        assertTrue(store.ids().isEmpty())
        assertTrue(kept()!!.byHand)
    }

    @Test
    fun `marked by hand while its trip could be taken to be the one, erasing that trip leaves it`() {
        trip()
        val id = store.ids().single()
        assertTrue(store.parked.keep(TripParked.of(rig.reading(), id + 1_000, 0, byHand = true)))
        assertTrue(store.eraseAsked(id))
        assertNotNull(kept())
    }

    @Test
    fun `erasing all of them takes what was marked by hand too`() {
        trip()
        mark()
        assertTrue(store.eraseAsked(null))
        assertNull(kept())
    }

    @Test
    fun `it can be marked with no trip at all`() {
        val here = mark()
        assertTrue(store.ids().isEmpty())
        assertEquals(here.line(), kept()!!.line())
    }

    @Test
    fun `marked with the dash connected, the next reading that stops the bike takes its place`() {
        rideAndStop()
        rig.clock.pass(1_000)
        mark()
        rig.ride(60)
        rig.stand(20)
        assertFalse(kept()!!.byHand)
        assertEquals(place(rig.reading()), kept()!!.place)
    }

    @Test
    fun `a reading that still waited to be written does not take the place of what was marked after it`() {
        rig.turnOn(TripRig.DASH).ride(65)
        rig.clock.pass(2_000)
        val here = TripParked(rig.clock.wallMs(), 0, 1, 1, byHand = true)
        assertTrue(store.parked.keep(here))
        rig.now(TripRig.DASH_LOST)
        assertEquals(here.line(), kept()!!.line())
    }

    @Test
    fun `it holds off only what is older than it by a moment`() {
        val hand = TripParked(1_000_000, 0, 1, 1, byHand = true)
        assertTrue(hand.holdsOff(1_000_000))
        assertTrue(hand.holdsOff(880_000))
        assertFalse(hand.holdsOff(879_999))
        assertFalse(hand.holdsOff(1_000_001))
        assertFalse(TripParked(1_000_000, 0, 1, 1).holdsOff(999_000))
    }

    @Test
    fun `with something in the way of the recording and the panel there, what was marked by hand stays, and what was seen does not`() {
        rideAndStop()
        val blocked = rig.phone.settings.copy(serviceLocates = false)
        rig.phone.settings = blocked
        rig.recorder.look()
        assertNull("seen by the recorder", kept())
        mark()
        rig.recorder.look()
        rig.recorder.tick()
        assertNotNull("marked by the rider", kept())
    }

    @Test
    fun `a new connection, and the switch off, take what was marked by hand as they take the rest`() {
        trip()
        mark()
        rig.turnOn(TripRig.DASH)
        assertNull("the bike may be taken anywhere", kept())
        rig.phone.settings = rig.phone.settings.copy(wanted = false)
        mark()
        rig.turnOff()
        assertNull(kept())
    }

    @Test
    fun `the recorder's writing asks and writes at once, and tells what was held off apart from what was written`() {
        val file = store.parked
        val hand = TripParked(1_000_000, 0, 1, 1, byHand = true)
        assertTrue(file.keep(hand))
        assertNull(file.keepSeen(TripParked(999_000, 0, 2, 2)))
        assertEquals(hand.line(), kept()!!.line())
        val later = TripParked(1_000_001, 0, 2, 2)
        assertEquals(true, file.keepSeen(later))
        assertEquals(later.line(), kept()!!.line())
    }

    @Test
    fun `with the trip under way erased, the page is told that the place is not being kept`() {
        rig.turnOn(TripRig.DASH).ride(65)
        assertFalse(rig.status.value.placeDropped)
        rig.recorder.erase(null)
        assertTrue(rig.status.value.placeDropped)
        rig.ride(65)
        assertFalse("another trip began", rig.status.value.placeDropped)
    }
}
