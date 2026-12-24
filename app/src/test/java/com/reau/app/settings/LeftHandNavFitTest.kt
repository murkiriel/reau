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
 * The navigation fit on the first start of the version of 16/12/2026, once: the factory fit (the new one, or the old one that every phone that saved before has stored) goes to 75% with the
 * crop's place at 0 px in left-hand traffic, and the old one to the new one in right-hand traffic; a fit of the rider's own is never touched; the side is the rider's choice, else the SIM's
 * country, else the network's; the check is marked as done for good, except while the side is unknown, when it tries again at the next start.
 */
class LeftHandNavFitTest {
    private val mark = "nav_fit_left_hand_checked_20261216"
    private val lines = mutableListOf<String>()
    private val factory = REauSettings.DEFAULT_NAV_FIT
    private val oldFactory = FitParams(Fit.CROP, 74, 90, 62, 0, 0)
    private val leftHand = factory.copy(cropX = 0)

    private fun SettingsStore.check(side: DrivingSide?, reads: IntArray = IntArray(1)) = navFitLeftHandOnce({ reads[0]++; side }) { lines += it }

    /** An install that already had the app: everything saved (settings of [s]) by a version before the check. */
    private fun installed(s: REauSettings = REauSettings()) = FakePrefs().also { SettingsStore(it).save(s) }

    @Test
    fun `the factory fit in left-hand traffic gets 75 percent with the crop's place at 0 px, once, and the rest of the settings stays`() {
        val p = installed()
        val store = SettingsStore(p)
        val before = store.load()
        assertEquals(factory, before.navFit)
        assertTrue(store.check(DrivingSide.LEFT_HAND))
        val after = store.load()
        assertEquals(leftHand, after.navFit)
        assertEquals(FitParams(Fit.CROP, 75, 0, 62, 0, 0), after.navFit)
        assertEquals("only the navigation fit changed", before.copy(navFit = after.navFit), after)
        assertTrue(p.getBoolean(mark, false))
        assertEquals(1, lines.size)
        assertTrue(lines.toString(), "left-hand" in lines[0] && "0 px" in lines[0])
    }

    @Test
    fun `the old factory fit that a phone has stored counts as the factory one, and goes to 75 with the place at 0 px in left-hand traffic`() {
        val p = installed(REauSettings(navFit = oldFactory))
        val store = SettingsStore(p)
        val before = store.load()
        assertEquals("what every phone that saved before has", oldFactory, before.navFit)
        assertTrue(store.check(DrivingSide.LEFT_HAND))
        assertEquals(leftHand, store.load().navFit)
        assertEquals("only the navigation fit changed", before.copy(navFit = leftHand), store.load())
        assertTrue(p.getBoolean(mark, false))
    }

    @Test
    fun `the old factory fit goes to the new factory one in right-hand traffic, and the new one stays`() {
        val p = installed(REauSettings(navFit = oldFactory))
        val store = SettingsStore(p)
        val before = store.load()
        assertTrue(store.check(DrivingSide.RIGHT_HAND))
        assertEquals(factory, store.load().navFit)
        assertEquals(before.copy(navFit = factory), store.load())
        assertTrue(lines.toString(), "old factory" in lines[0])
        // the new factory fit: nothing but the mark
        val q = installed()
        val stored = HashMap(q.map)
        assertFalse(SettingsStore(q).check(DrivingSide.RIGHT_HAND))
        assertEquals(stored + (mark to true), HashMap(q.map))
        assertEquals(factory, SettingsStore(q).load().navFit)
    }

    @Test
    fun `a fit that is not exactly a factory one is the rider's, left as it is in either traffic, and the check is marked`() {
        for (side in DrivingSide.entries) {
            for (own in listOf(
                factory.copy(cropPercent = 70),
                FitParams(Fit.CROP, 75, 90, 62, 0, 0),
                FitParams(Fit.CROP, 74, 96, 62, 0, 0),
                FitParams(Fit.CROP, 74, 90, 63, 0, 0),
                FitParams(Fit.CROP, 74, 0, 62, 0, 0),
                oldFactory.copy(moveX = 5),
                oldFactory.copy(zoom = 120),
                factory.copy(cropX = 40),
                factory.copy(cropY = 30),
                factory.copy(cropY = 68),
                leftHand,
                factory.copy(moveX = 5),
                factory.copy(zoom = 120),
                factory.copy(fit = Fit.WHOLE_VISIBLE),
            )) {
                val p = installed(REauSettings(navFit = own))
                val store = SettingsStore(p)
                val before = store.load()
                assertFalse("$side $own", store.check(side))
                assertEquals("$side $own", before, store.load())
                assertTrue("$side $own", p.getBoolean(mark, false))
            }
        }
    }

