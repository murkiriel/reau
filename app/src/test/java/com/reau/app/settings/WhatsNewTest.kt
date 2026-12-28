package com.reau.app.settings

import com.reau.app.data.KeystoreBackedPrefsTest
import com.reau.app.util.plainName
import java.io.File
import kotlinx.coroutines.asCoroutineDispatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The "What's new" of a new version (R31, 08/12/2026): when the card is there (a new install: never; an update: once per version; the REau Dev: once per version, not per build),
 * what is kept, the text in the four languages that is inside the app, that it matches the CHANGELOGs and the version being built, and that it is fit to be public. The decisions
 * are pure ([WhatsNew]); the screens and the wiring are read from the source, as the other tests of this folder do.
 */
class WhatsNewTest {
    private val folders = listOf("values", "values-pt", "values-es", "values-hi", "values-it", "values-th", "values-de", "values-fr", "values-in", "values-ko")
    private fun source(path: String) = File("src/main/java/com/reau/app/$path").readText()
    private fun strings(folder: String) = File("src/main/res/$folder/strings.xml").readText()
    private fun asset(lang: String) = File("src/main/assets/novidades/$lang.md")

    /** What the app opens as: [stored] is the record, [hadBefore] says whether it is an update, and the answer is whether the card is drawn at the first look. */
    private fun shownAtOpen(stored: String?, name: String, hadBefore: Boolean, firstSteps: Boolean = false): Boolean {
        val current = WhatsNew.baseVersion(name)
        return WhatsNew.shown(WhatsNew.firstLook(stored, current, hadBefore).seen, current, firstSteps)
    }

    @Test
    fun `a new install never sees the news, an update from a version that kept no record sees them`() {
        assertFalse("a new install: no terms yet, no dash", shownAtOpen(null, "0.5.0", hadBefore = false))
        assertEquals("a new install is held as up to date, and that is what gets kept", "0.5.0", WhatsNew.seenAtOpen(null, "0.5.0", hadBefore = false))
        assertTrue("an update from 0.4.1, which kept nothing", shownAtOpen(null, "0.5.0", hadBefore = true))
        assertNull(WhatsNew.seenAtOpen(null, "0.5.0", hadBefore = true))
        assertTrue("a blank record is no record", shownAtOpen("  ", "0.5.0", hadBefore = true))
        assertFalse("a blank record on a new install", shownAtOpen("", "0.5.0", hadBefore = false))
    }

    @Test
    fun `the first look holds the version as seen and says what to write down at once`() {
        // a new install: held as up to date, and the version is written now
        assertEquals(WhatsNew.FirstLook("0.5.0", "0.5.0"), WhatsNew.firstLook(null, "0.5.0", hadBefore = false))
        assertEquals(WhatsNew.FirstLook("0.5.0", "0.5.0"), WhatsNew.firstLook("", "0.5.0", hadBefore = false))
        assertEquals(WhatsNew.FirstLook("0.5.0", "0.5.0"), WhatsNew.firstLook("  ", "0.5.0", hadBefore = false))
        // the Dev's build: the base version is what is written
        val dev = WhatsNew.baseVersion("0.5.0-dev+26.12.08-09.37")
        assertEquals(WhatsNew.FirstLook("0.5.0", "0.5.0"), WhatsNew.firstLook(null, dev, hadBefore = false))
        // an update with no record: not seen, and nothing written (it must still see the news)
        assertEquals(WhatsNew.FirstLook(null, null), WhatsNew.firstLook(null, "0.5.0", hadBefore = true))
        assertEquals(WhatsNew.FirstLook(null, null), WhatsNew.firstLook(" ", "0.5.0", hadBefore = true))
        // a record that is there is never written over, whether it is this version or an older one
        assertEquals(WhatsNew.FirstLook("0.5.0", null), WhatsNew.firstLook("0.5.0", "0.5.0", hadBefore = true))
        assertEquals(WhatsNew.FirstLook("0.5.0", null), WhatsNew.firstLook("0.5.0", "0.5.0", hadBefore = false))
        assertEquals(WhatsNew.FirstLook("0.4.1", null), WhatsNew.firstLook("0.4.1", "0.5.0", hadBefore = true))
        assertEquals(WhatsNew.FirstLook("0.4.1", null), WhatsNew.firstLook("0.4.1", "0.5.0", hadBefore = false))
    }

