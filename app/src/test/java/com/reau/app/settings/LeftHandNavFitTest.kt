package com.reau.app.settings

import com.reau.app.dash.nav.DrivingSide
import com.reau.app.dash.nav.DrivingSideSource
import com.reau.app.data.KeystoreBackedPrefsTest.FakePrefs
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The navigation fit's place on the first start in left-hand traffic (16/12/2026): checked once; only on the factory fit; left-hand traffic takes the crop's place to 0 px, right-hand
 * leaves everything; a rider's own fit is never touched; the check is marked as done for good, except while the side of the road is unknown, when it tries again at the next start.
 */
class LeftHandNavFitTest {
    private val mark = "nav_fit_left_hand_checked_20261216"
    private val lines = mutableListOf<String>()

    private fun SettingsStore.check(side: DrivingSide?, reads: IntArray = IntArray(1)) = navFitLeftHandOnce({ reads[0]++; side }) { lines += it }

    /** An install that already had the app: everything saved (settings of [s]) by a version before the check. */
    private fun installed(s: REauSettings = REauSettings()) = FakePrefs().also { SettingsStore(it).save(s) }

    @Test
    fun `the factory fit in left-hand traffic gets the crop's place at 0 px, once, and the rest of the fit and of the settings stays`() {
        val p = installed()
        val store = SettingsStore(p)
        val before = store.load()
        assertEquals(96, before.navFit.cropX)
        assertTrue(store.check(DrivingSide.LEFT_HAND))
        val after = store.load()
        assertEquals(0, after.navFit.cropX)
        assertEquals(REauSettings.DEFAULT_NAV_FIT.copy(cropX = 0), after.navFit)
        assertEquals("only the navigation fit's place changed", before.copy(navFit = after.navFit), after)
        assertTrue(p.getBoolean(mark, false))
        assertEquals(1, lines.size)
        assertTrue(lines.toString(), "left-hand" in lines[0] && "0 px" in lines[0])
    }

    @Test
    fun `the factory fit in right-hand traffic changes nothing and the check is marked`() {
        val p = installed()
        val before = HashMap(p.map)
        val store = SettingsStore(p)
        assertFalse(store.check(DrivingSide.RIGHT_HAND))
        assertEquals(96, store.load().navFit.cropX)
        assertEquals(before + (mark to true), HashMap(p.map))
        assertEquals(1, lines.size)
    }

    @Test
    fun `a fit the rider changed in left-hand traffic is left as it is and the check is marked`() {
        for (own in listOf(
            REauSettings.DEFAULT_NAV_FIT.copy(cropPercent = 70),
            FitParams(Fit.CROP, 74, 90, 62, 0, 0), // the factory fit up to 16/12/2026, saved by a version before: it is the rider's now, not the factory one
            FitParams(Fit.CROP, 75, 90, 62, 0, 0),
            REauSettings.DEFAULT_NAV_FIT.copy(cropY = 68),
            REauSettings.DEFAULT_NAV_FIT.copy(cropX = 40),
            REauSettings.DEFAULT_NAV_FIT.copy(cropY = 30),
            REauSettings.DEFAULT_NAV_FIT.copy(cropX = 0),
            REauSettings.DEFAULT_NAV_FIT.copy(moveX = 5),
            REauSettings.DEFAULT_NAV_FIT.copy(zoom = 120),
            REauSettings.DEFAULT_NAV_FIT.copy(fit = Fit.WHOLE_VISIBLE),
        )) {
            val p = installed(REauSettings(navFit = own))
            val store = SettingsStore(p)
            val before = store.load()
            assertFalse(own.toString(), store.check(DrivingSide.LEFT_HAND))
            assertEquals(own.toString(), before, store.load())
            assertTrue(own.toString(), p.getBoolean(mark, false))
        }
    }

    @Test
    fun `once marked it never acts again, even if the rider goes back to the factory fit, and the side is not read`() {
        val p = installed()
        val store = SettingsStore(p)
        assertFalse(store.check(DrivingSide.RIGHT_HAND))
        val reads = IntArray(1)
        store.save(store.load().copy(navFit = REauSettings.DEFAULT_NAV_FIT))
        assertFalse(store.check(DrivingSide.LEFT_HAND, reads))
        assertEquals(96, store.load().navFit.cropX)
        assertEquals("a check that is done does not read the country", 0, reads[0])
        assertEquals(1, lines.size)
        // and the other way: moved once, the rider's return to the factory 96 is his
        val q = installed()
        val other = SettingsStore(q)
        assertTrue(other.check(DrivingSide.LEFT_HAND))
        other.save(other.load().copy(navFit = REauSettings.DEFAULT_NAV_FIT))
        assertFalse(other.check(DrivingSide.LEFT_HAND))
        assertEquals(96, other.load().navFit.cropX)
    }

    @Test
    fun `an unknown side decides nothing, marks nothing, writes nothing and asks again at the next start`() {
        val p = installed()
        val before = HashMap(p.map)
        val store = SettingsStore(p)
        assertFalse(store.check(null))
        assertFalse(store.check(null))
        assertEquals(before, HashMap(p.map))
        assertEquals(2, lines.size)
        assertTrue(lines.toString(), lines.all { "not known" in it })
        assertTrue("the country came later", store.check(DrivingSide.LEFT_HAND))
        assertEquals(0, store.load().navFit.cropX)
    }

