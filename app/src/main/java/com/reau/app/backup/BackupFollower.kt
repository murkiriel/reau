package com.reau.app.backup

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/** How a screen that holds the settings goes along with a backup that puts others in place: made before it reads them, it knows whether what it has is still what there is. On the main thread. */
internal class BackupFollower {
    /** The [Backups.changes] that there were when the screen last read the settings. */
    private var seen = Backups.changes.value

    /** Has the screen [reload] the settings when a backup put others. */
    @Composable
    fun Follow(reload: () -> Unit) {
        val restored = Backups.changes.collectAsStateWithLifecycle().value
        LaunchedEffect(restored) {
            if (restored == seen) return@LaunchedEffect
            seen = restored
            reload()
        }
    }

    /** Saves, unless a backup put others since the screen read its own: it is given those, to show. */
    fun <T> unlessPut(load: () -> T, save: () -> T): T = Backups.unlessPut(seen, load, save)
}
