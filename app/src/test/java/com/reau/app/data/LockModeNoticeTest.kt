package com.reau.app.data

import com.reau.app.data.KeystoreBackedPrefsTest.FakePrefs
import com.reau.app.data.LockModeNotice.Facts
import com.reau.app.data.LockModeNotice.Kind
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * The one notice of REau's lock mode (0.4.1, the owner's decisions of 28/11/2026): which of its three cases shows, the count of three of the suggestion, and the
 * automatic turning on after the system closed REau with the screen off, condition by condition.
 */
class LockModeNoticeTest {
    private fun facts(
        listed: Boolean, lockMode: Boolean, howCount: Int = 0, suggestions: Int = 0, autoOnPending: Boolean = false, lockUsed: Boolean = false, panelReady: Boolean = false,
    ) = Facts(listed, lockMode, howCount, suggestions, autoOnPending, lockUsed, panelReady)

    /** A phone's kept book, a process (the notice object's own state as in a new process) and what the screen would show. */
    private class Phone(val listed: Boolean, var lockMode: Boolean = listed, val book: LockModeNotice.Book = LockModeNotice.Book(FakePrefs())) {
        /** The app opens: a new process; the notice due at the opening goes to [LockModeNotice.pending]. */
        fun open() {
            LockModeNotice.testOnlyReset()
            LockModeNotice.opened(book, listed, lockMode)
        }

        /** REau in front with the dash connected and ready (the state of the "Lock the screen" button), seen once more. */
        fun panel() = LockModeNotice.panelReady(book, listed, lockMode)

        /** What the rider sees now, and answers (it goes). */
        fun answer(turnOn: Boolean = false): Kind? = LockModeNotice.pending.value?.also { LockModeNotice.answered(book, it, turnOn) }

        fun switch(on: Boolean) {
            LockModeNotice.switched(book, lockMode, on, listed)
            lockMode = on
        }
    }

    @Before
    fun fresh() = LockModeNotice.testOnlyReset()

    // -- which notice ------------------------------------------------------------------------------------------------------------------

    @Test
    fun `on a phone of the list with the mode on, how it works is shown with the dash connected, three times in all`() {
        assertNull("no dash, no notice", LockModeNotice.pick(facts(listed = true, lockMode = true)))
        assertEquals(Kind.HOW, LockModeNotice.pick(facts(listed = true, lockMode = true, panelReady = true)))
        assertEquals("the third", Kind.HOW, LockModeNotice.pick(facts(listed = true, lockMode = true, howCount = 2, panelReady = true)))
        assertNull("not the fourth", LockModeNotice.pick(facts(listed = true, lockMode = true, howCount = 3, panelReady = true)))
        assertEquals(3, LockModeNotice.MAX_HOW)
    }

    @Test
    fun `how it works is shown to nobody who used the lock, on a phone outside the list, or with the mode off`() {
        assertNull("used the lock", LockModeNotice.pick(facts(listed = true, lockMode = true, lockUsed = true, panelReady = true)))
        assertNull("another maker", LockModeNotice.pick(facts(listed = false, lockMode = true, panelReady = true)))
        assertNull("the mode off is the suggestion's", LockModeNotice.pick(facts(listed = true, lockMode = false, howCount = 3, suggestions = 3, panelReady = true)))
        assertEquals(Kind.SUGGEST, LockModeNotice.pick(facts(listed = true, lockMode = false, panelReady = true)))
    }

    @Test
    fun `on a phone of the list with the mode off, turning it on is suggested, three times in all`() {
        val book = LockModeNotice.Book(FakePrefs())
        val shown = mutableListOf<Kind?>()
        // Five openings of the app, the rider saying "not now" each time.
        repeat(5) {
            val kind = LockModeNotice.pick(facts(listed = true, lockMode = false, suggestions = book.suggestions()))
            if (kind == Kind.SUGGEST) book.suggested()
            shown += kind
        }
        assertEquals(listOf(Kind.SUGGEST, Kind.SUGGEST, Kind.SUGGEST, null, null), shown)
        assertEquals(3, book.suggestions())
        assertEquals(3, LockModeNotice.MAX_SUGGESTIONS)
        assertNull("at the limit", LockModeNotice.pick(facts(listed = true, lockMode = false, suggestions = 3)))
        assertEquals("one below it", Kind.SUGGEST, LockModeNotice.pick(facts(listed = true, lockMode = false, suggestions = 2)))
    }

