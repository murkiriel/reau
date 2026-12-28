package com.reau.app

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** The book of what a test changed in the phone's system: first state wins, the undo runs last-first, only known commands, and a dead run's book is still there. */
class UndoLedgerTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private fun ledger() = UndoLedger(File(tmp.root, "undo.txt"))

    @Test
    fun `what is written is undone, the last change first, and the book is empty after`() {
        val book = ledger()
        book.record("battery", "dumpsys battery reset")
        book.record("doze", "dumpsys deviceidle unforce")
        val ran = mutableListOf<String>()
        val failed = book.undoAll { ran += it }
        assertEquals(listOf("dumpsys deviceidle unforce", "dumpsys battery reset"), ran)
        assertTrue(failed.isEmpty())
        assertTrue(book.pending().isEmpty())
        assertFalse(File(tmp.root, "undo.txt").exists())
    }

    @Test
    fun `the first state of a resource wins over the ones the test made itself`() {
        val book = ledger()
        book.record("exemption", "dumpsys deviceidle whitelist +com.reau.app.dev")
        book.record("exemption", "dumpsys deviceidle whitelist -com.reau.app.dev")
        assertEquals(listOf("dumpsys deviceidle whitelist +com.reau.app.dev"), book.pending())
    }

    @Test
    fun `a book left by a run that died is read by the next one`() {
        ledger().record("wifi", "svc wifi enable")
        val ran = mutableListOf<String>()
        UndoLedger(File(tmp.root, "undo.txt")).undoAll { ran += it }
        assertEquals(listOf("svc wifi enable"), ran)
    }

    @Test
    fun `a command that fails does not stop the others and is given back`() {
        val book = ledger()
        book.record("battery", "dumpsys battery reset")
        book.record("wifi", "svc wifi enable")
        val ran = mutableListOf<String>()
        val failed = book.undoAll { if (it.startsWith("svc")) error("no shell") else ran += it }
        assertEquals(listOf("dumpsys battery reset"), ran)
        assertEquals(listOf("svc wifi enable"), failed)
        assertTrue("emptied anyway: a death in the middle of the undo does not repeat it for ever", book.pending().isEmpty())
    }

    @Test
    fun `only the undo commands of the tests go in the book and come out of it`() {
        val book = ledger()
        assertThrows(IllegalArgumentException::class.java) { book.record("x", "rm -rf /data") }
        assertThrows(IllegalArgumentException::class.java) { book.record("x", "dumpsys battery reset; reboot") }
        assertThrows(IllegalArgumentException::class.java) { book.record("x", "svc wifi enable; reboot") }
        assertThrows(IllegalArgumentException::class.java) { book.record("x", "cmd power set-mode 2") }
        assertThrows(IllegalArgumentException::class.java) { book.record("x", "cmd location set-location-enabled maybe") }
        assertThrows(IllegalArgumentException::class.java) { book.record("x", "dumpsys deviceidle whitelist +a b") }
        assertThrows(IllegalArgumentException::class.java) { book.record("x", "appops set com.reau.app.dev android:mock_location allow") }
        assertThrows(IllegalArgumentException::class.java) { book.record("a\tb", "svc wifi enable") }
        for (ok in listOf(
            "dumpsys battery reset", "dumpsys deviceidle unforce", "dumpsys deviceidle whitelist -com.reau.app.dev", "cmd power set-mode 0",
            "svc wifi enable", "cmd location set-location-enabled false", "input keyevent KEYCODE_WAKEUP",
            "settings put global animator_duration_scale 0.5", "settings delete global animator_duration_scale",
            "appops set com.reau.app.dev android:mock_location default", "cmd location providers remove-test-provider gps",
        )) assertTrue(ok, UndoLedger.isAllowed(ok))
        // A file written by hand with something else in it is not run.
        File(tmp.root, "undo.txt").writeText("evil\treboot\nwifi\tsvc wifi enable\n")
        assertEquals(listOf("svc wifi enable"), ledger().pending())
        val ran = mutableListOf<String>()
        ledger().undoAll { ran += it }
        assertEquals(listOf("svc wifi enable"), ran)
    }

    @Test
    fun `a file cut in the middle of a line is ignored and no temporary file is left`() {
        File(tmp.root, "undo.txt").writeText("battery\tdumpsys battery reset\nwifi")
        assertEquals(listOf("dumpsys battery reset"), ledger().pending())
        val book = ledger()
        book.record("doze", "dumpsys deviceidle unforce")
        assertFalse(File(tmp.root, "undo.txt.tmp").exists())
    }
}

/** The undo of a switch goes back to how it was before the test, in either direction, and is a command the ledger takes. */
class UndoCommandsTest {
    @Test
    fun `each switch goes back to the state it had`() {
        assertEquals("cmd power set-mode 1", UndoCommands.saver(wasOn = true))
        assertEquals("cmd power set-mode 0", UndoCommands.saver(wasOn = false))
        assertEquals("svc wifi enable", UndoCommands.wifi(wasOn = true))
        assertEquals("svc wifi disable", UndoCommands.wifi(wasOn = false))
        assertEquals("cmd location set-location-enabled true", UndoCommands.location(wasOn = true))
        assertEquals("cmd location set-location-enabled false", UndoCommands.location(wasOn = false))
        assertEquals("dumpsys deviceidle whitelist +com.reau.app.dev", UndoCommands.exemption("com.reau.app.dev", wasExempt = true))
        assertEquals("dumpsys deviceidle whitelist -com.reau.app.dev", UndoCommands.exemption("com.reau.app.dev", wasExempt = false))
    }

    @Test
    fun `every undo is a command the ledger accepts`() {
        for (on in listOf(true, false)) {
            for (c in listOf(UndoCommands.saver(on), UndoCommands.wifi(on), UndoCommands.location(on), UndoCommands.exemption("com.reau.app.dev", on))) assertTrue(c, UndoLedger.isAllowed(c))
        }
    }

    @Test
    fun `SystemChanges writes the state before in both directions, through these commands`() {
        val text = File("src/androidTest/java/com/reau/app/SystemChanges.kt").readText()
        for (name in listOf("saver", "wifi", "location", "exemption")) assertTrue(name, "UndoCommands.$name(" in text)
        assertTrue("no change written only for one direction", !Regex("""if \((on|!on) && """).containsMatchIn(text))
    }
}
