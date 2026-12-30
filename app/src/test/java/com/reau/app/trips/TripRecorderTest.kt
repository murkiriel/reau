package com.reau.app.trips

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** The recording from Ligar to Desligar, with the real files and a made-up phone: when the GPS is on, what is recorded of each situation of a ride, what the page is told, and what happens when something fails. */
class TripRecorderTest {
    @get:Rule val folder = TemporaryFolder()
    private lateinit var rig: TripRig

    @Before
    fun setUp() {
        rig = TripRig(File(folder.root, "trips"))
    }

    private fun only() = rig.trips.single()
    private fun files() = rig.dir.list().orEmpty().size

    @Test
    fun `with no panel the GPS is on for eight minutes and nothing goes to the disk`() {
        rig.turnOn()
        assertTrue(rig.phone.gps)
        rig.stand(480)
        assertTrue(rig.phone.gps)
        rig.stand(10)
        assertFalse(rig.phone.gps)
        assertEquals(TripMoment.WAITING, rig.moment)
        rig.now(TripRig.DASH)
        assertTrue("the panel connects, and it is on again", rig.phone.gps)
        assertEquals(0, files())
    }

    @Test
    fun `a ride with the dash is recorded, from its first movement to its last`() {
        rig.turnOn().now(TripRig.DASH).stand(60).ride(120).stand(60).turnOff()
        assertFalse(rig.phone.gps)
        assertEquals("the end, standing at home, is no part of it", 120_000, only().totals.totalMs)
        assertEquals("119 seconds between 120 readings", 119 * 15, only().totals.meters)
        assertTrue(rig.store.isSettled(only().id))
    }

    @Test
    fun `the way from before the panel connected is in the trip`() {
        rig.turnOn().stand(10).ride(40)
        assertEquals("in the memory alone until then", 0, files())
        assertEquals(TripMoment.WAITING, rig.moment)
        rig.now(TripRig.DASH).ride(60).turnOff()
        assertEquals(99_000, only().totals.totalMs)
    }

    @Test
    fun `a panel slow to connect finds the GPS on while the bike moves, and the last five minutes kept`() {
        rig.turnOn().ride(400)
        assertTrue(rig.phone.gps)
        rig.now(TripRig.DASH).ride(60).turnOff()
        assertEquals(360_000, only().totals.totalMs)
    }

    @Test
    fun `the wallpaper is recorded like Android Auto`() {
        rig.turnOn().now(TripRig.DASH.copy(card = true)).ride(60).turnOff()
        assertEquals(59_000, only().totals.totalMs)
    }

    @Test
    fun `the analog screen and a dash that comes and goes do not cut the trip`() {
        rig.turnOn().now(TripRig.DASH).ride(60).now(TripRig.DASH.copy(dashAnalog = true)).ride(60)
        rig.now(TripRig.DASH_LOST).ride(400).now(TripRig.DASH).ride(60).turnOff()
        assertEquals(579_000, only().totals.movingMs)
        assertEquals(579_000, only().totals.totalMs)
    }

    @Test
    fun `the bike switched off lets go of the GPS after eight minutes, and leaves the trip closed`() {
        rig.turnOn().now(TripRig.DASH).ride(60).stand(10).now(TripRig.DASH_LOST).stand(470)
        assertTrue(rig.phone.gps)
        rig.stand(20)
        assertFalse(rig.phone.gps)
        assertEquals(TripMoment.WAITING, rig.moment)
        assertNull("it is not being recorded any more", rig.status.value.current)
        rig.stand(720)
        assertTrue("its pause is over", rig.store.isSettled(only().id))
        assertEquals(60_000, only().totals.totalMs)
    }

    @Test
    fun `the Pod with no route goes on while the bike moves, and for as long as REau does when it stands`() {
        rig.turnOn(TripRig.POD_SEARCHING).now(TripRig.POD).ride(60).now(TripRig.POD_ON_CLOCK).ride(4_000)
        assertTrue(rig.phone.gps)
        rig.stand(2_400)
        assertTrue("a long lunch", rig.phone.gps)
        rig.ride(60)
        assertEquals("leaving again is seen, as another trip", 2, rig.trips.size)
        rig.stand(3_590)
        assertTrue(rig.phone.gps)
        rig.stand(30)
        assertFalse(rig.phone.gps)
        assertEquals(4_060_000, rig.trips.last().totals.totalMs)
    }

