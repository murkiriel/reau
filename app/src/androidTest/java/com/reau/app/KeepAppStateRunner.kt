package com.reau.app

import android.app.LocaleManager
import android.os.Build
import android.os.Bundle
import android.os.LocaleList
import androidx.test.runner.AndroidJUnitRunner
import com.reau.app.debug.TestStateKeeper
import com.reau.app.devtools.BrandFake
import java.io.File

/**
 * The test runner: what REau keeps in its preferences (the settings, the dash's name and prefix, the rider's choices) is put back as it was when the run ends,
 * passed or failed. Run on a phone, a test that failed before its own tearDown left the dash's prefix as the emulator's "Andr" and the test plan's settings in
 * place of the rider's, and REau no longer found the bike. A copy is kept beside the preferences during the run ([TestStateKeeper]).
 *
 * A run that DIES (an `am force-stop`, a crash) leaves that copy. It is put back when the NEXT process starts, before `Application.onCreate` has read a setting
 * (04/12/2026: it used to be put back in `onStart`, after the application had read the test's settings, which then stayed in memory and were written over the
 * restored file; and a rider's normal opening of the app, with no runner, never put it back): by `TestStateStarter`, a provider of the debug build that runs first
 * in the process whoever starts it, and by this runner's `onCreate`, which comes before the application's `onCreate`, as a second line. The copy of the run is made
 * there too, before the application reads or writes anything.
 *
 * For the run the brand is the phone's own (the "pretend to be another maker" choice of the debug build is the rider's and comes back with the copy), and what the
 * tests changed in the phone's SYSTEM (`SystemChanges`: battery simulation, doze, the Wi-Fi, the location, the battery exemption, the screen) is written in a
 * book before each change: a book a dead run left is undone first thing in `onStart`, before any test.
 *
 * The tests read the app's texts in Portuguese (the app has English as its base now, and the emulator speaks English): for the run the app's own language is
 * Portuguese (Android 13 on, where the system holds it), and the language it had is put back at the end the same way as the preferences are.
 */
class KeepAppStateRunner : AndroidJUnitRunner() {
    private lateinit var dataDir: File

    /** Before the application's `onCreate`: the state of a run that died goes back, and the copy of this run is made from the rider's own state. */
    override fun onCreate(arguments: Bundle?) {
        dataDir = targetContext.dataDir
        TestStateKeeper.putBackPrefs(dataDir)
        TestStateKeeper.keepPrefs(dataDir)
        TestStateKeeper.neutralizeBrandFake(dataDir)
        runCatching { BrandFake.reset() }
        super.onCreate(arguments)
    }

    override fun onStart() {
        speakPortuguese()
        // What a run that died changed in the phone's system goes back before anything else.
        SystemChanges.undoAll()
        // The terms of use are a gate in front of the whole app; the tests that open it go past it (the copy made in onCreate puts the
        // rider's own answer back when the run ends). TermsScreenTest shows the gate with the screen itself.
        com.reau.app.settings.TermsStore.open(targetContext).accept()
        super.onStart()
    }

    override fun finish(resultCode: Int, results: Bundle?) {
        // apply() writes on a thread of its own: a moment for the last ones, so they do not land on the copy put back.
        Thread.sleep(APPLY_SETTLE_MS)
        runCatching { SystemChanges.undoAll() }
        TestStateKeeper.putBackPrefs(dataDir)
        putBackLocales()
        super.finish(resultCode, results)
    }

    private fun speakPortuguese() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val manager = targetContext.getSystemService(LocaleManager::class.java)
        // The language the app had stays in a file; one left by a run that died is the one to put back, not the Portuguese.
        TestStateKeeper.keepLocale(dataDir, manager.applicationLocales.toLanguageTags())
        manager.applicationLocales = LocaleList.forLanguageTags("pt-BR")
    }

    private fun putBackLocales() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        TestStateKeeper.putBackLocale(dataDir) { tags ->
            targetContext.getSystemService(LocaleManager::class.java).applicationLocales = LocaleList.forLanguageTags(tags)
        }
    }

    private companion object {
        const val APPLY_SETTLE_MS = 500L
    }
}