    @Test
    fun `the rider's choice in settings counts before the country, and an automatic side comes from the network, then the SIM, and is unknown with neither`() {
        fun known(mode: DrivingSideMode, network: String?, sim: String?) =
            DrivingSideSource(clockMs = { 0L }, networkCountry = { network }, simCountry = { sim }, log = { lines += "said" }, mode = { mode }).known()
        assertEquals(DrivingSide.RIGHT_HAND, known(DrivingSideMode.RIGHT_HAND, "IN", "IN"))
        assertEquals(DrivingSide.LEFT_HAND, known(DrivingSideMode.LEFT_HAND, "BR", "BR"))
        assertEquals(DrivingSide.LEFT_HAND, known(DrivingSideMode.LEFT_HAND, null, null))
        assertEquals(DrivingSide.LEFT_HAND, known(DrivingSideMode.AUTO, "in", "br"))
        assertEquals(DrivingSide.RIGHT_HAND, known(DrivingSideMode.AUTO, "br", "in"))
        assertEquals(DrivingSide.LEFT_HAND, known(DrivingSideMode.AUTO, " ", "IN"))
        assertEquals(DrivingSide.RIGHT_HAND, known(DrivingSideMode.AUTO, null, "BR"))
        assertNull(known(DrivingSideMode.AUTO, null, null))
        assertNull(known(DrivingSideMode.AUTO, "", "  "))
        assertNull("a reader that fails is a country not known", DrivingSideSource({ 0L }, { error("no telephony") }, { error("no telephony") }, {}, { DrivingSideMode.AUTO }).known())
        assertTrue("asking says nothing to the log", lines.isEmpty())
    }

    @Test
    fun `a new install keeps being one for the once-only steps and for the fit assistant, and reads the moved place at the first save`() {
        val p = FakePrefs()
        val store = SettingsStore(p)
        assertTrue(store.check(DrivingSide.LEFT_HAND))
        assertEquals("what the first start wrote: the mark and the crop's place", setOf(mark, "nav_crop_x"), p.map.keys)
        assertTrue("the fit assistant still opens by itself", store.fitAssistantPending())
        val loaded = store.load()
        assertEquals(REauSettings.DEFAULT_NAV_FIT.copy(cropX = 0), loaded.navFit)
        assertEquals("a new install is not taken for an old one: no once-only step wrote its marks", setOf(mark, "nav_crop_x"), p.map.keys)
        store.save(loaded)
        assertEquals(0, store.load().navFit.cropX)
        // the same on a new install in right-hand traffic: only the mark
        val q = FakePrefs()
        assertFalse(SettingsStore(q).check(DrivingSide.RIGHT_HAND))
        assertEquals(setOf(mark), q.map.keys)
        SettingsStore(q).load()
        assertEquals(setOf(mark), q.map.keys)
        assertEquals(96, SettingsStore(q).load().navFit.cropX)
    }

    @Test
    fun `the verdict is a pure function of the fit and of the side`() {
        val factory = REauSettings.DEFAULT_NAV_FIT
        assertEquals(LeftHandNavFit.Verdict.WAIT, LeftHandNavFit.verdict(factory, null))
        assertEquals(LeftHandNavFit.Verdict.WAIT, LeftHandNavFit.verdict(factory.copy(cropX = 3), null))
        assertEquals(LeftHandNavFit.Verdict.RIGHT_HAND, LeftHandNavFit.verdict(factory, DrivingSide.RIGHT_HAND))
        assertEquals(LeftHandNavFit.Verdict.RIGHT_HAND, LeftHandNavFit.verdict(factory.copy(cropX = 3), DrivingSide.RIGHT_HAND))
        assertEquals(LeftHandNavFit.Verdict.OWN, LeftHandNavFit.verdict(factory.copy(cropX = 3), DrivingSide.LEFT_HAND))
        assertEquals(LeftHandNavFit.Verdict.MOVE, LeftHandNavFit.verdict(factory, DrivingSide.LEFT_HAND))
        assertEquals(listOf(false, true, true, true), LeftHandNavFit.Verdict.entries.map { it.marked })
        assertEquals("the factory fit itself is untouched", REauSettings.DEFAULT_NAV_FIT, REauSettings().navFit)
        assertEquals(75, factory.cropPercent)
        assertEquals(96, factory.cropX)
    }

    @Test
    fun `the app runs the check at its start with the side of the settings, the network and the SIM`() {
        val app = File("src/main/java/com/reau/app/REauApp.kt").readText()
        assertTrue(app, "if (leftHandNavFitOnce(settings.drivingSideMode)) settings = SettingsStore.open(this).load()" in app)
        assertTrue(app, "navFitLeftHandOnce(source::known)" in app)
        assertTrue(app, "networkCountry = { telephony()?.networkCountryIso }" in app)
        assertTrue(app, "simCountry = { telephony()?.simCountryIso }" in app)
        assertTrue(app, "mode = { mode }" in app)
        assertTrue("before the settings in use are said", app.indexOf("leftHandNavFitOnce(settings") < app.indexOf("SettingsInUse.line(settings"))
    }
}
