package com.reau.app.trips

import android.content.Context
import android.net.Uri
import java.io.InputStream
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
    /** Not read yet: nothing of it is, before the terms of use are accepted or while REau is on. [source] gives its text. */
    class Asked(val source: () -> InputStream?, leaves: Boolean) : TripOpening(leaves)

    class Reading(leaves: Boolean) : TripOpening(leaves)

    class Read(val opened: TripOpened, leaves: Boolean) : TripOpening(leaves)
}

/** The one file being looked at: in memory alone, gone with the process. Its address and all that is in it are said nowhere. It is read in [scope]. */
internal class TripOpener(private val scope: CoroutineScope, private val offsetMin: (Long) -> Int, private val nowMs: () -> Long) {
    private val told = MutableStateFlow<TripOpening?>(null)
    private var job: Job? = null

    val state: StateFlow<TripOpening?> = told.asStateFlow()

    /** Another file takes the place of the one there was. */
    fun ask(source: () -> InputStream?, leaves: Boolean) {
        job?.cancel()
        told.value = TripOpening.Asked(source, leaves)
    }

    /** Reads what was asked, off the main thread and at once: the permission to read it may not last. */
    fun read() {
        val asked = told.value as? TripOpening.Asked ?: return
        val reading = TripOpening.Reading(asked.leaves)
        if (!told.compareAndSet(asked, reading)) return
        job = scope.launch {
            val opened = openGpx(asked.source, offsetMin, nowMs(), alive = { ensureActive() })
            told.compareAndSet(reading, TripOpening.Read(opened, asked.leaves))
        }
    }

    fun close() {
        job?.cancel()
        told.value = null
    }

    /** Done with [shown]: it is let go of, unless another file has taken its place meanwhile. */
    fun done(shown: TripOpening): Boolean = told.compareAndSet(shown, null)
}

/** The app's own: it outlives the screen. */
internal val TripOpen = TripOpener(CoroutineScope(SupervisorJob() + Dispatchers.IO), { AndroidTripPhone.offsetOf(it) }, System::currentTimeMillis)

/** The file at [file], which the rider picked or another app handed over. */
internal fun TripOpener.ask(context: Context, file: Uri, leaves: Boolean) {
    val resolver = context.applicationContext.contentResolver
    ask({ resolver.openInputStream(file) }, leaves)
}
