package com.reau.app.service

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.reau.app.SystemChanges
import com.reau.app.SystemChangesGuard
import com.reau.app.data.RideDiagnostics
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * On the emulator: the phone's state is read with plausible
 * values and follows `dumpsys battery` and `cmd power set-mode`; with the projection on, the `device …` line goes to
 * the ride log.
 *
 * EMULATOR ONLY: it simulates the battery and turns battery saver on and off. On a real phone every test is skipped (SystemChangesGuard) unless the run says
 * `-e allowDeviceChanges true`; then each change is written in the book of SystemChanges first and the tearDown undoes it (battery reset; saver off only if it was off).
 */
@RunWith(AndroidJUnit4::class)
class DeviceStateOnDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val reader = DeviceStateReader(context) { null }
    private val originalSides = ProjectionService.sidesFactory

    @get:Rule
    val guard = SystemChangesGuard("the battery (simulated) and battery saver")

    private fun await(what: String, timeoutMs: Long = 10_000, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!condition() && System.currentTimeMillis() < deadline) Thread.sleep(100)
        assertTrue(what, condition())
    }

    @After
    fun tearDown() {
        SystemChanges.undoAll()
        ProjectionService.stop(context)
        // What the tests swapped goes back before the wait: a wait that fails must not leave it swapped for the next test.
        ProjectionService.sidesFactory = originalSides
        ProjectionService.testOnlyHousekeepingMs = 0
        await("stopped") { ProjectionService.projection.value.phase == Phase.STOPPED }
    }

    @Test
    fun theStateIsReadWithPlausibleValues() {
        val s = reader.read()
        assertTrue("battery: $s", s.batteryPct in 0..100)
        assertTrue("charger known: $s", s.charging != null)
        assertTrue("temperature: $s", s.batteryTempC != null && s.batteryTempC!! in -20f..80f)
        assertTrue("voltage: $s", s.batteryMv != null && s.batteryMv!! in 2_000..6_000)
        assertTrue("thermal: $s", s.thermal in 0..6)
        assertTrue("memory: $s", s.appMaxMb > 0 && s.appUsedMb in 1..s.appMaxMb && (s.phoneAvailMb ?: 0) > 0)
        assertTrue("screen, doze, saver, exemption known: $s",
            listOf(s.screenOn, s.interactive, s.dozing, s.powerSave, s.batteryExempt, s.lowMemory).all { it != null })
        assertTrue("no bike Wi-Fi given: $s", s.bikeWifi == null)
    }

    @Test
    fun theBatteryFollowsDumpsys() {
        SystemChanges.battery("set level 42")
        await("level 42") { reader.read().batteryPct == 42 }
        SystemChanges.battery("unplug")
        await("unplugged") { reader.read().charging == false }
        SystemChanges.battery("set ac 1")
        await("on the charger") { reader.read().charging == true }
    }

    @Test
    fun theSaverFollowsCmdPower() {
        // On the charger (an emulator after a cold boot) Android refuses the saver; tearDown plugs back.
        SystemChanges.battery("unplug")
        // Android takes the unplug a moment later and refuses battery saver until then: ask again until it holds.
        val power = context.getSystemService(android.os.PowerManager::class.java)
        val deadline = System.currentTimeMillis() + 10_000
        while (!power.isPowerSaveMode && System.currentTimeMillis() < deadline) {
            SystemChanges.saver(on = true)
            Thread.sleep(300)
        }
        await("saver on") { reader.read().powerSave == true }
        SystemChanges.saver(on = false)
        await("saver off") { reader.read().powerSave == false }
    }

    @Test
    fun withTheProjectionOnTheDeviceLineGoesToTheRideLog() {
        ProjectionService.sidesFactory = { _, _ -> ProjectionSides.None }
        ProjectionService.testOnlyHousekeepingMs = 0 // no leftover delay of another test between the start and the first look at the phone
        RideDiagnostics.startProcess("test")
        val diag = File(context.filesDir, "diag")
        SystemChanges.battery("unplug")
        ProjectionService.start(context)
        await("running") { ProjectionService.projection.value.phase == Phase.RUNNING }
        val newest = { diag.listFiles { f -> f.name.startsWith("ride-") }?.maxByOrNull { it.lastModified() } }
        val text = { newest()?.readText().orEmpty().substringAfterLast("projeção ligada") }
        // The first look at the phone is not at the RUNNING: it comes from the worker's 5 s poll, behind the housekeeping. Touching the charger before it makes the
        // `[start]` line already say charging=yes and no `[change: charging]` ever comes (found on a real phone). So the charger waits for the `[start]` line with it off.
        await("the start line, with the charger still off", LOOK_TIMEOUT_MS) {
            text().lines().any { "[device] device battery=" in it && " [start]" in it && "charging=no" in it }
        }
        SystemChanges.battery("set level 37")
        SystemChanges.battery("set ac 1") // a change of charger: a line at once
        // On a real phone other changes (screen, thermal, saver) may share the same line: `[change: screen, charging]`.
        val chargingChange = Regex("""\[change: [^\]]*charging""")
        await("the charger change, with the new level", LOOK_TIMEOUT_MS) {
            val lines = text().lines().filter { "[device] device battery=" in it }
            lines.any { "battery=37%" in it && chargingChange.containsMatchIn(it) }
        }
    }

    private companion object {
        const val LOOK_TIMEOUT_MS = 25_000L
    }
}