    @Test
    fun `the suggestion stops once the mode is on, whatever the count`() {
        assertNull("with no dash, nothing", LockModeNotice.pick(facts(listed = true, lockMode = true, suggestions = 1)))
        assertEquals("turned on, with the dash: how it works", Kind.HOW, LockModeNotice.pick(facts(listed = true, lockMode = true, suggestions = 1, panelReady = true)))
    }

    @Test
    fun `on any other phone nothing shows when the app opens, with the mode on or off`() {
        assertNull(LockModeNotice.pick(facts(listed = false, lockMode = false)))
        assertNull(LockModeNotice.pick(facts(listed = false, lockMode = true)))
        assertNull(LockModeNotice.pick(facts(listed = false, lockMode = false, suggestions = 0)))
    }

    @Test
    fun `on any phone, turning the switch on in the settings shows how it works, once`() {
        assertEquals(Kind.HOW, LockModeNotice.turnedOn(howShown = false))
        assertNull(LockModeNotice.turnedOn(howShown = true))
    }

    @Test
    fun `the notice of the automatic turning on comes before the others, on any phone, and there is never more than one`() {
        for (listed in listOf(true, false)) {
            for (lockMode in listOf(true, false)) {
                for (panelReady in listOf(true, false)) assertEquals(Kind.AUTO_ON, LockModeNotice.pick(facts(listed, lockMode, autoOnPending = true, panelReady = panelReady)))
            }
        }
        // One at a time: every combination of the facts gives one kind or none.
        assertEquals(4, Kind.entries.size)
    }

    // -- the behaviour, as the rider lives it ------------------------------------------------------------------------------------------------

    @Test
    fun `a phone of the list with the mode on and no dash gets no notice, and nothing is counted`() {
        val phone = Phone(listed = true)
        repeat(5) {
            phone.open()
            assertNull(LockModeNotice.pending.value)
        }
        assertEquals(0, phone.book.howCount())
    }

    @Test
    fun `with the dash connected, the first three openings show how it works and the fourth does not`() {
        val phone = Phone(listed = true)
        val shown = (1..4).map {
            phone.open()
            phone.panel()
            phone.answer()
        }
        assertEquals(listOf(Kind.HOW, Kind.HOW, Kind.HOW, null), shown)
        assertEquals(3, phone.book.howCount())
    }

    @Test
    fun `an opening shows one notice at most, the dash seen again or not`() {
        val phone = Phone(listed = true)
        phone.open()
        phone.panel()
        assertEquals(Kind.HOW, phone.answer())
        phone.panel()
        phone.panel()
        assertNull("the same opening: only one", LockModeNotice.pending.value)
        assertEquals(1, phone.book.howCount())
    }

    @Test
    fun `a dash that connects with REau in the background is told when REau comes back, with the dash still connected, and not before`() {
        val phone = Phone(listed = true)
        phone.open()
        // The dash was connected in the background: nothing is asked of REau until it is in front (the screen calls panelReady only then).
        assertNull(LockModeNotice.pending.value)
        assertEquals(0, phone.book.howCount())
        // REau back in front, the dash still connected.
        phone.panel()
        assertEquals(Kind.HOW, LockModeNotice.pending.value)
        assertEquals(1, phone.book.howCount())
    }

    @Test
    fun `the rider who used the lock is not told again`() {
        val phone = Phone(listed = true)
        phone.open()
        phone.panel()
        assertEquals(Kind.HOW, phone.answer())
        LockModeNotice.lockUsed(phone.book)
        phone.open()
        phone.panel()
        assertNull(LockModeNotice.pending.value)
        assertTrue(phone.book.lockUsed())
        assertEquals(1, phone.book.howCount())
    }

    @Test
    fun `the rider who turned the mode off gets the suggestion, three times, and how it works never again, even with the mode back on`() {
        val phone = Phone(listed = true)
        phone.open()
        phone.panel()
        assertEquals(Kind.HOW, phone.answer())
        phone.switch(false)
        val shown = (1..4).map {
            phone.open()
            phone.panel()
            phone.answer()
        }
        assertEquals(listOf(Kind.SUGGEST, Kind.SUGGEST, Kind.SUGGEST, null), shown)
        phone.switch(true)
        repeat(3) {
            phone.open()
            phone.panel()
            assertNull("turned on again: how it works is over", LockModeNotice.pending.value)
        }
        assertEquals("the count was closed when the mode went off", LockModeNotice.MAX_HOW, phone.book.howCount())
    }

