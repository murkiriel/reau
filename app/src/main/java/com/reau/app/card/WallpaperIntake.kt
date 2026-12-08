package com.reau.app.card

import android.content.Context
import android.net.Uri
import androidx.core.net.toUri
import com.reau.app.data.RideDiagnostics
import com.reau.app.settings.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * The rider's choice of the wallpaper picture, at the moment it is made: the picture the system's picker gave is copied into the app's own folder ([WallpaperStore]) off the main thread,
 * and only when that worked do the settings point at it. The one that was kept before stays if it did not, and the rider is told why ([WallpaperNotice]). [changed] says the screen
 * is to read the settings again.
 */
class WallpaperIntake(private val context: Context, private val scope: CoroutineScope, private val changed: () -> Unit) {
    /** The picture at [uri], a picker's answer, taken now. */
    fun pick(uri: Uri) {
        scope.launch {
            val store = WallpaperImaging.storeOf(context)
            val outcome = WallpaperPick.importBounded(store, IMPORT_MS) { context.contentResolver.openInputStream(uri) }
            // A later choice was made while this one was read: it speaks for itself, and nothing here touches the settings or the notice.
            if (outcome == WallpaperStore.Outcome.Superseded) return@launch
            val settings = SettingsStore.open(context)
            val now = settings.load()
            val applied = WallpaperPick.applied(outcome, now.cardImage)
            if (applied.cardImage != now.cardImage) settings.save(now.copy(cardImage = applied.cardImage))
            applied.problem?.let(WallpaperNotice::raise) ?: WallpaperNotice.clear()
            // With the wallpaper on the dash, the new picture goes there now.
            if (outcome == WallpaperStore.Outcome.Done) com.reau.app.service.ProjectionService.redrawCard(context)
            changed()
        }
    }

    /** The built-in [example] taken as the rider's picture, whole as it is: like a photo of his own, it is copied, and the editor can adjust it. */
    fun pickExample(example: WallpaperExamples.Example) {
        scope.launch {
            val store = WallpaperImaging.storeOf(context)
            val outcome = WallpaperPick.importBounded(store, IMPORT_MS) { context.resources.openRawResource(example.image) }
            if (outcome == WallpaperStore.Outcome.Superseded) return@launch
            val settings = SettingsStore.open(context)
            val now = settings.load()
            val applied = WallpaperPick.applied(outcome, now.cardImage)
            if (applied.cardImage != now.cardImage) settings.save(now.copy(cardImage = applied.cardImage))
            applied.problem?.let(WallpaperNotice::raise) ?: WallpaperNotice.clear()
            // With the wallpaper on the dash, the example goes there now.
            if (outcome == WallpaperStore.Outcome.Done) com.reau.app.service.ProjectionService.redrawCard(context)
            changed()
        }
    }

    /** A picture chosen before the copy was kept is taken once, if its address still opens; else the default one is back and the rider is told ([WallpaperMigration]). */
    fun migrate() {
        scope.launch {
            val settings = SettingsStore.open(context)
            val before = settings.load().cardImage
            val result = WallpaperMigration.run(before) { address ->
                WallpaperPick.importBounded(WallpaperImaging.storeOf(context), IMPORT_MS) { context.contentResolver.openInputStream(address.toUri()) }
            } ?: return@launch
            // Read again: the rider may have changed other settings while the picture was being taken.
            val fresh = settings.load()
            if (fresh.cardImage == before) settings.save(fresh.copy(cardImage = result.cardImage))
            result.problem?.let(WallpaperNotice::raise)
            val said = if (result.problem == null) "was carried over to the copy" else "could not be carried over: ${result.problem}"
            RideDiagnostics.log("wallpaper", "the picture of an earlier version $said")
            changed()
        }
    }

    /** "Voltar ao padrão": the kept copy goes (nothing of the rider's picture stays on the phone) and what was said goes with it. */
    fun reset() {
        WallpaperNotice.clear()
        scope.launch {
            WallpaperImaging.storeOf(context).clear()
            com.reau.app.service.ProjectionService.redrawCard(context)
        }
    }

    private companion object {
        /** The longest the system's picker answer is waited for while it is copied and decoded; a provider (a cloud gallery) that stalls ends the choice there. */
        const val IMPORT_MS = 60_000L
    }
}
