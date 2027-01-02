package com.reau.app.backup

import java.io.FilterOutputStream
import java.io.OutputStream

/** Writes to [out] while there is [room], asked again at each megabyte, so that one large file is not let fill the phone; [goOn] throws when nobody waits for it. A [BackupFailure] of no room ends it, and [full] says so after. */
internal class RoomyStream(out: OutputStream, private val room: () -> Boolean, private val goOn: () -> Unit) : FilterOutputStream(out) {
    var full = false
        private set
    private var until = 0L
    private var had = 0L

    override fun write(one: Int) = put(1) { out.write(one) }

    override fun write(some: ByteArray, at: Int, size: Int) = put(size) { out.write(some, at, size) }

    private fun put(size: Int, write: () -> Unit) {
        if (had >= until) {
            goOn()
            look()
            until = had + LOOK_EVERY
        }
        // What fails to be written with no room left fails for that.
        runCatching(write).onFailure {
            look()
            throw it
        }
        had += size
    }

    private fun look() {
        if (room()) return
        full = true
        fail(BackupProblem.NO_ROOM)
    }

    private companion object {
        const val LOOK_EVERY = 1024L * 1024
    }
}
