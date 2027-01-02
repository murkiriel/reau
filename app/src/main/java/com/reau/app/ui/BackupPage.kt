package com.reau.app.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.reau.app.Live
import com.reau.app.R
import com.reau.app.backup.BackupCounts
import com.reau.app.backup.BackupState
import com.reau.app.backup.Backups
import com.reau.app.service.Phase
import com.reau.app.settings.AppPermissions
import com.reau.app.ui.components.NavRow
import com.reau.app.ui.components.SettingsGroup
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

// "Backup": the way to it, its page, and what is over every other screen while a file is being put in place.

@Composable
internal fun BackupGroup(onOpen: () -> Unit) {
    SettingsGroup(R.drawable.ic_ms_folder_managed, stringResource(R.string.backup_title), listOf({
        NavRow(stringResource(R.string.backup_row), onOpen, "open_backup", sub = stringResource(R.string.backup_row_sub))
    }), tag = "group_backup")
}

/**
 * [under], all the screens of REau, or the backup alone in their place while it has the whole screen ([backupTakesScreen]): nothing else is there to be touched then, no Ligar and no setting. [onPut] is told that other
 * settings are in place, for the permissions to be looked at again. Over the other screens goes only what did not go, with the page of it not open ([onPage]).
 */
@Composable
internal fun BackupOver(live: Live, onPage: Boolean, onPut: () -> Unit, under: @Composable () -> Unit) {
    val now = Backups.state.collectAsStateWithLifecycle()
    val over by remember { derivedStateOf { backupTakesScreen(now.value) } }
    if (over) {
        BackupAlone(live, now.value, onPut)
    } else {
        under()
        BackupMissed(onPage, isOn(live))
    }
}

private fun isOn(live: Live): Boolean = live.projection.phase != Phase.STOPPED || live.projection.stopping

/** Back while the backup has the whole screen: always heard here, or Android would take REau from the front, and maybe end it, with a file half put in place. */
@Composable
internal fun BackupAloneBack(state: BackupState, close: () -> Unit) = BackHandler { if (backupBack(state) == BackupBack.CLOSE) close() }

@Composable
private fun BackupAlone(live: Live, state: BackupState, onPut: () -> Unit) {
    val result = (state as? BackupState.Applied)?.result
    LaunchedEffect(result) {
        if (result == null) return@LaunchedEffect
        onPut()
        if (BackupRemake.shared.due(result)) live.activity.recreate()
    }
    // The ones that the settings in use need and this phone has not allowed, asked for as the permissions page does.
    val settings = live.settings
    val lacking = AppPermissions.askAll(live.permissionRows(), Build.VERSION.SDK_INT, settings.useLocation, AppPermissions.functionsOf(settings))
    val close = { Backups.close(live.activity) }
    BackupAloneBack(state, close)
    BackupScreen(
        BackupUi(state, asks = lacking.isNotEmpty()), BackupActions(onBack = close, onClose = close, onAllow = { live.activity.askRuntime(lacking) }),
    )
}

