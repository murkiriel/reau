package com.reau.app.trips

import com.reau.app.data.ExitReasons
import com.reau.app.data.PastExit
import com.reau.app.data.ProcessStateSummary
import java.io.File
import java.util.TimeZone
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** The log of a trip, found by the times alone: in one file or in several, with the trip's process ended in the middle, on either side of midnight, with the clock set. The trip begins at noon. */
class TripLogsTest {
    @get:Rule val tmp = TemporaryFolder()
    private val zone = TimeZone.getDefault()
    private val phone by lazy { MadeUpPhone(tmp.newFolder("diag")) }

    /** An exit's time is written in the phone's zone, which here is the test's phone's. */
    @Before
    fun setUp() = TimeZone.setDefault(TimeZone.getTimeZone("GMT-3"))

    @After
    fun tearDown() = TimeZone.setDefault(zone)

    /** What Android told of the end of the process before, as REau writes it at its next start. */
    private fun exit(atMs: Long, reason: Int, importance: Int = 125, said: String? = null, state: String? = null) =
        "[exit] " + ExitReasons.describe(PastExit(atMs, "com.reau.app", 4321, reason, 0, importance, 90_000, 190_000, said, state))

    private fun files(log: TripLog) = log.spots.map { it.file }

    @Test
    fun `a trip has the log of its own time, from its first line to its last`() {
        phone.process().turnOn().ride(300).begin().ride(600)
        val trip = phone.trip
        val reading = phone.reading
        phone.ride(300).say("[aa] [AA] W: Decoder stall detected (no output for 3000ms").ride(300).turnOff()
        val log = TripLogs(phone.dir).of(trip, reading)
        assertTrue(log.whole)
        assertEquals(listOf(phone.file), files(log))
        assertEquals("the line right at its start or after it", MadeUpPhone.video(-50), MadeUpPhone.lineAt(log.spots.single()))
        assertEquals("what came five minutes later is of no trip of this one's", emptyList<TripSign>(), log.signs)
        assertEquals("[TripLog, []]", listOf(log, log.signs).toString())
    }

    @Test
    fun `two trips of one projection have each its own signs`() {
        val stall = "[aa] [AA] W: Decoder stall detected (no output for 3000ms"
        phone.process().turnOn().begin().ride(100).say(stall).ride(500)
        val first = phone.trip to phone.reading
        phone.pass(1_800_000).say("[ui] x").begin().ride(200).say(stall).ride(400)
        assertEquals(listOf(100), TripLogs(phone.dir).of(first.first, first.second).signs.map { ((it.atMs - first.first.id) / 1_000).toInt() })
        assertEquals(listOf(200), phone.look().signs.map { ((it.atMs - phone.trip.id) / 1_000).toInt() })
    }

    @Test
    fun `Desligar and Ligar in the middle are of the trip, and right after its end they are another ride's`() {
        val stall = "[aa] [AA] W: Decoder stall detected (no output for 3000ms"
        phone.process().turnOn().begin().ride(100).turnOff().pass(4_000).turnOn().ride(30).say(stall).ride(60)
        assertEquals(listOf("PICTURE_STILL 12:02:14"), phone.signs())
        assertEquals("one file, opened once", 1, phone.look().spots.size)
        phone.pass(20_000).say("[aa] [AA] W: AaReceiver: the session is open and Android Auto has sent no picture for 8 s")
        assertEquals("what comes in the two minutes after it is still of it", listOf("PICTURE_STILL 12:02:14", "AUTO_NO_PICTURE 12:03:34"), phone.signs())
        phone.turnOff().pass(4_000).turnOn().say("[heat] W: battery at 45.2 C").turnOff()
        assertEquals(listOf("PICTURE_STILL 12:02:14", "AUTO_NO_PICTURE 12:03:34"), phone.signs())
    }

