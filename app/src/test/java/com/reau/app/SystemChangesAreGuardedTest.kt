package com.reau.app

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The instrumented tests that change the phone's system carry the guard (04/12/2026: they ran on the rider's phone and left it with a simulated battery, forced doze,
 * a Wi-Fi switched off and the app out of the battery exemption). A text test of the sources, since the instrumented tests do not run on the JVM: any androidTest file
 * that names one of those commands must be guarded, and must go through `SystemChanges` (the book that undoes them), not call the shell itself.
 */
class SystemChangesAreGuardedTest {
    private val root = File("src/androidTest/java")
    private val changing = Regex("""dumpsys battery (unplug|set |reset)|svc wifi (disable|enable)|KEYCODE_SLEEP|set-location-enabled|force-idle|set-mode [01]|deviceidle whitelist|mock_location|test-provider""")
    private val files = root.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()

    @Test
    fun `every androidTest file that changes the system is guarded and keeps its changes in the book`() {
        val offenders = files.filter { it.name != "SystemChanges.kt" && changing.containsMatchIn(it.readText().lineSequence().filterNot { l -> l.trimStart().startsWith("*") || l.trimStart().startsWith("//") }.joinToString("\n")) }
        // The commands that remain in a test are the undo of what the book wrote (dozeOnAndOff's unforce and wake-up, the Wi-Fi coming back): they come after a SystemChanges call.
        for (file in offenders) {
            val text = file.readText()
            assertTrue("${file.name} changes the system but has no guard", "SystemChangesGuard(" in text || "TestDevice.mayChangeTheSystem" in text)
            assertTrue("${file.name} does not use the book", "SystemChanges." in text)
        }
    }

    @Test
    fun `the five classes carry the guard rule and the end-to-end test asks before it puts the screen to sleep`() {
        for (name in listOf(
            "service/BatteryOnDeviceTest.kt", "service/SystemEventsOnDeviceTest.kt", "service/DeviceStateOnDeviceTest.kt", "dash/DashWifiManagerTest.kt", "trips/TripWithNoScreenOnDeviceTest.kt",
        )) {
            val text = File(root, "com/reau/app/$name").readText()
            assertTrue("$name: @get:Rule", Regex("""@get:Rule\s+val guard = SystemChangesGuard\(""").containsMatchIn(text))
            assertTrue("$name: undoes in its tearDown", "SystemChanges.undoAll()" in text)
            assertTrue("$name: says EMULATOR ONLY at the top", "EMULATOR ONLY" in text)
        }
        val end = File(root, "com/reau/app/service/ProjectionEndToEndTest.kt").readText()
        val test = end.substringAfter("fun fiveMinutesWithTheScreenOffAndTheDashNeverGoesASecondWithoutAFrame()")
        assertTrue("asks first", test.indexOf("TestDevice.mayChangeTheSystem") in 0 until test.indexOf("SystemChanges.sleepScreen()"))
        assertTrue("wakes the screen in the finally", test.substringAfter("finally").take(80).contains("SystemChanges.undoAll()"))
    }

    @Test
    fun `the test that adds and removes the real Wi-Fi suggestions asks first and puts the rider's suggestion back`() {
        val text = File(root, "com/reau/app/dash/DashWifiSuggestionsTest.kt").readText()
        val test = text.substringAfter("fun syncAgainstTheRealWifiManagerDoesNotThrowInAnyState()")
        assertTrue("asks first", test.indexOf("TestDevice.mayChangeTheSystem") in 0 until test.indexOf("DashWifiSuggestions.apply("))
        val tearDown = text.substringAfter("fun tearDown()").substringBefore("@Test")
        assertTrue("the tearDown brings the suggestion the app wants back, it does not remove it: $tearDown", "DashWifiSuggestions.sync(context)" in tearDown && "enabled = false" !in tearDown)
    }

    @Test
    fun `no test sleeps the screen or simulates the battery by calling the shell directly`() {
        val direct = Regex("""shell\("(dumpsys battery (unplug|set )|svc wifi disable|input keyevent KEYCODE_SLEEP|dumpsys deviceidle force-idle|cmd location set-location-enabled)""")
        assertEquals(emptyList<String>(), files.filter { it.name != "SystemChanges.kt" && direct.containsMatchIn(it.readText()) }.map { it.name })
    }

    @Test
    fun `the guard rule skips with an assumption and runs nothing when it skips`() {
        val text = File(root, "com/reau/app/SystemChanges.kt").readText()
        val rule = text.substringAfter("class SystemChangesGuard")
        assertTrue(rule.indexOf("assumeTrue(") in 0 until rule.indexOf("base.evaluate()"))
        assertTrue("TestDevice.mayChangeTheSystem" in rule)
        assertTrue("-e allowDeviceChanges true" in File("src/androidTest/README.md").readText())
    }
}
