package com.reau.app.ui

import androidx.compose.runtime.Composable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.reau.app.backup.BackupResult
import com.reau.app.backup.Backups
import com.reau.app.data.RideDiagnostics

/** While a file's settings are being put in place ([Backups.busy]) no Ligar begins, from wherever it is asked: it would begin with a part of them. */
internal object LigarHold {
    /** Whether a Ligar asked for now is not to be; the ride log says it. */
    fun now(): Boolean = Backups.busy.value.also {
        if (it) RideDiagnostics.log("ui", "Ligar was asked for while a backup was being put in place: nothing done")
    }

    /** The same for a question whose answer changes the settings: it waits. */
    @Composable
    fun asks(): Boolean = Backups.busy.collectAsStateWithLifecycle().value
}

/** The screens are made again once for each backup that changed the language ([BackupResult.remake]): the result is still there when they are. */
internal class BackupRemake {
    private var made: BackupResult? = null

    /** Whether they are to be made again for [result] now; on the main thread. */
    fun due(result: BackupResult): Boolean {
        if (!result.remake || result === made) return false
        made = result
        return true
    }

    companion object {
        /** Outlives the activity, which is what is made again. */
        val shared = BackupRemake()
    }
}
