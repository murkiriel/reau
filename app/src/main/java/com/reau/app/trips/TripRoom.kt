package com.reau.app.trips

/**
 * Whether the phone has room to go on recording. The trips have no ceiling of their own: they take 72 kB an hour, and it is the rider who erases them. What stops the recording is a phone almost full, below [LEAST_BYTES]
 * free: room for 700 hours of ride, so no trip ever ends in a failed write, and little enough that only a phone already in trouble gets there. It goes on by itself with [AGAIN_BYTES] free, a little more, so that it does not start and stop
 * with every file the other apps write. One for each time the rider turns REau on.
 */
internal class TripRoom(private val freeBytes: () -> Long) {
    /** What the last look said. */
    var enough = true
        private set

    fun look(): Boolean {
        enough = isEnough(freeBytes(), recording = enough)
        return enough
    }

    companion object {
        const val LEAST_BYTES = 50L * 1024 * 1024
        const val AGAIN_BYTES = 60L * 1024 * 1024

        fun isEnough(freeBytes: Long, recording: Boolean): Boolean = freeBytes >= if (recording) LEAST_BYTES else AGAIN_BYTES
    }
}
