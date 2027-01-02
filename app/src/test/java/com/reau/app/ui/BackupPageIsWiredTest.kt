package com.reau.app.ui

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What only the text of the code can say of the page "Backup": who opens it, what it holds back, and what it never says. */
class BackupPageIsWiredTest {
    private val main = File("src/main/java/com/reau/app")
    private fun source(path: String) = File(main, path).readText()
    private val page = source("ui/BackupPage.kt")
    private val own = listOf("BackupPage", "BackupScreen", "BackupParts", "BackupDrawing", "BackupLook", "BackupHold", "BackupMissed").associateWith { source("ui/$it.kt") }

    @Test
    fun `Ajustes opens it, and back goes to them`() {
        assertTrue("SettingsSection.BACKUP -> BackupGroup(onOpenBackup)" in source("ui/SettingsScreen.kt"))
        val screens = source("MainScreens.kt")
        assertTrue("onOpenBackup = { nav.page = SettingsPage.BACKUP }" in screens)
        assertTrue("page == SettingsPage.BACKUP) {\n        com.reau.app.ui.BackupPage(live) { nav.page = SettingsPage.NONE }" in screens)
    }

    @Test
    fun `no Ligar begins while a backup is being put in place, from wherever it is asked`() {
        val activity = source("MainActivity.kt")
        assertTrue("if (com.reau.app.ui.LigarHold.now()) ran() else com.reau.app.ui.PanelAsk.start(" in activity)
        val service = source("service/ProjectionService.kt")
        for (start in listOf("fun start(", "fun startCard(")) {
            val first = service.substringAfter("        $start" + "context: Context) {\n").lineSequence().first().trim()
            assertEquals(start, "if (com.reau.app.ui.LigarHold.now()) return", first)
        }
        assertTrue("fun now(): Boolean = Backups.busy.value" in own.getValue("BackupHold"))
        // No other way to the service's start than those two.
        val others = main.walkTopDown().filter { it.isFile && "startForegroundService(" in it.readText() }.map { it.name }.toList()
        assertEquals(listOf("ProjectionService.kt"), others)
    }

    @Test
    fun `no change of the settings is saved meanwhile, and no question about them is on the screen`() {
        val activity = source("MainActivity.kt")
        val saved = activity.substringAfter("private fun saved(").substringBefore("private fun ")
        assertTrue("if (com.reau.app.backup.Backups.busy.value) store.load() else backup.unlessPut(store::load) {" in saved)
        assertTrue("val kind = pending.takeUnless { com.reau.app.ui.LigarHold.asks() }" in activity)
        val asked = source("ui/PanelTypeUi.kt").substringAfter("internal fun PanelAskHost(")
        assertTrue(asked.indexOf("if (LigarHold.asks()) return") in 0 until asked.indexOf("PanelChoiceDialog("))
    }

    @Test
    fun `it takes the place of every other screen, a file that was opened too`() {
        val activity = source("MainActivity.kt")
        val over = activity.substringAfter("com.reau.app.ui.BackupOver(live, nav.page == SettingsPage.BACKUP, { permissionRows = PermissionRows.read(this) }) {").substringBefore("\n                }\n")
        assertTrue("TripOpenOver(" in over && "Screens(nav, live)" in over)
        assertTrue("the others are not drawn under it", "    if (over) {\n        BackupAlone(live, now.value, onPut)\n    } else {\n        under()\n        BackupMissed(onPage, isOn(live))\n    }\n" in page)
        assertEquals(1, Regex("""\bunder\(\)""").findAll(page).count())
    }

    @Test
    fun `nothing is put in place before the rider has seen what the file has and said yes`() {
        assertEquals(1, Regex("""Backups\.apply\(""").findAll(page).count())
        assertTrue("onYes = { Backups.apply(context) }" in page)
        val screen = own.getValue("BackupScreen")
        assertEquals("one button, on what the file has", 1, Regex("""actions\.onYes""").findAll(screen).count())
        val found = screen.substringAfter("private fun Found(").substringBefore("/** What came of it")
        val yes = found.indexOf("actions.onYes")
        for (said in listOf("R.string.backup_changes", "if (summary.turnsTripsOn) BackupNote(stringResource(R.string.backup_trips_on)", "backupMade(summary)", "backup_photos_left")) {
            assertTrue(said, found.indexOf(said) in 0 until yes)
        }
        assertTrue("no is the closing, which changes nothing", "\"backup_no\", actions.onClose)" in found)
    }

