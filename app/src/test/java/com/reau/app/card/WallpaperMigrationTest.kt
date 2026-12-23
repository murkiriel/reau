package com.reau.app.card

import com.reau.app.settings.REauSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WallpaperMigrationTest {
    private val old = "content://media/external/images/media/7"

    @Test
    fun `an address that still opens becomes the rider's own copy, with nothing to say`() {
        val asked = mutableListOf<String>()
        val result = WallpaperMigration.run(old) { asked += it; WallpaperStore.Outcome.Done }
        assertEquals(WallpaperMigration.Result(REauSettings.OWN_CARD, null), result)
        assertEquals(listOf(old), asked)
    }

    @Test
    fun `an address that does not open sends the default picture back and says the old one was lost`() {
        for (why in listOf(WallpaperProblem.NO_ACCESS, WallpaperProblem.NOT_READABLE, WallpaperProblem.UNSUPPORTED, WallpaperProblem.TOO_SLOW)) {
            val result = WallpaperMigration.run(old) { WallpaperStore.Outcome.Failed(why) }
            assertEquals(why.name, WallpaperMigration.Result(REauSettings.DEFAULT_CARD, WallpaperProblem.OLD_PICTURE), result)
        }
    }

    @Test
    fun `a phone with no room keeps the address for the next opening and says there is no room`() {
        val result = WallpaperMigration.run(old) { WallpaperStore.Outcome.Failed(WallpaperProblem.NO_ROOM) }
        assertEquals(WallpaperMigration.Result(old, WallpaperProblem.NO_ROOM), result)
    }

    @Test
    fun `a lack of room is told once, and how the carrying over ends is always told`() {
        val told = WallpaperMigrationTold(com.reau.app.data.KeystoreBackedPrefsTest.FakePrefs())
        assertNull(told.toTell(null))
        assertEquals(WallpaperProblem.NO_ROOM, told.toTell(WallpaperProblem.NO_ROOM))
        assertNull(told.toTell(WallpaperProblem.NO_ROOM))
        repeat(2) { assertEquals(WallpaperProblem.OLD_PICTURE, told.toTell(WallpaperProblem.OLD_PICTURE)) }
    }

    @Test
    fun `a choice made meanwhile leaves nothing to carry over or to tell`() {
        assertNull(WallpaperMigration.run(old) { WallpaperStore.Outcome.Superseded })
    }

    @Test
    fun `what needs no migration is not touched and nothing is opened`() {
        for (current in listOf(null, REauSettings.DEFAULT_CARD, REauSettings.OWN_CARD)) {
            var opened = false
            assertNull(current.toString(), WallpaperMigration.run(current) { opened = true; WallpaperStore.Outcome.Done })
            assertEquals(false, opened)
        }
    }
}
