package com.reau.app.debug

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import com.reau.app.devtools.BrandFake

/**
 * Debug builds only (28/11/2026): reads the faked brand a process before this one left stored, when the process starts. A provider because Android creates the providers
 * of the main process before the application's own start, so the brand is the faked one for the very first thing that asks (the lock mode's default, the exit history of
 * the process that died), and because it keeps the main source and the release's stub exactly as they were: the release has no such class, reads nothing and stores
 * nothing. It answers no query: it only exists to be created.
 */
class BrandFakeStarter : ContentProvider() {
    override fun onCreate(): Boolean {
        context?.let { runCatching { BrandFake.restore(BrandFake.Store.open(it)) } }
        return true
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null

    override fun getType(uri: Uri): String? = null

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
}
