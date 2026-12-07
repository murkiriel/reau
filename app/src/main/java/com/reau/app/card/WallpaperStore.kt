package com.reau.app.card

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption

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
    }

    val originalFile = File(dir, ORIGINAL)
    val frameFile = File(dir, FRAME)

    /** Whether a finished frame is kept. */
    fun hasFrame(): Boolean = frameFile.length() > 0L

    /** Whether the frame can be had: kept, or drawn again from the kept original. */
    fun hasPicture(): Boolean = hasFrame() || originalFile.length() > 0L

    /**
     * Takes the picture [open] gives (the system's picker answer, read at once) into the copy kept here. [Outcome.Done] when it is kept; [Outcome.Failed] with why when it is not, nothing
     * changed. Meant for a thread of its own (it reads and decodes a photo); one import at a time.
     */
    @Synchronized
    @Suppress("TooGenericExceptionCaught") // whatever a provider or a decoder throws is one outcome: the picture was not taken
    fun import(open: () -> InputStream?): Outcome {
        val start = clockNs()
        val incoming = File(dir, INCOMING)
        val original = File(dir, "$ORIGINAL$TEMP")
        val frame = File(dir, "$FRAME$TEMP")
        return try {
            dir.mkdirs()
            val bytes = copyLimited(open() ?: throw WallpaperFailure(WallpaperProblem.NOT_READABLE), incoming)
            val info = imaging.keepOriginal(incoming, original)
            imaging.drawFrame(original, frame)
            // Both are there before either takes its place: a half of a new picture never stands beside the other half of the old.
            if (original.length() == 0L || frame.length() == 0L) throw IOException("the copy or the frame is empty")
            replace(original, originalFile)
            replace(frame, frameFile)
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
            incoming.delete()
            original.delete()
            frame.delete()
        }
    }

    /** The frame, drawn again from the kept original when it is gone; true when a frame is there afterwards. */
    @Synchronized
    @Suppress("TooGenericExceptionCaught") // as in import
    fun rebuildFrame(): Boolean {
        if (hasFrame()) return true
        if (originalFile.length() == 0L) return false
        val frame = File(dir, "$FRAME$TEMP")
        return try {
            imaging.drawFrame(originalFile, frame)
            replace(frame, frameFile)
            log("wallpaper: the frame was drawn again from the kept picture")
            true
        } catch (e: Exception) {
            log("wallpaper: the frame could not be drawn again (${e.javaClass.simpleName})")
            false
        } finally {
            frame.delete()
        }
    }

    /** The kept picture goes (the rider went back to the default one). */
    @Synchronized
    fun clear() {
        originalFile.delete()
        frameFile.delete()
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
        const val ORIGINAL = "original.jpg"
        const val FRAME = "frame.png"
        private const val INCOMING = "incoming.tmp"
        private const val TEMP = ".tmp"
        private const val BUFFER = 64 * 1024
        private const val NS_PER_MS = 1_000_000L
    }
}