    @Test
    fun `REau ended by the phone and back by itself - two files, and the second tells of the first`() {
        phone.process().turnOn().begin().ride(600)
        val (first, endedAt) = phone.file to phone.nowMs + 200
        phone.pass(3_000).process().say(exit(endedAt, reason = 3)).turnOn().ride(600)
        val log = phone.look()
        assertEquals(listOf(first, phone.file), files(log))
        assertTrue(log.whole)
        assertEquals(listOf("ENDED 12:10:00"), phone.signs())
        assertEquals(exit(endedAt, reason = 3), MadeUpPhone.lineAt(log.signs.single().spot).trim().substringAfter("             "))
        assertEquals("where the bike was then", 600_000, log.signs.single().point!!.tMs)
    }

    @Test
    fun `how the last process ended is told by the next one, however late, and by no other`() {
        phone.process().turnOn().begin().ride(600)
        val ride = phone.file
        val endedAt = phone.nowMs + 60_000
        phone.pass(20 * 3_600_000).process().say(exit(endedAt, reason = 13, said = "OneKeyClean"))
        val told = phone.file
        phone.pass(3_600_000).process().say(exit(phone.nowMs - 1_000, reason = 3))
        assertEquals(listOf("CLEARED 12:11:00"), phone.signs())
        val log = phone.look()
        assertEquals("the day after is none of the trip's log, but the sign is there", listOf(ride) to told, files(log) to log.signs.single().spot.file)
        assertTrue("it ended with the trip", log.whole)
    }

    @Test
    fun `each end by what it was - and REau's own, an update, and one that was not projecting are none`() {
        fun signs(reason: Int, importance: Int = 125, said: String? = null, afterMs: Long = 1_000): List<String> {
            val other = MadeUpPhone(tmp.newFolder()).process().turnOn().begin().ride(60)
            val at = other.nowMs + afterMs
            return other.pass(600_000).process().say(exit(at, reason, importance, said)).signs().map { it.substringBefore(' ') }
        }
        for (reason in listOf(2, 3, 9, 10, 11, 12, 13, 14)) assertEquals("$reason", listOf("ENDED"), signs(reason, said = "stop com.reau.app"))
        for (said in listOf("[REMOVE TASK] remove task", "SwipeUpClean", "OneKeyClean")) assertEquals(said, listOf("CLEARED"), signs(10, said = said))
        for (reason in listOf(4, 5, 6)) assertEquals("$reason", listOf("CRASHED"), signs(reason))
        for (reason in listOf(1, 7, 8, 15, 16)) assertEquals("$reason", emptyList<String>(), signs(reason))
        assertEquals("the app was in the background: Desligar had come first", emptyList<String>(), signs(10, importance = 400, said = "[REMOVE TASK] remove task"))
        assertEquals("long after the trip", emptyList<String>(), signs(3, afterMs = 121_000))
    }

    @Test
    fun `REau ended after Desligar, still in front of the rider, is no end of the trip's`() {
        fun signs(reason: Int, projecting: Boolean): List<String> {
            val look = ProcessStateSummary.Look(projecting, dashUp = projecting, screenOn = true, attempt = 0, batteryPct = 65, charging = false)
            val state = String(ProcessStateSummary.encode(ProcessStateSummary.State(look, screenOffAtSec = null, screenKnown = true)))
            val other = MadeUpPhone(tmp.newFolder()).process().turnOn().begin().ride(60)
            val at = other.nowMs + 20_000
            return other.pass(600_000).process().say(exit(at, reason, importance = 100, said = "[FORCE STOP] stop com.reau.app due to from pid 1", state)).signs()
        }
        for ((reason, trouble) in listOf(4 to "CRASHED", 6 to "CRASHED", 10 to "ENDED")) {
            assertEquals("$reason", listOf("$trouble 12:01:20") to emptyList<String>(), signs(reason, projecting = true) to signs(reason, projecting = false))
        }
    }

    @Test
    fun `a crash that the log and Android both tell of is one`() {
        phone.process().turnOn().begin().ride(60).say("[error] E: the app crashed: java.lang.IllegalStateException: x at y (crash-1.txt)")
        val at = phone.nowMs + 400
        phone.pass(5_000).process().say(exit(at, reason = 4))
        assertEquals(listOf("CRASHED 12:01:00"), phone.signs())
    }

