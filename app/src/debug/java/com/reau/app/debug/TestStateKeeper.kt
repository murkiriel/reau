package com.reau.app.debug

import java.io.File

/**
 * Debug builds only: the copy of the app's own state that the instrumented tests' runner (`KeepAppStateRunner`) keeps beside it during a run, and how it is
 * put back. The tests change the settings, the dash's name, the rider's choices; the copy is how they go back when the run ends.
 *
 * A run that DIES (an `am force-stop`, a crash) leaves the copy behind. It used to be put back by the next run's runner after `Application.onCreate` had already
 * read the test's settings (the app kept the old ones in memory and wrote them over the restored file), and a normal opening of the app by the rider, with no runner,
 * never put it back at all (04/12/2026: the rider's app opened with `videoPace=ORIGINAL`, `fpsCeiling=4`, `videoEncoder=PHONE`). Now [TestStateStarter] puts it
 * back when the process starts, before the application and before the other providers read anything, whoever starts the process; the runner does the same in its
 * `onCreate` and then makes the copy of the run.
 *
 * Files only (plain Kotlin, tested on the JVM); the language of the app, which needs Android, goes through the lambda of [putBackLocale].
 */
object TestStateKeeper {
    private const val PREFS = "shared_prefs"
    private const val KEPT_PREFS = "shared_prefs.kept-by-tests"
    private const val KEPT_LOCALE = "app-locales.kept-by-tests"
    private const val BRAND_FAKE_FILE = "reau_debug_brand.xml"

    private fun prefs(dataDir: File) = File(dataDir, PREFS)
    private fun kept(dataDir: File) = File(dataDir, KEPT_PREFS)
    private fun keptLocale(dataDir: File) = File(dataDir, KEPT_LOCALE)

    /**
     * A copy older than this is not put back: a run lasts minutes, so a copy hours old is one that nobody ever put back (a runner of before this mechanism, a phone that sat for a
     * week) and would be put over what the rider has set since. It is taken away instead, and [PutBack.TOO_OLD] says so.
     */
    const val MAX_AGE_MS = 6L * 60 * 60 * 1000

    /** What [putBackPrefs] did. */
    enum class PutBack { NOTHING, RESTORED, TOO_OLD }

    /** True while a copy of a run is beside the preferences: a run is in progress, or one died without putting it back. */
    fun hasLeftover(dataDir: File): Boolean = kept(dataDir).isDirectory

    /**
     * Puts the copy back in place of the preferences and removes it. Safe to be killed in the middle: the copy is removed only after the preferences are whole again, so the
     * next start does it again. A copy older than [MAX_AGE_MS] (by the folder's own time, which the rename keeps) is removed and NOT put back ([PutBack.TOO_OLD]).
     */
    fun putBackPrefs(dataDir: File, nowMs: Long = System.currentTimeMillis()): PutBack {
        val kept = kept(dataDir)
        val verdict = when {
            !kept.isDirectory -> PutBack.NOTHING
            nowMs - kept.lastModified() > MAX_AGE_MS -> PutBack.TOO_OLD
            else -> PutBack.RESTORED
        }
        if (verdict == PutBack.RESTORED) {
            val prefs = prefs(dataDir)
            prefs.deleteRecursively()
            kept.copyRecursively(prefs, overwrite = true)
        }
        // Removed only after the preferences are whole again (restored), or at once when the copy is too old to be put back.
        if (verdict != PutBack.NOTHING) kept.deleteRecursively()
        return verdict
    }

    /**
     * Makes the copy of the preferences as they are now. Written beside and renamed, so a death in the middle never leaves a half copy that the next start would
     * put back over good preferences. A copy that is already there is not touched (it is the older, and the one to be put back first).
     */
    fun keepPrefs(dataDir: File) {
        val kept = kept(dataDir)
        if (kept.isDirectory) return
        val prefs = prefs(dataDir)
        // A cleared app has no preferences folder yet.
        prefs.mkdirs()
        val partial = File(dataDir, "$KEPT_PREFS.partial")
        partial.deleteRecursively()
        prefs.copyRecursively(partial, overwrite = true)
        check(partial.renameTo(kept)) { "could not keep ${prefs.path}" }
    }

    /**
     * For the time of the run the brand is the phone's real one: the choice "pretend to be another maker" (Ajustes, Depuração) is the rider's, kept across
     * restarts, and the tests must not run under it nor write its line in their logs. Its file is taken out of the preferences after [keepPrefs], so the end of the
     * run (or the next start) puts the rider's choice back with the rest.
     */
    fun neutralizeBrandFake(dataDir: File): Boolean = File(prefs(dataDir), BRAND_FAKE_FILE).delete()

    /** Writes down the app's language of the moment, once: a leftover note from a run that died is the language to go back to, not the test's. */
    fun keepLocale(dataDir: File, tags: String) {
        val file = keptLocale(dataDir)
        if (!file.exists()) file.writeText(tags)
    }

    /** Gives [apply] the language written down (an empty text is "the system's") and removes the note; false when there is none. */
    fun putBackLocale(dataDir: File, apply: (String) -> Unit): Boolean {
        val file = keptLocale(dataDir)
        if (!file.exists()) return false
        apply(file.readText())
        file.delete()
        return true
    }
}