    @Test
    fun `a new install that accepts the terms and opens again still sees nothing, and an update sees the news once`() {
        // Opens of the app, as the activity does them: the first look, the write it asks for, and whether the card is drawn. Terms accepted between the first and the second.
        val prefs = KeystoreBackedPrefsTest.FakePrefs()
        fun open(hadBefore: Boolean): Boolean {
            val store = HomeCardsStore(prefs)
            val look = WhatsNew.firstLook(store.lastSeenVersion(), "0.5.0", hadBefore)
            look.record?.let { store.setLastSeenVersion(it) }
            return WhatsNew.shown(look.seen, "0.5.0", firstStepsShown = false)
        }
        assertFalse("the first open of a new install", open(hadBefore = false))
        assertFalse("the second one, with the terms accepted by now", open(hadBefore = true))
        assertFalse(open(hadBefore = true))
        // an update from a version with no record: shown at every open until it is seen or dismissed, then never
        val update = KeystoreBackedPrefsTest.FakePrefs()
        fun openUpdate(): Boolean {
            val store = HomeCardsStore(update)
            val look = WhatsNew.firstLook(store.lastSeenVersion(), "0.5.0", hadBefore = true)
            look.record?.let { store.setLastSeenVersion(it) }
            return WhatsNew.shown(look.seen, "0.5.0", firstStepsShown = false)
        }
        assertTrue(openUpdate())
        assertTrue("it has not been seen yet", openUpdate())
        HomeCardsStore(update).setLastSeenVersion("0.5.0")
        assertFalse(openUpdate())
    }

    @Test
    fun `a rider has used the app before when the terms were accepted or a dash is paired or was joined`() {
        assertFalse(WhatsNew.hadBefore(0, "", ""))
        assertTrue(WhatsNew.hadBefore(3, "", ""))
        assertTrue("a paired name", WhatsNew.hadBefore(0, "RE_X", ""))
        assertTrue("a joined name", WhatsNew.hadBefore(0, "", "RE_X"))
    }

    @Test
    fun `a new version shows once, and seeing or dismissing it keeps the version so it never shows again`() {
        assertTrue("0.4.1 was the last one seen", shownAtOpen("0.4.1", "0.5.0", hadBefore = true))
        assertFalse("0.5.0 was seen", shownAtOpen("0.5.0", "0.5.0", hadBefore = true))
        assertFalse(shownAtOpen("0.5.0", "0.5.0", hadBefore = false))
        assertTrue("the next version shows it again", shownAtOpen("0.5.0", "0.5.1", hadBefore = true))
        assertTrue(shownAtOpen("0.5.1", "0.6.0", hadBefore = true))
        // what "See" and "Dismiss" do: keep the version of this build, after which the card is gone
        val seen: String = WhatsNew.baseVersion("0.5.0")
        assertFalse(WhatsNew.shown(seen, "0.5.0", firstStepsShown = false))
    }

    @Test
    fun `the REau Dev compares only the version number, so it shows the news once per version and not once per build`() {
        assertEquals("0.5.0", WhatsNew.baseVersion("0.5.0"))
        assertEquals("0.5.0", WhatsNew.baseVersion("0.5.0-dev+26.12.08-09.37"))
        assertEquals("0.5.0", WhatsNew.baseVersion(" 0.5.0+build "))
        assertEquals("0.10.2", WhatsNew.baseVersion("0.10.2-dev+27.01.02-03.04"))
        // the Dev updated from the 0.4.1 Dev: shown once
        assertTrue(shownAtOpen("0.4.1", "0.5.0-dev+26.12.08-09.37", hadBefore = true))
        assertTrue(shownAtOpen(null, "0.5.0-dev+26.12.08-09.37", hadBefore = true))
        // seen, then a newer build of the same version: nothing
        assertFalse(shownAtOpen("0.5.0", "0.5.0-dev+26.12.09-18.00", hadBefore = true))
        assertFalse("a fresh Dev install", shownAtOpen(null, "0.5.0-dev+26.12.09-18.00", hadBefore = false))
    }