    @Test
    fun `the mode turned off and on again in the settings at once does not bring how it works back`() {
        val phone = Phone(listed = true)
        phone.open()
        phone.switch(false)
        phone.switch(true)
        assertNull("a phone of the list: only with the dash", LockModeNotice.pending.value)
        phone.panel()
        assertNull(LockModeNotice.pending.value)
    }

    @Test
    fun `a phone outside the list shows nothing at the opening or with the dash, and how it works once when the switch is turned on`() {
        val phone = Phone(listed = false)
        phone.open()
        phone.panel()
        assertNull(LockModeNotice.pending.value)
        phone.switch(true)
        assertEquals(Kind.HOW, LockModeNotice.pending.value)
        phone.answer()
        phone.switch(false)
        phone.switch(true)
        assertNull("once", LockModeNotice.pending.value)
    }

    @Test
    fun `the notice of the automatic turning on goes first, and the opening that showed it shows no other`() {
        val phone = Phone(listed = true)
        phone.book.autoOnAt(died)
        phone.open()
        assertEquals(Kind.AUTO_ON, LockModeNotice.pending.value)
        phone.panel()
        assertEquals("still the same one", Kind.AUTO_ON, LockModeNotice.pending.value)
        assertEquals(Kind.AUTO_ON, phone.answer())
        phone.panel()
        assertNull("not another in this opening", LockModeNotice.pending.value)
        assertEquals(0, phone.book.howCount())
    }

    @Test
    fun `how it works covered by the notice of the automatic turning on before it was read is not counted, and comes at the next opening`() {
        val phone = Phone(listed = true)
        // The dash was ready before the opening's own look: how it works goes up and is counted...
        LockModeNotice.testOnlyReset()
        phone.panel()
        assertEquals(Kind.HOW, LockModeNotice.pending.value)
        assertEquals(1, phone.book.howCount())
        // ...and the opening, which reads what the exit history kept, finds the notice of the automatic turning on, which goes over it.
        phone.book.autoOnAt(died)
        LockModeNotice.opened(phone.book, phone.listed, phone.lockMode)
        assertEquals(Kind.AUTO_ON, LockModeNotice.pending.value)
        assertEquals("how it works was never read: not spent", 0, phone.book.howCount())
        assertEquals(Kind.AUTO_ON, phone.answer())
        phone.panel()
        assertNull("one notice for an opening", LockModeNotice.pending.value)
        phone.open()
        phone.panel()
        assertEquals(Kind.HOW, phone.answer())
        assertEquals(1, phone.book.howCount())
    }

    @Test
    fun `how it works covered by the notice of the cleaning is not counted either`() {
        val phone = Phone(listed = true)
        LockModeNotice.testOnlyReset()
        phone.panel()
        assertEquals(1, phone.book.howCount())
        phone.book.cleanedAt(died)
        LockModeNotice.opened(phone.book, phone.listed, phone.lockMode)
        assertEquals(Kind.CLEANED, LockModeNotice.pending.value)
        assertEquals(0, phone.book.howCount())
    }

    @Test
    fun `how it works that the rider read stays counted, and one that nothing covered too`() {
        val phone = Phone(listed = true)
        LockModeNotice.testOnlyReset()
        phone.panel()
        LockModeNotice.opened(phone.book, phone.listed, phone.lockMode)
        assertEquals("nothing came over it", Kind.HOW, LockModeNotice.pending.value)
        assertEquals(1, phone.book.howCount())
        assertEquals(Kind.HOW, phone.answer())
        assertEquals(1, phone.book.howCount())
    }

    @Test
    fun `how it works that was answered is not given back when another notice comes after it`() {
        val phone = Phone(listed = true)
        LockModeNotice.testOnlyReset()
        phone.panel()
        assertEquals(Kind.HOW, phone.answer())
        phone.book.autoOnAt(died)
        LockModeNotice.opened(phone.book, phone.listed, phone.lockMode)
        assertEquals(Kind.AUTO_ON, LockModeNotice.pending.value)
        assertEquals("the rider read it", 1, phone.book.howCount())
    }

    @Test
    fun `how it works that was closed for good while it was up is not reopened by being covered`() {
        val phone = Phone(listed = true)
        LockModeNotice.testOnlyReset()
        phone.panel()
        phone.switch(false) // the rider turned the mode off: how it works is over, for good
        assertEquals(LockModeNotice.MAX_HOW, phone.book.howCount())
        phone.book.autoOnAt(died)
        LockModeNotice.opened(phone.book, phone.listed, phone.lockMode)
        assertEquals(LockModeNotice.MAX_HOW, phone.book.howCount())
    }

