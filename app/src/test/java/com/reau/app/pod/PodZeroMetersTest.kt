package com.reau.app.pod

import com.reau.app.aa.NavGuidance
import com.reau.app.data.KeystoreBackedPrefsTest
import com.reau.app.settings.SettingsStore
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * "Seta sem distância, como 0 m" was a test key of the debug build for the real Pod (15/12/2026). The owner tried it on the phone and took it out (17/12/2026): a maneuver with no distance is no navigation
 * frame in the Pod mode, always (8ed62537). What is left here: that behaviour, and that nothing of the key is left (setting, option, row, texts), and that the key an old install saved is let go.
 */
class PodZeroMetersTest {
    private var now = 1_000L
    private val adapter = PodNavAdapter({ now }, { java.time.LocalTime.of(14, 5, 10) }, { PodNavOptions() })

    /** Google Maps' departure: the maneuver and no distance. */
    private val depart = NavGuidance(active = true, maneuverType = 1, distanceRemainingMeters = 998_181, timeToArrivalSeconds = 45_930L, estimatedTimeAtArrival = "18:46")

    @Test
    fun `a maneuver with no distance is no navigation frame, as it always is`() {
        assertEquals(PodScreen.Clock, adapter.screen(depart))
        assertNull(PodProtocol.screen(adapter.screen(depart)))
    }

    @Test
    fun `after a distance was seen, the same maneuver keeps it for the hold and then the clock comes, never a 0 m`() {
        adapter.screen(NavGuidance(active = true, maneuverType = 1, distanceToManeuverMeters = 40, distanceRemainingMeters = 998_181))
        now += 3_000
        val held = adapter.screen(depart) as PodScreen.Nav
        assertEquals(PodDistance(40, PodUnit.METERS), held.distance)
        now += PodNavAdapter.HOLD_MS + 1
        assertEquals(PodScreen.Clock, adapter.screen(depart))
    }

    @Test
    fun `the key is gone, with no setting, no option, no row and no text in any language`() {
        val main = File("src/main/java/com/reau/app")
        // The only trace left is the old key's name in the store, which lets what an old install saved go (OLD_KEY_...).
        val code = main.walkTopDown().filter { it.extension == "kt" }.joinToString("\n") { it.readText() }.lines().filterNot { "OLD_KEY_POD_" in it }.joinToString("\n")
        for (gone in listOf("podZeroMeters", "unknownAsZero", "PodZeroMetersRow", "pod_zero_meters", "podZeroMetersInUse", "podTouchOffset", "PodTouchOffset", "pod_touch_offset", "PodTouchOffsetRow")) {
            assertFalse("$gone is still in the code", gone in code)
        }
        for (folder in listOf("values", "values-pt", "values-es", "values-hi", "values-it", "values-th", "values-de", "values-fr", "values-in", "values-ko")) {
            val xml = File("src/main/res/$folder/strings.xml").readText()
            assertFalse(folder, "pod_zero_meters" in xml || "pod_touch_offset" in xml)
        }
        assertFalse("podZeroMeters" in com.reau.app.settings.SettingsInUse.LOGGED)
    }

    @Test
    fun `an old install that saved the key is read and saved without it, and the old value goes from the store`() {
        val prefs = KeystoreBackedPrefsTest.FakePrefs()
        prefs.edit().putBoolean("pod_zero_meters", true).putString("pod_touch_offset", "CENTER_OFFSET").apply()
        assertEquals("reading an old install does not break, and the old keys change nothing", SettingsStore(KeystoreBackedPrefsTest.FakePrefs()).load(), SettingsStore(prefs).load())
        SettingsStore(prefs).save(SettingsStore(prefs).load())
        assertFalse("the old key is let go", prefs.map.containsKey("pod_zero_meters"))
        assertFalse("the old key is let go", prefs.map.containsKey("pod_touch_offset"))
    }
}