    @Test
    fun `a trip over midnight, and one whose file was full, have both files, whatever their names`() {
        val late = MadeUpPhone(tmp.newFolder("late"), nowMs = FakeClock.NOON + 11 * 3_600_000 + 3_000_000).process().turnOn().begin().ride(900)
        val before = late.file
        late.roll().ride(60).say("[aa] [AA] W: Decoder stall detected (no output for 3000ms").ride(600)
        assertEquals("REau's names for two in the same second: the second one comes first by name", "ride-20260321-120000-2.log", twoInASecond().name)
        val log = late.look()
        assertEquals(listOf(before, late.file), files(log))
        assertTrue(log.whole)
        assertEquals(listOf("PICTURE_STILL 00:06:00"), late.signs())
    }

    private fun twoInASecond(): File {
        phone.process().turnOn().begin().say("[ui] x")
        val first = phone.file
        phone.roll().ride(60)
        assertEquals(listOf(first, phone.file), files(phone.look()))
        assertTrue(phone.file.name < first.name)
        return phone.file
    }

    @Test
    fun `with the log off, or erased, there is none - and of what is left of it, it is said that it is not all`() {
        assertEquals("not even the folder", listOf(emptyList<File>(), false), phone.begin().ride0(600).look().let { listOf(files(it), it.whole) })
        phone.pass(3_600_000).process().turnOn().say("[ui] another ride").pass(600_000).say("[ui] x")
        val none = phone.look()
        assertEquals("the log of another day", listOf(emptyList<File>(), false, 0), listOf(files(none), none.whole, none.signs.size))
        phone.begin().ride(600).turnOff().pass(1_000)
        assertTrue(phone.look().whole)
        // Turned on in the middle, and turned off before the end.
        val half = MadeUpPhone(tmp.newFolder())
        half.begin().ride0(120).process().turnOn().ride(480)
        assertEquals(listOf(1, false), half.look().let { listOf(it.spots.size, it.whole) })
        half.pass(5_000).process().turnOn().begin().ride(480).ride0(120)
        assertEquals(listOf(1, false), half.look().let { listOf(it.spots.size, it.whole) })
        half.pass(5_000).process().turnOn().begin().ride(480).ride0(50)
        assertTrue("less than a minute is nothing", half.look().whole)
    }

    /** Rides with nothing written in the log; with REau off, there is no point of the way either ([heard]). */
    private fun MadeUpPhone.ride0(seconds: Int, heard: Boolean = true) = apply {
        val kept = runCatching { file }.getOrNull()?.let { it to it.readBytes() }
        if (kept == null) {
            val nowhere = File(dir, "x").apply { dir.mkdirs() }
            process().ride(seconds, heard = heard).file.delete()
            nowhere.delete()
        } else {
            ride(seconds, heard = heard)
            kept.first.writeBytes(kept.second)
            kept.first.setLastModified(nowMs - seconds * 1_000L)
        }
    }

    @Test
    fun `with the clock set back in the middle the signs keep the trip's own time, and set ahead the log is not all`() {
        phone.process().turnOn().begin().ride(300).set(-3_600_000).say("[ui] x").ride(300).say("[aa] [AA] W: Decoder stall detected (no output for 3000ms").ride(300)
        assertEquals(listOf("PICTURE_STILL 12:10:00"), phone.signs())
        assertTrue(phone.look().whole)
        val ahead = MadeUpPhone(tmp.newFolder()).process().turnOn().begin().ride(300).set(3_600_000).ride(300)
        assertFalse(ahead.look().whole)
    }