    @Test
    fun `once marked it never acts again, even if the rider goes back to a factory fit, and the side is not read`() {
        val p = installed()
        val store = SettingsStore(p)
        assertFalse(store.check(DrivingSide.RIGHT_HAND))
        val reads = IntArray(1)
        store.save(store.load().copy(navFit = oldFactory))
        assertFalse(store.check(DrivingSide.LEFT_HAND, reads))
        assertEquals(oldFactory, store.load().navFit)
        assertEquals("a check that is done does not read the country", 0, reads[0])
        assertEquals(1, lines.size)
        // and the other way: moved once, the rider's return to the factory fit is his
        val q = installed()
        val other = SettingsStore(q)
        assertTrue(other.check(DrivingSide.LEFT_HAND))
        other.save(other.load().copy(navFit = factory))
        assertFalse(other.check(DrivingSide.LEFT_HAND))
        assertEquals(factory, other.load().navFit)
    }

    @Test
    fun `an unknown side decides nothing, marks nothing, writes nothing, not even the old factory fit's upgrade, and asks again at the next start`() {
        for (fit in listOf(factory, oldFactory)) {
            val p = installed(REauSettings(navFit = fit))
            val before = HashMap(p.map)
            val store = SettingsStore(p)
            assertFalse(store.check(null))
            assertFalse(store.check(null))
            assertEquals(before, HashMap(p.map))
            assertEquals(fit, store.load().navFit)
            assertTrue(lines.toString(), lines.all { "not known" in it })
            assertTrue("the country came later", store.check(DrivingSide.LEFT_HAND))
            assertEquals(leftHand, store.load().navFit)
            lines.clear()
        }
    }

    @Test
    fun `the side for the fit is the rider's choice, else the SIM's country, else the network's, and unknown with none`() {
        fun known(mode: DrivingSideMode, network: String?, sim: String?) = LeftHandNavFit.knownSide(mode, { network }, { sim })
        assertEquals(DrivingSide.RIGHT_HAND, known(DrivingSideMode.RIGHT_HAND, "IN", "IN"))
        assertEquals(DrivingSide.LEFT_HAND, known(DrivingSideMode.LEFT_HAND, "BR", "BR"))
        assertEquals(DrivingSide.LEFT_HAND, known(DrivingSideMode.LEFT_HAND, null, null))
        assertEquals("the SIM before the network (a rider in roaming)", DrivingSide.RIGHT_HAND, known(DrivingSideMode.AUTO, "GB", "br"))
        assertEquals(DrivingSide.LEFT_HAND, known(DrivingSideMode.AUTO, "br", "in"))
        assertEquals("with no SIM, the network", DrivingSide.LEFT_HAND, known(DrivingSideMode.AUTO, "in", null))
        assertEquals("a blank SIM is no SIM", DrivingSide.LEFT_HAND, known(DrivingSideMode.AUTO, "IN", " "))
        assertEquals(DrivingSide.RIGHT_HAND, known(DrivingSideMode.AUTO, null, "BR"))
        assertNull(known(DrivingSideMode.AUTO, null, null))
        assertNull(known(DrivingSideMode.AUTO, "", "  "))
        assertNull("a reader that fails is a country not known", LeftHandNavFit.knownSide(DrivingSideMode.AUTO, { error("no telephony") }, { error("no telephony") }))
        // the maneuvers' source keeps the network first
        val network = DrivingSideSource({ 0L }, { "IN" }, { "BR" }, {}, { DrivingSideMode.AUTO })
        assertEquals(DrivingSide.LEFT_HAND, network.side())
        val sim = DrivingSideSource({ 0L }, { "IN" }, { "BR" }, {}, { DrivingSideMode.AUTO }, simFirst = true)
        assertEquals(DrivingSide.RIGHT_HAND, sim.side())
    }

    @Test
    fun `the check of the app's start runs with the readers of the countries, the rider's choice first, and logs the verdict`() {
        val p = installed(REauSettings(navFit = oldFactory))
        val store = SettingsStore(p)
        // in roaming: a British network and a Brazilian SIM, on automatic: right-hand traffic, the old fit goes to the new one
        assertTrue(LeftHandNavFit.atStart(store, DrivingSideMode.AUTO, { "GB" }, { "BR" }) { lines += it })
        assertEquals(factory, store.load().navFit)
        assertEquals(1, lines.size)
        // another phone: the rider chose left-hand traffic in Settings, whatever the SIM says
        val q = installed()
        assertTrue(LeftHandNavFit.atStart(SettingsStore(q), DrivingSideMode.LEFT_HAND, { "BR" }, { "BR" }) { lines += it })
        assertEquals(leftHand, SettingsStore(q).load().navFit)
        // and the rider's choice of right-hand traffic over an Indian SIM
        val r = installed()
        assertFalse(LeftHandNavFit.atStart(SettingsStore(r), DrivingSideMode.RIGHT_HAND, { "IN" }, { "IN" }) { lines += it })
        assertEquals(factory, SettingsStore(r).load().navFit)
        // nothing known: nothing done
        val t = installed()
        assertFalse(LeftHandNavFit.atStart(SettingsStore(t), DrivingSideMode.AUTO, { null }, { null }) { lines += it })
        assertFalse(t.getBoolean(mark, false))
        assertEquals(4, lines.size)
    }

