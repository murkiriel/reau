package com.reau.app.trips

import android.content.pm.ServiceInfo
import com.reau.app.service.Projection
import com.reau.app.service.ProjectionResume
import com.reau.app.settings.REauSettings
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * REau taken off the recent apps in the middle of a ride. Android keeps a foreground service going, and the recording hangs on that service and on the process, and on nothing of a screen. A maker's own cleaning may
 * end the process all the same: then the trip has all but its last ten seconds. What only a device can show is in TripWithNoScreenOnDeviceTest.
 */
class TripWithNoScreenTest {
    @get:Rule val tmp = TemporaryFolder()
    private val main = File("src/main/java/com/reau/app")
    private val rig by lazy { TripRig(File(tmp.root, "trips")) }

    /** The code of the app's files, by name, with no comments. */
    private val code = main.walkTopDown().filter { it.extension == "kt" }.associate { file ->
        file.relativeTo(main).path to file.readText().replace(Regex("""/\*.*?\*/""", RegexOption.DOT_MATCHES_ALL), "").replace(Regex("""(?m)(^|\s)//.*$"""), "")
    }

    @Test
    fun `the service outlives its task, and at that moment it leaves a mark and does nothing else`() {
        val declared = Regex("""<service\s[^>]*ProjectionService"[^>]*>""").findAll(File("src/main/AndroidManifest.xml").readText()).single().value
        assertFalse(declared, "stopWithTask" in declared)
        assertTrue("with no screen the GPS is heard by the service's own type", Regex("""foregroundServiceType="[^"]*\blocation\b""").containsMatchIn(declared))
        val removed = code.getValue("service/ProjectionService.kt").substringAfter("override fun onTaskRemoved(rootIntent: Intent?) {\n").substringBefore("\n    }\n").lines().map { it.trim() }
        assertEquals(listOf("runCatching { resumeBook.taskRemoved(System.currentTimeMillis()) }", "super.onTaskRemoved(rootIntent)"), removed)
        assertEquals("nothing else hears of it", setOf("service/ProjectionService.kt"), code.filterValues { "onTaskRemoved" in it }.keys)
    }

    @Test
    fun `no screen holds the recording, and none ends it by going away`() {
        for ((name, text) in code.filterKeys { it.startsWith("trips/") }) {
            val screen = Regex("""\b(Activity|Lifecycle\w*|lifecycleScope|viewModelScope|LocalContext|Composable|ComponentActivity)\b""").find(text)?.value
            assertEquals("$name has something of a screen", null, screen)
        }
        val watch = code.getValue("trips/TripWatch.kt")
        assertTrue("it keeps the app, not the activity that spoke to it", "val app = context.applicationContext\n" in watch && "{ open(app) }" in watch)
        val asked = code.filterKeys { !it.startsWith("trips/") }.mapValues { (_, text) -> Regex("""\bTripWatch\.(\w+)""").findAll(text).map { it.groupValues[1] }.toSortedSet().toList() }.filterValues { it.isNotEmpty() }
        assertEquals(
            mapOf(
                "REauApp.kt" to listOf("follow"), "MainActivity.kt" to listOf("follow"), "bikes/PanelWait.kt" to listOf("follow"), "bikes/BikeErase.kt" to listOf("runs", "store"), "service/ProjectionService.kt" to listOf("movedMs"),
                "ui/TripsScreen.kt" to listOf("erase", "look", "status", "store"), "ui/TripsScreenBikes.kt" to listOf("eraseBike"),
                "ui/BikeDataScreen.kt" to listOf("change", "erase", "status", "store"), "bikes/BikeShelves.kt" to listOf("store"), "ui/TripTile.kt" to listOf("look", "status", "store"), "ui/TripScreen.kt" to listOf("change", "logOf"),
                "ui/TripOut.kt" to listOf("change"), "bikes/BikeWatch.kt" to listOf("change", "runs", "store"), "ui/TripOpenHost.kt" to listOf("change"), "ui/TripHomeCard.kt" to listOf("change", "status", "store"), "ui/TripPlacesCard.kt" to listOf("change", "mark", "status", "store"), "ui/TripNotice.kt" to listOf("follow"),
                "backup/BackupAndroid.kt" to listOf("store"), "backup/BackupCounts.kt" to listOf("store"), "backup/Backups.kt" to listOf("change", "follow"),
            ),
            asked,
        )
        val activity = code.getValue("MainActivity.kt").lines().filter { "TripWatch" in it }.map { it.trim() }
        assertEquals("the activity, only when the rider changes a setting", listOf("}.also { settingsChanged(before, it); dashSearch.afterSettings(before, it); com.reau.app.trips.TripWatch.follow(this, it) }"), activity)
    }

