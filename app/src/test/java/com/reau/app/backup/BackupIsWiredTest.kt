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
        val rest = app.indexOf("if (Application.getProcessName() == packageName) runCatching { com.reau.app.backup.Backups.goOn(this) }")
        assertTrue("the trips of it once the motorcycles are being read", rest > app.indexOf("com.reau.app.bikes.BikeWatch.start(this, settings)"))
        val begun = own.getValue("Backups.kt").substringAfter("fun atStart(").substringBefore("    /**")
        assertTrue("nothing slow on the main thread", "found = BackupAndroid.deskOf(app).resume()" in begun && "clear" !in begun && "drop" !in begun)
    }

    @Test
    fun `the open screen reads the settings again`() {
        val screen = source("MainActivity.kt")
        assertTrue("        backup.Follow { idleWatch.setSwitch(settingsReloaded().lockMode) }\n" in screen)
        val follows = own.getValue("BackupFollower.kt")
        assertTrue("if (restored == seen) return@LaunchedEffect\n            seen = restored\n            reload()\n" in follows)
        assertTrue("made before the settings are read", "private var seen = Backups.changes.value\n" in follows && "    private val backup = com.reau.app.backup.BackupFollower()\n" in screen)
        val saved = screen.substringAfter("private fun saved(").substringBefore("private fun ")
        assertTrue("and does not save its own over them", saved.indexOf("backup.unlessPut(store::load) {") in 0 until saved.indexOf("save("))
    }

    @Test
    fun `what follows a change on a screen follows the file's settings`() {
        val follow = own.getValue("Backups.kt").substringAfter("override suspend fun follow(").substringBefore("override suspend fun tellTrips(")
        assertTrue("learnSunPlace(app, thenWeather = true)" in follow)
        assertTrue("LockModeNotice.switched(app, before.lockMode, now.lockMode, KeepAliveGuide.lockListed())" in follow)
        assertTrue("withContext(Dispatchers.Main) { runCatching { followTrips(app, before, now) } }" in follow)
        assertFalse("nothing is thrown away for it", "applyKeepDays" in follow)
    }

    @Test
    fun `it waits for the projection, and asks nothing of it`() {
        val backups = own.getValue("Backups.kt")
        assertTrue("while (!projectionOff(app)) {" in backups)
        assertEquals(setOf("projection"), Regex("""\bProjectionService\.(\w+)""").findAll(own.values.joinToString("")).map { it.groupValues[1] }.toSet())
    }

    @Test
    fun `the log has a fixed word, or the name of a problem`() {
        val lines = own.values.flatMap { Regex("""RideDiagnostics\.(?:log|switchOn|switchOff)\((.*)\)""").findAll(it).map { line -> line.groupValues[1] } }
        assertEquals(setOf("\"backup\", text", "\"a backup switched the log on\"", "\"a backup switched it off\""), lines.toSet())
        val said = "log(if (end is BackupState.Failed) \"it did not go: \${end.problem}\" else \"ended: \${end.javaClass.simpleName}\")"
        assertTrue(said in own.getValue("BackupRunner.kt"))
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
        val listed = own.getValue("BackupChoices.kt")
        val choices = Regex("""(?m)^    var (\w+)""").findAll(source("trips/TripChoices.kt")).map { it.groupValues[1] }.toList()
        assertEquals(8, choices.size)
        for (choice in choices) assertTrue("$choice is not in the backup", "trips::$choice" in listed)
        assertTrue("trips::signs, devOnly = true" in listed)
        assertTrue("choicesOf(TripWatch.store(app).choices)" in own.getValue("BackupAndroid.kt"))
    }
}