    @Test
    fun `it never comes together with the first steps card, it waits for it to go`() {
        assertFalse(shownAtOpen(null, "0.5.0", hadBefore = true, firstSteps = true))
        assertFalse(shownAtOpen("0.4.1", "0.5.0", hadBefore = true, firstSteps = true))
        assertTrue("the first steps are gone: the news show", shownAtOpen("0.4.1", "0.5.0", hadBefore = true, firstSteps = false))
        // a new install: the first steps show, the news are not even pending
        val seen = WhatsNew.seenAtOpen(null, "0.5.0", hadBefore = false)
        assertFalse(WhatsNew.shown(seen, "0.5.0", firstStepsShown = true))
        assertFalse(WhatsNew.shown(seen, "0.5.0", firstStepsShown = false))
    }

    @Test
    fun `the language picks its asset, and a language with no text of its own reads English`() {
        assertEquals("novidades/pt.md", WhatsNew.asset("pt"))
        assertEquals("novidades/pt.md", WhatsNew.asset("pt-BR"))
        assertEquals("novidades/pt.md", WhatsNew.asset("PT_br"))
        assertEquals("novidades/es.md", WhatsNew.asset("es"))
        assertEquals("novidades/hi.md", WhatsNew.asset("hi"))
        assertEquals("novidades/it.md", WhatsNew.asset("it"))
        assertEquals("novidades/it.md", WhatsNew.asset("it-IT"))
        assertEquals("novidades/it.md", WhatsNew.asset("IT_ch"))
        assertEquals("novidades/th.md", WhatsNew.asset("th"))
        assertEquals("novidades/th.md", WhatsNew.asset("th-TH"))
        assertEquals("novidades/en.md", WhatsNew.asset("en"))
        assertEquals("novidades/de.md", WhatsNew.asset("de"))
        assertEquals("novidades/de.md", WhatsNew.asset("de-AT"))
        assertEquals("novidades/fr.md", WhatsNew.asset("fr"))
        assertEquals("novidades/fr.md", WhatsNew.asset("fr-CA"))
        assertEquals("novidades/id.md", WhatsNew.asset("id"))
        assertEquals("novidades/id.md", WhatsNew.asset("id-ID"))
        assertEquals("Android's Locale.language answers in for Indonesian", "novidades/id.md", WhatsNew.asset("in"))
        assertEquals("novidades/id.md", WhatsNew.asset("in_ID"))
        assertEquals("novidades/ko.md", WhatsNew.asset("ko"))
        assertEquals("novidades/ko.md", WhatsNew.asset("ko-KR"))
        assertEquals("novidades/en.md", WhatsNew.asset("ja"))
        assertEquals("novidades/en.md", WhatsNew.asset(""))
    }

    @Test
    fun `the version is kept in the card's own file, apart from the settings`() {
        val prefs = KeystoreBackedPrefsTest.FakePrefs()
        assertNull(HomeCardsStore(prefs).lastSeenVersion())
        HomeCardsStore(prefs).setLastSeenVersion("0.5.0")
        assertEquals("0.5.0", HomeCardsStore(prefs).lastSeenVersion())
        HomeCardsStore(prefs).setLastSeenVersion("0.5.1")
        assertEquals("0.5.1", HomeCardsStore(prefs).lastSeenVersion())
        val settings = KeystoreBackedPrefsTest.FakePrefs()
        SettingsStore(settings).save(REauSettings())
        assertEquals("no key shared with the settings", emptySet<String>(), prefs.all.keys.intersect(settings.all.keys))
    }

    // ── the text that is inside the app ──