    @Test
    fun `how it works forgotten on the screen is closed and not counted, comes at a later opening, and three readings are still the most`() {
        val phone = Phone(listed = true)
        phone.open()
        phone.panel()
        LockModeNotice.forgotten(phone.book)
        assertNull("closed", LockModeNotice.pending.value)
        assertEquals("not spent", 0, phone.book.howCount())
        phone.panel()
        assertNull("not again in this opening", LockModeNotice.pending.value)
        val shown = (1..4).map {
            phone.open()
            phone.panel()
            phone.answer()
        }
        assertEquals(listOf(Kind.HOW, Kind.HOW, Kind.HOW, null), shown)
    }

    @Test
    fun `the other notices forgotten on the screen stay due`() {
        val phone = Phone(listed = true)
        phone.book.autoOnAt(died)
        phone.open()
        LockModeNotice.forgotten(phone.book)
        assertNull(LockModeNotice.pending.value)
        phone.open()
        assertEquals(Kind.AUTO_ON, phone.answer())
        phone.book.cleanedAt(died)
        phone.open()
        LockModeNotice.forgotten(phone.book)
        phone.open()
        assertEquals(Kind.CLEANED, LockModeNotice.pending.value)
    }

    @Test
    fun `the exit history's automatic turning on goes over how it works by the same rule`() {
        val notice = File(main + "data/LockModeNotice.kt").readText()
        val auto = notice.between("fun autoOn(context: Context", "fun cleanedLine(")
        assertTrue(auto, "synchronized(this) { show(book, Kind.AUTO_ON) }" in auto)
        val show = notice.between("private fun show(book: Book, kind: Kind) {", "\n    }\n")
        assertTrue(show, "if (now.value == Kind.HOW && kind != Kind.HOW) uncountHow(book)" in show)
        assertTrue("the opening puts its notice by the same function", "show(book, kind)" in notice.between("internal fun opened(book: Book", "fun panelReady(context: Context"))
    }

    @Test
    fun `the suggestion is not changed by how it works, and a phone with the mode off never gets how it works from the dash`() {
        val phone = Phone(listed = true, lockMode = false)
        phone.open()
        assertEquals(Kind.SUGGEST, LockModeNotice.pending.value)
        assertEquals(1, phone.book.suggestions())
        phone.answer()
        phone.panel()
        assertNull(LockModeNotice.pending.value)
        assertEquals("the suggestion told how it works: it is over", LockModeNotice.MAX_HOW, phone.book.howCount())
    }

    // -- the automatic turning on ---------------------------------------------------------------------------------------------------------

    private val now = 1_800_000_000_000L
    private val died = now - 60_000L

    /** The realme's death: reason OTHER (13), a foreground service, the projection on and the screen off for 300 s. */
    private fun exit(
        reason: Int = 13, importance: Int = 125, description: String? = "o-kill", summary: String? = "REau1;p=1;d=1;o=${died / 1000 - 300};t=0;b=65;c=0", at: Long = died,
    ) = PastExit(at, "com.reau.app", 4321, reason, 0, importance, 0L, 0L, description, summary)

    private fun turnsOn(exit: PastExit, lockMode: Boolean = false, declined: Boolean = false, handledUpTo: Long = 0L) =
        LockModeNotice.autoOnFor(exit, lockMode, declined, handledUpTo, now)

    @Test
    fun `the system closing REau during a projection with the screen off turns the mode on, whatever the phone's maker`() {
        assertTrue(turnsOn(exit()))
        assertTrue("low memory", turnsOn(exit(reason = 3)))
        assertTrue("the freezer", turnsOn(exit(reason = 14)))
        assertTrue("with no words from Android", turnsOn(exit(description = null)))
        // No maker is asked anywhere in the rule: it reads only the exit, the switch and what is kept.
        val rule = File("src/main/java/com/reau/app/data/LockModeNotice.kt").readText().substringAfter("fun autoOnFor(").substringBefore("fun autoOnLine(")
        assertFalse(rule, "listed" in rule || "Brand" in rule || "KeepAliveGuide" in rule)
    }

    @Test
    fun `each condition is needed, the switch off`() {
        assertFalse("already on", turnsOn(exit(), lockMode = true))
    }

