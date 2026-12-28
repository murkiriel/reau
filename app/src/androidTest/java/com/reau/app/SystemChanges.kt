package com.reau.app

import android.os.ParcelFileDescriptor
import android.os.PowerManager
import androidx.test.platform.app.InstrumentationRegistry
import com.reau.app.ui.BatteryWatch
import java.io.File
import org.junit.Assume.assumeTrue
import org.junit.rules.TestRule
import org.junit.runner.Description
import org.junit.runners.model.Statement

/**
 * Everything the instrumented tests change in the phone's SYSTEM (not in the app): the battery simulation (`dumpsys battery`), doze, battery saver, the Wi-Fi,
 * the system's location, the place its GPS says, the app's battery exemption and the screen. Each change is written in the [UndoLedger] BEFORE it is made, with the command that
 * undoes it ([SystemChanges.undoAll] is the tearDown of the tests that use it, and the first thing the next run does if this one died).
 *
 * A test that uses it carries the [SystemChangesGuard] rule: it is skipped on a real phone unless the run says `-e allowDeviceChanges true`
 * (04/12/2026: they ran on the rider's phone by mistake).
 */
object SystemChanges {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext

    /** The book, beside the app's preferences but outside them (the runner's copy of the preferences does not touch it). */
    fun ledger() = UndoLedger(File(context.dataDir, "test-system-undo.txt"))

    /** A shell command with the shell's identity, and what it printed. */
    fun shell(command: String): String =
        instrumentation.uiAutomation.executeShellCommand(command).use { pfd ->
            ParcelFileDescriptor.AutoCloseInputStream(pfd).use { it.readBytes().toString(Charsets.UTF_8) }
        }

    /** Undoes everything written in the book; what failed is not hidden (the next run tries again with a new book of its own). */
    fun undoAll() {
        ledger().undoAll { shell(it) }
    }

    /** `dumpsys battery <what>` (unplug, set level N, set ac 1): written down first, undone by `dumpsys battery reset`. */
    fun battery(what: String) {
        ledger().record("battery", "dumpsys battery reset")
        shell("dumpsys battery $what")
    }

    /** Android's animations switched on or off (the animator's scale); the scale before is written first and the undo goes back to it. */
    fun animations(on: Boolean) {
        val was = shell("settings get global animator_duration_scale").trim()
        ledger().record("animator", if (was == "null") "settings delete global animator_duration_scale" else "settings put global animator_duration_scale $was")
        shell("settings put global animator_duration_scale ${if (on) 1 else 0}")
    }

    /** `dumpsys deviceidle force-idle`, undone by `unforce`. */
    fun forceIdle() {
        ledger().record("doze", "dumpsys deviceidle unforce")
        shell("dumpsys deviceidle force-idle")
    }

    /** The screen put to sleep, written down so it is woken again. */
    fun sleepScreen() {
        ledger().record("screen", "input keyevent KEYCODE_WAKEUP")
        shell("input keyevent KEYCODE_SLEEP")
    }

    /** Battery saver on or off. The state before is written first, in either direction (the first write of the test wins), and the undo goes back to it. */
    fun saver(on: Boolean) {
        ledger().record("saver", UndoCommands.saver(context.getSystemService(PowerManager::class.java).isPowerSaveMode))
        shell("cmd power set-mode ${if (on) 1 else 0}")
    }

    /** The Wi-Fi radio on or off; the state before is written first, in either direction, and the undo goes back to it. */
    @Suppress("DEPRECATION") // WifiManager.isWifiEnabled is the plain read of the radio; the test itself uses the shell for the change
    fun wifi(on: Boolean) {
        ledger().record("wifi", UndoCommands.wifi(context.getSystemService(android.net.wifi.WifiManager::class.java).isWifiEnabled))
        shell("svc wifi ${if (on) "enable" else "disable"}")
    }

    /** The system's location switched on; the state before is written first and the undo goes back to it. */
    fun locationOn() {
        val manager = context.getSystemService(android.location.LocationManager::class.java)
        ledger().record("location", UndoCommands.location(manager.isLocationEnabled))
        shell("cmd location set-location-enabled true")
    }

    /** The app may say where the phone is, in the place of its GPS (`LocationManager.addTestProvider`), until the undo takes both the word and the made-up GPS away. */
    fun madeUpPlace() {
        ledger().record("mock-op", "appops set ${context.packageName} android:mock_location default")
        ledger().record("mock-gps", "cmd location providers remove-test-provider gps")
        shell("appops set ${context.packageName} android:mock_location allow")
    }

    /** The app given or taken out of the battery exemption; undone to how it was when the first change was made. */
    fun exemption(give: Boolean) {
        val was = BatteryWatch.read(context).exempt
        ledger().record("exemption", UndoCommands.exemption(context.packageName, was))
        shell("dumpsys deviceidle whitelist ${if (give) "+" else "-"}${context.packageName}")
    }
}

/**
 * The rule of the tests that change the phone's system: on a real phone they are SKIPPED (an assumption, listed as skipped, never as passed), unless the run was
 * started with `-e allowDeviceChanges true`. Neither the test nor its `@Before` and `@After` run when it is skipped, so nothing is touched.
 */
class SystemChangesGuard(private val what: String) : TestRule {
    override fun apply(base: Statement, description: Description): Statement = object : Statement() {
        override fun evaluate() {
            assumeTrue(
                "skipped on a phone: this test changes $what of the device; it runs on an emulator, or on a phone only with `-e ${DeviceKind.ALLOW_ARGUMENT} true`",
                TestDevice.mayChangeTheSystem,
            )
            base.evaluate()
        }
    }
}
