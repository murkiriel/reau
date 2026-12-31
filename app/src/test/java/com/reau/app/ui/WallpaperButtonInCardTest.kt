package com.reau.app.ui

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** "Mandar o wallpaper" is an outlined button inside the bridge card, under its two sides. No JVM test draws the screen, so its text is read; when it shows is [ModeButtonsLook]'s. */
class WallpaperButtonInCardTest {
    private fun source(path: String) = File("src/main/java/com/reau/app/$path").readText()

    private val button = source("ui/MainModeButtons.kt").substringAfter("internal fun WallpaperButton(").substringBefore("\n}\n")

    @Test
    fun `it is an outlined button as wide as the card, high enough to touch, and grows with large letters`() {
        assertTrue(button, "OutlinedButton(\n            onCard, Modifier.fillMaxWidth().heightIn(min = REauSpace.touch).testTag(\"card\")" in button)
        assertTrue("border = BorderStroke(1.dp, hairline(0.22f))" in button)
        assertTrue("contentColor = colors.onSurface" in button)
        assertTrue("stringResource(R.string.action_card)" in button)
    }

    @Test
    fun `it shows where the link showed`() {
        assertTrue("if (ModeButtonsLook.cardShown(p, pod)) {\n        OutlinedButton(" in button)
    }

    @Test
    fun `the main screen puts it in the bridge card, under the two sides, and nowhere else`() {
        val screen = source("ui/MainScreen.kt")
        val card = screen.substringAfter("BridgeCard(\n").substringBefore("\n                    ModeButtons(")
        assertTrue(card, "below = { WallpaperButton(p, PodLook.podSide(p, state.podInUse), extras.onCard) }," in card)
        assertEquals(1, Regex("""WallpaperButton\(""").findAll(screen).count())
        assertFalse("no loose link left", "onCard" in source("ui/MainModeButtons.kt").substringAfter("internal fun ColumnScope.ModeButtons("))
        val bridge = source("ui/components/Bridge.kt")
        assertTrue("panel.tag, panel.art)\n        }\n        below()\n" in bridge)
    }
}
