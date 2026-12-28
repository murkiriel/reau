package com.reau.app.trips

import android.Manifest
import android.app.ActivityManager
import android.content.Intent
import android.location.Location
import android.location.LocationManager
import android.location.provider.ProviderProperties
import android.os.Build
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.reau.app.MainActivity
import com.reau.app.SystemChanges
import com.reau.app.SystemChangesGuard
import com.reau.app.aa.AaLinkState
import com.reau.app.service.DashLink
import com.reau.app.service.Phase
import com.reau.app.service.ProjectionEvent
import com.reau.app.service.ProjectionService
import com.reau.app.service.ProjectionSides
import com.reau.app.settings.SettingsStore
import kotlin.concurrent.thread
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * REau taken off the recent apps in the middle of a ride, by the call that the recents make (`am stack remove`, Android 12 on): the service stays in the foreground, the GPS goes on being heard and the trip goes on with it,
 * up to Desligar. The dash is the test's, and the place is a made-up one, said in the GPS's stead.
 *
 * It does not show what a maker's own cleaning does, which ends the process: Android ends no app under test.
 *
 * EMULATOR ONLY: it takes the place of the phone's GPS for a minute, and it records a trip, which it erases. Where there is a trip already it does not run.
 */
@RunWith(AndroidJUnit4::class)
class TripWithNoScreenOnDeviceTest {
    @get:Rule
    val guard = SystemChangesGuard("the place that the GPS says")

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val places = context.getSystemService(LocationManager::class.java)
    private val store = TripWatch.store(context)
    private val originalSides = ProjectionService.sidesFactory
    private val chosen = SettingsStore.open(context).load()
    private var recorded: Long? = null
    @Volatile private var riding = true

    /** A dash and an Android Auto that are there at once, and do nothing. */
    private class ThereAtOnce(private val report: (ProjectionEvent) -> Unit) : ProjectionSides by ProjectionSides.None {
        override fun startAndroidAuto() = report(ProjectionEvent.AndroidAutoChanged(AaLinkState.ACTIVE))

        override fun startDash() = report(ProjectionEvent.DashChanged(DashLink.READY))
    }

    @Before
    fun setUp() {
        assumeTrue("`am stack remove` takes a task from Android 12 on", Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
        assumeTrue("there are trips here", store.ids().isEmpty())
        for (permission in listOf(
            Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.POST_NOTIFICATIONS,
        )) {
            runCatching { instrumentation.uiAutomation.grantRuntimePermission(context.packageName, permission) }
        }
        SystemChanges.locationOn()
        SystemChanges.madeUpPlace()
        places.addTestProvider(
            LocationManager.GPS_PROVIDER, false, true, false, false, true, true, true, ProviderProperties.POWER_USAGE_HIGH, ProviderProperties.ACCURACY_FINE,
        )
        places.setTestProviderEnabled(LocationManager.GPS_PROVIDER, true)
        ProjectionService.sidesFactory = { _, report -> ThereAtOnce(report) }
    }

    @After
    fun tearDown() {
        riding = false
        try {
            ProjectionService.stop(context)
            await("stopped") { ProjectionService.projection.value.phase == Phase.STOPPED }
            recorded?.let { id -> runBlocking { TripWatch.erase(context, id) } }
        } finally {
            ProjectionService.sidesFactory = originalSides
            SettingsStore.open(context).save(chosen)
            instrumentation.runOnMainSync { TripWatch.follow(context, chosen) }
            runCatching { places.removeTestProvider(LocationManager.GPS_PROVIDER) }
            SystemChanges.undoAll()
        }
    }

    /** To the north from nowhere in particular at 15 m/s, a reading a second, until the test is over. */
    private fun ride() = thread(name = "made-up-ride") {
        var seconds = 0
        while (riding) {
            val place = Location(LocationManager.GPS_PROVIDER).apply {
                latitude = 10 + ++seconds * MPS / METRES_PER_DEGREE
                longitude = 20.0
                accuracy = 5f
                speed = MPS
                time = System.currentTimeMillis()
                elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos()
            }
            runCatching { places.setTestProviderLocation(LocationManager.GPS_PROVIDER, place) }
            Thread.sleep(1_000)
        }
    }

    private fun await(what: String, timeoutMs: Long = 60_000, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!condition() && System.currentTimeMillis() < deadline) Thread.sleep(100)
        assertTrue("$what (${TripWatch.status.value}, ${ProjectionService.projection.value})", condition())
    }

    /** How long the trip [id] has been going, by its file. */
    private fun lengthOf(id: Long): Int = store.read(id)?.points?.lastOrNull()?.tMs ?: 0

    @Suppress("DEPRECATION") // still answers for the app's own services
    private fun inForeground() = context.getSystemService(ActivityManager::class.java).getRunningServices(50)
        .any { it.service.className == ProjectionService::class.java.name && it.foreground }

    @Test
    fun takenOffTheRecentAppsTheTripGoesOnUpToDesligar() {
        val settings = chosen.copy(tripHistory = true, useLocation = true).also(SettingsStore.open(context)::save)
        val screen = instrumentation.startActivitySync(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        instrumentation.runOnMainSync { TripWatch.follow(context, settings) }
        ProjectionService.start(context)
        ride()
        await("the trip began") { TripWatch.status.value.moment == TripMoment.MOVING && TripWatch.status.value.current != null }
        val id = checkNotNull(TripWatch.status.value.current).also { recorded = it }

        SystemChanges.shell("am stack remove ${screen.taskId}")
        await("REau is in the recent apps no more") { context.getSystemService(ActivityManager::class.java).appTasks.isEmpty() }
        val then = lengthOf(id)
        assertTrue(inForeground())
        await("half a minute more of the trip, with no screen") { lengthOf(id) >= then + 30_000 }
        assertEquals(TripMoment.MOVING, TripWatch.status.value.moment)
        assertEquals("the same trip", id, TripWatch.status.value.current)

        ProjectionService.stop(context)
        await("closed by Desligar") { TripWatch.status.value.moment == TripMoment.OFF && store.isSettled(id) }
        assertTrue(checkNotNull(store.entry(id)).totals.meters > 400)
    }

    private companion object {
        const val MPS = 15f
        const val METRES_PER_DEGREE = 111_195.0
    }
}
