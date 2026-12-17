package com.reau.app.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The main screen follows a change of language made while it is open (Settings, or the phone's per-app language on Android 13+): the line
 * under the status and the time on the system-closed card are written again, not only the texts that go through stringResource.
 *
 * What was wrong (16/12/2026): the line under the status is handed to the card as a function (see [ComposeReadsAreLocalTest]) that calls
 * resources.getString, and it was built on LocalResources.current. After a change of language the activity's Resources is the same object,
 * updated in place, so the function stayed the same one, the card was skipped and the line stayed in the old language until the app was
 * reopened, while the status (a plain stringResource, which reads LocalConfiguration) was already in the new one. The behaviour itself
 * (a recomposition with another locale) is MainScreenLanguageTest, on a device; here the source is held to what makes it work.
 */
class MainLineFollowsLanguageTest {
    private val ui = File("src/main/java/com/reau/app/ui")
    private fun source(name: String) = File(ui, name).readText()

    private fun rememberSub(): String = source("MainScreen.kt").substringAfter("private fun rememberSub(").substringBefore("private fun rememberNowWhile")

    @Test
    fun `the line under the status takes its resources from the configuration now in force`() {
        val body = rememberSub()
        assertTrue(body.contains("val configuration = LocalConfiguration.current"))
        assertTrue(body.contains("val resources = remember(context, configuration) { context.createConfigurationContext(configuration).resources }"))
        assertTrue("both texts of the line are resolved by those resources", body.contains("resources.getString(res)") && body.contains("resources.getString(it)"))
    }

    @Test
    fun `the line does not rest on LocalResources, which a change of language leaves as the same object`() {
        assertFalse(rememberSub().contains("LocalResources.current"))
        assertFalse(source("MainScreen.kt").contains("import androidx.compose.ui.platform.LocalResources"))
    }

    @Test
    fun `the time on the system-closed card is written again when the language changes`() {
        val card = source("KeepAliveCard.kt").substringAfter("internal fun SystemClosedWarning(").substringBefore("/**")
        assertTrue(card.contains("val locale = displayLocale()"))
        assertTrue(card.contains("remember(atMs, locale)"))
        assertTrue(card.contains("SystemClosedRide.stamp(it, System.currentTimeMillis(), locale)"))
    }

    @Test
    fun `no text of the main screen is resolved once and kept without the language as a key`() {
        // A text kept by remember or by a state, outside the composition, is the way a line stays in the old language.
        val main = source("MainScreen.kt")
        assertFalse(Regex("""remember\s*\{[^}]*getString""").containsMatchIn(main))
        assertFalse(Regex("""remember\s*\(\s*\)\s*\{[^}]*stringResource""").containsMatchIn(main))
    }
}
