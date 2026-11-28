package com.reau.app.devtools

import com.reau.app.data.KeepAliveNotice
import com.reau.app.data.KeystoreBackedPrefsTest.FakePrefs
import com.reau.app.data.RideDiagnostics
import com.reau.app.devtools.BrandFake.Choice
import com.reau.app.ui.KeepAliveGuide
import com.reau.app.ui.KeepAliveGuide.Brand
import com.reau.app.ui.KeepAliveOpen
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * The debug build's fake brand (26/11/2026): a Motorola can see the "keep REau alive" card and page as a Xiaomi or a realme would. The brand the app reads, the rules of the
 * card with it, the chain of the button on a phone that is not a Xiaomi, and the log line that tells a test from a real log. The release has none of it
 * (BrandFakeAbsenceInReleaseTest).
 */
class BrandFakeTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var log: File

    @Before
    fun setUp() {
        BrandFake.reset()
        log = tmp.newFile("ride-brand.log")
        RideDiagnostics.testOnlySetFile(log)
    }

    @After
    fun tearDown() {
        BrandFake.reset()
        RideDiagnostics.testOnlyReset()
    }

    private fun told(): List<String> {
        RideDiagnostics.logAndWait("ui", "end")
        return log.readLines().filter { "[debug]" in it }
    }

    /** What the app reads on a Motorola (the owner's phone) with the choice made. */
    private fun onMotorola(): Brand = KeepAliveGuide.brandFor("motorola", "motorola", BrandFake.maker())

    @Test
    fun `the real brand is the default, and a Motorola has no notice`() {
        assertEquals(Choice.REAL, BrandFake.choice.value)
        assertNull(BrandFake.maker())
        assertEquals(Brand.OTHER, onMotorola())
        assertFalse(KeepAliveGuide.hasSteps(onMotorola()))
    }

    @Test
    fun `faked as Xiaomi a Motorola reads the Xiaomi family, with its steps, its ticks and its notice`() {
        BrandFake.choose(Choice.XIAOMI)
        assertEquals("xiaomi", BrandFake.maker())
        assertEquals(Brand.XIAOMI, onMotorola())
        assertTrue(KeepAliveGuide.hasSteps(onMotorola()))
        assertEquals(KeepAliveGuide.steps(Brand.XIAOMI), KeepAliveGuide.steps(onMotorola()))
        assertEquals(KeepAliveGuide.items(Brand.XIAOMI), KeepAliveGuide.items(onMotorola()))
    }

    @Test
    fun `faked as realme a Motorola reads the OPPO family, the one of realme`() {
        BrandFake.choose(Choice.REALME)
        assertEquals("realme", BrandFake.maker())
        assertEquals(Brand.OPPO, onMotorola())
        assertTrue(KeepAliveGuide.hasSteps(onMotorola()))
    }

    @Test
    fun `the row offers one brand of each family of the lock mode's list, and each reads its own family`() {
        // 28/11/2026: Xiaomi stands for Redmi and POCO, realme for OPPO and OnePlus, vivo for iQOO, Huawei for Honor.
        val families = mapOf(Choice.XIAOMI to Brand.XIAOMI, Choice.REALME to Brand.OPPO, Choice.VIVO to Brand.VIVO, Choice.HUAWEI to Brand.HUAWEI)
        assertEquals("every choice but the real one", Choice.entries.toSet() - Choice.REAL, families.keys)
        for ((choice, family) in families) {
            BrandFake.choose(choice)
            assertEquals(choice.name, family, onMotorola())
        }
        assertEquals("the four families of the list, one choice each", 4, families.values.toSet().size)
        assertEquals("vivo", Choice.VIVO.maker)
        assertEquals("huawei", Choice.HUAWEI.maker)
    }

    // -- kept across processes (28/11/2026) --------------------------------------------------------------------------------------------

    /** A new process: nothing in memory, then what the starter does before the application. */
    private fun newProcess(prefs: FakePrefs) {
        BrandFake.reset()
        assertNull("a new process starts with the real brand in memory", BrandFake.maker())
        BrandFake.restore(BrandFake.Store(prefs))
    }

    @Test
    fun `the faked brand survives a new process, read back from the debug build's own preferences`() {
        val prefs = FakePrefs()
        BrandFake.restore(BrandFake.Store(prefs))
        assertEquals("nothing stored: the real brand", Choice.REAL, BrandFake.choice.value)
        BrandFake.choose(Choice.XIAOMI)
        assertEquals(mapOf<String, Any?>("brand_fake" to "XIAOMI"), prefs.map)
        newProcess(prefs)
        assertEquals(Choice.XIAOMI, BrandFake.choice.value)
        assertEquals("xiaomi", BrandFake.maker())
        assertEquals("what the app reads on the owner's Motorola after the restart", Brand.XIAOMI, onMotorola())
        newProcess(prefs)
        assertEquals("and after another one (a reboot of the phone)", Brand.XIAOMI, onMotorola())
        BrandFake.choose(Choice.HUAWEI)
        newProcess(prefs)
        assertEquals(Brand.HUAWEI, onMotorola())
    }

    @Test
    fun `picking the real brand takes the stored value away, and the next process reads the real brand`() {
        val prefs = FakePrefs()
        BrandFake.restore(BrandFake.Store(prefs))
        BrandFake.choose(Choice.REALME)
        assertEquals("REALME", prefs.map["brand_fake"])
        BrandFake.choose(Choice.REAL)
        assertEquals("nothing is left stored", emptyMap<String, Any?>(), prefs.map)
        newProcess(prefs)
        assertEquals(Choice.REAL, BrandFake.choice.value)
        assertEquals(Brand.OTHER, onMotorola())
    }

    @Test
    fun `a stored name that is no choice reads the real brand, and restoring writes no line`() {
        val prefs = FakePrefs().also { it.edit().putString("brand_fake", "NOKIA").apply() }
        newProcess(prefs)
        assertEquals(Choice.REAL, BrandFake.choice.value)
        prefs.edit().putString("brand_fake", "VIVO").apply()
        newProcess(prefs)
        assertEquals(Brand.VIVO, onMotorola())
        assertEquals("the restore itself says nothing: the log is not open when the process starts", emptyList<String>(), told())
        BrandFake.logWhenActive()
        assertTrue("each session says it", "keepalive: brand faked as vivo (debug)" in told().last())
    }

    @Test
    fun `the stored file is the debug build's own, read when the main process starts, and the release has none of it`() {
        assertEquals("reau_debug_brand", BrandFake.Store.NAME)
        val manifest = File("src/debug/AndroidManifest.xml").readText()
        assertTrue(manifest, "android:name=\".debug.BrandFakeStarter\"" in manifest && "android:exported=\"false\"" in manifest.substringAfter("BrandFakeStarter"))
        val starter = File("src/debug/java/com/reau/app/debug/BrandFakeStarter.kt").readText()
        assertTrue(starter, "BrandFake.restore(BrandFake.Store.open(it))" in starter.substringAfter("override fun onCreate()").substringBefore("override fun query"))
        assertFalse("the main manifest has no such provider", "BrandFakeStarter" in File("src/main/AndroidManifest.xml").readText())
        assertFalse(File("src/release/java/com/reau/app/debug").exists())
        val stub = File("src/release/java/com/reau/app/devtools/BrandFake.kt").readText()
        assertFalse("the release stores nothing", "SharedPreferences" in stub || "reau_debug_brand" in stub || "restore" in stub)
        for (f in File("src/main").walkTopDown().filter { it.isFile && it.extension == "kt" }) assertFalse(f.name, "reau_debug_brand" in f.readText() || "BrandFakeStarter" in f.readText())
    }

    @Test
    fun `a faked brand is said at the start of every projection, whether the family has ticks or not`() {
        val start = between(File("src/main/java/com/reau/app/data/KeepAliveChecklist.kt").readText(), "fun logAtStart(", "\n    }\n")
        assertTrue(start, start.indexOf("BrandFake.logWhenActive()") in 0 until start.indexOf("if (!eligible) return"))
    }

    @Test
    fun `the fake wins over the phone's own brand, and the real choice gives it back`() {
        BrandFake.choose(Choice.REALME)
        assertEquals(Brand.OPPO, KeepAliveGuide.brandFor("Xiaomi", "Redmi", BrandFake.maker()))
        BrandFake.choose(Choice.REAL)
        assertEquals(Brand.XIAOMI, KeepAliveGuide.brandFor("Xiaomi", "Redmi", BrandFake.maker()))
        assertEquals(Brand.OTHER, KeepAliveGuide.brandFor("samsung", "samsung", null))
    }

    @Test
    fun `the card's other rules hold with a fake brand, the pairing and the answer and a closing after it`() {
        BrandFake.choose(Choice.XIAOMI)
        // The card's own rule, with the family's steps standing for its eligibility (since 0.4.1 no family has the card: the lock mode's notice took its place).
        val eligible = KeepAliveGuide.hasSteps(onMotorola())
        assertFalse("not paired with the dash", KeepAliveNotice.due(eligible, paired = false, answeredAtMs = 0L, lastClosedMs = 0L, answeredClosedMs = 0L))
        assertTrue("paired and not answered", KeepAliveNotice.due(eligible, paired = true, answeredAtMs = 0L, lastClosedMs = 0L, answeredClosedMs = 0L))
        assertFalse("answered", KeepAliveNotice.due(eligible, paired = true, answeredAtMs = 1_000L, lastClosedMs = 0L, answeredClosedMs = 0L))
        assertTrue("the system closed REau after the answer", KeepAliveNotice.due(eligible, paired = true, answeredAtMs = 1_000L, lastClosedMs = 5_000L, answeredClosedMs = 0L))
        BrandFake.choose(Choice.REAL)
        assertFalse("the real Motorola again: never due", KeepAliveNotice.due(KeepAliveGuide.hasSteps(onMotorola()), paired = true, answeredAtMs = 0L, lastClosedMs = 0L, answeredClosedMs = 0L))
    }

    @Test
    fun `forgetting the answer makes the card due again, and keeps nothing of it`() {
        val prefs = FakePrefs()
        val book = KeepAliveNotice.Book(prefs)
        book.answer(2_000L, 5_000L)
        assertFalse(KeepAliveNotice.due(true, true, book.answeredAt(), 5_000L, book.answeredClosed()))
        book.forget()
        assertEquals(0L, book.answeredAt())
        assertEquals(0L, book.answeredClosed())
        assertTrue(KeepAliveNotice.due(true, true, book.answeredAt(), 5_000L, book.answeredClosed()))
        assertEquals("nothing else of the book was kept", emptyMap<String, Any?>(), prefs.map)
    }

    @Test
    fun `on a Motorola faked as Xiaomi the button fails on the maker's two screens and falls to the app's details, and the log says each step`() {
        BrandFake.choose(Choice.XIAOMI)
        val lines = mutableListOf<String>()
        val way = KeepAliveOpen.open(onMotorola(), { target -> if (target is KeepAliveOpen.Target.Component) throw IllegalStateException("no such screen") }, { lines += it })
        assertEquals(KeepAliveOpen.Way.APP_DETAILS, way)
        assertEquals(
            listOf(
                "keepalive: the Autostart screen did not open (alternative 1 of 3): IllegalStateException",
                "keepalive: the maker's permissions page of the app did not open (alternative 2 of 3): IllegalStateException",
                "keepalive: opened the app's details page (alternative 3 of 3)",
            ),
            lines,
        )
    }

    @Test
    fun `picking a fake brand writes the line that says it, and the real brand writes the end of it`() {
        BrandFake.choose(Choice.XIAOMI)
        val first = told()
        assertEquals(first.toString(), 1, first.size)
        assertTrue(first[0], "keepalive: brand faked as xiaomi (debug)" in first[0])
        BrandFake.choose(Choice.REALME)
        assertTrue("keepalive: brand faked as realme (debug)" in told().last())
        BrandFake.choose(Choice.REAL)
        assertTrue(BrandFake.ENDED_LINE in told().last())
        assertFalse("the end is not a fake line", BrandFake.ENDED_LINE.contains("faked as"))
    }

    @Test
    fun `the line is written again where the log needs it while a brand is faked, and never with the real one`() {
        BrandFake.logWhenActive()
        assertEquals("the real brand writes nothing", emptyList<String>(), told())
        BrandFake.choose(Choice.XIAOMI)
        BrandFake.logWhenActive()
        BrandFake.logWhenActive()
        assertEquals(3, told().count { "keepalive: brand faked as xiaomi (debug)" in it })
    }

    @Test
    fun `the log line is the one the owner asked for`() {
        assertEquals("keepalive: brand faked as xiaomi (debug)", BrandFake.line("xiaomi"))
        assertEquals("keepalive: brand faked as realme (debug)", BrandFake.line("realme"))
    }

    // -- the row: read from the source, as it needs a Context and a composable ----------------------------------------------------------

    private fun between(text: String, start: String, end: String): String {
        assertTrue("the anchor is gone: $start", text.contains(start))
        return text.substringAfter(start).substringBefore(end)
    }

    @Test
    fun `the row picks the choice and asks the notice to look again, and the button forgets the answer and does the same`() {
        val rows = File("src/debug/java/com/reau/app/devtools/BrandFakeRows.kt").readText()
        val pick = between(rows, "internal fun pick(", "\n    }\n")
        assertTrue(pick, "BrandFake.choose(choice)" in pick && "KeepAliveNotice.refresh(context, eligible())" in pick)
        assertTrue(pick, pick.indexOf("BrandFake.choose(choice)") < pick.indexOf("KeepAliveNotice.refresh"))
        val again = between(rows, "internal fun showCardAgain(", "\n    }\n")
        assertTrue(again, "KeepAliveNotice.Book.open(context).forget()" in again && "KeepAliveNotice.refresh(context, eligible())" in again)
        assertTrue("the eligibility is the one the activity reads", "KeepAliveGuide.hasNotice(KeepAliveGuide.current())" in rows)
        val order = listOf("debug_brand_real", "debug_brand_xiaomi", "debug_brand_realme", "debug_brand_vivo", "debug_brand_huawei").map { rows.indexOf("\"$it\"") }
        assertTrue("the five options, in the order of the choices: $order", order.all { it >= 0 } && order == order.sorted())
        assertEquals(listOf(Choice.REAL, Choice.XIAOMI, Choice.REALME, Choice.VIVO, Choice.HUAWEI), Choice.entries)
    }

    @Test
    fun `the page and the start of a projection say it in the log, the page when it opens`() {
        val route = File("src/main/java/com/reau/app/ui/KeepAliveRoute.kt").readText()
        assertTrue(route, "LaunchedEffect(Unit) { com.reau.app.devtools.BrandFake.logWhenActive() }" in route)
        val checklist = File("src/main/java/com/reau/app/data/KeepAliveChecklist.kt").readText()
        val start = between(checklist, "fun logAtStart(", "\n    }\n")
        assertTrue(start, start.indexOf("BrandFake.logWhenActive()") in 0 until start.indexOf("RideDiagnostics.log(\"settings\""))
    }
}
