package com.reau.app.card

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * The copy of the rider's wallpaper picture kept in the app's own folder, which is all the ride ever reads (no content address, no permission, no provider that may stall):
 * [originalFile], the photo reduced and turned upright ([WallpaperFrame.ORIGINAL_MAX_SIDE]), and [frameFile], the finished 526×300 frame the dash is sent.
 *
 * Choosing a picture [import]s it at that moment, off the main thread: the source is copied (no more than [WallpaperFrame.MAX_SOURCE_BYTES]), reduced and drawn into temporary
 * files, and only when all of it worked do they take the place of the old ones. A failure leaves what was kept as it was.
 * [imaging] is the part that needs Android (decoding, drawing), so the rest is tested on the JVM.
 */
class WallpaperStore(
    private val dir: File,
    private val imaging: Imaging,
    private val log: (String) -> Unit = {},
    private val clockNs: () -> Long = System::nanoTime,
) {
    interface Imaging {
        /** What was read of the source and kept: its [mime] type, its size and the size kept. */
        data class Info(val mime: String, val width: Int, val height: Int, val keptW: Int, val keptH: Int)

        /** Reads the picture in [source] (EXIF turn applied, a first frame of an animation, transparency over black) and keeps it in [original], at most [WallpaperFrame.ORIGINAL_MAX_SIDE] long; a [WallpaperFailure] says why not. */
        fun keepOriginal(source: File, original: File): Info

        /** Draws the dash's frame from [original] into [frame] (a PNG of 526×300, the picture whole and centred, black around it and beyond the glass). */
        fun drawFrame(original: File, frame: File)
    }

    sealed interface Outcome {
        data object Done : Outcome
        data class Failed(val problem: WallpaperProblem) : Outcome

        /** A later choice (or the going back to default) took place while this one was being read: this one was thrown away, the later one speaks for itself. */
        data object Superseded : Outcome
    }

    /**
     * What every store of one folder shares, whichever instance asks (the screens make a store each time): the lock of the swap of the kept files and their removal (never a read of a
     * provider, a decoding or a drawing), the numbers of the temporary files and of the choices, and the names of the temporary files in use.
     */
    private class Folder {
        val swap = Any()
        val temps = AtomicLong()
        val chosen = AtomicLong()
        val live: MutableSet<String> = ConcurrentHashMap.newKeySet()
        val swept = AtomicBoolean(false)

        /** The generation of the files in place: the number of the choice that put them there (or of the going back to default); only under [swap]. */
        var applied = 0L
    }

    private val folder = folders.getOrPut(dir.absoluteFile.normalize().path) { Folder() }

    init {
        // The leftovers of a process that ended in the middle of a choice, once for the folder (nobody here is using them yet).
        if (folder.swept.compareAndSet(false, true)) sweep()
    }

    val originalFile = File(dir, ORIGINAL)
    val frameFile = File(dir, FRAME)

    /** Whether a finished frame is kept. */
    fun hasFrame(): Boolean = frameFile.length() > 0L

    /** Whether the frame can be had: kept, or drawn again from the kept original. */
    fun hasPicture(): Boolean = hasFrame() || originalFile.length() > 0L

    /**
     * Takes the picture [open] gives (the system's picker answer, read at once) into the copy kept here. [Outcome.Done] when it is kept; [Outcome.Failed] with why when it is not, nothing
     * changed. Meant for a thread of its own (it reads and decodes a photo). The source is read and decoded OUTSIDE the lock, into temporary files of its own: a provider that
     * stalls holds no monitor, so the ride's reading of the frame and the "back to default" go on; only the swap of the files is under [swap].
     */
    @Suppress("TooGenericExceptionCaught") // whatever a provider or a decoder throws is one outcome: the picture was not taken
    fun import(open: () -> InputStream?): Outcome {
        val start = clockNs()
        val choice = folder.chosen.incrementAndGet()
        val incoming = temp(INCOMING)
        val original = temp(ORIGINAL + TEMP)
        val frame = temp(FRAME + TEMP)
        return try {
            dir.mkdirs()
            val bytes = copyLimited(open() ?: throw WallpaperFailure(WallpaperProblem.NOT_READABLE), incoming)
            val info = imaging.keepOriginal(incoming, original)
            imaging.drawFrame(original, frame)
            // Both are there before either takes its place: a half of a new picture never stands beside the other half of the old.
            if (original.length() == 0L || frame.length() == 0L) throw IOException("the copy or the frame is empty")
            if (!swapIn(choice, original, frame)) return Outcome.Superseded
            val took = (clockNs() - start) / NS_PER_MS
            log("wallpaper: kept ${info.mime} ${info.width}x${info.height} (${bytes / 1024} KiB) as ${info.keptW}x${info.keptH}, $took ms")
            Outcome.Done
        } catch (e: Exception) {
            val problem = WallpaperProblems.ofChoosing(e)
            log("wallpaper: the picture was not kept ($problem, ${e.javaClass.simpleName}), ${(clockNs() - start) / NS_PER_MS} ms")
            Outcome.Failed(problem)
        } catch (e: OutOfMemoryError) {
            log("wallpaper: the picture was not kept (${WallpaperProblem.TOO_BIG}, ${e.javaClass.simpleName})")
            Outcome.Failed(WallpaperProblem.TOO_BIG)
        } finally {
            listOf(incoming, original, frame).forEach(::drop)
        }
    }

    // The files of [choice] take their place only if it is still the latest choice made: one that was passed by while it was being read leaves the later one's frame alone.
    private fun swapIn(choice: Long, original: File, frame: File): Boolean = synchronized(folder.swap) {
        (choice == folder.chosen.get()).also { latest ->
            if (latest) {
                replace(original, originalFile)
                replace(frame, frameFile)
                folder.applied = choice
            } else {
                log("wallpaper: a later choice was made meanwhile, this picture was thrown away")
            }
        }
    }

    /**
     * The frame, drawn again from the kept original when it is gone; true when a frame is there afterwards. With [force] it is drawn again even if a file is there (a frame found damaged).
     * The drawing is outside the lock; the swap is under it, and only if the files in place are still the ones drawn from (a choice made meanwhile has its own frame).
     */
    fun rebuildFrame(force: Boolean = false): Boolean {
        val seen = synchronized(folder.swap) { folder.applied }
        return when {
            !force && hasFrame() -> true
            originalFile.length() == 0L -> false
            else -> redraw(seen, force)
        }
    }

    @Suppress("TooGenericExceptionCaught") // as in import
    private fun redraw(seen: Long, force: Boolean): Boolean {
        val frame = temp(FRAME + TEMP)
        return try {
            imaging.drawFrame(originalFile, frame)
            val taken = synchronized(folder.swap) {
                (folder.applied == seen && (force || !hasFrame())).also { if (it) replace(frame, frameFile) }
            }
            if (taken) log("wallpaper: the frame was drawn again from the kept picture")
            hasFrame()
        } catch (e: Exception) {
            log("wallpaper: the frame could not be drawn again (${e.javaClass.simpleName})")
            false
        } finally {
            drop(frame)
        }
    }

    /** The kept picture goes (the rider went back to the default one); a choice still being read is passed by, and leftovers of dead processes go. */
    fun clear() {
        synchronized(folder.swap) {
            originalFile.delete()
            frameFile.delete()
            folder.applied = folder.chosen.incrementAndGet()
        }
        sweep()
    }

    /**
     * The choice that is being read is given up (it took too long and the rider was told so): if it ends later, it is thrown away and does not take the place of the picture the rider
     * has, as a later choice's end would not.
     */
    fun supersede() {
        folder.chosen.incrementAndGet()
    }

    // A temporary file with a name of its own in the folder (the number is shared by every store of it), noted as in use until [drop].
    private fun temp(kind: String): File = File(dir, "$kind.${folder.temps.incrementAndGet()}").also { folder.live += it.name }

    private fun drop(file: File) {
        file.delete()
        folder.live -= file.name
    }

    // The temporary files nobody is using: [folders]' live names are left alone.
    private fun sweep() {
        dir.list()?.filter { ".tmp." in it && it !in folder.live }?.forEach { File(dir, it).delete() }
    }

    // Copies [input] into [to], refusing a source larger than MAX_SOURCE_BYTES; the input is closed.
    private fun copyLimited(input: InputStream, to: File): Long = input.use { from -> to.outputStream().use { out -> copyUpTo(from, out) } }

    private fun copyUpTo(from: InputStream, out: OutputStream): Long {
        val buffer = ByteArray(BUFFER)
        var total = 0L
        while (true) {
            val n = from.read(buffer)
            if (n < 0) return total
            total += n
            if (total > WallpaperFrame.MAX_SOURCE_BYTES) throw WallpaperFailure(WallpaperProblem.TOO_BIG)
            out.write(buffer, 0, n)
        }
    }

    private fun replace(from: File, to: File) {
        if (from.length() == 0L) throw IOException("an empty ${to.name}")
        Files.move(from.toPath(), to.toPath(), StandardCopyOption.REPLACE_EXISTING)
    }

    companion object {
        private val folders = ConcurrentHashMap<String, Folder>()

        const val ORIGINAL = "original.jpg"
        const val FRAME = "frame.png"
        private const val INCOMING = "incoming.tmp"
        private const val TEMP = ".tmp"
        private const val BUFFER = 64 * 1024
        private const val NS_PER_MS = 1_000_000L
    }
}
