package com.reau.app.card

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import com.reau.app.settings.REauSettings
import java.util.concurrent.atomic.AtomicBoolean

/**
 * A rider who chose a wallpaper picture in an earlier version has only its content address in the settings. At the first opening of the app with it, the picture is taken once into the
 * copy REau keeps ([WallpaperStore.import]) if the address still opens; if it does not, the default picture goes back and the rider is told, once.
 * Only what is for good loses the address at once ([FOR_GOOD]). A phone with no room keeps it, for the next opening to try again, and the rider is told of it once; any other failure may pass (a
 * cloud gallery with no internet, a slow one, a lack of memory) and cannot be told from a picture that is gone, so it is tried a few times ([WallpaperMigrationTold.lastTry]), the rider told once that
 * the default picture is shown for now ([WallpaperProblem.OLD_PICTURE_PENDING]).
 */
object WallpaperMigration {
    /** Android refuses the address, or what it gives is not a picture: another try gives the same. */
    private val FOR_GOOD = setOf(WallpaperProblem.NO_ACCESS, WallpaperProblem.UNSUPPORTED)

    /** What the settings' picture is after the migration, and the [problem] to tell the rider (null when there is nothing to tell). */
    data class Result(val cardImage: String?, val problem: WallpaperProblem?)

    /** [cardImage] as it is when it needs no migration (null result), else the migration's result: [import] takes the picture at the old address into the store,
     * and [lastTry], asked only for a failure that may pass, says whether it was tried enough. */
    fun run(cardImage: String?, lastTry: () -> Boolean, import: (address: String) -> WallpaperStore.Outcome): Result? {
        if (!CardChoice.isOldAddress(cardImage)) return null
        return when (val outcome = import(cardImage!!)) {
            // The rider chose a picture meanwhile: nothing to carry over, nothing to tell.
            WallpaperStore.Outcome.Superseded -> null
            WallpaperStore.Outcome.Replaced -> null
            // Never here: a GIF, WebP or PNG that moves is kept as its first picture, and nobody cuts a video carried over, which comes as a failure (WallpaperIntake.take).
            is WallpaperStore.Outcome.NeedsCut -> null
            WallpaperStore.Outcome.Done -> Result(REauSettings.OWN_CARD, null)
            is WallpaperStore.Outcome.Failed -> when {
                outcome.problem == WallpaperProblem.NO_ROOM -> Result(cardImage, outcome.problem)
                outcome.problem in FOR_GOOD || lastTry() -> Result(REauSettings.DEFAULT_CARD, WallpaperProblem.OLD_PICTURE)
                else -> Result(cardImage, WallpaperProblem.OLD_PICTURE_PENDING)
            }
        }
    }
}

/** What is kept of the carrying over from one opening to the next: that the rider was told, once, that there is no room or that the picture could not be read yet, and how many times the app tried in vain. */
class WallpaperMigrationTold(private val prefs: SharedPreferences, private val counted: AtomicBoolean = AtomicBoolean()) {
    /** The part of [problem] still to tell: a lack of room and a picture not read yet only the first time each; any other, which ends the carrying over, always. */
    fun toTell(problem: WallpaperProblem?): WallpaperProblem? {
        val key = when (problem) {
            WallpaperProblem.NO_ROOM -> KEY_NO_ROOM
            WallpaperProblem.OLD_PICTURE_PENDING -> KEY_PENDING
            else -> null
        }
        val told = key != null && prefs.getBoolean(key, false)
        if (key != null && !told) prefs.edit { putBoolean(key, true) }
        return problem.takeUnless { told }
    }

    /** Counts one more try in vain and says whether it was the last one. A run of the app counts once, however many times its screen is opened or turned. */
    fun lastTry(): Boolean {
        if (!counted.compareAndSet(false, true)) return false
        val tries = prefs.getInt(KEY_TRIES, 0) + 1
        prefs.edit { putInt(KEY_TRIES, tries) }
        return tries >= MAX_TRIES
    }

    companion object {
        /** The runs of the app that try an address that does not answer before it is given up. */
        const val MAX_TRIES = 5

        private val countedInThisRun = AtomicBoolean()
        private const val KEY_TRIES = "tries"
        private const val FILE = "wallpaper_migration"
        private const val KEY_NO_ROOM = "no_room_told"
        private const val KEY_PENDING = "pending_told"

        fun open(context: Context) = WallpaperMigrationTold(context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE), countedInThisRun)
    }
}

/** One carrying over at a time in the app, whichever screen asks: one that asks while another runs is turned away and told when that one is done, so it reads the settings again. */
class WallpaperMigrationGate {
    private var running = false
    private val turnedAway = mutableListOf<() -> Unit>()

    /** Runs [work], or, with another running, only keeps [done] to be called at its end. */
    fun once(done: () -> Unit, work: () -> Unit) {
        val mine = synchronized(this) { (!running).also { if (it) running = true else turnedAway += done } }
        if (!mine) return
        try {
            work()
        } finally {
            val waiting = synchronized(this) {
                running = false
                turnedAway.toList().also { turnedAway.clear() }
            }
            waiting.forEach { it() }
        }
    }

    companion object {
        /** The one of this run of the app: every screen's intake goes by it. */
        val ofThisRun = WallpaperMigrationGate()
    }
}
