package com.reau.app.trips

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Where a file that was opened or handed to REau stands. [leaves]: REau was started for it alone, and closing it goes back to where it came from. */
internal sealed class TripOpening(val leaves: Boolean) {
    /** Not read yet: nothing of it is, before the terms of use are accepted or while REau is on. */
    class Asked(val file: Uri, leaves: Boolean) : TripOpening(leaves)

    class Reading(leaves: Boolean) : TripOpening(leaves)

    class Read(val opened: TripOpened, leaves: Boolean) : TripOpening(leaves)
}

/**
 * The one file being looked at, for the whole app: it outlives the screen, is in memory alone, and goes with the process. Its address and all that is in it are said nowhere.
 */
internal object TripOpen {
    private val told = MutableStateFlow<TripOpening?>(null)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null

    val state: StateFlow<TripOpening?> = told.asStateFlow()

    /** Another file takes the place of the one there was. */
    fun ask(file: Uri, leaves: Boolean) {
        job?.cancel()
        told.value = TripOpening.Asked(file, leaves)
    }

    /** Reads what was asked, off the main thread and at once: the permission to read it may not last. */
    fun read(context: Context) {
        val asked = told.value as? TripOpening.Asked ?: return
        val reading = TripOpening.Reading(asked.leaves)
        if (!told.compareAndSet(asked, reading)) return
        val resolver = context.applicationContext.contentResolver
        job = scope.launch {
            val now = System.currentTimeMillis()
            val opened = openGpx({ resolver.openInputStream(asked.file) }, AndroidTripPhone::offsetOf, now, alive = { ensureActive() })
            told.compareAndSet(reading, TripOpening.Read(opened, asked.leaves))
        }
    }

    fun close() {
        job?.cancel()
        told.value = null
    }
}