    @Test
    fun `a Pod that is lost has the eight minutes of the dash, and any sign of the rider brings the GPS back`() {
        rig.turnOn(TripRig.POD).ride(60).now(TripRig.POD_LOST).stand(500)
        assertFalse(rig.phone.gps)
        rig.phone.signMs = rig.clock.sinceStartMs()
        rig.stand(10)
        assertTrue(rig.phone.gps)
        rig.stand(500)
        assertFalse("for eight minutes more", rig.phone.gps)
    }

    @Test
    fun `a slow queue after a stop is in the trip, and the walk away from a parked bike is not`() {
        rig.turnOn().now(TripRig.DASH).ride(60).stand(20).ride(360, mps = 1.5)
        assertEquals(TripMoment.MOVING, rig.moment)
        rig.ride(60).turnOff()
        assertEquals(TripTotals(meters = only().totals.meters, movingMeters = only().totals.movingMeters, movingMs = 479_000, standingMs = 20_000, topCms = 1_500, climbM = 0), only().totals)
        assertEquals(119 * 15.0 + 360 * 1.5, only().totals.meters.toDouble(), 20.0)
        for ((name, here, away) in listOf(Triple("dash", TripRig.DASH, TripRig.DASH_LOST), Triple("clock", TripRig.POD, TripRig.POD_ON_CLOCK))) {
            val parked = TripRig(File(folder.root, name)).turnOn(here).ride(60).stand(20).now(away).ride(900, mps = 1.5)
            assertEquals(name, 60_000, parked.trips.single().totals.totalMs)
        }
    }

    @Test
    fun `with the dash gone and the bike parked, another vehicle is no part of the trip and does not hold the GPS`() {
        rig.turnOn().now(TripRig.DASH).ride(60).stand(10).now(TripRig.DASH_LOST).stand(360)
        assertTrue(rig.phone.gps)
        rig.ride(100)
        assertTrue("it is still listened to for the bike, whose dash may come back", rig.phone.gps)
        assertEquals(TripMoment.WAITING, rig.moment)
        assertNull(rig.status.value.current)
        rig.ride(30)
        assertFalse("but no longer than with nothing moving", rig.phone.gps)
        assertEquals(60_000, only().totals.totalMs)
        // An hour later the rider is back at the bike.
        rig.ride(3_600).now(TripRig.DASH).ride(60).turnOff()
        assertEquals(listOf(59_000, 60_000), rig.trips.map { it.totals.totalMs })
    }

    @Test
    fun `a stop of up to five minutes with the dash gone does not cut the trip`() {
        rig.turnOn().now(TripRig.DASH).ride(60).now(TripRig.DASH_LOST).ride(300).stand(298).ride(600).stand(20)
        assertEquals(1_258_000, only().totals.totalMs)
        assertEquals(TripMoment.STANDING, rig.moment)
        assertTrue(rig.phone.gps)
    }

    @Test
    fun `after a longer one the way waits in the memory for the dash, and is in the trip when it comes back`() {
        // It leaves between two looks at the phone, which are ten seconds apart.
        rig.turnOn().now(TripRig.DASH).ride(60).now(TripRig.DASH_LOST).stand(305).ride(40)
        assertEquals(60_000, only().totals.totalMs)
        assertEquals(TripMoment.WAITING, rig.moment)
        rig.now(TripRig.DASH).ride(60).turnOff()
        assertEquals(464_000, only().totals.totalMs)
        assertEquals(305_000, only().totals.standingMs)
    }

    @Test
    fun `what moved and stopped long before the dash came back was something else`() {
        rig.turnOn().now(TripRig.DASH).ride(60).now(TripRig.DASH_LOST).stand(330).ride(40).stand(130)
        rig.now(TripRig.DASH).ride(60).turnOff()
        assertEquals("the 615 m made meanwhile are of a way that is not known", 123_000.0, only().totals.lostMs.toDouble(), 10.0)
        assertEquals(500_000, only().totals.run { standingMs + lostMs })
        assertEquals(119_000, only().totals.movingMs)
    }

