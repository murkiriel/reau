package com.reau.app.backup

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What only the text of the code can say of the part that needs Android. */
class BackupIsWiredTest {
    private val main = File("src/main/java/com/reau/app")
    private fun source(path: String) = File(main, path).readText()
    private val own = File(main, "backup").listFiles().orEmpty().associate { it.name to it.readText() }

    @Test
    fun `one that did not end goes on at the start, in the app's own process, before the settings are read`() {
        val app = source("REauApp.kt")
        val at = app.indexOf("if (Application.getProcessName() == packageName) runCatching { com.reau.app.backup.Backups.atStart(this) }")
        assertTrue(at > app.indexOf("runCatching { com.reau.app.bikes.PanelWait.apply(this) }"))
        assertTrue(at in 0 until app.indexOf("var settings = SettingsStore.open(this).load()"))
        assertTrue("if (desk.resume()) begin(BackupState.Applying())" in own.getValue("Backups.kt"))
    }

    @Test
    fun `the open screen reads the settings again`() {
        val screen = source("MainActivity.kt")
        assertTrue("val restored = com.reau.app.backup.Backups.changes.collectAsStateWithLifecycle().value\n" in screen)
        assertTrue("LaunchedEffect(restored) { if (restored > 0) idleWatch.setSwitch(settingsReloaded().lockMode) }" in screen)
        assertTrue("        changed.update { it + 1 }\n" in own.getValue("Backups.kt"))
    }

    @Test
    fun `the log has a fixed word, or the name of a problem`() {
        val lines = own.values.flatMap { Regex("""RideDiagnostics\.(?:log|switchOn|switchOff)\((.*)\)""").findAll(it).map { line -> line.groupValues[1] } }
        val said = "TAG, if (end is BackupState.Failed) \"it did not go: \${end.problem}\" else \"ended: \${end.javaClass.simpleName}\""
        assertEquals(setOf(said, "\"a backup switched the log on\"", "\"a backup switched it off\""), lines.toSet())
        for ((name, code) in own) assertFalse(name, Regex("""\bLog\.|println|printStackTrace|java\.net\b""").containsMatchIn(code.replace("java.net.URL", "")))
    }

    @Test
    fun `it makes no thread of its own, and begins only with nothing being projected`() {
        for ((name, code) in own) assertFalse(name, Regex("""\bthread\(|Thread\(|Executors""").containsMatchIn(code))
        val android = own.getValue("BackupAndroid.kt")
        assertTrue("{ projectionOff(app) }" in android)
        assertTrue("CoroutineScope(SupervisorJob() + Dispatchers.IO)" in own.getValue("Backups.kt"))
    }

    @Test
    fun `each choice kept apart from the settings is in it`() {
        val android = own.getValue("BackupAndroid.kt")
        val choices = Regex("""(?m)^    var (\w+)""").findAll(source("trips/TripChoices.kt")).map { it.groupValues[1] }.toList()
        assertEquals(8, choices.size)
        for (choice in choices) assertTrue("$choice is not in the backup", "trips::$choice" in android)
        assertTrue("trips::signs, devOnly = true" in android)
    }
}
