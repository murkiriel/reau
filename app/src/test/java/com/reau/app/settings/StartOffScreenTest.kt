package com.reau.app.settings

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Ligar and the shortcut read the pairing off the main thread before they start, so the rider can leave the app (Home) meanwhile (10/12/2026, review of the opening): what
 * he tapped still holds, Android's questions have no screen and are left out, and a service Android refuses to start from the background is told in the log, not thrown.
 */
class StartOffScreenTest {
    private val permissions = listOf(StartAsks.NOTIFICATIONS, StartAsks.FINE_LOCATION)

    @Test
    fun `with REau on screen everything needed is asked, off screen nothing is`() {
        assertEquals(permissions, StartAsks.askable(permissions, onScreen = true))
        assertEquals(emptyList<String>(), StartAsks.askable(permissions, onScreen = false))
        assertEquals(emptyList<String>(), StartAsks.askable(emptyList(), onScreen = true))
    }

    @Test
    fun `the start decides from the lifecycle, still starts without the questions, forgets the page mark only when nothing was needed, and does not throw`() {
        val main = File("src/main/java/com/reau/app/MainActivity.kt").readText()
        // Every anchor is checked before it is used: a renamed function must fail here, not make the slice below the whole file.
        for (anchor in listOf("private fun start(card: Boolean, nameKnown: Boolean) {", "/** Starts the service.", "private fun begin(card: Boolean) {")) {
            assertTrue(anchor, main.contains(anchor))
        }
        val start = main.substringAfter("private fun start(card: Boolean, nameKnown: Boolean) {").substringBefore("/** Starts the service.")
        assertTrue("on screen means started", start.contains("lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)"))
        assertTrue("what is asked comes from it", start.contains("StartAsks.askable(needed, lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED))"))
        assertTrue("the mark is erased for what was needed, not for what could be asked", start.contains("if (needed.none { it !in StartAsks.PHONE }) SettingsStore.open(this).startAppPageForget()"))
        assertTrue("the questions left out are told", start.contains("Ligar ran with REau off screen"))
        assertTrue("the branch of what is not asked is there", start.contains("} else {"))
        assertTrue("the projection starts when nothing is asked", start.substringAfter("} else {").contains("begin(card)"))
        val begin = main.substringAfter("private fun begin(card: Boolean) {").substringBefore("\n    }\n")
        assertTrue("the service start cannot throw", begin.contains("runCatching { if (card) ProjectionService.startCard(this) else ProjectionService.start(this) }"))
        assertTrue("and a failure is told in the log", begin.contains("RideDiagnostics.warn(\"ui\", \"the projection could not be started:"))
    }
}