    @Test
    fun `a long stop is time standing also when the dash is back only with the bike on its way`() {
        rig.turnOn().now(TripRig.DASH).ride(300).now(TripRig.DASH_LOST).stand(720)
        assertFalse("let go of in the stop, the GPS is back with the dash", rig.phone.gps)
        rig.ride(20).now(TripRig.DASH).ride(300).turnOff()
        assertEquals("the 315 m until then", 63_000.0, only().totals.lostMs.toDouble(), 10.0)
        assertEquals("from the first reading of the stop to the first of the way", 740_000, only().totals.run { standingMs + lostMs })
        assertEquals("none of the way is missing", 619 * 15, only().totals.meters)
    }

    @Test
    fun `the walk out of a garage under the ground does not go on as the ride`() {
        rig.turnOn().now(TripRig.DASH).ride(60).ride(20, mps = 3.0, errorM = 60f).now(TripRig.DASH_LOST).stand(0).ride(20, mps = 1.3, errorM = 60f).ride(600, mps = 1.3)
        assertEquals(59_000, only().totals.totalMs)
        assertFalse(rig.phone.gps)
    }

    @Test
    fun `a tunnel with the dash gone loses nothing of the ride`() {
        rig.turnOn().now(TripRig.DASH).ride(60).now(TripRig.DASH_LOST).ride(60).ride(60, errorM = 60f).ride(60).turnOff()
        assertEquals(239_000, only().totals.totalMs)
        assertEquals(61_000, only().totals.lostMs)
        assertEquals(239 * 15, only().totals.meters)
    }

    @Test
    fun `a Pod that is lost is like the dash, and one on its clock says nothing`() {
        rig.turnOn(TripRig.POD).ride(60).now(TripRig.POD_LOST).stand(310).ride(40)
        assertEquals(60_000, only().totals.totalMs)
        rig.now(TripRig.POD).ride(10).stand(20)
        assertEquals(420_000, only().totals.totalMs)
        // On its clock it may be a ride with no route: however long the stop, what leaves is written.
        rig.now(TripRig.POD_ON_CLOCK).stand(600).ride(10).stand(600)
        // A new route is a sign of the rider and has the Pod looked for: the five minutes begin only there.
        rig.phone.signMs = rig.clock.sinceStartMs()
        rig.now(TripRig.POD_LOST).stand(280).ride(60).turnOff()
        assertEquals(1_989_000, only().totals.totalMs)
    }

    @Test
    fun `the network server records nothing with no dash, and changes nothing for the Pod`() {
        rig.turnOn(TripRig.SEARCHING.copy(networkServer = true)).ride(60)
        assertFalse(rig.phone.gps)
        assertEquals(0, rig.phone.asked)
        assertEquals(TripHindrance.SERVER_ONLY, rig.status.value.hindrance)
        rig.turnOff().turnOn(TripRig.POD.copy(networkServer = true)).ride(60).turnOff()
        assertEquals(1, rig.trips.size)
    }

    @Test
    fun `turned off and on again on the way it is one trip, once the panel is back`() {
        rig.turnOn().now(TripRig.DASH).ride(60).turnOff()
        rig.clock.pass(120_000)
        rig.turnOn().ride(30)
        assertEquals("not before the panel", 59_000, only().totals.totalMs)
        rig.now(TripRig.DASH).ride(30).turnOff()
        assertEquals(59_000 + 121_000 + 59_000, only().totals.totalMs)
        assertEquals("where it went meanwhile was not seen, but it was found where it was", 121_000, only().totals.standingMs)
    }

    @Test
    fun `ended by the phone it loses ten seconds at most, and goes on`() {
        rig.turnOn().now(TripRig.DASH).ride(65).killed()
        assertEquals(59_000, only().totals.totalMs)
        rig.turnOn().now(TripRig.DASH).ride(60).turnOff()
        assertEquals(125_000 - 1_000, only().totals.totalMs)
    }

    @Test
    fun `back by itself with no location in the service, it says to turn REau off and on`() {
        rig.phone.settings = rig.phone.settings.copy(serviceLocates = false)
        rig.turnOn().now(TripRig.DASH).ride(60).turnOff()
        assertEquals(0, rig.phone.asked)
        assertEquals(listOf("not recording: TURN_ON_AGAIN"), rig.log)
        assertEquals("and off, nothing is in the way", TripStatus(changes = rig.status.value.changes), rig.status.value)
    }

