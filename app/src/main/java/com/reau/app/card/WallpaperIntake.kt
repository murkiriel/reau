package com.reau.app.card

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.net.toUri
import com.reau.app.card.motion.MotionCut
import com.reau.app.data.RideDiagnostics
import com.reau.app.service.ProjectionService
import com.reau.app.settings.REauSettings
import com.reau.app.settings.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.io.IOException

/**
 * What the rider does with the wallpaper's gallery, at the moment he does it, off the main thread: the picture the system's picker gave is copied into the app's own folder (a new picture of the
 * gallery, [WallpaperStore]) and only when that worked is it kept and marked, so the one that was there stays if it did not and the rider is told why ([WallpaperNotice]); a picture of the gallery
 * is marked or not, looked at, removed; the slides' interval is chosen. Whatever changes, the wallpaper on the dash is drawn again at once ([ProjectionService.redrawCard]) and [changed] says the screen
 * is to read the settings again (what the gallery shows is read again by itself, [WallpaperChanges]). A gallery whose file cannot be written (a phone with no room left) keeps everything as it was,
 * marks and settings alike, and the rider is told ([WallpaperProblem.NO_ROOM] for a picture, [WallpaperProblem.CHANGE_NOT_SAVED] for the rest); the app never falls for it ([writtenOrNull]).
 */
