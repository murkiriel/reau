package com.reau.app.settings

import com.reau.app.aa.NavGuidance
import com.reau.app.dash.nav.NavUnits
import com.reau.app.data.KeystoreBackedPrefsTest
import com.reau.app.pod.PodBottom
import com.reau.app.pod.PodDistance
import com.reau.app.pod.PodNavAdapter
import com.reau.app.pod.PodNavOptions
import com.reau.app.pod.PodScreen
import com.reau.app.pod.PodUnit
import com.reau.app.service.LiveTuning
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The unit of the distances on the Tripper Pod (23/12/2026): by the phone's region, as before it could be chosen, or the rider's kilometres or miles, in everything the pod is sent. */
class PodDistanceUnitTest {
    private val main = "src/main/java/com/reau/app"
    private fun code(path: String) = File("$main/$path").readText()

    @Test
    fun `automatic by default, and a store from before it or with an unknown value reads automatic`() {
        assertEquals(PodDistanceUnit.AUTO, REauSettings().podDistanceUnit)
        val prefs = KeystoreBackedPrefsTest.FakePrefs()
        assertEquals(PodDistanceUnit.AUTO, SettingsStore(prefs).load().podDistanceUnit)
        prefs.edit().putString("pod_distance_unit", "LEAGUES").apply()
        assertEquals(PodDistanceUnit.AUTO, SettingsStore(prefs).load().podDistanceUnit)
    }

    @Test
    fun `each choice is stored by name and read back, in a release too`() {
        for (unit in PodDistanceUnit.entries) {
            val prefs = KeystoreBackedPrefsTest.FakePrefs()
            SettingsStore(prefs, debugBuild = false).save(REauSettings(podDistanceUnit = unit))
            assertEquals(unit.name, prefs.map["pod_distance_unit"])
            assertEquals(unit, SettingsStore(prefs, debugBuild = false).load().sanitized(debugBuild = false).podDistanceUnit)
        }
    }

    @Test
    fun `automatic is the phone's region exactly as before, and a choice wins over any region`() {
        for (region in listOf("US", "GB", "us", "BR", "DE", "", null)) {
            assertEquals("$region", NavUnits.imperial(null, region), NavUnits.podImperial(PodDistanceUnit.AUTO, region))
            assertFalse("$region", NavUnits.podImperial(PodDistanceUnit.KILOMETERS, region))
            assertTrue("$region", NavUnits.podImperial(PodDistanceUnit.MILES, region))
        }
    }

    @Test
    fun `a change is a line of the ride log, and the pod's own line says the unit and why, never the country`() {
        assertEquals(listOf("podDistanceUnit: AUTO -> MILES"), REauSettings().changesTo(REauSettings(podDistanceUnit = PodDistanceUnit.MILES)))
        assertFalse("the dash's line is as it was", "podDistanceUnit" in SettingsInUse.line(REauSettings(podDistanceUnit = PodDistanceUnit.MILES)))
        assertEquals("distances in feet and tenths of a mile (the rider's choice)", NavUnits.podLine(PodDistanceUnit.MILES, "BR"))
        assertEquals("distances in metres and tenths of a kilometre (the rider's choice)", NavUnits.podLine(PodDistanceUnit.KILOMETERS, "US"))
        assertEquals("distances in feet and tenths of a mile (automatic, by the phone's region)", NavUnits.podLine(PodDistanceUnit.AUTO, "US"))
        assertEquals("distances in metres and tenths of a kilometre (automatic, the phone's region is unknown)", NavUnits.podLine(PodDistanceUnit.AUTO, ""))
    }

    @Test
    fun `a change is taken to a running projection, for which nothing is redone, and the pod's sides read the live setting at each screen`() {
        for (before in PodDistanceUnit.entries) for (after in PodDistanceUnit.entries) {
            val (old, new) = REauSettings(podDistanceUnit = before) to REauSettings(podDistanceUnit = after)
            assertEquals("$before to $after: the service is told of a change and of nothing else", before != after, LiveTuning.reachesProjection(old, new))
            assertEquals("no new session, stream or picture", emptySet<LiveTuning.Step>(), LiveTuning.steps(old, new))
        }
        val sides = code("service/PodSides.kt")
        assertTrue("imperial = { NavUnits.podImperial(tuned.podDistanceUnit, region) }," in sides)
        assertTrue("said at the start and at each change", Regex("""note\(NavUnits\.podLine\(tuned\.podDistanceUnit, region\)\)""").findAll(sides).count() == 2)
        assertTrue("if (before.podDistanceUnit != settings.podDistanceUnit) {" in sides)
        assertFalse("the dash does not know it", "podDistanceUnit" in code("service/LiveSides.kt") || "podImperial" in code("service/LiveSides.kt"))
    }

