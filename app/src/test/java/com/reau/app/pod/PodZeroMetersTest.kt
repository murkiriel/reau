package com.reau.app.pod

import com.reau.app.aa.NavGuidance
import com.reau.app.data.KeystoreBackedPrefsTest
import com.reau.app.settings.REauSettings
import com.reau.app.settings.SettingsStore
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * "Seta sem distância, como 0 m" (the owner's decision of 15/12/2026): a test key of the debug build for the real Pod. The Pod mode sends no navigation frame for a maneuver with no distance
 * (8ed62537); with the key on that maneuver goes as the normal frame with a distance of 0 m. Off, and in a release always, nothing changes.
 */
class PodZeroMetersTest {
    private var now = 1_000L
    private var options = PodNavOptions()
    private val adapter = PodNavAdapter({ now }, { java.time.LocalTime.of(14, 5, 10) }, { options })

    /** Google Maps' departure: the maneuver and no distance. */
    private val depart = NavGuidance(active = true, maneuverType = 1, distanceRemainingMeters = 998_181, timeToArrivalSeconds = 45_930L, estimatedTimeAtArrival = "18:46")

    private fun List<Int>.startsWith(vararg head: Int) = take(head.size) == head.toList()

    @Test
    fun `off, a maneuver with no distance is no navigation frame, as it was`() {
        assertEquals(PodScreen.Clock, adapter.screen(depart))
        assertNull(PodProtocol.screen(adapter.screen(depart)))
        assertFalse("the key is off by default", PodNavOptions().unknownAsZero)
        assertFalse(REauSettings().podZeroMeters)
    }

    @Test
    fun `on, the departure with no distance is the normal frame with 0 m, the icon 0x3C and the band of a turn that is here`() {
        options = options.copy(unknownAsZero = true)
        val s = adapter.screen(depart) as PodScreen.Nav
        assertEquals(PodManeuverMap.DEPART, s.icon)
        assertEquals(PodDistance(0, PodUnit.METERS), s.distance)
        assertEquals(4, s.proximity)
        val frame = PodProtocol.screen(s)!!.map { it.toInt() and 0xFF }
        // 10 11 <icon> 00 00 <unit: meters> in the body of the frame, as the frame of any other maneuver is made.
        val body = frame.drop(frame.indexOf(0x10))
        assertTrue(body.toString(), body.startsWith(0x10, 0x11, 0x3C, 0x00, 0x00, PodUnit.METERS.code))
        assertEquals("the same bytes as a maneuver that really is at 0 m", PodProtocol.screen(adapter.screen(NavGuidance(active = true, maneuverType = 1, distanceToManeuverMeters = 0, distanceRemainingMeters = 998_181, timeToArrivalSeconds = 45_930L, estimatedTimeAtArrival = "18:46")))!!.toList(), PodProtocol.screen(s)!!.toList())
    }

    @Test
    fun `on, the same screen is asked again and kept, and a distance that comes is the real one`() {
        options = options.copy(unknownAsZero = true)
        val first = adapter.screen(depart)
        now += 3_000
        assertEquals(first, adapter.refresh())
        val real = adapter.screen(NavGuidance(active = true, maneuverType = 1, distanceToManeuverMeters = 40, distanceRemainingMeters = 998_181))
        assertEquals(PodDistance(40, PodUnit.METERS), (real as PodScreen.Nav).distance)
    }

    @Test
    fun `on, what is not a maneuver with no distance is as it was`() {
        options = options.copy(unknownAsZero = true)
        assertEquals("no route is the clock", PodScreen.Clock, adapter.screen(NavGuidance.INACTIVE))
        options = options.copy(headingDegrees = 90f)
        assertTrue("no route with a heading is the compass", adapter.screen(NavGuidance.INACTIVE) is PodScreen.Compass)
        assertEquals("a recalculation is the status screen", PodScreen.Status(0x1C, false), adapter.screen(NavGuidance(active = true, rerouting = true)))
    }

    @Test
    fun `on, a recalculation leaves the small arrow's gate as it was, not as at 0 m`() {
        options = options.copy(unknownAsZero = true)
        adapter.screen(NavGuidance(active = true, rerouting = true))
        val s = adapter.screen(NavGuidance(active = true, maneuverType = 7, distanceToManeuverMeters = 520, nextManeuverType = 8, distanceRemainingMeters = 5_000)) as PodScreen.Nav
        assertEquals("520 m from the turn is past the 500 m of the small arrow, whose gate keeps it on only if a 0 m had turned it on", PodScreen.NO_NEXT, s.next)
    }

    @Test
    fun `the switch is read at each screen, so it counts at once`() {
        assertEquals(PodScreen.Clock, adapter.screen(depart))
        options = options.copy(unknownAsZero = true)
        assertTrue(adapter.screen(depart) is PodScreen.Nav)
        // Off again: the 0 m already drawn is held for the usual 10 s (as any last known distance), and then the departure with no distance is no frame again.
        options = options.copy(unknownAsZero = false)
        assertTrue(adapter.screen(depart) is PodScreen.Nav)
        now += PodNavAdapter.HOLD_MS + 1
        assertEquals(PodScreen.Clock, adapter.screen(depart))
    }

    @Test
    fun `the options source tells the key, off unless given`() {
        val source = PodOptionsSource({ com.reau.app.dash.nav.DrivingSide.RIGHT_HAND }, { false }, { true }, { false }, { false }, { null })
        assertFalse(source.now().unknownAsZero)
        var on = false
        val keyed = PodOptionsSource({ com.reau.app.dash.nav.DrivingSide.RIGHT_HAND }, { false }, { true }, { false }, { false }, { null }, { on })
        assertFalse(keyed.now().unknownAsZero)
        on = true
        assertTrue(keyed.now().unknownAsZero)
    }

    @Test
    fun `a release never uses it, the store keeps it and the Pod's session reads it through the debug build's reading`() {
        val on = REauSettings(podZeroMeters = true)
        assertTrue(on.podZeroMetersInUse(debugBuild = true))
        assertFalse("a release never uses it, whatever is stored", on.podZeroMetersInUse(debugBuild = false))
        assertFalse(REauSettings().podZeroMetersInUse(debugBuild = true))
        val prefs = KeystoreBackedPrefsTest.FakePrefs()
        SettingsStore(prefs).save(on)
        assertEquals(true, prefs.map["pod_zero_meters"])
        assertTrue(SettingsStore(prefs).load().podZeroMeters)
        SettingsStore(prefs).save(on.copy(podZeroMeters = false))
        assertFalse(SettingsStore(prefs).load().podZeroMeters)
        val sides = File("src/main/java/com/reau/app/service/PodSides.kt").readText()
        assertTrue(sides, "unknownAsZero = { tuned.podZeroMetersInUse() }" in sides)
    }

    @Test
    fun `the row is in the Pod's group beside the other test keys, only where those are, and it is a switch with texts in the four languages`() {
        val ui = File("src/main/java/com/reau/app/ui/PanelTypeUi.kt").readText()
        val group = ui.substringAfter("if (PanelChoice.labShown(s, debugBuild)) {\n                add { PodOrientationRow(s, change) }").substringBefore("tag = \"group_panel_type\"")
        assertTrue(group, "add { PodTouchOffsetRow(s, change) }\n                add { PodZeroMetersRow(s, change) }" in group)
        for (folder in listOf("values", "values-pt", "values-es", "values-hi", "values-it", "values-th", "values-de", "values-fr", "values-in")) {
            val xml = File("src/main/res/$folder/strings.xml").readText()
            assertTrue(folder, "<string name=\"pod_zero_meters_title\">" in xml && "<string name=\"pod_zero_meters_sub\">" in xml && "0 M" in xml)
        }
    }
}