    private fun appVersion() = Regex("""val appVersionName = "([^"]+)"""").find(File("build.gradle.kts").readText())!!.groupValues[1]

    /**
     * The version the news texts must be of: the one being built, save for the provisional number 0.5.9, which has no CHANGELOG section yet and keeps
     * the 0.5.0 texts. Any other number asks for its own again; take this out when the version's texts are written.
     */
    private fun newsVersion() = WhatsNew.baseVersion(appVersion()).let { if (it == "0.5.9") "0.5.0" else it }

    /** The lines of the hidden `whats-new` block of the section [version] of a CHANGELOG, or of [Unreleased] when it has no such section. */
    private fun changelogLines(file: String, version: String): List<String> {
        val text = File("../$file").readText()
        val marks = Regex("""^## \[([^\]]+)]""", RegexOption.MULTILINE).findAll(text).toList()
        val mark = marks.firstOrNull { it.groupValues[1] == version } ?: marks.first { it.groupValues[1] == "Unreleased" }
        val end = marks.firstOrNull { it.range.first > mark.range.first }?.range?.first ?: text.length
        val blocks = Regex("""<!--\s*whats-new\s*\n(.*?)-->""", RegexOption.DOT_MATCHES_ALL).findAll(text.substring(mark.range.last, end)).toList()
        assertEquals("$file: one block in the section", 1, blocks.size)
        return blocks.single().groupValues[1].lines().map { it.trim() }.filter { it.isNotEmpty() }.map { it.removePrefix("- ") }
    }

    @Test
    fun `the text exists in the nine languages, is of the version being built and has 5 to 8 short lines`() {
        val version = newsVersion()
        for (lang in WhatsNew.LANGUAGES) {
            assertTrue("novidades/$lang.md exists", asset(lang).isFile)
            val text = WhatsNew.parse(asset(lang).readText())
            assertEquals("$lang is the text of $version", version, text.version)
            assertTrue("$lang has ${text.lines.size} lines", text.lines.size in 5..8)
            for (line in text.lines) assertTrue("$lang: ${line.length} characters: $line", line.length in 10..150)
            assertEquals("$lang: the file has only the title and the lines", text.lines.size + 1, asset(lang).readLines().count { it.isNotBlank() })
        }
        assertEquals("one asset per language and nothing else", WhatsNew.LANGUAGES.map { "$it.md" }.sorted(), File("src/main/assets/novidades").list()!!.sorted())
    }

    @Test
    fun `the English, Portuguese and Spanish texts are what the CHANGELOGs say, which scripts-novidades-py writes, and the other six have as many lines as English`() {
        val version = newsVersion()
        val sources = mapOf("en" to "CHANGELOG.md", "pt" to "CHANGELOG.pt-br.md", "es" to "CHANGELOG.es.md")
        for ((lang, file) in sources) {
            assertEquals("$lang follows $file", changelogLines(file, version), WhatsNew.parse(asset(lang).readText()).lines)
        }
        for (lang in listOf("hi", "it", "th", "de", "fr", "id", "ko")) assertEquals(lang, WhatsNew.parse(asset("en").readText()).lines.size, WhatsNew.parse(asset(lang).readText()).lines.size)
        assertNotNull(File("../scripts/novidades.py").takeIf { it.isFile })
    }

    @Test
    fun `the strings are in the nine languages with the same placeholders`() {
        val names = listOf("whats_new_title", "whats_new_card_text", "whats_new_see", "whats_new_dismiss", "help_whats_new_button")
        for (folder in folders) for (name in names) {
            val text = Regex("""<string name="$name">([^<]+)</string>""").find(strings(folder))?.groupValues?.get(1)
            assertNotNull("$folder/$name", text)
            if (name == "whats_new_title") assertTrue("$folder/$name carries the version", text!!.contains("%1\$s"))
        }
        assertEquals("Novidades da %1\$s", Regex("""<string name="whats_new_title">([^<]+)</string>""").find(strings("values-pt"))!!.groupValues[1])
    }

    @Test
    fun `the public text names no firmware, no address and none of the words kept below as hashes`() {
        // The words that the public repository must not carry are kept here as the SHA-256 of their lower-case text and their length, never in the clear (as HelpTest does).
        val forbidden = mapOf(
            "8792c39bd79f0d06b065833cbce7d0bf4c6dce32cbe443145e401fb2bb00e789" to 11,
            "38f0346a0b609207168b60df922db47247e4a0907e72049da28eae9b29cd79e4" to 12,
            "fd0ff390443eca2e4bb6f16b1fd9fdd485dae78b63fa70385e5ca403581f0de2" to 11,
            "b9c00f046d564717a7e48e3fbc3c3b9524d48b43e7381fb65c92852440ad4691" to 11,
            "66db3ecdb51627d975027bf2b35775267ae4e89dc99578c6e62c4ea0e7733900" to 18,
            "fd879297d63220a1e2908e4c9209180472bc55e15be0af9733720dc3db531d5b" to 10,
            "a1e8a4a308dbcdb53eef25060079d344ecb2056add48809f8ebd05ecfa843af4" to 9,
            "c55c616f61516a5e5862a8f1ed4f3e3202bec4f32a960d3a48e8f00e2030280a" to 19,
            // two more phrases of the same kind, in Spanish and Portuguese
            "a7e36d25a631bfd73ba83b53aacbf64ce04fab3f9ca98ca32d4431b03524d330" to 18,
            "357618495484ec9d26b68a5e1f36b94ea768a88a4127d780fa0b243adf14e6e5" to 17,
        )
        fun sha(text: String) = java.security.MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }
        fun hasForbidden(text: String, words: Map<String, Int>): Boolean {
            val low = text.lowercase()
            return words.any { (hash, length) -> low.length >= length && (0..low.length - length).any { sha(low.substring(it, it + length)) == hash } }
        }
        val control = mapOf(sha("hello world") to 11)
        assertTrue(hasForbidden("Say Hello World again", control))
        assertFalse(hasForbidden("Say hello again", control))
        val plain = Regex("firmware|ssid|bssid|\\bmac\\b|@|https?:|/home/|[0-9a-f]{2}(:[0-9a-f]{2}){5}", RegexOption.IGNORE_CASE)
        assertTrue(plain.containsMatchIn("see the firmware notes"))
        assertFalse(plain.containsMatchIn("The phone no longer lights its screen"))
        val texts = WhatsNew.LANGUAGES.flatMap { lang -> WhatsNew.parse(asset(lang).readText()).lines.map { "$lang.md" to it } } +
            folders.flatMap { folder ->
                Regex("""<string name="((?:whats_new_\w+)|help_whats_new_button)">([^<]*)</string>""").findAll(strings(folder)).map { "$folder/${it.groupValues[1]}" to it.groupValues[2] }.toList()
            }
        assertTrue("it scanned ${texts.size} texts", texts.size >= 4 * 7 + 4 * 5)
        for ((where, text) in texts) {
            assertFalse("$where: $text", hasForbidden(text, forbidden))
            assertFalse("$where: $text", plain.containsMatchIn(text))
        }
    }