    @Test
    fun `told of the settings once, when the app began, it records the whole ride and closes it at Desligar`() {
        val turns = JavaTurns()
        lateinit var recorder: TripRecorder
        val projection = MutableStateFlow(Projection())
        val startedAt = MutableStateFlow<Long?>(null)
        val runs = TripRuns(projection, startedAt, CoroutineScope(Dispatchers.Unconfined)) {
            recorder = TripRecorder(rig.store, rig.phone, rig.status) { rig.log += it }
            TripThread(turns, recorder, periodMs = 5)
        }
        runs.follow(REauSettings(tripHistory = true, tripHistoryAnswered = true))
        fun say(state: Projection) {
            rig.phone.projection = state
            projection.value = state
        }
        fun ride(seconds: Int) {
            val done = CountDownLatch(1)
            turns.put { repeat(seconds) { recorder.take(rig.passing()) }; done.countDown() }
            assertTrue(done.await(WAIT_S, TimeUnit.SECONDS))
        }
        startedAt.value = 1
        say(TripRig.DASH)
        ride(60)
        // The rider wipes REau off the recent apps: nobody tells the recording, which has only the service and the GPS to go by.
        ride(600)
        say(TripRig.DASH_LOST)
        ride(30)
        say(TripRig.DASH)
        ride(30)
        say(Projection(stopping = true))
        val trip = rig.trips.single()
        assertEquals(719_000, trip.totals.totalMs)
        assertTrue(rig.store.isSettled(trip.id))
        assertFalse(rig.phone.gps)
    }

    /** What the ride's mark says a moment after it was made. */
    private fun mark(removed: Boolean) = ProjectionResume.Mark(lastSeenMs = NOW, card = false, removedAtMs = if (removed) NOW - 1_000 else 0, dashUpAtMs = NOW)

    @Test
    fun `cleaned by the maker right after, REau stays off, and the trip that is there goes on with the rider's next Ligar`() {
        rig.turnOn().now(TripRig.DASH).ride(65).killed()
        assertTrue("the rider took it off", ProjectionResume.decide(mark(removed = true), enabled = true, nowMs = NOW + 5_000) is ProjectionResume.Verdict.Drop)
        assertEquals("all but the last ten seconds, with nobody there to close it", 59_000, rig.trips.single().totals.totalMs)
        rig.clock.pass(300_000)
        rig.turnOn().now(TripRig.DASH).ride(60).turnOff()
        assertEquals("one trip, from the first to the last", 65_000 + 300_000 + 60_000 - 1_000, rig.trips.single().totals.totalMs)
    }

    @Test
    fun `ended by the phone by itself, REau comes back with no location, and the page asks to turn it off and on`() {
        assertTrue(ProjectionResume.decide(mark(removed = false), enabled = true, nowMs = NOW + 5_000) is ProjectionResume.Verdict.Resume)
        for (sdk in 29..36) for (types in ProjectionResume.typesFor(restart = true, microphone = true, location = true, sdk = sdk)) {
            assertEquals("Android gives it to no service that begins with no screen", 0, types and ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
        }
        rig.turnOn().now(TripRig.DASH).ride(65).killed()
        rig.phone.settings = rig.phone.settings.copy(serviceLocates = false)
        rig.turnOn().now(TripRig.DASH).ride(120)
        assertEquals(TripHindrance.TURN_ON_AGAIN, rig.status.value.hindrance)
        assertEquals("nothing more of the trip meanwhile", 59_000, rig.trips.single().totals.totalMs)
        rig.turnOff()
        rig.phone.settings = rig.phone.settings.copy(serviceLocates = true)
        rig.turnOn().now(TripRig.DASH).ride(60).turnOff()
        assertEquals("and it is still the same trip", 65_000 + 120_000 + 60_000 - 1_000, rig.trips.single().totals.totalMs)
    }

    private companion object {
        const val WAIT_S = 20L
        const val NOW = 1_800_000_000_000L
    }
}
