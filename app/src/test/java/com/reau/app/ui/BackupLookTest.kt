package com.reau.app.ui

import com.reau.app.R
import com.reau.app.backup.BackupCounts
import com.reau.app.backup.BackupEntry
import com.reau.app.backup.BackupNames
import com.reau.app.backup.BackupProblem
import com.reau.app.backup.BackupResult
import com.reau.app.backup.BackupState
import com.reau.app.backup.BackupSummary
import com.reau.app.card.WallpaperStore
import java.time.LocalDateTime
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the page "Backup" says and does for each state. */
class BackupLookTest {
    private val summary = BackupSummary(1_000, "0.6.0", dev = false, trips = 48, bikes = 2, pictures = BackupSummary.Pictures(4, 1), turnsTripsOn = false)
    private val whole = BackupResult(3, 1, tripsLeft = null, remake = false)
    private val states = listOf(
        BackupState.Idle, BackupState.Writing(), BackupState.Saved, BackupState.Reading, BackupState.Ready(summary), BackupState.Applying(),
        BackupState.Applying(waits = true), BackupState.Applied(whole), BackupState.Failed(BackupProblem.NOT_APPLIED), BackupState.Failed(BackupProblem.NEWER),
    )

    @Test
    fun `while a file is put in place nothing else is on the screen, and its end is said wherever the rider is`() {
        val whole = listOf(false, false, false, false, false, true, false, true, true, false)
        assertEquals(whole, states.map(::backupTakesScreen))
    }

    @Test
    fun `going back cancels what can be, leaves what goes on by itself, and is not there while a file is put in place`() {
        val back = listOf(
            BackupBack.LEAVE, BackupBack.LEAVE, BackupBack.CLOSE, BackupBack.CANCEL, BackupBack.CLOSE, BackupBack.STAY,
            BackupBack.LEAVE, BackupBack.CLOSE, BackupBack.CLOSE, BackupBack.CLOSE,
        )
        assertEquals(back, states.map(::backupBack))
    }

    @Test
    fun `each problem has words of its own`() {
        val words = mapOf(
            BackupProblem.PROJECTING to R.string.backup_projecting, BackupProblem.NO_ROOM to R.string.backup_no_room, BackupProblem.NOT_SAVED to R.string.backup_not_saved,
            BackupProblem.NOT_OPENED to R.string.backup_not_opened, BackupProblem.NOT_A_BACKUP to R.string.backup_not_backup, BackupProblem.NEWER to R.string.backup_newer,
            BackupProblem.BROKEN to R.string.backup_broken, BackupProblem.TOO_MUCH to R.string.backup_too_much, BackupProblem.NOT_APPLIED to R.string.backup_not_applied,
            BackupProblem.NOT_ENDED to R.string.backup_cut_save,
        )
        assertEquals(words, BackupProblem.entries.associateWith(::backupProblemText))
        assertEquals(words.size, words.values.toSet().size)
    }

    @Test
    fun `one that came in part says so, and what to do`() {
        assertEquals(R.string.backup_applied, backupHead(BackupState.Applied(whole)))
        assertEquals(R.string.backup_applied_part, backupHead(BackupState.Applied(whole.copy(tripsLeft = BackupProblem.NO_ROOM))))
        val why = listOf(BackupProblem.NO_ROOM, BackupProblem.TOO_MUCH, BackupProblem.NEWER, BackupProblem.BROKEN).map(::backupPartText)
        assertEquals(listOf(R.string.backup_part_room, R.string.backup_part_limit, R.string.backup_part_newer, R.string.backup_part_again), why)
    }

    @Test
    fun `how many came and were here is said only when it is known`() {
        assertEquals(3 to 1, backupCame(whole))
        assertEquals("none was here", 3 to null, backupCame(whole.copy(had = 0)))
        assertEquals("all were, and that none came is not said", null to 5, backupCame(whole.copy(added = 0, had = 5)))
        assertNull(backupCame(whole.copy(added = 0, had = 0)))
    }

    @Test
    fun `what was cut short is said by what it was, once`() {
        assertEquals(listOf(R.string.backup_cut_save, R.string.backup_cut_read), listOf(BackupAsk.SAVE, BackupAsk.BRING).map(::backupCutText))
        val idle = BackupState.Idle
        for (what in BackupAsk.entries) {
            assertTrue("$what", backupIsCut(what, waits = false, idle, marked = false))
            assertFalse("it is about to begin", backupIsCut(what, waits = true, idle, marked = false))
            assertFalse("it goes on", backupIsCut(what, waits = false, BackupState.Writing(), marked = false))
        }
        assertFalse("nothing was asked for", backupIsCut(null, waits = false, idle, marked = false))
        assertEquals("the mark says it of a save alone", listOf(false, true), BackupAsk.entries.map { backupIsCut(it, waits = false, idle, marked = true) })
    }

