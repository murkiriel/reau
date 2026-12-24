package com.reau.app.ui

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The screen "Tela do Android Auto": the dash's tools in the dash's mode, the whole upright frame and nothing else in the Tripper Pod mode. */
class AaScreenToolsTest {
    @Test
    fun `the dash's mode keeps the mask, the fit and the overlays`() {
        assertTrue(AaScreenTools.dashTools(podInUse = false))
    }

    @Test
    fun `the pod mode has none of them`() {
        assertFalse(AaScreenTools.dashTools(podInUse = true))
    }

    @Test
    fun `a finger goes to Android Auto only as the rider switched it on and only with the dash's tools`() {
        assertTrue(AaScreenTools.touch(phoneTouch = true, dashTools = true))
        assertFalse(AaScreenTools.touch(phoneTouch = false, dashTools = true))
        assertFalse("the pod mode announces no touch screen yet", AaScreenTools.touch(phoneTouch = true, dashTools = false))
        assertFalse(AaScreenTools.touch(phoneTouch = false, dashTools = false))
    }

    @Test
    fun `the screen is built from the answer, with the pod's mode read from the settings`() {
        val main = File("src/main/java/com/reau/app/MainActivity.kt").readText()
        for (line in listOf(
            "val dash = com.reau.app.ui.AaScreenTools.dashTools(settings.tripperPodInUse())",
            "touch = com.reau.app.ui.AaScreenTools.touch(settings.phoneTouch, dash),",
            "mask = if (dash) maskOf(settings, save, screen) else null,",
            "stats = if (dash) settings.overlay else null,",
            "button = if (dash) settings.buttonLook else null,",
        )) assertTrue("not in MainActivity: $line", line in main)
        assertEquals("the fit and its assistant go with the same answer", 1, Regex("""fit = if \(dash\) com\.reau\.app\.ui\.AaScreenFit\(""").findAll(main).count())
    }
}