/** The page, from Ajustes. What goes on does so also with it left, and is as it was when it is come back to. */
@Composable
internal fun BackupPage(live: Live, onLeave: () -> Unit) {
    val context = LocalContext.current
    val state by Backups.state.collectAsStateWithLifecycle()
    val work = rememberBackupWork()
    val idle = state == BackupState.Idle
    val here by produceState<BackupCounts?>(null, idle) {
        if (idle || value == null) value = withContext(Dispatchers.IO) { runCatching { BackupCounts.of(context) }.getOrNull() } ?: value
    }
    val on = isOn(live)
    // What a backup takes longest in before its first trip, while the rider reads the page: one asked for meanwhile goes on from there.
    LaunchedEffect(on, idle) {
        if (!on && idle) withContext(Dispatchers.IO) { runCatching { BackupCounts.ready(context) { ensureActive() } } }
    }
    val save = rememberLauncherForActivityResult(NewBackup) { place -> if (place != null) work.ask(BackupAsk.SAVE, place) }
    val bring = rememberLauncherForActivityResult(OldBackup) { place -> if (place != null) work.ask(BackupAsk.BRING, place) }
    val close = {
        work.over()
        Backups.close(context)
    }
    val cancel = {
        work.over()
        Backups.cancel()
    }
    val back = {
        when (backupBack(state)) {
            BackupBack.LEAVE -> onLeave()
            BackupBack.CANCEL -> cancel()
            BackupBack.CLOSE -> close()
            BackupBack.STAY -> Unit
        }
    }
    BackHandler(onBack = back)
    BackupScreen(
        BackupUi(state, here, on, work.cut.takeIf { idle }),
        BackupActions(
            onBack = back, onCancel = cancel, onClose = close, onYes = { Backups.apply(context) },
            // A phone with no page to pick a file in throws.
            onSave = { if (runCatching { save.launch(backupFileName(LocalDateTime.now())) }.isFailure) say(context, R.string.backup_not_saved) },
            onBring = { if (runCatching { bring.launch(arrayOf("*/*")) }.isFailure) say(context, R.string.backup_not_opened) },
        ),
    )
}

/** The name that the file is offered with, the same in every language. */
internal fun backupFileName(now: LocalDateTime): String = "REau backup ${NAMED.format(now)}.zip"

private val NAMED = DateTimeFormatter.ofPattern("yyyy-MM-dd HH'h'mm", Locale.ROOT)

private fun say(context: Context, text: Int) = Toast.makeText(context, text, Toast.LENGTH_LONG).show()

/** What was asked for with a file picked. It is kept with the screen, so that it is done once, also when Android ends REau while the rider picks the file, and so that what REau ended in the middle of is said. */
internal class BackupWork(val ask: (BackupAsk, Uri) -> Unit, val over: () -> Unit, val cut: BackupAsk?)

@Composable
private fun rememberBackupWork(): BackupWork {
    val context = LocalContext.current
    var place by rememberSaveable { mutableStateOf<Uri?>(null) }
    var what by rememberSaveable { mutableStateOf<BackupAsk?>(null) }
    var cut by remember { mutableStateOf(what.takeIf { backupIsCut(it, place != null, Backups.state.value, Backups.saveCut) }) }
    LaunchedEffect(place) {
        val file = place ?: return@LaunchedEffect
        val began = beginWhenFree({ Backups.state.value == BackupState.Idle }) {
            if (what == BackupAsk.SAVE) Backups.export(context, file) else Backups.read(context, file)
        }
        // What is being done instead says so itself.
        if (!began) cut = what.takeIf { Backups.state.value == BackupState.Idle }
        place = null
    }
    return BackupWork(
        ask = { asked, file ->
            cut = null
            what = asked
            place = file
        },
        over = {
            cut = null
            what = null
            place = null
        },
        cut = cut,
    )
}

/**
 * Has [begin] begin, which gives false while another step is being done: with nothing on show ([free]) that is the tidying up of REau's start, and is waited for. False when it did not begin.
 */
internal suspend fun beginWhenFree(free: () -> Boolean, againMs: Long = AGAIN_MS, begin: () -> Boolean): Boolean {
    var tries = TRIES
    while (!begin()) {
        if (--tries == 0 || !free()) return false
        delay(againMs)
    }
    return true
}

private const val TRIES = 40
private const val AGAIN_MS = 250L

/** Android's page to pick where the file goes, given the name that it is to have. It needs no permission: REau may write in the file that the rider made there, and sees nothing else. */
private object NewBackup : ActivityResultContracts.CreateDocument("application/zip") {
    override fun createIntent(context: Context, input: String): Intent = super.createIntent(context, input).addCategory(Intent.CATEGORY_OPENABLE)
}

/** Android's page to pick a file that is there. All of them can be picked, since not every app that keeps files says that a zip is one: what is no backup is said to be none. */
private object OldBackup : ActivityResultContracts.OpenDocument() {
    override fun createIntent(context: Context, input: Array<String>): Intent = super.createIntent(context, input).addCategory(Intent.CATEGORY_OPENABLE)
}
