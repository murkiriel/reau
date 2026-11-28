package com.reau.app.data

import com.reau.app.data.KeystoreBackedPrefsTest.FakePrefs
import com.reau.app.data.LockModeNotice.Facts
import com.reau.app.data.LockModeNotice.Kind
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The one notice of REau's lock mode (0.4.1, the owner's decisions of 28/11/2026): which of its three cases shows, the count of three of the suggestion, and the
 * automatic turning on after the system closed REau with the screen off, condition by condition.
 */
class LockModeNoticeTest {
    private fun facts(listed: Boolean, lockMode: Boolean, howShown: Boolean = false, suggestions: Int = 0, autoOnPending: Boolean = false) =
        Facts(listed, lockMode, howShown, suggestions, autoOnPending)

    // -- which notice ------------------------------------------------------------------------------------------------------------------

    @Test
    fun `on a phone of the list with the mode on, how it works is shown at the first opening, and only once`() {
        assertEquals(Kind.HOW, LockModeNotice.pick(facts(listed = true, lockMode = true)))
        assertNull(LockModeNotice.pick(facts(listed = true, lockMode = true, howShown = true)))
    }

    @Test
    fun `on a phone of the list with the mode off, turning it on is suggested, three times in all`() {
        val book = LockModeNotice.Book(FakePrefs())
        val shown = mutableListOf<Kind?>()
        // Five openings of the app, the rider saying "not now" each time.
        repeat(5) {
            val kind = LockModeNotice.pick(facts(listed = true, lockMode = false, howShown = book.howShown(), suggestions = book.suggestions()))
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
        assertNull(LockModeNotice.pick(facts(listed = true, lockMode = true, howShown = true, suggestions = 1)))
        assertEquals("turned on by another way, never told how it works: that is what shows", Kind.HOW, LockModeNotice.pick(facts(listed = true, lockMode = true, suggestions = 1)))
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
                assertEquals(Kind.AUTO_ON, LockModeNotice.pick(facts(listed, lockMode, autoOnPending = true)))
            }
        }
        // One at a time: every combination of the facts gives one kind or none.
        assertEquals(3, Kind.entries.size)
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
        assertNull(LockModeNotice.pick(facts(listed = false, lockMode = true, howShown = book.howShown(), autoOnPending = book.autoOnPending())))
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
        val order = listOf("store.save(settings.copy(lockMode = true))", "book.autoOnAt(exit.timestampMs)", "now.value = Kind.AUTO_ON", "touched.value += 1", "autoOnLine(exit.reason)").map { auto.indexOf(it) }
        assertTrue("the switch, the book, the notice, the screen's settings, the log: $order", order.all { it >= 0 } && order == order.sorted())
        assertTrue("every exit seen is marked, so none is judged twice", auto.indexOf("book.handled(newest)") in 0 until auto.indexOf("store.save("))
    }

    @Test
    fun `the screen follows the switch turned on behind it, the notice is one dialog over any screen, and the settings tell the switch`() {
        val activity = File(main + "MainActivity.kt").readText()
        val follow = activity.between("FollowLockAutoOn {", "}")
        assertTrue(follow, "settings = store.load()" in follow && "idleWatch.setSwitch(settings.lockMode)" in follow)
        assertTrue("LaunchedEffect(touched) { if (touched > 0) reload() }" in activity.between("private fun FollowLockAutoOn(", "\n    }\n"))
        assertEquals("one dialog, in one place", 1, activity.split("com.reau.app.ui.LockModeNoticeDialog(").size - 1)
        assertTrue("never before the terms", "LockNoticeHost(termsAccepted, { saveSettings(settings.copy(lockMode = true)) }) { page = SettingsPage.KEEP_ALIVE }" in activity)
        assertTrue(".value?.takeIf { shown } ?: return" in activity.between("private fun LockNoticeHost(", "\n    }\n"))
        val answered = activity.between("private fun lockNoticeAnswered(", "\n    }\n")
        assertTrue("kept before the switch goes on", answered.indexOf("LockModeNotice.answered(this, kind, turnOn = on)") in 0 until answered.indexOf("if (on) turnOn()"))
        assertTrue(answered, "if (action == com.reau.app.ui.LockModeNoticeLook.Action.STEPS) openSteps()" in answered)
        assertTrue("com.reau.app.data.LockModeNotice.switched(this, before.lockMode, after.lockMode)" in activity.between("private fun settingsChanged(", "private fun saved("))
        assertTrue("com.reau.app.data.LockModeNotice.opened(applicationContext, com.reau.app.ui.KeepAliveGuide.lockListed(), lockModeOn)" in activity)
    }

    @Test
    fun `what the rider's answer and the switch do to the book`() {
        val notice = File(main + "data/LockModeNotice.kt").readText()
        val answered = notice.between("fun answered(context: Context", "fun switched(")
        assertTrue(answered, "if (kind != Kind.SUGGEST || turnOn) book.howWasShown()" in answered)
        assertTrue(answered, "if (kind == Kind.AUTO_ON) book.autoOnTold()" in answered)
        val switched = notice.between("fun switched(context: Context", "fun autoOn(")
        assertTrue(switched, "turnedOn(book.howShown())?.let { now.value = it }" in switched)
        assertTrue(switched, "} else if (book.autoOnAt() > 0L && !book.declined()) {" in switched && "book.decline()" in switched && "DECLINED_LINE" in switched)
        val opened = notice.between("fun opened(context: Context", "fun answered(")
        assertTrue("a suggestion is counted when it is shown", "if (kind == Kind.SUGGEST) book.suggested()" in opened)
        assertTrue("once for a process", "if (openedInThisProcess) return" in opened)
    }
}
