package com.reau.app.card

import android.content.Context
import android.net.Uri
import androidx.core.net.toUri
import com.reau.app.data.RideDiagnostics
import com.reau.app.service.ProjectionService
import com.reau.app.settings.REauSettings
import com.reau.app.settings.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * What the rider does with the wallpaper's gallery, at the moment he does it, off the main thread: the picture the system's picker gave is copied into the app's own folder (a new picture of the
 * gallery, [WallpaperStore]) and only when that worked is it kept and marked, so the one that was there stays if it did not and the rider is told why ([WallpaperNotice]); a picture of the gallery
 * is marked or not, looked at, removed; the slides' interval is chosen. Whatever changes, the wallpaper on the dash is drawn again at once ([ProjectionService.redrawCard]) and [changed] says the screen
 * is to read the settings again (what the gallery shows is read again by itself, [WallpaperChanges]).
 */
@Suppress("TooManyFunctions") // one small entry per thing the rider does with the gallery (pick, mark, look, remove, interval, reset) and one per step of each
class WallpaperIntake(private val context: Context, private val scope: CoroutineScope, private val changed: () -> Unit) {
    private val gallery get() = WallpaperImaging.galleryOf(context)

    /**
     * The picture at [uri], a picker's answer, taken now as a new picture of the gallery and the one looked at ([WallpaperGalleryState.adopted]): with none or one picture marked it is the only
     * one marked (it takes the place of the fixed picture); with two or more marked it joins the slides and the others stay marked. A picture that could not be taken changes no mark.
     */
    fun pick(uri: Uri) {
        scope.launch {
            val outcome = take { context.contentResolver.openInputStream(uri) }
            afterTaking(outcome)
        }
    }

    /** The picture [open] gives, taken into a folder of the gallery of its own: kept and marked if it worked, thrown away if not. */
    private fun take(open: () -> java.io.InputStream?): WallpaperStore.Outcome {
        val gallery = gallery
        val id = gallery.reserve()
        val outcome = WallpaperPick.importBounded(gallery.store(id), IMPORT_MS, open)
        if (outcome == WallpaperStore.Outcome.Done) gallery.adopt(id) else gallery.discard(id)
        return outcome
    }

    /** What the settings and the screen become after a picture was taken ([WallpaperPick.applied]); with the wallpaper on the dash, the new picture goes there now. */
    private fun afterTaking(outcome: WallpaperStore.Outcome) {
        // A later choice was made while this one was read: it speaks for itself, and nothing here touches the settings or the notice.
        if (outcome == WallpaperStore.Outcome.Superseded) return
        val settings = SettingsStore.open(context)
        val now = settings.load()
        val applied = WallpaperPick.applied(outcome, now.cardImage)
        if (applied.cardImage != now.cardImage) settings.save(now.copy(cardImage = applied.cardImage))
        applied.problem?.let(WallpaperNotice::raise) ?: WallpaperNotice.clear()
        if (outcome == WallpaperStore.Outcome.Done) ProjectionService.redrawCard(context)
        changed()
    }

    /**
     * An example takes its place in the gallery's folder the first time the rider marks or looks at it, like a photo of his own (so it can be adjusted). True when [entry] has its picture
     * kept; a failure is said to the rider and nothing is changed.
     */
    private fun kept(entry: String): Boolean {
        val gallery = gallery
        val store = gallery.store(entry)
        if (store.hasPicture()) return true
        val example = WallpaperExamples.ofEntry(entry)
        return example != null && when (val outcome = WallpaperPick.importBounded(store, IMPORT_MS) { context.resources.openRawResource(example.image) }) {
            WallpaperStore.Outcome.Done -> true
            WallpaperStore.Outcome.Superseded -> false
            WallpaperStore.Outcome.Replaced -> false
            is WallpaperStore.Outcome.Failed -> false.also { WallpaperNotice.raise(outcome.problem) }
        }
    }

    /** The rider marked [entry], or took its mark off: with a mark at least the wallpaper is the gallery's, with none it is the default picture. */
    fun toggle(entry: String) {
        scope.launch {
            val gallery = gallery
            if (entry !in gallery.state().marked && !kept(entry)) return@launch changed()
            WallpaperNotice.clear()
            settle(gallery.update { it.toggled(entry) })
        }
    }

    /** The rider looked at [entry]: the preview shows it and "Ajustar a imagem" is for it. */
    fun focus(entry: String) {
        scope.launch {
            if (kept(entry)) gallery.update { it.focused(entry) }
            changed()
        }
    }

    /** The rider's own picture [entry] is removed from the gallery and from the phone. */
    fun delete(entry: String) {
        scope.launch { settle(gallery.delete(entry)) }
    }

    /** The slides' [interval]: the dash reads it by itself the next time it looks at the gallery. */
    fun interval(interval: SlideInterval) {
        scope.launch {
            gallery.update { it.withInterval(interval) }
            changed()
        }
    }

    /** The gallery [after] a change reaches the settings and the dash. */
    private fun settle(after: WallpaperGalleryState) {
        val settings = SettingsStore.open(context)
        val now = settings.load()
        val next = cardImageFor(after.marked.isNotEmpty(), now.cardImage)
        if (next != now.cardImage) settings.save(now.copy(cardImage = next))
        ProjectionService.redrawCard(context)
        changed()
    }

    /**
     * A picture chosen before the copy was kept is taken once, if its address still opens; else the default one is back and the rider is told ([WallpaperMigration]). A picture of an earlier
     * version kept as a single copy is moved into the gallery by the gallery itself, when it is first read here; with the default picture chosen no picture stays marked.
     */
    fun migrate() {
        scope.launch {
            val settings = SettingsStore.open(context)
            val gallery = gallery
            val before = settings.load().cardImage
            if (before == REauSettings.DEFAULT_CARD && gallery.state().marked.isNotEmpty()) gallery.update { it.unmarkedAll() }
            val result = WallpaperMigration.run(before) { address -> take { context.contentResolver.openInputStream(address.toUri()) } } ?: return@launch
            // Read again: the rider may have changed other settings while the picture was being taken.
            val fresh = settings.load()
            if (fresh.cardImage == before) settings.save(fresh.copy(cardImage = result.cardImage))
            result.problem?.let(WallpaperNotice::raise)
            val said = if (result.problem == null) "was carried over to the copy" else "could not be carried over: ${result.problem}"
            RideDiagnostics.log("wallpaper", "the picture of an earlier version $said")
            changed()
        }
    }

    /** "Voltar ao padrão": no picture of the gallery is marked (the pictures stay in it, the rider removes them one by one) and what was said goes with it. */
    fun reset() {
        WallpaperNotice.clear()
        scope.launch {
            gallery.update { it.unmarkedAll() }
            ProjectionService.redrawCard(context)
        }
    }

    private companion object {
        /** The longest the system's picker answer is waited for while it is copied and decoded; a provider (a cloud gallery) that stalls ends the choice there. */
        const val IMPORT_MS = 60_000L
    }
}
