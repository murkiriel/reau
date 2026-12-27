package com.reau.app.settings

import com.reau.app.data.KeystoreBackedPrefsTest
import com.reau.app.stream.VideoLoop
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The experiments the owner validated, after the rides of 28 to 30/11 (01/12/2026) and of 02/12: the keyframe's cap, profile B's own bitrate, the video stopped on the dash's analog
 * screen (with the quick keyframe when the focus comes back), the packets paced 2 ms apart and only what changed sent to the dash; and, on 03/12/2026, the debug build's "lighter video"
 * test is gone for good (the owner: "não compensa"), not an experiment that became behaviour. They are the app's fixed behaviour in every build: no
 * setting, no row on the settings screen, no text, nothing in the ride log's settings line. What an older version stored for them is not read and does not break the load.
 */
class ValidatedBehaviourTest {
    private val gone = listOf("keyframeCap", "lighterProfileB", "analogStopsVideo", "pacePackets", "sendOnChange", "lightVideo")
    private val goneKeys = listOf("keyframe_cap", "lighter_profile_b", "analog_stops_video", "pace_packets", "send_on_change", "light_video")

    private fun main(path: String) = File("src/main/java/com/reau/app/$path").readText()

    @Test
    fun `the settings have none of them, and the ride log's settings line does not say them`() {
        val settings = main("settings/REauSettings.kt")
        for (name in gone) {
            assertFalse("$name is no setting", Regex("""\bval $name\b""").containsMatchIn(settings))
            assertFalse("$name=" in SettingsInUse.line(REauSettings.defaultsOf(debugBuild = false)))
            assertFalse(name in SettingsInUse.LOGGED || name in SettingsInUse.NOT_LOGGED)
        }
    }

    @Test
    fun `the settings screen has no row and the four languages no text for them`() {
        val screen = main("ui/SettingsScreen.kt") + main("ui/SettingsNoDashStop.kt")
        for (row in listOf("KeyframeCapSwitch", "LighterProfileBSwitch", "analogStopsVideoRow", "AnalogStopsVideoSwitch", "SendOnChangeSwitch", "PacePackets(", "LightVideoSwitch", "lightVideoRow")) assertFalse(row, row in screen)
        assertFalse(File("src/main/java/com/reau/app/ui/SettingsAnalog.kt").exists())
        for (folder in listOf("values", "values-pt", "values-es", "values-hi", "values-it", "values-th", "values-de", "values-fr", "values-in", "values-ko")) {
            val xml = File("src/main/res/$folder/strings.xml").readText()
            for (key in goneKeys) assertFalse("$folder: $key", "<string name=\"$key" in xml)
        }
    }

    @Test
    fun `every stream is built with the keyframe's cap and with B at its own 256 kbps, whatever the rider's settings`() {
        for (rider in listOf(REauSettings.defaultsOf(debugBuild = false), REauSettings.defaultsOf(debugBuild = false).copy(streamBitrateBps = 300_000, fpsCeiling = 4), REauSettings.defaultsOf(debugBuild = false).sanitized(debugBuild = false))) {
            val stream = VideoLoop.Settings().withRider(rider)
            assertTrue(stream.keyframeCap)
            assertEquals(256_000, stream.profileBBps)
        }
    }

    @Test
    fun `what an older version stored for them, off or of another type, is ignored and the load does not break`() {
        val off = KeystoreBackedPrefsTest.FakePrefs().also {
            it.edit().putInt("density", 200).putBoolean("keyframe_cap", false).putBoolean("lighter_profile_b", false).putBoolean("analog_stops_video", false).putBoolean("pace_packets", false).putBoolean("send_on_change", false).apply()
        }
        val read = SettingsStore(off, debugBuild = false).load()
        assertEquals("the other settings are read as ever", 200, read.density)
        assertTrue(VideoLoop.Settings().withRider(read).keyframeCap)
        assertEquals(256_000, VideoLoop.Settings().withRider(read).profileBBps)
        val odd = KeystoreBackedPrefsTest.FakePrefs().also {
            it.edit().putString("keyframe_cap", "no").putInt("lighter_profile_b", 7).putString("analog_stops_video", "x").putString("pace_packets", "no").putInt("send_on_change", 3).apply()
        }
        assertEquals(REauSettings.defaultsOf(debugBuild = false).sanitized().density, SettingsStore(odd, debugBuild = false).load().density)
    }