    @Test
    fun `into another time zone, each sign has the hour of where it was`() {
        val stall = "[aa] [AA] W: Decoder stall detected (no output for 3000ms"
        phone.process().turnOn().begin().ride(300).say(stall).ride(300).cross(-120).ride(300).say(stall).ride(300)
        assertEquals(listOf("PICTURE_STILL 12:05:00", "PICTURE_STILL 13:15:00"), phone.signs())
        // Android tells of an end by the hour of where the phone is.
        TimeZone.setDefault(TimeZone.getTimeZone("GMT-2"))
        val at = phone.nowMs + 1_000
        phone.pass(5_000).process().say(exit(at, reason = 3))
        assertEquals("ENDED 13:20:01", phone.signs().last())
        assertTrue(phone.look().whole)
    }

    /** Whether the log of the trip that [phone] is on is whole, and how many seconds after its start each sign is. */
    private fun seen(phone: MadeUpPhone, trip: TripEntry = phone.trip, reading: TripReading = phone.reading) =
        TripLogs(phone.dir).of(trip, reading).let { log -> log.whole to log.signs.map { ((it.atMs - trip.id) / 1_000).toInt() } }

    @Test
    fun `with a border crossed with REau off each ride has its own signs`() {
        val stall = "[aa] [AA] W: Decoder stall detected (no output for 3000ms"
        // An hour back, an hour ahead, and two hours back; how long the first ride was, for how long REau stayed on after it, and off until the second.
        for (zone in listOf(-240, -120, -300)) for ((ride, on, off) in listOf(Triple(20, 0, 21), Triple(20, 0, 40), Triple(90, 0, 40), Triple(90, 0, 90), Triple(15, 20, 5), Triple(20, 120, 5))) {
            val two = MadeUpPhone(tmp.newFolder()).process().turnOn().say("[ui] x").begin().ride(ride * 30).say(stall).ride(ride * 30)
            val (trip, reading) = two.trip to two.reading
            two.pass(on * 60_000).say("[ui] x").turnOff().pass(off * 60_000).cross(zone).turnOn().say("[ui] x").begin().ride(1_200).say(stall).ride(1_200).turnOff()
            two.pass(1_000).say("[ui] x")
            val at = "to $zone, $off min after a ride of $ride min and $on min more"
            assertEquals(at, listOf(true to listOf(ride * 30), true to listOf(1_200)), listOf(seen(two, trip, reading), seen(two)))
        }
    }

    @Test
    fun `with REau begun again after the border the file of each ride is its own alone`() {
        for (zone in listOf(-240, -120)) for (off in listOf(21, 40)) {
            val two = MadeUpPhone(tmp.newFolder()).process().turnOn().say("[ui] x").begin().ride(2_400).turnOff()
            val (first, trip, reading) = Triple(two.file, two.trip, two.reading)
            two.pass(off * 60_000).cross(zone).process().turnOn().say("[ui] x").begin().ride(3_000).turnOff()
            assertEquals("to $zone, $off min after", listOf(listOf(first), listOf(two.file)), listOf(files(TripLogs(two.dir).of(trip, reading)), files(two.look())))
        }
    }

    @Test
    fun `with a border crossed with REau on, in a ride or long before or after it, the signs are where they were`() {
        val stall = "[aa] [AA] W: Decoder stall detected (no output for 3000ms"
        for (zone in listOf(-240, -120, -300)) for (crossed in listOf("before", "in", "after")) {
            fun MadeUpPhone.at(moment: String) = apply { if (moment == crossed) cross(zone) }
            // REau is on for hours before the ride and after it: by the hours alone the ride would be in the projection an hour from there, too.
            val on = MadeUpPhone(tmp.newFolder()).process().turnOn().say("[ui] x").pass(80 * 60_000).at("before").say("[ui] x").pass(80 * 60_000).say("[ui] x")
            on.begin().ride(300).say(stall).ride(300).at("in").ride(300).say(stall).ride(300)
            val (trip, reading) = on.trip to on.reading
            on.pass(80 * 60_000).at("after").say("[ui] x").pass(80 * 60_000).say("[ui] x").turnOff().pass(60_000).say("[ui] x")
            assertEquals("to $zone, $crossed the ride", true to listOf(300, 900), seen(on, trip, reading))
        }
    }

