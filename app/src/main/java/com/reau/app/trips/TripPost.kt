package com.reau.app.trips

import android.content.Context
import com.reau.app.backup.BackupDesk
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The files on their way out of REau, at the rider's tap, in [dir]: a folder of the cache of its own, from which another app is handed the one it was given and no other. Each is in a folder with a name that says nothing,
 * under the name that the other app sees. They do not stay: once [KEEP_MS] old they are taken away, and all of them when a trip is erased, with what [besides] takes away: a backup, which has the trips too.
 */
internal class TripPost(private val dir: File, private val besides: () -> Boolean = { true }, private val clock: () -> Long = System::currentTimeMillis) {
    /** A new file with what [write] writes, called by it when it is done; null when there is nothing to send, or it could not be written. */
    fun put(write: (OutputStream) -> String?): File? = putFile { whole -> whole.outputStream().buffered().use(write) }

    /** The same for what is written by the file's path, as a video is. */
    fun putFile(write: (File) -> String?): File? {
        tidy()
        val own = File(dir, UUID.randomUUID().toString())
        val whole = File(own, WHOLE)
        writing += own.path
        val file = runCatching {
            own.mkdirs()
            write(whole)?.let { File(own, it) }?.takeIf(whole::renameTo)
        }.getOrNull()
        if (file == null) own.deleteRecursively()
        writing -= own.path
        return file
    }

    /** Whether there is anything to tidy. */
    val isThere: Boolean get() = dir.list().orEmpty().isNotEmpty()

    /** The file at [path], if it is still one of these. */
    fun find(path: String): File? = File(path).takeIf { it.isFile && it.parentFile?.parentFile == dir }

    /**
     * Takes away the ones that have been there for long enough, or [all] of them; also one from ahead of now, from when the phone's clock was wrong, and at once a half one that nobody is writing, left by a REau that was
     * ended in the middle of it. True when all that was to go is gone.
     */
    fun tidy(all: Boolean = false): Boolean {
        val now = clock()
        val gone = dir.listFiles().orEmpty().filter { all || now - it.lastModified() !in -AHEAD_MS..<KEEP_MS || isLeft(it) }
        val none = !all || runCatching(besides).getOrDefault(false)
        return gone.map { it.deleteRecursively() }.all { it } && none
    }

    private fun isLeft(own: File) = own.path !in writing && File(own, WHOLE).exists()

    /** Tidies them after [afterMs] and, for as long as any is left, again when the next one is old enough. */
    suspend fun tidyWhileAny(afterMs: Long, wait: suspend (Long) -> Unit = { delay(it) }) {
        var next: Long? = afterMs
        while (next != null) {
            wait(next)
            tidy()
            next = nextMs()
        }
    }

    /** How long until the first of these is to go, null with none. One that should have gone already is tried again a minute later. */
    private fun nextMs(): Long? = dir.listFiles().orEmpty().minOfOrNull { it.lastModified() + KEEP_MS - clock() }?.let { if (it > 0) it else AHEAD_MS }

    companion object {
        /** An app that was given a file reads it when the rider sends it, which may be some minutes later. */
        const val KEEP_MS = 3_600_000L
        private const val AHEAD_MS = 60_000L

        /** The name of one while it is being written. */
        private const val WHOLE = "whole"

        /** The folders being written now, by this process. */
        private val writing: MutableSet<String> = ConcurrentHashMap.newKeySet()

        /** The folder that REau's provider of files may hand from (file_paths.xml). */
        const val FOLDER = "trips"

        /** Where a backup is made, in the cache, before it goes to where the rider picked, and where one is taken apart, beside the app's files: no other app is handed anything from there. */
        const val BACKUP = "backup"

        fun of(context: Context): TripPost = TripPost(File(context.cacheDir, FOLDER), besides = {
            listOf(File(context.cacheDir, BACKUP).deleteRecursively(), BackupDesk.dropTaken(File(context.filesDir, BACKUP))).all { it }
        })

        fun ofBackup(context: Context): TripPost = TripPost(File(context.cacheDir, BACKUP))

        /** Takes away one that nobody waits for any more. */
        fun drop(file: File) {
            file.parentFile?.deleteRecursively()
        }

        /**
         * Copies [file] to where the rider picked, and drops it; true when it went whole. If it did not, what is [there] is taken away when REau had begun to write on it, or when it is empty, as Android's page makes it:
         * either would pass for what was to be saved. One that was there with something in it, and was not begun on, stays as it was.
         */
        fun place(file: File?, there: TripTarget): Boolean {
            var begun = false
            val whole = runCatching {
                // Opened before the place is, which may take a while: once open, the trips may be erased, and this with them, and it is still read whole.
                checkNotNull(file).inputStream().use { from ->
                    checkNotNull(there.write()).use { to ->
                        begun = true
                        from.copyTo(to)
                    }
                }
            }.isSuccess
            if (!whole && (begun || isEmpty(there))) runCatching { there.delete() }
            file?.let(::drop)
            return whole
        }

        private fun isEmpty(there: TripTarget): Boolean = runCatching { there.read()?.use { it.read() < 0 } }.getOrNull() == true

        /** Tidies them [afterMs] from now, when the ones of now are an hour old, and until none is left, for as long as REau is there; what it leaves behind is seen to at its next start ([TripWatch.store]). */
        fun tidyLater(context: Context, afterMs: Long = KEEP_MS + AHEAD_MS) {
            val post = of(context)
            later.launch { post.tidyWhileAny(afterMs) }
        }

        private val later = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }
}

/** The file that the rider picked outside of REau, and what may be done to it: [write] opens it with nothing left of what it had, and [read] as it is. Each may give null or throw. */
internal class TripTarget(val write: () -> OutputStream?, val read: () -> InputStream?, val delete: () -> Unit)