    @Test
    fun `each condition is needed, a death by the system and not a crash, the app itself or the rider`() {
        for (reason in listOf(1, 4, 5, 6, 7, 8, 15, 16)) assertFalse("reason $reason", turnsOn(exit(reason = reason)))
        assertFalse("the rider took the app off the recent apps", turnsOn(exit(description = "remove task")))
        assertFalse(turnsOn(exit(description = "SwipeUpClean")))
        assertFalse("the Xiaomi's cleaning of the recent apps", turnsOn(exit(description = "OneKeyClean")))
        assertFalse("three days and a second old", turnsOn(exit(at = now - SystemClosedRide.MAX_AGE_MS - 1_000)))
    }

    @Test
    fun `each condition is needed, the projection on`() {
        assertFalse("the process was cached: no projection", turnsOn(exit(importance = 400)))
        assertFalse("the process said the projection was off", turnsOn(exit(summary = "REau1;p=0;d=0;o=${died / 1000 - 300};t=0;b=65;c=0")))
    }

    @Test
    fun `each condition is needed, the screen off`() {
        assertFalse("the screen was on", turnsOn(exit(summary = "REau1;p=1;d=1;o=-;t=0;b=65;c=0")))
        assertFalse("the screen was not known", turnsOn(exit(summary = "REau1;p=1;d=1;o=?;t=0;b=65;c=0")))
        assertFalse("a process of another build left no summary: nothing is guessed", turnsOn(exit(summary = null)))
        assertFalse(turnsOn(exit(summary = "something else")))
    }

    @Test
    fun `an exit already looked at is not judged again, and a rider who turned the mode off after it is never overruled`() {
        assertFalse(turnsOn(exit(), handledUpTo = died))
        assertTrue(turnsOn(exit(), handledUpTo = died - 1))
        assertFalse("he refused", turnsOn(exit(), declined = true))
    }

    @Test
    fun `the summary says the projection and the screen`() {
        assertEquals(ProcessStateSummary.Facts(projecting = true, screenOff = true), ProcessStateSummary.facts("REau1;p=1;d=1;o=1795712345;t=2;b=65;c=0"))
        assertEquals(ProcessStateSummary.Facts(projecting = true, screenOff = false), ProcessStateSummary.facts("REau1;p=1;d=0;o=-;t=0;b=?;c=?"))
        assertEquals(ProcessStateSummary.Facts(projecting = false, screenOff = false), ProcessStateSummary.facts("REau1;p=0;d=0;o=?;t=0;b=5;c=1"))
        assertNull(ProcessStateSummary.facts(null))
        assertNull(ProcessStateSummary.facts("REau2;p=1"))
    }

    @Test
    fun `the book keeps the turning on, its notice once, and the rider's refusal`() {
        val prefs = FakePrefs()
        val book = LockModeNotice.Book(prefs)
        assertEquals(0L, book.autoOnAt())
        assertFalse(book.autoOnPending() || book.declined() || book.howShown())
        book.autoOnAt(died)
        assertEquals(died, book.autoOnAt())
        assertTrue(book.autoOnPending())
        assertEquals(Kind.AUTO_ON, LockModeNotice.pick(facts(listed = false, lockMode = true, autoOnPending = book.autoOnPending())))
        book.autoOnTold()
        book.howWasShown()
        assertFalse("told once", book.autoOnPending())
        assertNull(LockModeNotice.pick(facts(listed = false, lockMode = true, autoOnPending = book.autoOnPending())))
        // The rider turns it off afterwards: kept, and the next death with the screen off turns nothing on.
        book.decline()
        assertTrue(book.declined())
        assertFalse(turnsOn(exit(at = died + 30_000), declined = book.declined(), handledUpTo = book.handledUpTo()))
        book.handled(died)
        assertEquals(died, book.handledUpTo())
        val reread = LockModeNotice.Book(prefs)
        assertTrue("on the disk: a new process reads it", reread.declined() && reread.howShown() && reread.autoOnAt() == died)
    }

    @Test
    fun `the lines of the ride log are the ones the owner asked for`() {
        assertEquals("lock mode auto-on after system kill (other)", LockModeNotice.autoOnLine(13))
        assertEquals("lock mode auto-on after system kill (low memory)", LockModeNotice.autoOnLine(3))
        assertTrue(LockModeNotice.DECLINED_LINE.startsWith("lock mode turned off by the rider after the auto-on"))
    }

    // -- the wiring -----------------------------------------------------------------------------------------------------------------------

