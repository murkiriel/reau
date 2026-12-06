package com.reau.app.service

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.reau.app.SystemChanges
import com.reau.app.SystemChangesGuard
import com.reau.app.ui.BatteryWatch
import java.net.InetSocketAddress
import java.net.Socket
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Battery saver matters (another app dropped under it), on the emulator's real Android: what REau reads of
 * battery saver and of its exemption, and the projection under battery saver with the screen off and the phone forced
 * into deep sleep (the emulator never suspends its processor: only the rules Android applies are proven here, not
 * the phone itself).
 *
 * EMULATOR ONLY: it simulates the battery (`dumpsys battery unplug`), turns battery saver and doze on, puts the screen to sleep and takes the app out of the
 * battery exemption. On a real phone every test is skipped (SystemChangesGuard) unless the run says `-e allowDeviceChanges true`; then each change is
 * written in the book of SystemChanges first, and the tearDown (or, if the run died, the next run's runner) undoes it: the battery simulation is reset, doze is
 * unforced, saver and the screen go back, and the exemption goes back as it was.
 */
@RunWith(AndroidJUnit4::class)
class BatteryOnDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val originalSides = ProjectionService.sidesFactory

    @get:Rule
    val guard = SystemChangesGuard("the battery (simulated), doze, battery saver, the screen and the battery exemption")

    private fun shell(command: String): String = SystemChanges.shell(command)

    private fun await(what: String, timeoutMs: Long = 10_000, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!condition() && System.currentTimeMillis() < deadline) Thread.sleep(100)
        assertTrue(what, condition())
    }

    /**
     * Battery saver on, off the charger. Android takes the unplug a moment later and, on the charger, refuses battery
     * saver: the switch is asked again until it holds.
     */
    private fun saverOn() {
        SystemChanges.battery("unplug")
        val deadline = System.currentTimeMillis() + 10_000
        while (!BatteryWatch.read(context).saverOn && System.currentTimeMillis() < deadline) {
            SystemChanges.saver(on = true)
            Thread.sleep(300)
        }
    }

    @After
    fun tearDown() {
        // What the test wrote in the book goes back (battery reset, unforce, saver off if it was off, the screen woken, the exemption as it was), and the
        // projection stops even if that failed.
        try {
            SystemChanges.undoAll()
        } finally {
            ProjectionService.stop(context)
            ProjectionService.sidesFactory = originalSides
        }
        await("stopped") { ProjectionService.projection.value.phase == Phase.STOPPED }
    }

    @Test
    fun batterySaverIsReadAsAndroidSwitchesIt() {
        saverOn()
        await("saver on read") { BatteryWatch.read(context).saverOn }
        SystemChanges.saver(on = false)
        await("saver off read") { !BatteryWatch.read(context).saverOn }
    }

    @Test
    fun theExemptionIsReadAsAndroidGivesIt() {
        SystemChanges.exemption(give = false)
        await("not exempt") { !BatteryWatch.read(context).exempt }
        SystemChanges.exemption(give = true)
        await("exempt") { BatteryWatch.read(context).exempt }
    }

    @Test
    fun theProjectionKeepsItsServiceAndTheNetworkUnderBatterySaverWithTheScreenOff() {
        ProjectionService.sidesFactory = { _, _ -> ProjectionSides.None }
        ProjectionService.start(context)
        await("running") { ProjectionService.projection.value.phase == Phase.RUNNING }
        SystemChanges.exemption(give = false) // the worst case: no exemption (the book has how it was)
        saverOn()
        SystemChanges.sleepScreen()
        SystemChanges.forceIdle()
        await("saver on") { BatteryWatch.read(context).saverOn }

        Thread.sleep(SCREEN_OFF_MS)

        assertEquals("still running", Phase.RUNNING, ProjectionService.projection.value.phase)
        val services = shell("dumpsys activity services ${context.packageName}")
        assertTrue("the service is still in the foreground:\n${services.take(2_000)}", "isForeground=true" in services)
        // Battery saver's firewall cuts the network of apps in the background; the projection's service keeps it.
        val reached = runCatching { Socket().use { it.connect(InetSocketAddress(NETWORK_PROBE, 53), 5_000) } }
        assertTrue("network under battery saver and deep sleep: ${reached.exceptionOrNull()}", reached.isSuccess)
    }

    private companion object {
        const val SCREEN_OFF_MS = 60_000L
        const val NETWORK_PROBE = "8.8.8.8"
    }
}
