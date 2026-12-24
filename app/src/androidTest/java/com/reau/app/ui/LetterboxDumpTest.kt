package com.reau.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The reading of the letterbox windows in the dump, on lines as the phone writes them. */
class LetterboxDumpTest {
    private val phone = """
        channelName='Letterbox_left_ActivityRecord{1a2b3c4 u0 com.reau.app.pod/com.reau.app.MainActivity t12} (server)', windowName='x'
        channelName='Letterbox_right_ActivityRecord{1a2b3c4 u0 com.reau.app.pod/com.reau.app.MainActivity t12} (server)', windowName='x'
        channelName='Letterbox_top_ActivityRecord{9f9f9f9 u0 com.other.app/com.other.app.Main t13} (server)'
        channelName='d9b9c44 com.reau.app.pod/com.reau.app.MainActivity (server)', result='NOT_FOCUSABLE'
        name=Letterbox_bottom_ActivityRecord{1a2b3c4 u0 com.reau.app.pod/com.reau.app.MainActivity t12}, id=7
    """.trimIndent()

    @Test
    fun theLinesOfAppsOwnLetterboxAreFoundInTheWayThePhoneWritesThem() {
        val own = LetterboxDump.linesOf(phone, "com.reau.app.pod")
        assertEquals(3, own.size)
        assertEquals(listOf("Letterbox_left", "Letterbox_right", "Letterbox_bottom"), own.map { Regex("""Letterbox_\w+?_ActivityRecord""").find(it)!!.value.removeSuffix("_ActivityRecord") })
    }

    @Test
    fun anotherAppsLetterboxAndAWindowThatIsNotOneAreNotFound() {
        assertEquals(emptyList<String>(), LetterboxDump.linesOf(phone, "com.reau.app.dev"))
        assertEquals(1, LetterboxDump.linesOf(phone, "com.other.app").size)
        assertEquals("a package that is a prefix of another is not that package", emptyList<String>(), LetterboxDump.linesOf(phone, "com.reau.app"))
    }

    @Test
    fun onLinesAsARealPhoneWroteThemTheFourLetterboxLinesOfThePodAreFoundAndTheOrdinaryWindowsAreNot() {
        val own = LetterboxDump.linesOf(LetterboxDumpFixture.phone, LetterboxDumpFixture.POD)
        assertEquals(4, own.size)
        assertEquals(setOf("bottom", "right", "left", "top"), own.map { Regex("""Letterbox_(\w+?)_""").find(it)!!.groupValues[1] }.toSet())
        assertTrue("no ordinary window among them: $own", own.none { "273938e" in it || "d9b9c44" in it })
        assertEquals(emptyList<String>(), LetterboxDump.linesOf(LetterboxDumpFixture.phone, "com.reau.app.dev"))
        assertEquals(emptyList<String>(), LetterboxDump.linesOf(LetterboxDumpFixture.phone, "com.reau.app"))
    }

    @Test
    fun thePackageIsTheWholeNameAndNotTheEndOfAnotherOne() {
        assertEquals(emptyList<String>(), LetterboxDump.linesOf(LetterboxDumpFixture.phone, "app.pod"))
        assertEquals(emptyList<String>(), LetterboxDump.linesOf(LetterboxDumpFixture.phone, "reau.app.pod"))
        assertEquals(emptyList<String>(), LetterboxDump.windowsOf(LetterboxDumpFixture.phone, "app.pod"))
        // A package at the start of the record's text, after the brace, or after a space is the whole name.
        assertEquals(1, LetterboxDump.linesOf("channelName='Letterbox_top_ActivityRecord{com.x/a.B t1} (server)'", "com.x").size)
        assertEquals(1, LetterboxDump.linesOf("channelName='Letterbox_top_ActivityRecord{1 u0 com.x/a.B t1} (server)'", "com.x").size)
    }

    @Test
    fun theWindowsOfTheAppAreTheLetterboxOnesAndTheOwnOnes() {
        assertEquals(6, LetterboxDump.windowsOf(LetterboxDumpFixture.phone, LetterboxDumpFixture.POD).size)
        assertEquals(emptyList<String>(), LetterboxDump.windowsOf(LetterboxDumpFixture.phone, "com.reau.app.dev"))
    }

    @Test
    fun aDumpOfTheFormatThePhoneWritesIsReadable() {
        LetterboxDump.requireReadable(LetterboxDumpFixture.phone, LetterboxDumpFixture.POD)
        // Without letterbox lines but with the app's own window: readable, and the answer is empty.
        val noLetterbox = LetterboxDumpFixture.phone.lineSequence().filter { "Letterbox_" !in it }.joinToString("\n")
        assertEquals(emptyList<String>(), LetterboxDump.linesOfReadable(noLetterbox, LetterboxDumpFixture.POD))
    }

    @Test
    fun aDumpWhoseWindowLinesChangedFormatFailsEvenIfItNamesTheAppAndItsLetterbox() {
        // The same facts in a format this does not read (no channelName='...'): the letterbox lines are found by their own pattern, but the control, the app's own window, is not, so it must fail and not say "no letterbox".
        val unknown = "InputChannel{name=Letterbox_left_ActivityRecord{1 u0 com.reau.app.pod/com.reau.app.MainActivity t1}}\nwindow: com.reau.app.pod/com.reau.app.MainActivity focused=true"
        val failure = runCatching { LetterboxDump.linesOfReadable(unknown, LetterboxDumpFixture.POD) }.exceptionOrNull()
        assertTrue("an unknown format must fail, not pass empty", failure is AssertionError && failure.message!!.contains("the format changed"))
    }

    @Test
    fun aDumpOfAnotherFormatOrWithoutTheAppFailsWithAClearMessageInsteadOfPassingEmpty() {
        for (dump in listOf("", "Input Dispatcher State:\n  nothing here", "window name=Letterbox_left_ActivityRecord{1 u0 com.reau.app.pod/com.reau.app.MainActivity t1}", LetterboxDumpFixture.phone)) {
            val pkg = if (dump == LetterboxDumpFixture.phone) "com.reau.app.dev" else LetterboxDumpFixture.POD
            val failure = runCatching { LetterboxDump.linesOfReadable(dump, pkg) }.exceptionOrNull()
            assertTrue("a dump this does not read must not pass: '${dump.take(40)}' for $pkg", failure is AssertionError)
            assertTrue(failure!!.message, failure.message!!.contains("the format changed") && failure.message!!.contains(pkg))
        }
    }
}
