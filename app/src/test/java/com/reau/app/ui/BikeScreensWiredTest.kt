package com.reau.app.ui

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The rules of the screens of the motorcycles that need no Android, and what joins the screens, read from the source. */
class BikeScreensWiredTest {
    private val main = File("src/main/java/com/reau/app")
    private fun source(name: String) = File(main, name).readText()
    private val mine = TripsCopyMoto("A", mine = 0, all = 5, hasSpot = false)

    private fun copy(moto: TripsCopyMoto?, trips: Int = 0, hasSpot: Boolean = false, busy: TripsBusy? = null) =
        TripsCopyUi(trips, toShare = trips, hasSpot = hasSpot, hidden = "500 m", busy = busy, moto = moto)

    @Test
    fun `the copy takes every trip, also with none of the motorcycle on show`() {
        assertEquals(5, copy(mine).saved)
        assertEquals(5, TripsBusy(TripsWork.SAVING).of(copy(mine)))
        assertEquals(3, copy(null, trips = 3).saved)
        assertTrue(copy(mine).canErase)
    }

    @Test
    fun `what is erased of the motorcycle needs something of it`() {
        assertFalse(copy(mine).canEraseMoto)
        assertTrue(copy(mine.copy(hasSpot = true)).canEraseMoto)
        assertTrue(copy(mine.copy(mine = 1)).canEraseMoto)
        assertFalse(copy(mine.copy(mine = 1), busy = TripsBusy(TripsWork.SAVING)).canEraseMoto)
        assertFalse(copy(null, trips = 3).canEraseMoto)
    }

    @Test
    fun `a Pod is told apart by the end of its serial alone`() {
        assertEquals("••••9P", serialMask("ZQ7K4XW9P"))
        assertEquals("", serialMask(""))
    }

    @Test
    fun `the page of the motorcycle, the panel of the settings and the shortcut are joined to the motorcycles`() {
        assertTrue("BikeData(nav, live)\n" in source("MainScreens.kt"))
        assertTrue("com.reau.app.ui.BikePanelWaits(live.settings, live.projection.phase == com.reau.app.service.Phase.STOPPED, live.saveSettings)" in source("MainScreens.kt"))
        assertTrue("com.reau.app.bikes.BikeWatch.panelChosen(this@MainActivity, before, it)" in source("MainActivity.kt"))
        assertTrue("val moto = bikes?.takeIf { it.several }?.shown\n" in source("ui/TripsScreen.kt"))
        assertTrue("val moto = bikes?.takeIf { it.several }?.shown\n" in source("ui/TripHomeCard.kt"))
        assertTrue("if (several) {" in source("ui/BikeCard.kt"))
    }

    @Test
    fun `the screens of the motorcycles never touch the connection, say nothing to a log, and read no file while composing`() {
        val screens = listOf("ui/BikeDataScreen.kt", "ui/BikesPage.kt", "ui/BikesLoosePage.kt", "ui/BikeCard.kt", "ui/BikeRename.kt", "ui/BikeWords.kt", "bikes/BikesShown.kt")
        for (name in screens) {
            val text = source(name)
            for (never in listOf("Log.", "RideDiagnostics", "ProjectionService", "DashPairing", "PodStore", "WifiManager", "Bluetooth")) {
                assertFalse("$name: $never", never in text)
            }
        }
        assertTrue("value = withContext(Dispatchers.IO) { store.entriesByBike().loose }" in source("ui/BikeDataScreen.kt"))
    }
}