    private val main = "src/main/java/com/reau/app/"
    private fun String.between(a: String, b: String): String {
        assertTrue("the anchor is gone: $a", contains(a))
        return substringAfter(a).substringBefore(b)
    }

    @Test
    fun `the exit history asks it at every opening and at every start of a projection, a resume's included, before the screen is lit`() {
        val history = File(main + "data/ExitHistory.kt").readText().between("fun reportPrevious(context: Context) {", "\n    }\n")
        assertTrue(history, history.indexOf("SystemClosedRide.note(") in 0 until history.indexOf("LockModeNotice.autoOn(context, byExit.keys.toList(), System.currentTimeMillis())"))
        val housekeeping = File(main + "service/ProjectionService.kt").readText().between("private fun housekeeping() {", "override fun release()")
        assertTrue("the service reads the switch after the history turned it on", housekeeping.indexOf("ExitHistory.reportPrevious(") in 0 until housekeeping.indexOf("screenKeeper.sync()"))
        val auto = File(main + "data/LockModeNotice.kt").readText().between("fun autoOn(context: Context", "internal fun testOnlyReset()")
        val order = listOf("store.save(settings.copy(lockMode = true))", "book.autoOnAt(exit.timestampMs)", "show(book, Kind.AUTO_ON)", "touched.value += 1", "autoOnLine(exit.reason)").map { auto.indexOf(it) }
        assertTrue("the switch, the book, the notice, the screen's settings, the log: $order", order.all { it >= 0 } && order == order.sorted())
        assertTrue("every exit seen is marked, so none is judged twice", auto.indexOf("book.handled(newest)") in 0 until auto.indexOf("store.save("))
    }

    @Test
    fun `the screen follows the switch turned on behind it, the notice is one dialog over any screen, and the settings tell the switch`() {
        val activity = File(main + "MainActivity.kt").readText()
        val follow = activity.between("FollowLockAutoOn {", "}")
        assertTrue(follow, "idleWatch.setSwitch(settingsReloaded().lockMode)" in follow)
        assertTrue("what is reloaded is the store's settings, kept as the screen's", "{ store.load().also { settings = it } }" in activity)
        assertTrue("LaunchedEffect(touched) { if (touched > 0) reload() }" in activity.between("private fun FollowLockAutoOn(", "\n    }\n"))
        assertEquals("one dialog, in one place", 1, activity.split("com.reau.app.ui.LockModeNoticeDialog(").size - 1)
        assertTrue("never before the terms", "LockNoticeHost(termsAccepted, { saveSettings(settings.copy(lockMode = true)) }) { nav.page = SettingsPage.KEEP_ALIVE }" in activity)
        assertTrue("if (shown && kind != null) {" in activity.between("private fun LockNoticeHost(", "\n    }\n"))
        val answered = activity.between("private fun lockNoticeAnswered(", "\n    }\n")
        assertTrue("kept before the switch goes on", answered.indexOf("LockModeNotice.answered(this, kind, turnOn = on)") in 0 until answered.indexOf("if (on) turnOn()"))
        assertTrue(answered, "if (action == com.reau.app.ui.LockModeNoticeLook.Action.STEPS) openSteps()" in answered)
        assertTrue("com.reau.app.data.LockModeNotice.switched(this, before.lockMode, after.lockMode, com.reau.app.ui.KeepAliveGuide.lockListed())" in activity.between("private fun settingsChanged(", "private fun saved("))
        assertTrue("com.reau.app.data.LockModeNotice.opened(applicationContext, com.reau.app.ui.KeepAliveGuide.lockListed(), lockModeOn)" in activity)
    }

    @Test
    fun `what the rider's answer and the switch do to the book`() {
        val notice = File(main + "data/LockModeNotice.kt").readText()
        val answered = notice.between("fun answered(context: Context", "fun switched(")
        assertTrue(answered, "if (kind != Kind.SUGGEST || turnOn) book.howWasShown()" in answered)
        assertTrue(answered, "if (kind == Kind.AUTO_ON) book.autoOnTold()" in answered)
        val switched = notice.between("fun switched(context: Context", "fun autoOn(")
        assertTrue(switched, "if (!listed) turnedOn(book.howShown())?.let { now.value = it }" in switched)
        assertTrue("turning the mode off ends how it works", switched.indexOf("book.howStopped()") in 0 until switched.indexOf("book.decline()"))
        assertTrue(switched, "if (book.autoOnAt() > 0L && !book.declined()) {" in switched && "book.decline()" in switched && "DECLINED_LINE" in switched)
        val opened = notice.between("internal fun opened(book: Book", "fun panelReady(context: Context")
        assertTrue("a suggestion is counted when it is shown", "            book.suggested()\n" in opened)
        assertTrue("and ends how it works", "book.howStopped()" in opened)
        assertTrue("once for a process", "if (openedInThisProcess) return" in opened)
        val panel = notice.between("internal fun panelReady(book: Book", "fun lockUsed(context: Context")
        assertTrue("one notice for an opening", "if (shownInThisProcess || now.value != null) return" in panel)
        assertTrue("counted when it is shown", "book.howCounted()" in panel && "kind != Kind.HOW" in panel)
    }