    @Test
    fun `the next save clears what was stored for them`() {
        val prefs = KeystoreBackedPrefsTest.FakePrefs().also {
            it.edit().putBoolean("keyframe_cap", false).putBoolean("lighter_profile_b", false).putBoolean("analog_stops_video", true).putBoolean("pace_packets", false).putBoolean("send_on_change", false).apply()
        }
        val store = SettingsStore(prefs, debugBuild = false)
        store.save(store.load())
        for (key in goneKeys) assertFalse(key, key in prefs.map)
    }

    @Test
    fun `the light video test (the debug build 200 and 100 kbps switch) is gone, its stored value is ignored, the rates stay the settings' own and the next save clears it`() {
        assertFalse(File("src/main/java/com/reau/app/dash/video/LightVideo.kt").exists())
        val on = KeystoreBackedPrefsTest.FakePrefs().also { it.edit().putBoolean("light_video", true).putInt("density", 200).apply() }
        val store = SettingsStore(on, debugBuild = false)
        val read = store.load()
        assertEquals("the other settings are read as ever", 200, read.density)
        // Even the debug build's stream asks what the rider chose and B's own 256 kbps: the old value changes nothing.
        val stream = VideoLoop.Settings().withRider(read)
        assertEquals(REauSettings.defaultsOf(debugBuild = false).streamBitrateBps, stream.bitrateBps)
        assertEquals(256_000, stream.profileBBps)
        store.save(read)
        assertFalse("light_video", "light_video" in on.map)
        val odd = KeystoreBackedPrefsTest.FakePrefs().also { it.edit().putString("light_video", "yes").apply() }
        assertEquals(REauSettings.defaultsOf(debugBuild = false).sanitized().density, SettingsStore(odd, debugBuild = false).load().density)
    }

    @Test
    fun `the analog screen's hold and the quick keyframe ask nothing of the kind of build`() {
        for (path in listOf("service/AnalogHold.kt", "stream/FocusReturnKeyframe.kt")) {
            val source = main(path)
            assertFalse(path, "BuildConfig" in source || "debugBuild" in source)
        }
        val live = main("service/LiveSides.kt")
        assertTrue("private val focusReturn = com.reau.app.stream.FocusReturnKeyframe(\n" in live)
        assertFalse("analogStopsVideo" in live)
    }
}

class PacedAndOnChangeAlwaysOnTest {
    private fun main(path: String) = File("src/main/java/com/reau/app/$path").readText()

    @Test
    fun `the sockets are paced and the session sends only what changed, with nothing to turn off`() {
        val socket = main("dash/DashSocket.kt")
        assertTrue("internal val pacer: SendPacer = SendPacer()," in socket)
        assertFalse("pacePackets" in socket)
        assertFalse("val enabled" in main("dash/SendPacer.kt"))
        val change = main("dash/SendOnChange.kt")
        assertFalse("enabled" in change.substringAfter("internal class SendOnChange("))
        assertTrue("fun begin() = synchronized(lock) { last.clear() }" in change)
        val session = main("dash/DashSession.kt")
        assertFalse("sendOnChange" in session)
        assertTrue("change.begin()" in session)
        val live = main("service/LiveSides.kt")
        assertTrue("dashSocket = { DashSocket.onNetwork(it, phoneLink::dashRoutes) }," in live)
        assertTrue("localSocket = { ip, network -> DashSocket.onLocalAddress(ip, network, phoneLink::dashRoutes) }," in live)
        assertFalse("sendOnChange" in live || "pacePackets" in live)
    }

    @Test
    fun `a pacer always waits and its line always says it is on`() {
        val clock = java.util.concurrent.atomic.AtomicLong(0)
        val pacer = com.reau.app.dash.SendPacer(nanoTime = { clock.get() }, waitUntil = { clock.set(it) })
        pacer.pace()
        assertEquals(com.reau.app.dash.SendPacer.GAP_NS, pacer.pace())
        assertTrue(pacer.windowText(), pacer.windowText().startsWith("pace=on waited="))
    }

    @Test
    fun `the first ask of a key is always sent, an unchanged one is held, and a changed one goes at once`() {
        var now = 0L
        val change = com.reau.app.dash.SendOnChange(nowMs = { now })
        val packet = byteArrayOf(1, 2, 3)
        assertTrue(change.attempt("06 08", packet) { true })
        now = 1_000
        assertFalse("held: nothing changed and the reinforcement is not due", change.attempt("06 08", packet) { error("not sent") })
        assertTrue("a change goes", change.attempt("06 08", byteArrayOf(1, 2, 4)) { true })
    }
}