    @Test
    fun `what did not go is said over the other screens, and not over a projection`() {
        val said = states.map { backupMissed(it, onPage = false, on = false) }
        assertEquals("the one that has the screen says it there", List(9) { null } + BackupProblem.NEWER, said)
        for (problem in listOf(BackupProblem.NOT_ENDED, BackupProblem.NO_ROOM, BackupProblem.NOT_SAVED)) {
            val state = BackupState.Failed(problem)
            assertFalse(backupTakesScreen(state))
            assertEquals(problem, backupMissed(state, onPage = false, on = false))
            assertNull("its page says it", backupMissed(state, onPage = true, on = false))
            assertNull("it waits", backupMissed(state, onPage = false, on = true))
        }
    }

    @Test
    fun `the screen is kept on while REau is to be left open, and not for what waits`() {
        assertEquals(listOf(false, true, false, true, false, true, false, false, false, false), states.map(::backupAwake))
    }

    @Test
    fun `the numbers are of this phone, and then of the file`() {
        val here = BackupCounts(7, 1, 0)
        assertEquals(here, backupNumbers(BackupUi(here = here)))
        assertEquals(BackupCounts(48, 2, 4), backupNumbers(BackupUi(BackupState.Ready(summary), here)))
        assertNull(backupNumbers(BackupUi(BackupState.Reading, here)))
        val entries = listOf(
            BackupNames.SETTINGS, BackupNames.ofPicture("user1", WallpaperStore.ORIGINAL), BackupNames.ofPicture("user1", WallpaperStore.PARAMS), BackupNames.ofPicture("user2", WallpaperStore.PARAMS),
        ).map { BackupEntry(it, "") }
        assertEquals("one for each picture, whatever it has", 2, BackupCounts.picturesIn(entries))
    }

    @Test
    fun `none is said as many in Portuguese, and as Android says it in the others`() {
        assertEquals(listOf(2, 1, 2, 48), listOf(0, 1, 2, 48).map { formOf(it, "pt") })
        assertEquals(listOf(0, 0, 0), listOf("fr", "hi", "en").map { formOf(0, it) })
    }

    @Test
    fun `how far it is has to be counted by something`() {
        val here = BackupCounts(7, 1, 0)
        assertEquals(3 to 7, backupProgress(BackupUi(BackupState.Writing(3), here)))
        assertNull("not counted yet", backupProgress(BackupUi(BackupState.Writing(3))))
        assertEquals(3 to 9, backupProgress(BackupUi(BackupState.Applying(3, 9), here)))
        assertEquals("never more than all", 9 to 9, backupProgress(BackupUi(BackupState.Applying(10, 9))))
        assertNull("after REau ended in the middle it is not known", backupProgress(BackupUi(BackupState.Applying(3, 0), here)))
        assertNull(backupProgress(BackupUi(BackupState.Reading, here)))
    }

    @Test
    fun `with no trip gone yet no number is said, and the bar goes by itself`() {
        val here = BackupCounts(7, 1, 0)
        for (state in listOf(BackupState.Writing(), BackupState.Applying(0, 9), BackupState.Applying())) {
            assertTrue("$state", BackupUi(state, here).prepares)
            assertNull("$state", backupProgress(BackupUi(state, here)))
        }
        for (state in listOf(BackupState.Writing(1), BackupState.Applying(1, 9), BackupState.Applying(2, 0), BackupState.Reading)) assertFalse("$state", BackupUi(state, here).prepares)
        assertEquals("what waits is not being prepared", 0 to 9, backupProgress(BackupUi(BackupState.Applying(0, 9, waits = true))))
        assertEquals(listOf(0f to 0f, 1f to 1f), listOf(0f, 1f).map(::calmBarAt))
        assertTrue(calmBarAt(0.5f).let { (from, to) -> from > 0f && to < 1f && from < to })
    }

    @Test
    fun `which REau made the file, and when`() {
        assertEquals("REau 0.6.0 · 1000", backupMade(summary) { "$it" })
        assertEquals("REau Dev 0.6.0", backupMade(summary.copy(dev = true, madeAtMs = 0)) { "$it" })
        assertEquals("REau · 1000", backupMade(summary.copy(app = "")) { "$it" })
        assertEquals("REau backup 2027-01-02 08h05.zip", backupFileName(LocalDateTime.of(2027, 1, 2, 8, 5)))
        assertEquals("trajetos", labelOf(48, "48 trajetos"))
    }

    @Test
    fun `the screens are made again once for each one that changed the language`() {
        val remake = BackupRemake()
        val result = whole.copy(remake = true)
        assertFalse(remake.due(whole))
        assertTrue(remake.due(result))
        assertFalse("the same one, shown after they were made again", remake.due(result))
        assertTrue("another that says the same", remake.due(result.copy()))
    }

    @Test
    fun `what was asked for waits for REau's start to be over, and is done once`() = runBlocking {
        var left = 3
        var begun = 0
        assertTrue(beginWhenFree({ true }, 0) { (left-- == 0).also { if (it) begun++ } })
        assertEquals(1, begun)
        var asked = 0
        assertFalse("another is being done, and says so itself", beginWhenFree({ false }) { false.also { asked++ } })
        assertEquals(1, asked)
        assertFalse("not for ever", beginWhenFree({ true }, 0) { false })
    }
}