    @Test
    fun `with the projection on it says to turn it off, and the buttons do nothing`() {
        assertTrue("isOn(live: Live): Boolean = live.projection.phase != Phase.STOPPED || live.projection.stopping\n" in page)
        assertTrue("    val on = isOn(live)\n" in page && "BackupUi(state, here, on, " in page)
        val screen = own.getValue("BackupScreen")
        assertTrue("if (ui.on) OffFirst()\n            BackupTiles(backupTiles(actions.onSave, actions.onBring), enabled = !ui.on)" in screen)
        assertTrue("the yes too", "actions.onYes, Modifier" in screen && "        enabled = !on, iconSize" in screen.substringAfter("actions.onYes"))
    }

    @Test
    fun `after it the permissions are asked for by the way there is, and the screens made again for the language`() {
        assertTrue("        onPut()\n        if (BackupRemake.shared.due(result)) live.activity.recreate()\n" in page)
        assertTrue("onAllow = { live.activity.askRuntime(lacking) }" in page)
        assertTrue("AppPermissions.askAll(live.permissionRows(), Build.VERSION.SDK_INT, settings.useLocation, AppPermissions.functionsOf(settings))" in page)
    }

    @Test
    fun `back is always heard while the backup has the whole screen, and only its end is closed by it`() {
        assertTrue("fun BackupAloneBack(state: BackupState, close: () -> Unit) = BackHandler { if (backupBack(state) == BackupBack.CLOSE) close() }" in page)
        assertTrue("    BackupAloneBack(state, close)\n" in page.substringAfter("private fun BackupAlone("))
        assertFalse("none that is ever off", "BackHandler(enabled" in page)
    }

    @Test
    fun `the screen stays on, and the rider is asked to keep REau open`() {
        val screen = own.getValue("BackupScreen")
        assertTrue("if (backupAwake(ui.state)) Modifier.fillMaxSize().keepScreenOn() else Modifier.fillMaxSize()" in screen)
        assertTrue("    if (backupAwake(ui.state)) BackupNote(stringResource(R.string.backup_stay), \"backup_stay\")\n" in screen)
    }

    @Test
    fun `one that REau ended in the middle of making is looked for at the start, and kept out of what goes to another phone`() {
        val backups = source("backup/Backups.kt")
        assertTrue("        saveCut = BackupMark.of(app).isThere\n" in backups.substringAfter("fun atStart(").substringBefore("/**"))
        assertTrue("|| world.post.isThere || world.saving.isThere) runner.start(world, found)" in backups)
        assertTrue("File(app.noBackupFilesDir, " in source("backup/BackupMark.kt"))
        assertTrue("backupIsCut(it, place != null, Backups.state.value, Backups.saveCut)" in page)
    }

    @Test
    fun `the prints are worked out ahead with the projection off, and a bar with no count is REau's own`() {
        assertTrue("        if (!on && idle) withContext(Dispatchers.IO) { runCatching { BackupCounts.ready(context) { ensureActive() } } }\n" in page)
        val parts = own.getValue("BackupParts")
        assertTrue("CalmBar(Modifier" in parts && "if (ui.prepares) Text(stringResource(R.string.headline_preparing)" in parts)
        assertFalse("Android's goes at every frame", "LinearProgressIndicator(Modifier" in parts)
        assertTrue("rememberCalmLoop(" in source("ui/CalmBar.kt"))
    }

    @Test
    fun `what was asked for is kept with the screen until it begins`() {
        assertTrue("var place by rememberSaveable" in page && "var what by rememberSaveable" in page)
        val work = page.substringAfter("private fun rememberBackupWork()").substringBefore("/**")
        assertTrue(work.indexOf("beginWhenFree(") in 0 until work.indexOf("        place = null\n"))
    }

    @Test
    fun `it asks Android for no permission of its own, and writes nothing of the file anywhere`() {
        assertTrue("CreateDocument(\"application/zip\")" in page && "OpenDocument()" in page)
        for ((name, code) in own) {
            assertFalse(name, Regex("""takePersistable|Log\.|println|nickname|lastPathSegment|java\.net\.|requestPermission""").containsMatchIn(code.replace("RideDiagnostics", "")))
        }
        assertEquals(1, own.values.sumOf { Regex("""RideDiagnostics\.log\(""").findAll(it).count() })
    }
}