    @Test
    fun `the screen asks for how it works only with REau in front, the dash ready and the terms accepted, and entering the lock is kept`() {
        val activity = File(main + "MainActivity.kt").readText()
        val call = activity.between("FollowLockHow(", "\n")
        assertTrue(call, "ScreenLock.buttonShown(settings.lockMode, projection.phase, projection.dash), termsAccepted, settings.lockMode)" in call)
        val ask = activity.between("private fun FollowLockHow(", "\n    }\n")
        assertTrue(ask, "LaunchedEffect(lockButtonShown, onScreen, termsAccepted)" in ask)
        assertTrue(ask, "if (lockButtonShown && onScreen && termsAccepted) {" in ask)
        assertTrue(ask, "Dispatchers.IO" in ask && "LockModeNotice.panelReady(applicationContext, com.reau.app.ui.KeepAliveGuide.lockListed(), lockMode)" in ask)
        val enter = File(main + "ui/ScreenLockMode.kt").readText().between("fun enter(entry: ScreenLock.Entry", "val callback")
        assertTrue(enter, "LockModeNotice.lockUsed(activity.applicationContext)" in enter)
        assertTrue("the lock was really entered first", enter.indexOf("active = true") in 0 until enter.indexOf("LockModeNotice.lockUsed("))
        val look = File(main + "ui/LockModeNoticeLook.kt").readText()
        assertTrue(look, "if (listed) listOf(R.string.lock_notice_how_listed, R.string.lock_notice_brand) else listOf(R.string.lock_notice_how)" in look)
    }

    // -- the notice of the cleaning of the recent apps (30/11/2026) ------------------------------------------------------------------------

    /** The Xiaomi's cleaning of the recent apps of 29/11/2026: reason 13, a foreground service, "OneKeyClean". */
    private fun cleaning(at: Long = died, description: String? = "OneKeyClean", importance: Int = 125, reason: Int = 13) = exit(reason, importance, description, at = at)

    private fun Phone.look(exits: List<PastExit>, at: Long = now) = LockModeNotice.cleaned(book, exits, at)

    @Test
    fun `the cleaning of the recent apps is told at the next opening, once, and not again without a new one`() {
        val phone = Phone(listed = true)
        assertTrue("the exit history is read when the process begins", phone.look(listOf(cleaning())))
        assertEquals(Kind.CLEANED, LockModeNotice.pending.value)
        phone.open()
        assertEquals("the cleaning comes before the others", Kind.CLEANED, phone.answer())
        assertNull(LockModeNotice.pending.value)
        // The same exit read at every opening and every projection start: nothing more.
        assertFalse(phone.look(listOf(cleaning())))
        phone.open()
        assertNull(LockModeNotice.pending.value)
        assertFalse(phone.book.cleanedPending())
        // A new cleaning is a new occurrence.
        assertTrue(phone.look(listOf(cleaning(), cleaning(at = died + 10_000)), at = now + 20_000))
        phone.open()
        assertEquals(Kind.CLEANED, phone.answer())
    }

    @Test
    fun `a clearing of the recent apps in a process that was not projecting is not told, and is not asked about again`() {
        val phone = Phone(listed = true)
        assertFalse(LockModeNotice.cleaned(phone.book, listOf(cleaning()), now) { false })
        assertNull(LockModeNotice.pending.value)
        assertFalse("it was looked at: the same exit later says the same", phone.look(listOf(cleaning())))
    }

    @Test
    fun `the notice of the cleaning is kept until it is answered, and comes at the opening that follows a process that never showed it`() {
        val phone = Phone(listed = false, lockMode = false)
        phone.look(listOf(cleaning()))
        phone.open() // a new process: the one that read the exit ended before the screen showed it
        assertEquals(Kind.CLEANED, LockModeNotice.pending.value)
        assertEquals("a phone outside the list, with the mode off: no other notice came first", 0, phone.book.suggestions())
        phone.answer()
        phone.open()
        assertNull(LockModeNotice.pending.value)
    }