    @Test
    fun `what gets in the way in the middle lets go of the GPS at once, and out of the way the trip goes on`() {
        for (hindrance in listOf(TripHindrance.LOCATION_NOT_USED, TripHindrance.PHONE_LOCATION_OFF)) {
            val rig = TripRig(File(folder.root, hindrance.name)).turnOn().now(TripRig.DASH).ride(60)
            val usual = rig.phone.settings
            rig.phone.settings = if (hindrance == TripHindrance.LOCATION_NOT_USED) usual.copy(useLocation = false) else usual.copy(phoneLocation = false)
            rig.recorder.look()
            assertFalse("$hindrance", rig.phone.gps)
            assertEquals(hindrance, rig.status.value.hindrance)
            rig.ride(100)
            rig.phone.settings = usual
            rig.ride(70).turnOff()
            assertEquals("with no GPS until the next look, ten seconds after", 111_000, rig.trips.single().totals.lostMs)
            assertEquals(229_000, rig.trips.single().totals.totalMs)
        }
    }

    @Test
    fun `the phone almost full stops the recording, and with room again it goes on by itself`() {
        rig.turnOn().now(TripRig.DASH).ride(60)
        rig.phone.free = TripRoom.LEAST_BYTES - 1
        rig.ride(10)
        assertFalse(rig.phone.gps)
        assertEquals(TripHindrance.NO_ROOM, rig.status.value.hindrance)
        assertEquals(TripMoment.WAITING, rig.moment)
        rig.phone.free = TripRoom.AGAIN_BYTES
        rig.ride(60)
        assertNull(rig.status.value.hindrance)
        assertEquals(TripMoment.MOVING, rig.moment)
        rig.turnOff()
        assertEquals(1, rig.trips.size)
    }

    @Test
    fun `a file that cannot be written rests the recording, never more than that, and it tries again by itself`() {
        rig.dir.writeText("a file where the folder should be")
        rig.turnOn().now(TripRig.DASH).ride(60)
        assertEquals(TripMoment.FAILED, rig.moment)
        assertFalse(rig.phone.gps)
        assertEquals("W: not recording: FileNotFoundException; tried again in 5 min", rig.log.last())
        rig.dir.delete()
        rig.now(TripRig.DASH_LOST).now(TripRig.DASH).ride(200)
        assertEquals("not before its time", TripMoment.FAILED, rig.moment)
        rig.ride(200)
        assertEquals(TripMoment.MOVING, rig.moment)
        rig.turnOff()
        assertEquals(1, rig.trips.size)
    }

    @Test
    fun `a phone that gives no GPS is asked again after a while, not all the time`() {
        rig.phone.refuses = true
        rig.turnOn().now(TripRig.DASH).stand(290)
        assertEquals(TripMoment.FAILED, rig.moment)
        assertEquals(1, rig.phone.asked)
        rig.phone.refuses = false
        rig.stand(10).ride(60).turnOff()
        assertEquals(2, rig.phone.asked)
        assertEquals(1, rig.trips.size)
    }

    @Test
    fun `a reading with REau off closes everything, even if nobody said that it was off`() {
        rig.turnOn().now(TripRig.DASH).ride(60)
        rig.phone.projection = com.reau.app.service.Projection()
        rig.ride(1)
        assertFalse(rig.phone.gps)
        assertEquals(TripMoment.OFF, rig.moment)
        assertTrue(rig.store.isSettled(only().id))
        assertEquals(59_000, only().totals.totalMs)
    }

    @Test
    fun `a reading that comes late lets go of the GPS and is not recorded`() {
        rig.turnOn().now(TripRig.DASH).ride(60).turnOff()
        val size = rig.store.bytes()
        rig.phone.projection = TripRig.DASH
        rig.phone.startGps()
        rig.recorder.take(rig.reading())
        assertFalse(rig.phone.gps)
        assertEquals(size, rig.store.bytes())
    }