    @Test
    fun `over a border and back in a day, each ride has its own signs`() {
        val stall = "[aa] [AA] W: Decoder stall detected (no output for 3000ms"
        for (zone in listOf(-240, -120, -300)) {
            val phone = MadeUpPhone(tmp.newFolder()).process().turnOn().say("[ui] x").begin().ride(600).say(stall).ride(600).cross(zone).ride(600).say(stall).ride(3_000)
            val (trip, reading) = phone.trip to phone.reading
            phone.turnOff().pass(40 * 60_000).turnOn().say("[ui] x").begin().ride(3_000).say(stall).ride(600).cross(-180).ride(600).say(stall).ride(600).turnOff().pass(60_000).say("[ui] x")
            assertEquals("to $zone", listOf(true to listOf(600, 1_800), true to listOf(3_000, 4_200)), listOf(seen(phone, trip, reading), seen(phone)))
        }
    }

    @Test
    fun `the logs of the days after are not read, but for the first process, which tells how the trip's ended`() {
        fun blocks(): Int {
            var asked = 0
            TripLogs(phone.dir).of(phone.trip, phone.reading) { ++asked > 0 }
            return asked
        }
        phone.process().turnOn().begin().ride(60)
        val alone = blocks()
        phone.pass(3_600_000).process().say("[ui] x")
        val withTheNext = blocks()
        assertTrue(withTheNext > alone)
        repeat(5) { phone.pass(3_600_000).process().say("[ui] x") }
        assertEquals(withTheNext, blocks())
    }

    @Test
    fun `the GPS lost for a minute is told by the trip's own points, where the log saw it`() {
        phone.process().turnOn().begin().ride(120).ride(62, heard = false).ride(120).ride(50, heard = false).ride(60).stand(600).ride(60)
        assertEquals(listOf("NO_GPS 12:02:00"), phone.signs())
        assertEquals("the log's line of then", MadeUpPhone.video(-50), MadeUpPhone.lineAt(phone.look().signs.single().spot))
        // REau was not there: it is no fault of the GPS's.
        val off = MadeUpPhone(tmp.newFolder()).process().turnOn().begin().ride(120)
        off.ride0(90, heard = false).process().turnOn().ride(120)
        assertEquals(emptyList<String>(), off.signs())
    }

    @Test
    fun `a stop that ended far away, and a bike found where it was last seen, are no fault of the GPS's`() {
        // With the bike parked and its panel gone REau itself lets go of the GPS, and the panel may be back only when the bike is on its way.
        phone.process().turnOn().begin().ride(120).stand(600).ride(20, heard = false).ride(60).pass(90_000).ride(60)
        assertEquals(emptyList<String>(), phone.signs())
    }

    @Test
    fun `it only reads - neither the log nor its time of change is another afterwards`() {
        phone.process().turnOn().begin().ride(600)
        val (bytes, at) = phone.file.readBytes() to phone.file.lastModified()
        phone.look()
        assertArrayEquals(bytes, phone.file.readBytes())
        assertEquals(at, phone.file.lastModified())
        assertEquals(listOf(phone.file.name), phone.dir.list()!!.toList())
    }

    @Test
    fun `what else is in the folder is not looked at, and what cannot be read stops nothing`() {
        phone.process().turnOn().begin().ride(60)
        File(phone.dir, "ride-20260321-120001.log").mkdirs()
        for (name in listOf("logcat-1.txt", "crash-1.txt")) File(phone.dir, name).apply { writeText(phone.file.readText()) }.setLastModified(phone.nowMs)
        assertEquals(listOf(phone.file), files(phone.look()))
    }

    @Test
    fun `once nobody waits it reads no more`() {
        phone.process().turnOn().begin().ride(60).say("[aa] [AA] W: Decoder stall detected (no output for 3000ms").ride(60)
        val log = TripLogs(phone.dir).of(phone.trip, phone.reading) { false }
        assertEquals(listOf(0, 0), listOf(log.spots.size, log.signs.size))
    }
}