    // ── B4: the first look is read off the main thread ──

    @Test
    fun `B4 the card is not drawn until the first look is in, then it is what the look and the rider's choice say`() {
        val update = WhatsNew.FirstLook(seen = null, record = null)
        val fresh = WhatsNew.FirstLook(seen = "0.5.0", record = "0.5.0")
        assertFalse("the read is not in: nothing is drawn, so nothing flashes", WhatsNew.cardDrawn(null, null, "0.5.0", firstStepsShown = false))
        assertFalse(WhatsNew.cardDrawn(null, "0.5.0", "0.5.0", firstStepsShown = false))
        assertTrue("an update, once the read is in", WhatsNew.cardDrawn(update, null, "0.5.0", firstStepsShown = false))
        assertFalse("a new install never sees it", WhatsNew.cardDrawn(fresh, null, "0.5.0", firstStepsShown = false))
        assertFalse("the card waits for the first steps to go away", WhatsNew.cardDrawn(update, null, "0.5.0", firstStepsShown = true))
        assertTrue("and comes when they are gone", WhatsNew.cardDrawn(update, null, "0.5.0", firstStepsShown = false))
        assertFalse("seen or dismissed: kept, and gone", WhatsNew.cardDrawn(update, "0.5.0", "0.5.0", firstStepsShown = false))
        assertTrue("an older version kept is still an update", WhatsNew.cardDrawn(WhatsNew.FirstLook("0.4.1", null), null, "0.5.0", firstStepsShown = false))
        assertEquals("once per version: the same ones, as it was before the read moved", shownAtOpen(null, "0.5.0", hadBefore = true), WhatsNew.cardDrawn(update, null, "0.5.0", false))
    }