    @Test
    fun `turned off twice is once`() {
        rig.turnOn().now(TripRig.DASH).ride(60).turnOff()
        val status = rig.status.value
        val lines = rig.log.size
        rig.turnOff()
        rig.recorder.tick()
        assertEquals(status, rig.status.value)
        assertEquals(lines, rig.log.size)
    }

    @Test
    fun `an end that cannot be written still lets go of the GPS`() {
        rig.turnOn().now(TripRig.DASH)
        rig.dir.writeText("a file where the folder should be")
        rig.ride(2)
        rig.recorder.take(rig.reading())
        rig.turnOff()
        assertFalse(rig.phone.gps)
        assertEquals(TripMoment.OFF, rig.moment)
    }

    @Test
    fun `the page is told each moment of a ride`() {
        val seen = ArrayList<TripMoment>()
        fun look() = apply { if (seen.lastOrNull() != rig.moment) seen += rig.moment }
        rig.turnOn()
        look()
        rig.phone.stopGps()
        rig.now(TripRig.DASH)
        look()
        rig.phone.startGps()
        rig.stand(3)
        look()
        rig.ride(5)
        look()
        assertNotNull(rig.status.value.current)
        rig.ride(30, errorM = 60f)
        look()
        assertNotNull("in a tunnel the trip is still on", rig.status.value.current)
        rig.ride(5)
        look()
        rig.stand(10)
        look()
        rig.stand(1_210)
        look()
        assertNull("its pause is over", rig.status.value.current)
        rig.turnOff()
        look()
        assertEquals(
            listOf(
                TripMoment.WAITING, TripMoment.SEARCHING, TripMoment.READY, TripMoment.MOVING, TripMoment.SEARCHING, TripMoment.MOVING,
                TripMoment.STANDING, TripMoment.READY, TripMoment.OFF,
            ),
            seen,
        )
    }

    @Test
    fun `readings with too much error hold nothing on once the panel is gone`() {
        rig.turnOn().now(TripRig.DASH).ride(60).now(TripRig.DASH_LOST).ride(470, errorM = 60f)
        assertTrue(rig.phone.gps)
        rig.ride(20, errorM = 60f)
        assertFalse(rig.phone.gps)
    }

    @Test
    fun `a stop of more than twenty minutes closes the trip, and the next movement is another`() {
        rig.turnOn().now(TripRig.DASH).ride(60).stand(1_190)
        assertEquals(rig.trips.single().id, rig.status.value.current)
        assertFalse(rig.store.isSettled(only().id))
        rig.stand(30)
        assertTrue(rig.store.isSettled(only().id))
        rig.ride(60).turnOff()
        assertEquals(listOf(59_000, 60_000), rig.trips.map { it.totals.totalMs })
    }

    @Test
    fun `the page is told which trip may still be written to, also when nothing is being recorded`() {
        rig.turnOn().now(TripRig.DASH)
        assertNull("there is none yet", rig.status.value.held)
        rig.ride(60)
        assertEquals(only().id, rig.status.value.held)
        rig.now(TripRig.DASH_LOST).stand(400)
        assertNull("with the bike switched off it is not being recorded", rig.status.value.current)
        assertEquals("and goes on if the bike does", only().id, rig.status.value.held)
        assertTrue("so it is not over", rig.status.value.mayChange(only().id))
        assertFalse(rig.status.value.mayChange(only().id + 1))
        rig.stand(1_110)
        assertNull("its pause is over, and what may still be told of it too", rig.status.value.held)
        assertFalse(rig.status.value.mayChange(only().id))
        rig.now(TripRig.DASH).ride(60)
        assertEquals("the next one", rig.trips.first().id, rig.status.value.held)
        assertEquals(2, rig.trips.size)
        rig.recorder.erase(rig.trips.first().id)
        assertNull(rig.status.value.held)
        rig.ride(60).turnOff()
        assertNull("off, REau writes to none", rig.status.value.held)
        rig.turnOn()
        assertEquals("and on again, to the last one", rig.trips.first().id, rig.status.value.held)
    }

    @Test
    fun `the trip under way erased, its way begins again as another`() {
        rig.turnOn().now(TripRig.DASH).ride(60)
        val first = only().id
        val changes = rig.status.value.changes
        assertTrue(rig.recorder.erase(first))
        assertEquals(0, files())
        assertTrue(rig.status.value.changes > changes)
        rig.ride(60).turnOff()
        assertTrue(only().id > first)
        assertEquals(59_000, only().totals.totalMs)
    }

