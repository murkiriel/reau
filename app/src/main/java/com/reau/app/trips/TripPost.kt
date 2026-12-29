package com.reau.app.trips

import android.content.Context
import java.io.File
import java.io.OutputStream
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The files on their way out of REau, at the rider's tap, in [dir]: a folder of the cache of its own, from which another app is handed the one it was given and no other. Each is in a folder with a name that says nothing,
 * under the name that the other app sees. They do not stay: once [KEEP_MS] old they are taken away, and all of them when a trip is erased.
 */
internal class TripPost(private val dir: File, private val clock: () -> Long = System::currentTimeMillis) {
    /** A new file with what [write] writes, called by it when it is done; null when there is nothing to send, or it could not be written. */
    fun put(write: (OutputStream) -> String?): File? {
        tidy()
        val own = File(dir, UUID.randomUUID().toString())
        val whole = File(own, "whole")
        val file = runCatching {
            own.mkdirs()
            whole.outputStream().buffered().use(write)?.let { File(own, it) }?.takeIf(whole::renameTo)
        }.getOrNull()
        if (file == null) own.deleteRecursively()
        return file
    }

    /** The file at [path], if it is still one of these. */
    fun find(path: String): File? = File(path).takeIf { it.isFile && it.parentFile?.parentFile == dir }

    /** Takes away the ones that have been there for long enough, or [all] of them; also one from ahead of now, from when the phone's clock was wrong. True when all that was to go is gone. */
    fun tidy(all: Boolean = false): Boolean {
        val now = clock()
        return dir.listFiles().orEmpty().filter { all || now - it.lastModified() !in -AHEAD_MS..<KEEP_MS }.map { it.deleteRecursively() }.all { it }
    }

    companion object {
        /** An app that was given a file reads it when the rider sends it, which may be some minutes later. */
        const val KEEP_MS = 3_600_000L
        private const val AHEAD_MS = 60_000L

        /** The folder that REau's provider of files may hand from, in a debug build (file_paths.xml). */
        const val FOLDER = "trips"

        fun of(context: Context): TripPost = TripPost(File(context.cacheDir, FOLDER))

        /** Takes away one that nobody waits for any more. */
        fun drop(file: File) {
            file.parentFile?.deleteRecursively()
        }

        /** Tidies them [afterMs] from now, if REau is still there then: when the ones of now are an hour old, or else at its next start ([TripWatch.store]). */
        fun tidyLater(context: Context, afterMs: Long = KEEP_MS + AHEAD_MS) {
            val post = of(context)
            later.launch {
                delay(afterMs)
                post.tidy()
            }
        }

        private val later = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }
}
