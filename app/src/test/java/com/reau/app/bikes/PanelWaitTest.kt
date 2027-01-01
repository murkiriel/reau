package com.reau.app.bikes

import android.content.SharedPreferences
import com.reau.app.data.KeystoreBackedPrefsTest.FakePrefs
import com.reau.app.settings.PanelType
import com.reau.app.settings.SettingsStore
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The mode of the panel that waits for the projection to stop: kept on disk, and taken into the settings with no screen. */
class PanelWaitTest {
    private val kept = FakePrefs()
    private val settings = SettingsStore(FakePrefs())
    private fun take() = PanelWait.take(kept) { settings }

    @After
    fun tearDown() = PanelWait.keep(kept, null, null)

    @Test
    fun `what waits is in the settings once it is taken, also by a process that did not choose it`() {
        PanelWait.keep(kept, 2, PanelType.POD)
        assertEquals(2, PanelWait.chosen.value)
        val before = PanelWait.applied.value
        assertEquals(PanelType.POD, take())
        assertTrue(settings.load().tripperPod)
        assertNull(PanelWait.chosen.value)
        assertEquals("the screens are told to read again", before + 1, PanelWait.applied.value)
        assertNull("once", take())
    }

    @Test
    fun `with nothing waiting the settings are not opened, and a mode that is there already changes nothing`() {
        assertNull(PanelWait.take(kept) { error("not asked for") })
        PanelWait.keep(kept, 1, PanelType.DASH)
        val before = PanelWait.applied.value
        assertNull(take())
        assertEquals(before, PanelWait.applied.value)
        PanelWait.keep(kept, 2, PanelType.POD)
        PanelWait.keep(kept, null, null)
        assertNull("given up", take())
        assertNull(PanelWait.chosen.value)
    }

    @Test
    fun `the panel that the app is about is the one that waits, or else the one of the settings`() {
        fun panel() = PanelWait.panel(kept) { settings }
        assertEquals(PanelType.DASH, panel())
        PanelWait.keep(kept, 2, PanelType.POD)
        assertEquals("already while it waits", PanelType.POD, panel())
        take()
        assertEquals(PanelType.POD, panel())
        PanelWait.keep(kept, 1, PanelType.DASH)
        assertEquals(PanelType.DASH, panel())
        PanelWait.keep(kept, null, null)
        assertEquals("given up", PanelType.POD, panel())
    }

    @Test
    fun `what is asked to be on the disk at once is, and what a screen asks for does not hold it`() {
        val how = ArrayList<String>()
        val watched = object : SharedPreferences by kept {
            override fun edit(): SharedPreferences.Editor = kept.edit().let { real ->
                object : SharedPreferences.Editor by real {
                    override fun commit() = real.commit().also { how += "commit" }
                    override fun apply() = real.apply().also { how += "apply" }
                }
            }
        }
        PanelWait.keep(watched, 1, PanelType.POD, atOnce = true)
        PanelWait.keep(watched, 1, PanelType.POD)
        assertEquals(listOf("commit", "apply"), how)
    }

    @Test
    fun `another motorcycle that became the current one ends the wait`() {
        val context = object : android.content.ContextWrapper(null) {
            override fun getSharedPreferences(name: String?, mode: Int) = kept
        }
        PanelWait.keep(kept, 2, PanelType.POD)
        PanelWait.heed(context, 2)
        assertEquals(2, PanelWait.chosen.value)
        PanelWait.heed(context, 1)
        assertNull(PanelWait.chosen.value)
        assertNull(take())
    }
}