    @Test
    fun `another one erased, the trip under way goes on, and all of them erased takes it too`() {
        rig.turnOn().now(TripRig.DASH).ride(60).turnOff()
        val first = only().id
        rig.clock.pass(2 * TripRules.PAUSE_MS)
        rig.turnOn().now(TripRig.DASH).ride(60)
        assertTrue(rig.recorder.erase(first))
        assertTrue("asked for twice, it is gone all the same", rig.recorder.erase(first))
        assertEquals(rig.status.value.current, only().id)
        rig.ride(60)
        assertEquals("and grows", 119_000, only().totals.totalMs)
        assertTrue(rig.recorder.erase(null))
        assertEquals(0, files())
        rig.turnOff()
        assertEquals(0, files())
    }

    @Test
    fun `one that would not go is told of, alone and among all of them`() {
        rig.turnOn().now(TripRig.DASH).ride(60).turnOff()
        // A folder with something in it is not deleted.
        val stuck = File(rig.dir, "7.trip").apply { mkdirs() }
        File(stuck, "inside").writeText("x")
        assertFalse(rig.recorder.erase(7))
        assertFalse(rig.recorder.erase(null))
        assertEquals(listOf(stuck.name), rig.dir.list()!!.toList())
    }

    @Test
    fun `erased before the panel connects, what was in the memory is gone too`() {
        rig.turnOn().ride(40)
        rig.recorder.erase(null)
        rig.now(TripRig.DASH).ride(60).turnOff()
        assertEquals(59_000, only().totals.totalMs)
    }

    @Test
    fun `the bike is said to have moved when it covers ground, not when the GPS wavers around it`() {
        rig.turnOn(TripRig.POD_ON_CLOCK).stand(60)
        assertNull(rig.recorder.movedMs)
        rig.ride(60)
        assertTrue(rig.clock.sinceStartMs() - checkNotNull(rig.recorder.movedMs) <= 11_000)
        rig.ride(600, mps = 2.5)
        assertTrue("in a slow queue too", rig.clock.sinceStartMs() - checkNotNull(rig.recorder.movedMs) <= 61_000)
        repeat(60) { rig.ride(12, mps = 5.0).stand(10) }
        assertTrue("and sixty metres at a time", rig.clock.sinceStartMs() - checkNotNull(rig.recorder.movedMs) <= 6 * 22_000)
        // Parked, with the GPS swinging to and fro for an hour, each time fast enough to look like a start.
        fun swing() = repeat(300) { rig.stand(6).ride(6, mps = if (it % 2 == 0) 10.0 else -10.0) }
        val arrived = rig.clock.sinceStartMs()
        swing()
        assertTrue("one swing may still end the way it came", checkNotNull(rig.recorder.movedMs) - arrived < 60_000)
        // The last hundred and fifty metres were covered some way before it stopped: from there the swings would reach far enough.
        rig.ride(69).stand(400)
        val parked = rig.recorder.movedMs
        swing()
        assertEquals("and after some minutes none", parked, rig.recorder.movedMs)
    }

    @Test
    fun `the page hears of new points every ten seconds, and of nothing while the bike stands`() {
        rig.turnOn().now(TripRig.DASH).ride(60)
        val moving = rig.status.value.changes
        rig.ride(30)
        assertEquals(moving + 3, rig.status.value.changes)
        rig.stand(20)
        val standing = rig.status.value.changes
        rig.stand(100)
        assertEquals(standing, rig.status.value.changes)
    }

    @Test
    fun `the log says when the GPS is on and off and why nothing is recorded, once each`() {
        rig.turnOn().now(TripRig.DASH).ride(60).stand(60).now(TripRig.DASH_LOST).stand(500).now(TripRig.DASH).stand(100).turnOff()
        assertEquals(listOf("the GPS is on", "the GPS is off", "the GPS is on", "the GPS is off"), rig.log)
    }

    @Test
    fun `before any panel a moving bike holds the GPS past the quiet time`() {
        rig.turnOn().ride(600)
        assertTrue(rig.phone.gps)
    }
}