    @Test
    fun `an existing phone with only a few settings stored is moved too, and not taken for a new install`() {
        val p = FakePrefs().also { it.edit().putBoolean("notifications_asked_20261124", true).apply() }
        val store = SettingsStore(p)
        assertTrue(LeftHandNavFit.atStart(store, DrivingSideMode.AUTO, { "IN" }, { "IN" }) { lines += it })
        assertEquals(leftHand, store.load().navFit)
        assertTrue(p.getBoolean(mark, false))
        assertTrue("the notification mark is kept", p.getBoolean("notifications_asked_20261124", false))
        assertTrue("it never saved a fit: the assistant still opens", store.fitAssistantPending())
    }

    @Test
    fun `a new install keeps being one for the once-only steps and for the fit assistant, also after the first save of anything else`() {
        val p = FakePrefs()
        val store = SettingsStore(p)
        assertTrue(store.check(DrivingSide.LEFT_HAND))
        assertEquals("what the first start wrote: the mark and the crop's place", setOf(mark, "nav_crop_x"), p.map.keys)
        assertTrue("the fit assistant still opens by itself", store.fitAssistantPending())
        val loaded = store.load()
        assertEquals(leftHand, loaded.navFit)
        assertEquals("a new install is not taken for an old one: no once-only step wrote its marks", setOf(mark, "nav_crop_x"), p.map.keys)
        // the first save of any other setting (a notice, an ask) keeps the left-hand fit and does not end the assistant
        store.save(loaded.copy(answerCalls = !loaded.answerCalls))
        assertEquals(leftHand, store.load().navFit)
        assertTrue("the check's fit is not the rider's own fitting", store.fitAssistantPending())
        // a real adjustment still ends it
        store.save(store.load().copy(navFit = leftHand.copy(cropY = 70)))
        assertFalse(store.fitAssistantPending())
        // the same on a new install in right-hand traffic: only the mark
        val q = FakePrefs()
        assertFalse(SettingsStore(q).check(DrivingSide.RIGHT_HAND))
        assertEquals(setOf(mark), q.map.keys)
        SettingsStore(q).load()
        assertEquals(setOf(mark), q.map.keys)
        assertEquals(factory, SettingsStore(q).load().navFit)
    }

    @Test
    fun `the verdict is a pure function of the fit and of the side`() {
        val v = LeftHandNavFit.Verdict.entries
        for (fit in listOf(factory, oldFactory, factory.copy(cropX = 3), leftHand)) assertEquals(LeftHandNavFit.Verdict.WAIT, LeftHandNavFit.verdict(fit, null))
        assertEquals(LeftHandNavFit.Verdict.RIGHT_HAND, LeftHandNavFit.verdict(factory, DrivingSide.RIGHT_HAND))
        assertEquals(LeftHandNavFit.Verdict.UPGRADE, LeftHandNavFit.verdict(oldFactory, DrivingSide.RIGHT_HAND))
        assertEquals(LeftHandNavFit.Verdict.MOVE, LeftHandNavFit.verdict(factory, DrivingSide.LEFT_HAND))
        assertEquals(LeftHandNavFit.Verdict.MOVE, LeftHandNavFit.verdict(oldFactory, DrivingSide.LEFT_HAND))
        for (side in DrivingSide.entries) assertEquals(LeftHandNavFit.Verdict.OWN, LeftHandNavFit.verdict(factory.copy(cropX = 3), side))
        assertEquals(LeftHandNavFit.Verdict.OWN, LeftHandNavFit.verdict(leftHand, DrivingSide.LEFT_HAND))
        assertEquals(listOf(false, true, true, true, true), v.map { it.marked })
        assertEquals(leftHand, LeftHandNavFit.target(LeftHandNavFit.Verdict.MOVE))
        assertEquals(factory, LeftHandNavFit.target(LeftHandNavFit.Verdict.UPGRADE))
        for (none in listOf(LeftHandNavFit.Verdict.WAIT, LeftHandNavFit.Verdict.RIGHT_HAND, LeftHandNavFit.Verdict.OWN)) assertNull(LeftHandNavFit.target(none))
        assertEquals(LeftHandNavFit.OLD_FACTORY, oldFactory)
        assertEquals(leftHand, LeftHandNavFit.factoryFor(DrivingSide.LEFT_HAND))
        assertEquals(factory, LeftHandNavFit.factoryFor(DrivingSide.RIGHT_HAND))
        assertEquals("with no side known, the usual one", factory, LeftHandNavFit.factoryFor(null))
        assertEquals(FitParams(Fit.CROP, 75, 96, 62, 0, 0), factory)
    }

    @Test
    fun `the app calls the check at its start, before the settings in use are said`() {
        // The glue only (the check itself runs above, through atStart): the call and its place in the start.
        val app = File("src/main/java/com/reau/app/REauApp.kt").readText()
        assertTrue(app, "if (leftHandNavFitOnce(settings.drivingSideMode)) settings = SettingsStore.open(this).load()" in app)
        assertTrue(app, "LeftHandNavFit.atStart(" in app)
        assertTrue(app, "{ telephony()?.networkCountryIso }, { telephony()?.simCountryIso }" in app)
        assertTrue("before the settings in use are said", app.indexOf("leftHandNavFitOnce(settings") < app.indexOf("SettingsInUse.line(settings"))
    }
}
