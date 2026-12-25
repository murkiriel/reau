package com.reau.app.card

import com.reau.app.settings.REauSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WallpaperMigrationTest {
    private val old = "content://media/external/images/media/7"

    @Test
    fun `an address that still opens becomes the rider's own copy, with nothing to say`() {
        val asked = mutableListOf<String>()
        val result = WallpaperMigration.run(old, { true }) { asked += it; WallpaperStore.Outcome.Done }
        assertEquals(WallpaperMigration.Result(REauSettings.OWN_CARD, null), result)
        assertEquals(listOf(old), asked)
    }

    @Test
    fun `an address that does not open sends the default picture back and says the old one was lost`() {
        for (why in listOf(WallpaperProblem.NO_ACCESS, WallpaperProblem.NOT_READABLE, WallpaperProblem.UNSUPPORTED, WallpaperProblem.TOO_SLOW)) {
            val result = WallpaperMigration.run(old, { true }) { WallpaperStore.Outcome.Failed(why) }
            assertEquals(why.name, WallpaperMigration.Result(REauSettings.DEFAULT_CARD, WallpaperProblem.OLD_PICTURE), result)
        }
    }

    @Test
    fun `a phone with no room keeps the address for the next opening and says there is no room`() {
        val result = WallpaperMigration.run(old, { true }) { WallpaperStore.Outcome.Failed(WallpaperProblem.NO_ROOM) }
        assertEquals(WallpaperMigration.Result(old, WallpaperProblem.NO_ROOM), result)
    }

    @Test
    fun `what may pass keeps the address, said to be still unread until the last try, and what is for good does not ask`() {
        val mayPass = listOf(WallpaperProblem.NOT_READABLE, WallpaperProblem.CHOICE_TOO_SLOW, WallpaperProblem.TOO_BIG)
        for (why in mayPass) {
            assertEquals(why.name, WallpaperMigration.Result(old, WallpaperProblem.OLD_PICTURE_PENDING), WallpaperMigration.run(old, { false }) { WallpaperStore.Outcome.Failed(why) })
            assertEquals(why.name, WallpaperMigration.Result(REauSettings.DEFAULT_CARD, WallpaperProblem.OLD_PICTURE), WallpaperMigration.run(old, { true }) { WallpaperStore.Outcome.Failed(why) })
        }
        for (why in listOf(WallpaperProblem.NO_ACCESS, WallpaperProblem.UNSUPPORTED)) {
            val result = WallpaperMigration.run(old, { error("not asked") }) { WallpaperStore.Outcome.Failed(why) }
            assertEquals(why.name, WallpaperMigration.Result(REauSettings.DEFAULT_CARD, WallpaperProblem.OLD_PICTURE), result)
        }
        assertEquals("no room is not a try in vain", old, WallpaperMigration.run(old, { error("not asked") }) { WallpaperStore.Outcome.Failed(WallpaperProblem.NO_ROOM) }?.cardImage)
    }

    @Test
    fun `the tries are kept from one run of the app to the next, one for each run, and the fifth is the last`() {
        val prefs = com.reau.app.data.KeystoreBackedPrefsTest.FakePrefs()
        repeat(4) {
            val run = WallpaperMigrationTold(prefs)
            repeat(10) { assertEquals("a turn of the screen is not another try", false, run.lastTry()) }
        }
        assertEquals(true, WallpaperMigrationTold(prefs).lastTry())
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
    fun `a picture not read yet is told once, from one opening to the next, and does not take the place of the lack of room`() {
        val prefs = com.reau.app.data.KeystoreBackedPrefsTest.FakePrefs()
        assertEquals(WallpaperProblem.OLD_PICTURE_PENDING, WallpaperMigrationTold(prefs).toTell(WallpaperProblem.OLD_PICTURE_PENDING))
        assertNull(WallpaperMigrationTold(prefs).toTell(WallpaperProblem.OLD_PICTURE_PENDING))
        assertEquals(WallpaperProblem.NO_ROOM, WallpaperMigrationTold(prefs).toTell(WallpaperProblem.NO_ROOM))
        assertEquals(WallpaperProblem.OLD_PICTURE, WallpaperMigrationTold(prefs).toTell(WallpaperProblem.OLD_PICTURE))
    }

    @Test
    fun `a screen turned while the picture is being taken does not take it again, and is told at the end`() {
        val gate = WallpaperMigrationGate()
        val events = mutableListOf<String>()
        gate.once({ events += "first told by the gate" }) {
            events += "taken"
            gate.once({ events += "second told" }) { events += "taken again" }
            events += "ended"
        }
        assertEquals(listOf("taken", "ended", "second told"), events)
        gate.once({}) { events += "another opening" }
        assertEquals("another opening", events.last())
    }

    @Test
    fun `a carrying over that falls does not close the gate for ever`() {
        val gate = WallpaperMigrationGate()
        assertTrue(runCatching { gate.once({}) { error("fell") } }.isFailure)
        var ran = false
        gate.once({}) { ran = true }
        assertTrue(ran)
    }

    @Test
    fun `a choice made meanwhile leaves nothing to carry over or to tell`() {
        assertNull(WallpaperMigration.run(old, { true }) { WallpaperStore.Outcome.Superseded })
    }

    @Test
    fun `what needs no migration is not touched and nothing is opened`() {
        for (current in listOf(null, REauSettings.DEFAULT_CARD, REauSettings.OWN_CARD)) {
            var opened = false
            assertNull(current.toString(), WallpaperMigration.run(current, { true }) { opened = true; WallpaperStore.Outcome.Done })
            assertEquals(false, opened)
        }
    }
}