    @Test
    fun `B4 the first look is read and its record kept on the dispatcher it is given, not on the thread that asks`() {
        val asking = Thread.currentThread()
        val pool = java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "first-look-test") }
        try {
            val readOn = ArrayList<Thread>()
            val keptOn = ArrayList<Pair<Thread, String>>()
            val look = kotlinx.coroutines.runBlocking {
                WhatsNew.readFirstLook(pool.asCoroutineDispatcher(), { readOn += Thread.currentThread(); WhatsNew.firstLook(null, "0.5.0", hadBefore = false) }, { keptOn += Thread.currentThread() to it })
            }
            assertEquals(WhatsNew.FirstLook("0.5.0", "0.5.0"), look)
            assertEquals(1, readOn.size)
            assertTrue("the read is not on the asking thread", readOn.single() !== asking && readOn.single().plainName() == "first-look-test")
            assertEquals("a new install's record is kept, on the same thread, right after the read", listOf("0.5.0"), keptOn.map { it.second })
            assertTrue(keptOn.single().first === readOn.single())
            // An update keeps nothing at the first look.
            val none = ArrayList<String>()
            val update = kotlinx.coroutines.runBlocking { WhatsNew.readFirstLook(pool.asCoroutineDispatcher(), { WhatsNew.firstLook(null, "0.5.0", hadBefore = true) }, { none += it }) }
            assertNull(update.seen)
            assertTrue(none.isEmpty())
        } finally {
            pool.shutdownNow()
        }
    }

    // ── the wiring, read from the source ──

    @Test
    fun `the home screen draws the card under the first steps one and above the bridge, and the sheet is the screen's`() {
        val main = source("ui/MainScreen.kt")
        assertTrue(main.contains("if (extras.whatsNewShown) WhatsNewCard(extras.onSeeWhatsNew, extras.onDismissWhatsNew)"))
        assertTrue(main.indexOf("FirstStepsCard(") < main.indexOf("WhatsNewCard("))
        assertTrue(main.indexOf("WhatsNewCard(") < main.indexOf("BridgeCard("))
        assertTrue("the sheet stays up after the card has gone", main.contains("if (extras.whatsNewSheet) WhatsNewSheet(extras.onCloseWhatsNew)"))
        val activity = source("MainActivity.kt")
        assertTrue(activity.contains("val whatsNew = com.reau.app.ui.rememberWhatsNew(homeCards, firstStepsShown)"))
        // The first look must happen as the app opens, before the terms of use can be accepted (accepting them is what would make a new install look like an update):
        // the call is a plain statement of the composition, above the gate of the terms.
        // Since 10/12/2026 the call is in rememberHomeUi, which AppContent calls as a plain statement of its body, above the gate of the terms of use.
        assertTrue("the anchors are there", activity.contains("private fun rememberHomeUi(") && activity.contains("private fun AppContent() {"))
        val body = activity.substringAfter("private fun rememberHomeUi(").substringBefore("\n    }\n")
        val call = body.indexOf("rememberWhatsNew(")
        assertTrue("the call is there", call > 0)
        assertTrue("it is a statement of the function's own body (8 spaces), not inside a branch or a block",
            body.lines().any { it == "        val whatsNew = com.reau.app.ui.rememberWhatsNew(homeCards, firstStepsShown)" })
        assertFalse("nothing leaves the function before the call", body.substring(0, call).contains("return"))
        assertFalse("nor is it under a condition", body.substring(0, call).lines().any { Regex("""^\s*(if|when|else)\b""").containsMatchIn(it) })
        val content = activity.substringAfter("private fun AppContent() {")
        val gate = content.indexOf("if (!termsAccepted)")
        assertTrue("the gate is there", gate > 0)
        val home = content.indexOf("rememberHomeUi(")
        assertTrue("the function is called before the gate of the terms of use", home in 1 until gate)
        assertTrue("as a statement of AppContent's own body, not inside a branch",
            content.lines().any { it.startsWith("        val homeUi = rememberHomeUi(") })
        assertTrue(activity.contains("whatsNewShown = home.whatsNew.cardShown, whatsNewSheet = home.whatsNew.sheetOpen"))
        assertTrue(activity.contains("onSeeWhatsNew = home.whatsNew.onSee, onDismissWhatsNew = home.whatsNew.onDismiss, onCloseWhatsNew = home.whatsNew.onCloseSheet"))
    }

    @Test
    fun `seeing and dismissing both keep the version, the new install keeps it at the first look, and nothing reads the network`() {
        val card = source("ui/WhatsNewCard.kt")
        assertTrue(card.contains("val keep = { what: String ->") && card.contains("homeCards.setLastSeenVersion(current)") && card.contains("kept = current"))
        assertTrue(card.contains("onSee = { keep(\"saw\"); sheetOpen = true }"))
        assertTrue(card.contains("onDismiss = { keep(\"dismissed\") }"))
        assertTrue("the first look keeps a new install's version, there where it is read", card.contains("{ homeCards.setLastSeenVersion(it) }") && source("settings/WhatsNew.kt").contains("read().also { look -> look.record?.let(keep) }"))
        assertTrue(
            "B4: the first look is read off the main thread, and the card waits for it",
            card.contains("val look by produceState<WhatsNew.FirstLook?>(null)") && card.contains("WhatsNew.readFirstLook(Dispatchers.IO, { initialLook(context, homeCards, current) }") &&
                card.contains("var kept by remember { mutableStateOf<String?>(null) }") && card.contains("cardShown = WhatsNew.cardDrawn(look, kept, current, firstStepsShown)"),
        )
        assertFalse("B4: no read of the stores in the composition", card.contains("remember { initialLook("))
        assertTrue("the version is the number of the build, the Dev's suffix cut", card.contains("val current = remember { WhatsNew.baseVersion(BuildConfig.VERSION_NAME) }"))
        assertEquals("the title says it too, in the card and in the sheet", 2, Regex("""stringResource\(R\.string\.whats_new_title, WhatsNew\.baseVersion\(BuildConfig\.VERSION_NAME\)\)""").findAll(card).count())
        assertTrue(card.contains("WhatsNew.hadBefore(TermsStore.open(context).accepted(), pairing.ssid, pairing.joinedSsid)"))
        assertTrue(card.contains("WhatsNew.firstLook(homeCards.lastSeenVersion(), current, had)"))
        for (name in listOf("ui/WhatsNewCard.kt", "settings/WhatsNew.kt")) {
            assertFalse("$name touches the network", Regex("""HttpURLConnection|URL\(|okhttp|openUri""").containsMatchIn(source(name)))
        }
        for (tag in listOf("whats_new_card", "whats_new_see", "whats_new_dismiss", "whats_new_sheet", "whats_new_sheet_ok", "whats_new_line_")) assertTrue(tag, card.contains(tag))
    }

    @Test
    fun `the Help page opens the same sheet again, in the release build too`() {
        val help = source("ui/HelpScreen.kt")
        assertTrue(help.contains("\"help_whats_new\"") && help.contains("{ news = true }") && help.contains("if (news) WhatsNewSheet { news = false }"))
        for (name in listOf("ui/WhatsNewCard.kt", "settings/WhatsNew.kt")) assertFalse("$name is behind the debug flag", source(name).contains("BuildConfig.DEBUG"))
    }
}
