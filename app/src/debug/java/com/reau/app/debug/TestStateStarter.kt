package com.reau.app.debug

import android.app.LocaleManager
import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Build
import android.os.LocaleList
import android.util.Log

/**
 * Debug builds only (04/12/2026): when the process starts, puts back the state that an instrumented run which died left beside the app's preferences
 * ([TestStateKeeper]), before the application and the other providers read it. A provider because Android creates the providers of the main process before
 * `Application.onCreate` and before the instrumentation's own `onCreate`, and because it works the same for a run's process and for the rider opening the app by
 * hand after the cut. `android:initOrder` in the manifest puts it first (the faked brand's starter reads a preferences file). It answers no query.
 */
class TestStateStarter : ContentProvider() {
    override fun onCreate(): Boolean {
        val app = context ?: return true
        val dataDir = app.dataDir
        runCatching { TestStateKeeper.putBackPrefs(dataDir) }.onSuccess { done ->
            // The ride log is not open yet: logcat says what was done (an old copy is dropped, not put back over what the rider has set since).
            if (done != TestStateKeeper.PutBack.NOTHING) Log.w("TestState", "copy of a test run: $done")
        }
        runCatching {
            TestStateKeeper.putBackLocale(dataDir) { tags ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    app.getSystemService(LocaleManager::class.java).applicationLocales = LocaleList.forLanguageTags(tags)
                }
            }
        }
        return true
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null

    override fun getType(uri: Uri): String? = null

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
}
