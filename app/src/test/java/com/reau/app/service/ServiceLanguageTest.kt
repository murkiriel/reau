package com.reau.app.service

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A language chosen with the projection on, before Android 13: the notification is written again in it, with the service left as it is. */
class ServiceLanguageTest {
    private val service = File("src/main/java/com/reau/app/service/ProjectionService.kt").readText()
    private val main = File("src/main/java/com/reau/app/MainActivity.kt").readText()

    private fun body(from: String, to: String): String {
        assertTrue(from, from in service)
        return service.substringAfter(from).substringBefore(to)
    }

    @Test
    fun `the change is sent with the projection on, preparing too, on Android 10 to 12 alone`() {
        for (sdk in 29..32) {
            assertTrue(ProjectionService.relabelApplies(Phase.PREPARING, sdk))
            assertTrue(ProjectionService.relabelApplies(Phase.RUNNING, sdk))
            assertFalse(ProjectionService.relabelApplies(Phase.STOPPED, sdk))
        }
        for (sdk in 33..36) for (phase in Phase.entries) assertFalse("$phase $sdk", ProjectionService.relabelApplies(phase, sdk))
    }

    @Test
    fun `the language picker tells the service after the choice is saved`() {
        assertTrue(Regex("""AppLanguages\.set\(this, it\)\.also \{ ProjectionService\.relabel\(this\) }""").containsMatchIn(main))
    }

    @Test
    fun `the service's texts come from the language taken last, read off the application and only before Android 13`() {
        assertTrue("override fun getResources(): android.content.res.Resources = languageNow ?: super.getResources()" in service)
        val take = body("private fun takeLanguage() {", "\n    }")
        assertTrue("SDK_INT < Build.VERSION_CODES.TIRAMISU" in take)
        // The service's own context keeps the language it started with, and wrap gives it back as it is for "the phone's".
        assertTrue("AppLanguages.wrap(applicationContext).resources" in take)
    }

    @Test
    fun `a Ligar takes it before the notification of the foreground`() {
        val start = body("private fun goForeground(restart: Boolean = false): Boolean {", "startForeground(ProjectionNotification.ID")
        assertTrue(Regex("""^\s*takeLanguage\(\)$""", RegexOption.MULTILINE).containsMatchIn(start))
    }

    @Test
    fun `the command writes the channels and the notification again, or lets a stopped service go`() {
        assertTrue("ACTION_RELABEL -> worker.execute { if (!relabel()) stopSelf(startId) }" in service)
        val relabel = body("private fun relabel(): Boolean {", "\n    }").lines().map { it.trim() }.filter { it.isNotEmpty() }
        // Nothing but the channels and the ongoing notification: no side, no dash, no Android Auto, no foreground start.
        assertEquals(
            listOf(
                "if (controller.state.phase == Phase.STOPPED) return false",
                "takeLanguage()",
                "ProjectionNotification.createChannel(this)",
                "ProjectionNotification.refreshAlertChannel(this)",
                "val state = controller.state",
                "ProjectionNotification.show(this, state.headline, markNote(), started.value, state.card, state.podMode)",
                "return true",
            ),
            relabel,
        )
    }

    @Test
    fun `only another language counts as a change, not the rest of the configuration`() {
        val seen = LanguageSeen()
        assertFalse("the one the service started with", seen.changed("pt-BR"))
        assertFalse("a rotation, the theme, the font size", seen.changed("pt-BR"))
        assertTrue(seen.changed("en-US"))
        assertFalse("told once", seen.changed("en-US"))
        assertTrue("and back", seen.changed("pt-BR"))
        assertTrue("the order of the phone's languages", seen.changed("en-US,pt-BR"))
    }

    @Test
    fun `a change of language in the configuration writes the notification again, on the worker, on every Android`() {
        assertTrue("languageSeen.changed(newBase.resources.configuration.locales.toLanguageTags())" in body("override fun attachBaseContext(", "\n    }"))
        val changed = body("override fun onConfigurationChanged(", "\n    }").lines().map { it.trim() }.filter { it.isNotEmpty() }
        assertEquals(
            listOf(
                "newConfig: android.content.res.Configuration) {",
                "super.onConfigurationChanged(newConfig)",
                "if (languageSeen.changed(newConfig.locales.toLanguageTags())) worker.execute { relabel() }",
            ),
            changed,
        )
    }
}