    private fun turn(type: Int, meters: Int) =
        NavGuidance(active = true, maneuverType = type, distanceToManeuverMeters = meters, distanceRemainingMeters = 16_093, timeToArrivalSeconds = 600)

    @Test
    fun `a change in the middle of a route turns the maneuver's distance and the total together, the held ones too`() {
        var now = 1_000L
        var options = PodNavOptions()
        val adapter = PodNavAdapter({ now }, options = { options })
        val metres = adapter.screen(turn(8, 100)) as PodScreen.Nav
        assertEquals(PodDistance(100, PodUnit.METERS) to PodBottom.Total(PodDistance(161, PodUnit.KM_TENTHS)), metres.distance to metres.bottom)
        options = options.copy(imperial = true)
        val expected = PodDistance(328, PodUnit.FEET) to PodBottom.Total(PodDistance(100, PodUnit.MILE_TENTHS))
        val live = adapter.refresh() as PodScreen.Nav
        assertEquals("the same guidance, at the next tick", expected, live.distance to live.bottom)
        // Back to metres with a screen made in feet kept for a maneuver that has no distance yet: nothing in the old unit is left on the pod.
        adapter.screen(turn(8, 100))
        options = options.copy(imperial = false)
        now += 1_000
        val kept = adapter.screen(turn(7, -1)) as PodScreen.Nav
        assertEquals("the screen before, in the new unit", metres, kept)
    }

    @Test
    fun `with no change of unit the kept screen is the one that was sent, whatever total comes meanwhile`() {
        val adapter = PodNavAdapter({ 1_000L })
        val sent = adapter.screen(turn(8, 100))
        assertEquals(sent, adapter.screen(turn(7, -1).copy(distanceRemainingMeters = 9_000)))
    }

    @Test
    fun `the row is the pod's alone, has the three choices and says it counts at once`() {
        val ui = code("ui/PanelTypeUi.kt")
        val rows = ui.substringAfter("            if (PanelChoice.podRowsShown(s)) {\n                add {").substringBefore("\n            }\n")
        assertTrue("inside the block of the pod's rows: $rows", "add { PodDistanceUnitRow(s, change) }" in rows)
        assertEquals("the call and the row", 2, Regex("""PodDistanceUnitRow\(""").findAll(ui).count())
        val row = ui.substringAfter("private fun PodDistanceUnitRow(").substringBefore("\n}\n")
        for (part in listOf(
            "PodDistanceUnit.AUTO to R.string.pod_unit_auto", "PodDistanceUnit.KILOMETERS to R.string.bike_km", "PodDistanceUnit.MILES to R.string.bike_miles",
            "units.indexOf(s.podDistanceUnit), { change(s.copy(podDistanceUnit = units[it])) }", "now = true", "tag = \"pod_unit\"",
        )) assertTrue(part, part in row)
        assertEquals("automatic comes first", PodDistanceUnit.AUTO, PodDistanceUnit.entries.first())
    }

    @Test
    fun `the texts are in the ten languages, short, and the explanation names the choices as the buttons do`() {
        val folders = listOf("values", "values-pt", "values-es", "values-it", "values-fr", "values-de", "values-hi", "values-in", "values-th", "values-ko")
        for (folder in folders) {
            val xml = File("src/main/res/$folder/strings.xml").readText()
            fun text(name: String) = xml.substringAfter("<string name=\"$name\">", "").substringBefore("</string>")
            for (name in listOf("title", "auto", "sub", "info")) assertTrue("$folder/$name", text("pod_unit_$name").isNotBlank())
            assertTrue("$folder: the line under the title is short", text("pod_unit_sub").length <= 60)
            for (choice in listOf("pod_unit_auto", "bike_km", "bike_miles")) assertTrue("$folder: names $choice", text(choice) in text("pod_unit_info"))
        }
    }
}
