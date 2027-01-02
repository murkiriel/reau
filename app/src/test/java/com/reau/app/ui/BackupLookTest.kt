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
        assertEquals(BackupProblem.entries.size, BackupProblem.entries.map(::backupProblemText).toSet().size)
        assertEquals(R.string.backup_projecting, backupProblemText(BackupProblem.PROJECTING))
        assertEquals(R.string.backup_not_applied, backupProblemText(BackupProblem.NOT_APPLIED))
        assertEquals(R.string.backup_newer, backupProblemText(BackupProblem.NEWER))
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
        assertEquals("all were", 0 to 5, backupCame(whole.copy(added = 0, had = 5)))
        assertNull(backupCame(whole.copy(added = 0, had = 0)))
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