// One small entry per thing the rider does with the gallery (pick, mark, look, remove, cut again, interval, reset) and one per step of each; the arguments are the phone's parts, or the test's.
@Suppress("TooManyFunctions", "LongParameterList")
class WallpaperIntake(
    private val context: Context,
    private val scope: CoroutineScope,
    private val galleryOf: () -> WallpaperGallery = { WallpaperImaging.galleryOf(context) },
    private val gate: WallpaperMigrationGate = WallpaperMigrationGate.ofThisRun,
    private val openOld: (address: String) -> java.io.InputStream? = { context.contentResolver.openInputStream(it.toUri()) },
    private val release: (address: String) -> Unit = { address ->
        // Not every provider gave a lasting permission: there may be none to give back.
        runCatching { context.contentResolver.releasePersistableUriPermission(address.toUri(), Intent.FLAG_GRANT_READ_URI_PERMISSION) }
    },
    private val changed: () -> Unit,
) {
    private val gallery get() = galleryOf()

    /**
     * The picture at [uri], a picker's answer, taken now as a new picture of the gallery and the one looked at ([WallpaperGalleryState.adopted]): with none or one picture marked it is the only
     * one marked (it takes the place of the fixed picture); with two or more marked it joins the slides and the others stay marked. A picture that could not be taken changes no mark.
     * A moving one only waits for its cut ([confirmCut]) and is in the gallery from then on.
     */
    fun pick(uri: Uri) = pickFrom(uri.toString()) { context.contentResolver.openInputStream(uri) }

    /** [pick] of what [open] reads, whose [address] is kept only with a moving picture; a permission to read it that nothing ends up using is given back. */
    internal fun pickFrom(address: String, open: () -> java.io.InputStream?) {
        // Taken at once, so that a conversion still under way is given up by this choice.
        val ticket = WallpaperConversion.begin()
        WallpaperHeld.hold(address)
        scope.launch {
            try {
                afterTaking(take(ticket = ticket, toCut = { offer(it.copy(address = address)) }, open = open))
            } finally {
                ticket.end()
                WallpaperHeld.done(address)
                letGo(address)
            }
        }
    }

    /**
     * "Ajustar o vídeo": the original of the moving picture [entry] is copied again, into a folder of its own, and waits for its cut with what was chosen the last time; [confirmCut] then puts
     * it in the place of [entry], which stays as it is until then. An original that does not open any more, or one whose address was never kept, is said ([WallpaperProblem.ORIGINAL_GONE]).
     */
    fun recut(entry: String) {
        scope.launch {
            val before = gallery.store(entry).source()
            val address = before?.address
            if (address == null) {
                WallpaperNotice.raise(WallpaperProblem.ORIGINAL_GONE)
                return@launch changed()
            }
            val ticket = WallpaperConversion.begin()
            WallpaperHeld.hold(address)
            try {
                val cut = { pending: PendingCut -> offer(pending.copy(address = address, before = before, replaces = entry)) }
                val outcome = take(ticket = ticket, toCut = cut, still = false) { openOld(address) }
                afterTaking(ofOriginal(outcome))
            } finally {
                ticket.end()
                WallpaperHeld.done(address)
                letGo(address)
            }
        }
    }

    // What could not be opened or read of an original is that the original is gone.
    private fun ofOriginal(outcome: WallpaperStore.Outcome): WallpaperStore.Outcome {
        val problem = (outcome as? WallpaperStore.Outcome.Failed)?.problem
        val gone = problem == WallpaperProblem.NOT_READABLE || problem == WallpaperProblem.NO_ACCESS
        return if (gone) WallpaperStore.Outcome.Failed(WallpaperProblem.ORIGINAL_GONE) else outcome
    }

    private fun offer(cut: PendingCut) {
        WallpaperCutting.offer(cut)?.let {
            gallery.discard(it.id)
            letGo(it.address)
        }
    }

    /** The permission to read [address] is given back once nothing uses it: no picture of the gallery, no cut waiting, no copy under way. */
    private fun letGo(address: String?) {
        if (address == null || WallpaperHeld.holds(address) || WallpaperCutting.pending.value?.address == address) return
        if (address !in gallery.sourceAddresses()) release(address)
    }

    /**
     * The waiting moving picture becomes a picture of the gallery: the piece [cut] of it, framed as [params] say, kept and marked as a photo chosen is. Given up on the way, it goes on waiting;
     * one that cannot be converted goes, and the rider is told why.
     */
    fun confirmCut(cut: MotionCut, params: WallpaperParams) {
        val pending = WallpaperCutting.pending.value ?: return
        val ticket = WallpaperConversion.begin()
        ticket.moving()
        scope.launch {
            try {
                converted(pending, cut, params, ticket)
            } finally {
                ticket.end()
            }
        }
    }

    private fun converted(pending: PendingCut, cut: MotionCut, params: WallpaperParams, ticket: WallpaperConversion.Ticket) {
        val gallery = gallery
        val outcome = WallpaperPick.convertBounded(gallery.store(pending.id), cut, params, ticket, address = pending.address)
        val done = outcome == WallpaperStore.Outcome.Done
        // Given up while it was converted: it goes on waiting. One that was done all the same is kept.
        if (!done && (ticket.cancelled || outcome == WallpaperStore.Outcome.Superseded)) return
        if (WallpaperCutting.close(pending)) {
            keepCut(pending, outcome)
            // Kept all the same; said after the notices of the keeping are cleared.
            if (done && ticket.shorter) WallpaperNotice.raise(WallpaperProblem.CUT_SHORTER)
        } else {
            gallery.discard(pending.id)
            letGo(pending.address)
        }
    }

    // The converted picture enters the gallery: in the place of the one it was cut again from, or as one just taken.
    private fun keepCut(pending: PendingCut, outcome: WallpaperStore.Outcome) {
        val gallery = gallery
        val done = outcome == WallpaperStore.Outcome.Done
        var replacement: WallpaperGallery.Replacement? = null
        val after = if (done) {
            writtenOrNull {
                pending.replaces?.let { old -> gallery.replace(old, pending.id).also { replacement = it }.state } ?: gallery.adopt(pending.id)
            }
        } else {
            null
        }
        val kept = if (done && after == null) WallpaperStore.Outcome.Failed(WallpaperProblem.NO_ROOM) else outcome
        if (kept != WallpaperStore.Outcome.Done) gallery.discard(pending.id)
        letGo(pending.address)
        val replaced = replacement?.takeIf { it.inPlace } ?: return afterTaking(kept)
        // In the place of the one before: the marks are what they were, and so is what the wallpaper shows.
        WallpaperNotice.clear()
        settle(replaced.state)
    }

    /** The rider went back from the cut: the conversion stops and the copy goes. */
    fun discardCut() {
        WallpaperConversion.cancel()
        val pending = WallpaperCutting.take() ?: return
        scope.launch {
            gallery.discard(pending.id)
            letGo(pending.address)
            changed()
        }
    }

    /**
     * The picture [open] gives, taken into a folder of the gallery of its own: kept and marked if it worked and it is still [wanted], thrown away if not. A moving one stays in its folder,
     * not in the gallery yet, and is handed to [toCut]; with nobody to cut it, it is thrown away as one that cannot be taken.
     */
    internal fun take(
        wanted: (WallpaperGalleryState) -> Boolean = { true }, ticket: WallpaperConversion.Ticket? = null, toCut: ((PendingCut) -> Unit)? = null,
        /** Whether a still picture is taken: false when an original is read again, which is to be a moving one. */
        still: Boolean = true,
        /** Whether a GIF, WebP or PNG that moves is kept as its first picture ([WallpaperStore.import]): only when an earlier version's picture is carried over. */
        animatedAsStill: Boolean = false,
        open: () -> java.io.InputStream?,
    ): WallpaperStore.Outcome {
        val gallery = gallery
        val noRoom = WallpaperStore.Outcome.Failed(WallpaperProblem.NO_ROOM)
        val id = writtenOrNull { gallery.reserve() } ?: return noRoom
        val taken = WallpaperPick.importBounded(gallery.store(id), IMPORT_MS, ticket ?: ImportWatch.NONE, animatedAsStill = animatedAsStill, open = open)
        // A moving picture given up by the rider says nothing, however it ended.
        val givenUp = { ticket != null && ticket.cancelled && ticket.moved }
        val outcome = outcomeOf(taken, givenUp(), still)
        val moving = outcome as? WallpaperStore.Outcome.NeedsCut
        val after = if (outcome == WallpaperStore.Outcome.Done) writtenOrNull { gallery.adopt(id) { !givenUp() && wanted(it) } } else null
        val kept = when {
            // A moving one waits in its folder for its cut, not in the gallery yet.
            moving != null && toCut != null -> outcome.also { toCut(PendingCut(id, moving.probe)) }
            moving != null -> WallpaperStore.Outcome.Failed(WallpaperProblem.UNSUPPORTED)
            outcome != WallpaperStore.Outcome.Done -> outcome
            after == null -> noRoom
            id !in after.users -> WallpaperStore.Outcome.Superseded
            else -> outcome
        }
        if (kept != WallpaperStore.Outcome.Done && kept !is WallpaperStore.Outcome.NeedsCut) gallery.discard(id)
        return kept
    }

    // A moving picture given up says nothing; a still one where an original was read again means the original is gone.
    private fun outcomeOf(taken: WallpaperStore.Outcome, givenUp: Boolean, still: Boolean): WallpaperStore.Outcome = when {
        taken != WallpaperStore.Outcome.Done && givenUp -> WallpaperStore.Outcome.Superseded
        taken == WallpaperStore.Outcome.Done && !still -> WallpaperStore.Outcome.Failed(WallpaperProblem.ORIGINAL_GONE)
        else -> taken
    }

    /** What the settings and the screen become after a picture was taken ([WallpaperPick.applied]); with the wallpaper on the dash, the new picture goes there now. */
    private fun afterTaking(outcome: WallpaperStore.Outcome) {
        // A later choice was made while this one was read: it speaks for itself, and nothing here touches the settings or the notice.
        if (outcome == WallpaperStore.Outcome.Superseded) return
        val settings = SettingsStore.open(context)
        val applied = synchronized(CARD_LOCK) {
            val now = settings.load()
            WallpaperPick.applied(outcome, now.cardImage).also { if (it.cardImage != now.cardImage) settings.save(now.copy(cardImage = it.cardImage)) }
        }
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
            // The examples are still pictures.
            is WallpaperStore.Outcome.NeedsCut -> false
        }
    }

    /** The rider marked [entry], or took its mark off: with a mark at least the wallpaper is the gallery's, with none it is the default picture. */
    fun toggle(entry: String) {
        scope.launch {
            val gallery = gallery
            if (entry !in gallery.state().marked && !kept(entry)) return@launch changed()
            WallpaperNotice.clear()
            settle(writtenOrNull { gallery.update { it.toggled(entry) } } ?: return@launch refused())
        }
    }

    /** The rider looked at [entry]: the preview shows it and "Ajustar a imagem" is for it. */
    fun focus(entry: String) {
        scope.launch {
            if (kept(entry)) writtenOrNull { gallery.update { it.focused(entry) } } ?: return@launch refused()
            changed()
        }
    }

    /** The rider's own picture [entry] is removed from the gallery and from the phone. */
    fun delete(entry: String) {
        scope.launch {
            val address = gallery.store(entry).source()?.address
            val after = gallery.delete(entry)
            letGo(address)
            settle(after)
        }
    }

    /** The slides' [interval]: the dash reads it by itself the next time it looks at the gallery. */
    fun interval(interval: SlideInterval) {
        scope.launch {
            writtenOrNull { gallery.update { it.withInterval(interval) } } ?: return@launch refused()
            changed()
        }
    }

    /** A change of the gallery could not be written: nothing of it was made, the rider is told and the screen reads again what is there. */
    private fun refused() {
        WallpaperNotice.raise(WallpaperProblem.CHANGE_NOT_SAVED)
        changed()
    }

    /** The gallery [after] a change reaches the settings and the dash. */
    private fun settle(after: WallpaperGalleryState) {
        val settings = SettingsStore.open(context)
        synchronized(CARD_LOCK) {
            val now = settings.load()
            val next = cardImageFor(after.marked.isNotEmpty(), now.cardImage)
            if (next != now.cardImage) settings.save(now.copy(cardImage = next))
        }
        ProjectionService.redrawCard(context)
        changed()
    }

    /**
     * A picture chosen before the copy was kept is taken once, if its address still opens; else the default one is back and the rider is told ([WallpaperMigration]). A picture of an earlier
     * version kept as a single copy is moved into the gallery by the gallery itself, when it is first read here; with the default picture chosen no picture stays marked.
     * What the rider picks, marks or resets while the picture is being read wins: the picture that comes later is not marked and the setting stays his.
     * One at a time: a screen turned while the picture is being taken does not take it a second time, and is told when it is done ([WallpaperMigrationGate]).
     */
    fun migrate() {
        scope.launch { gate.once(changed) { migrateNow() } }
    }

    private fun migrateNow() {
        val settings = SettingsStore.open(context)
        val gallery = gallery
        gallery.sweep()
        val before = settings.load().cardImage
        if (before == REauSettings.DEFAULT_CARD && gallery.state().marked.isNotEmpty()) writtenOrNull { gallery.update { it.unmarkedAll() } }
        val told = WallpaperMigrationTold.open(context)
        val marks = gallery.state().marked
        val untouched = { state: WallpaperGalleryState -> state.marked == marks && settings.load().cardImage == before }
        val result = WallpaperMigration.run(before, told::lastTry) { address -> take(untouched, animatedAsStill = true) { openOld(address) } } ?: return
        // Read again: the rider may have changed other settings while the picture was being taken; this one, and then it is his and there is nothing to tell.
        val still = synchronized(CARD_LOCK) {
            val fresh = settings.load()
            (fresh.cardImage == before).also { if (it) settings.save(fresh.copy(cardImage = result.cardImage)) }
        }
        if (!still) return
        // Carried over, or given up: "not read yet" is no longer so (a screen made again in the same run of the app may still have it up).
        if (result.cardImage != before) WallpaperNotice.withdraw(WallpaperProblem.OLD_PICTURE_PENDING)
        told.toTell(result.problem)?.let(WallpaperNotice::raise)
        val said = when {
            result.problem == WallpaperProblem.OLD_PICTURE_PENDING -> "could not be read now, another opening tries again"
            result.problem != null -> "could not be carried over: ${result.problem}"
            else -> "was carried over to the copy"
        }
        RideDiagnostics.log("wallpaper", "the picture of an earlier version $said")
        changed()
    }

    /** "Voltar ao padrão": no picture of the gallery is marked (the pictures stay in it, the rider removes them one by one) and what was said goes with it. */
    fun reset() {
        discardCut()
        WallpaperNotice.clear()
        scope.launch {
            // The screen has saved the default picture already: with the marks still there, the setting goes back to them ([settle]).
            if (writtenOrNull { gallery.update { it.unmarkedAll() } } == null) {
                WallpaperNotice.raise(WallpaperProblem.CHANGE_NOT_SAVED)
                return@launch settle(gallery.state())
            }
            ProjectionService.redrawCard(context)
        }
    }

    private companion object {
        /** The longest the system's picker answer is waited for while it is copied and decoded; a provider (a cloud gallery) that stalls ends the choice there. */
        const val IMPORT_MS = 60_000L

        /** Reading and writing the setting of the picture, one at a time: the end of a carrying over never writes over a mark just made. */
        val CARD_LOCK = Any()
    }
}

/** What [change] of the gallery's file gives, or null when the file could not be written: the gallery is then as it was ([WallpaperGallery.update]: all of it or nothing). Only a failure of the disk is taken here. */
internal fun <T : Any> writtenOrNull(change: () -> T): T? = try {
    change()
} catch (e: IOException) {
    RideDiagnostics.log("wallpaper", "the gallery could not be written, nothing changed (${e.javaClass.simpleName})")
    null
}