    @Test
    fun `the other words of the rider (remove task, swipeupclean) are told the same way, on any phone`() {
        for (words in listOf("[REMOVE TASK] remove task", "SwipeUpClean", "onekeyclean")) {
            for (listed in listOf(true, false)) {
                val phone = Phone(listed)
                LockModeNotice.testOnlyReset()
                assertTrue("$words/$listed", phone.look(listOf(cleaning(description = words, reason = 10))))
                assertEquals("$words/$listed", Kind.CLEANED, LockModeNotice.pending.value)
            }
        }
    }

    @Test
    fun `a death that is the system's, or an app only cached, or an old exit, tells nothing of the cleaning`() {
        val phone = Phone(listed = true)
        assertFalse("reason 13 with no words of the rider's: the system's, as it was", phone.look(listOf(cleaning(description = "o-kill"))))
        assertFalse(phone.look(listOf(cleaning(description = null, at = died + 1))))
        assertFalse("cached: nothing was projecting", phone.look(listOf(cleaning(importance = 400, at = died + 2))))
        assertFalse("three days and a second old", phone.look(listOf(cleaning(at = now - SystemClosedRide.MAX_AGE_MS - 1_000))))
        assertNull(LockModeNotice.pending.value)
        assertFalse(phone.book.cleanedPending())
    }

    @Test
    fun `the cleaning does not turn the lock mode on, and the exit is not the system's for the lock mode's own look`() {
        assertFalse(turnsOn(cleaning()))
    }

    @Test
    fun `one notice at a time, the one of the automatic turning on first and the cleaning next, before how it works and the suggestion`() {
        val automatic = facts(listed = true, lockMode = true, autoOnPending = true, panelReady = true).copy(cleanedPending = true)
        assertEquals(Kind.AUTO_ON, LockModeNotice.pick(automatic))
        for (listed in listOf(true, false)) for (lockMode in listOf(true, false)) for (panelReady in listOf(true, false)) {
            assertEquals(Kind.CLEANED, LockModeNotice.pick(facts(listed, lockMode, panelReady = panelReady).copy(cleanedPending = true)))
        }
        assertNull(LockModeNotice.pick(facts(listed = false, lockMode = false)))
    }

    @Test
    fun `a notice already up is not replaced by the cleaning, which waits for the next opening`() {
        val phone = Phone(listed = true, lockMode = false)
        phone.open()
        assertEquals(Kind.SUGGEST, LockModeNotice.pending.value)
        assertTrue(phone.look(listOf(cleaning())))
        assertEquals("the suggestion stays", Kind.SUGGEST, LockModeNotice.pending.value)
        assertTrue(phone.book.cleanedPending())
        phone.answer()
        phone.open()
        assertEquals("at the next opening", Kind.CLEANED, LockModeNotice.pending.value)
    }

    @Test
    fun `the automatic turning on in front of the cleaning, both waiting, shows the first and then the other at the next opening`() {
        val phone = Phone(listed = true)
        phone.book.autoOnAt(died)
        phone.look(listOf(cleaning(at = died + 500)))
        phone.open()
        assertEquals(Kind.AUTO_ON, phone.answer())
        phone.open()
        assertEquals(Kind.CLEANED, phone.answer())
    }

    @Test
    fun `answering the cleaning does not count as how the lock mode works`() {
        val phone = Phone(listed = true)
        phone.look(listOf(cleaning()))
        phone.open()
        phone.answer()
        assertFalse(phone.book.howShown())
        assertEquals(0, phone.book.howCount())
    }

    @Test
    fun `the rule reads the exit history at the same two moments as the system's notice, and the buttons lead to the steps`() {
        val history = File("src/main/java/com/reau/app/data/ExitHistory.kt").readText()
        assertTrue(history, "runCatching { LockModeNotice.cleaned(context, byExit.keys.toList(), System.currentTimeMillis(), projecting) }" in history)
        val activity = File("src/main/java/com/reau/app/MainActivity.kt").readText()
        // "Ver os passos" is the STEPS action of the one dialog, which opens the page "Manter o REau vivo" for every kind.
        assertTrue(activity, "if (action == com.reau.app.ui.LockModeNoticeLook.Action.STEPS) openSteps()" in activity)
    }
}
