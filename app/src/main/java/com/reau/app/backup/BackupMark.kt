package com.reau.app.backup

import android.content.Context
import java.io.File

/**
 * An empty [file] that is there while a backup is being made, until its end, whatever that is: found at REau's start, it says that REau ended in the middle, and that what is where the rider picked may be half a backup.
 * It stays until he is told ([BackupProblem.NOT_ENDED]).
 */
internal class BackupMark(private val file: File) {
    val isThere: Boolean get() = file.exists()

    /** One that could not be written stops no backup. */
    fun put() {
        runCatching {
            file.parentFile?.mkdirs()
            file.createNewFile()
        }
    }

    fun take() {
        file.delete()
    }

    companion object {
        /** Out of the folder of what is taken from a file, which goes whole, and of what Android copies to another phone. */
        fun of(app: Context): BackupMark = BackupMark(File(app.noBackupFilesDir, "backup.saving"))
    }
}
