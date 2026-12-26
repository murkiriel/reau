package com.reau.app.card

import android.annotation.SuppressLint
import android.graphics.Bitmap
import com.reau.app.card.motion.MotionCut
import com.reau.app.card.motion.MotionDecoder
import com.reau.app.card.motion.MotionInfo
import com.reau.app.card.motion.MotionKind
import com.reau.app.card.motion.MotionLimits
import com.reau.app.card.motion.MotionPack
import com.reau.app.card.motion.MotionProbe
import com.reau.app.card.motion.MotionSniff
import java.io.BufferedInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.CancellationException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * The copy of the rider's wallpaper picture kept in the app's own folder, which is all the ride ever reads (no content address, no permission, no provider that may stall):
 * [originalFile], the photo reduced and turned upright ([WallpaperFrame.ORIGINAL_MAX_SIDE]), [paramsFile], how the editor put it on the frame ([WallpaperParams]; none is the whole photo),
 * and [frameFile], the finished 526×300 frame the dash is sent. The ride reads the frame alone.
 *
 * Choosing a picture [import]s it at that moment, off the main thread: the source is copied (no more than [WallpaperFrame.MAX_SOURCE_BYTES]), reduced and drawn into temporary
 * files, and only when all of it worked do they take the place of the old ones. A failure leaves what was kept as it was.
 *
 * A moving picture ([decoder] says which) is not converted as it is taken: its copy waits ([stagedFile]) while the rider chooses the piece and the framing, and [convert] then keeps one file more,
 * [motionFramesFile], a [MotionPack] of the pictures already framed, and [sourceFile], what is needed to cut it again from the original ([WallpaperSource]). [originalFile] and [frameFile] are its first
 * picture, so whatever fails leaves a still picture.
 * [imaging] is the part that needs Android (decoding, drawing), so the rest is tested on the JVM.
 */
// The kept files' whole life (choose, edit, draw again, clear), each a short function around one lock; the arguments are its parts, given by the test or the phone.
@Suppress("TooManyFunctions", "LongParameterList")
class WallpaperStore(
    private val dir: File,
    private val imaging: Imaging,
    private val log: (String) -> Unit = {},
    private val clockNs: () -> Long = System::nanoTime,
    /** Only for a test: called inside the swap of an edit, after the parameters took their place and before the frame does (where a process may die). */
    private val midEdit: () -> Unit = {},
    /** Only for a test: how the copy of the earlier parameters is made (one that fails in the middle leaves part of the copy behind). */
    private val copyFile: (from: File, to: File) -> Unit = { from, to -> from.copyTo(to, overwrite = true) },
    /** Reads a moving picture (null: everything is a still photo). */
    private val decoder: MotionDecoder? = null,
    /** The room left where the copy is kept. */
    private val freeBytes: () -> Long = { freeOn(dir) },
) {
    interface Imaging {
        /** What was read of the source and kept: its [mime] type, its size and the size kept. */
        data class Info(val mime: String, val width: Int, val height: Int, val keptW: Int, val keptH: Int)

        /** Reads the picture in [source] (EXIF turn applied, a first frame of an animation, transparency over black) and keeps it in [original], at most [WallpaperFrame.ORIGINAL_MAX_SIDE] long; a [WallpaperFailure] says why not. */
        fun keepOriginal(source: File, original: File): Info

        /** Draws the dash's frame from [original] into [frame] (a PNG of 526×300: the picture placed, toned and softened as [params] say, black around it and beyond the glass). */
        fun drawFrame(original: File, frame: File, params: WallpaperParams)

        /**
         * What draws each picture of a moving wallpaper on the frame as [params] say: the softening is the one [sample] needs (a picture of the middle of the piece; null: the first one drawn),
         * the same for all, so the movement does not flicker. Each call gives a picture of its own, of 526×300.
         */
        fun placer(params: WallpaperParams, sample: Bitmap?): (Bitmap) -> Bitmap = throw UnsupportedOperationException("no moving picture is drawn here")

        /** One of the pictures [placer] made, as the pack keeps it ([packed], 528×304), cut to the dash's 526×300 into [to]: the still picture of what moves. */
        fun keepFramed(packed: ByteArray, to: File) = to.writeBytes(packed)
    }

    sealed interface Outcome {
        data object Done : Outcome
        data class Failed(val problem: WallpaperProblem) : Outcome

        /** A later choice (or the going back to default) took place while this one was being read: this one was thrown away, the later one speaks for itself. */
        data object Superseded : Outcome

        /** Only for [edit]: a later save of the same picture took its place first, so this one is not kept and the later one stands; the picture is still there and saved, as the rider wanted. */
        data object Replaced : Outcome

        /** Only for [import]: it moves, and waits in [stagedFile] for the rider to choose the piece and the framing ([convert]). Nothing kept changed. */
        data class NeedsCut(val probe: MotionProbe) : Outcome
    }

    /**
     * What every store of one folder shares, whichever instance asks (the screens make a store each time): the lock of the swap of the kept files and their removal (never a read of a
     * provider, a decoding or a drawing), the numbers of the temporary files and of the choices, and the names of the temporary files in use.
     */
    private class Folder(val dir: File) {
        val swap = Any()

        /** One drawing of the moving pictures at a time: who waited finds them drawn. */
        val drawing = Any()
        val temps = AtomicLong()
        val chosen = AtomicLong()
        val live: MutableSet<String> = ConcurrentHashMap.newKeySet()
        val swept = AtomicBoolean(false)

        /** The generation of the photo in place: the number of the choice that put it there (or of the going back to default); an edit of the editor is judged by it; only under [swap]. */
        var applied = 0L

        /** How many times the files in place were replaced (a choice, the going back to default, an edit) since: a frame drawn again from older ones is not put over a newer; only under [swap]. */
        var revision = 0L

        /** The number of the last edit begun (the editor's "Salvar"); the later one begun is the one that stays, whichever ends first. */
        val edits = AtomicLong()

        /** Whether the frame was already drawn again, in this process, for the marker of an edit that did not end: one try for each marker, not one for each reader; only under [swap]. */
        var repairTried = false

        /** The number of the latest edit whose files took their place; an edit begun before it is passed by when it ends; only under [swap]. */
        var editTaken = 0L

        // A temporary file with a name of its own in the folder (the number is shared by every store of it), noted as in use until [drop].
        fun temp(kind: String): File = File(dir, "$kind.${temps.incrementAndGet()}").also { live += it.name }

        fun drop(file: File) {
            file.delete()
            live -= file.name
        }

        // The temporary files nobody is using: the live names are left alone.
        fun sweep() {
            dir.list()?.filter { isTemporary(it) && it !in live }?.forEach { File(dir, it).delete() }
        }
    }

    private val folder = folders.getOrPut(dir.absoluteFile.normalize().path) { Folder(dir) }

    init {
        // The leftovers of a process that ended in the middle of a choice, once for the folder (nobody here is using them yet).
        if (folder.swept.compareAndSet(false, true)) folder.sweep()
    }

    val originalFile = File(dir, ORIGINAL)
    val frameFile = File(dir, FRAME)
    val paramsFile = File(dir, PARAMS)
    val motionFramesFile = File(dir, MOTION_FRAMES)
    val sourceFile = File(dir, SOURCE)

    /** The copy of a moving picture that waits for the rider's cut; gone once it is converted or given up, and with its folder if the app ends before ([WallpaperGallery.sweep]). */
    val stagedFile = File(dir, STAGED)

    /** Exists only while an edit is swapping its two files in (and after a process died in the middle of it): the frame in place may not be the one of the parameters in place. */
    private val pendingFile = File(dir, PENDING)

    /** How the kept photo is placed on the frame now: what the editor saved, or the whole photo for a photo just chosen. */
    fun params(): WallpaperParams = WallpaperParams.parse(runCatching { paramsFile.takeIf { it.isFile }?.readText() }.getOrNull())

    /** Whether a finished frame is kept. */
    fun hasFrame(): Boolean = frameFile.length() > 0L

    /** Whether the frame can be had: kept, or drawn again from the kept original. */
    fun hasPicture(): Boolean = hasFrame() || originalFile.length() > 0L

    /**
     * Takes the picture [open] gives (the system's picker answer, read at once) into the copy kept here. [Outcome.Done] when it is kept; [Outcome.Failed] with why when it is not, nothing
     * changed. Meant for a thread of its own (it reads and decodes a photo). The source is read and decoded OUTSIDE the lock, into temporary files of its own: a provider that
     * stalls holds no monitor, so the ride's reading of the frame and the "back to default" go on; only the swap of the files is under [swap].
     * What moves (by its content, [MotionSniff], and then as the [decoder] says) is only copied to [stagedFile] ([Outcome.NeedsCut]), with [watch] asked whether to go on.
     * With [animatedAsStill] a GIF, a WebP or a PNG goes the photo's way, whatever it holds: its first picture is kept, with a photo's limit. A video is taken as always.
     */
    @Suppress("TooGenericExceptionCaught") // whatever a provider or a decoder throws is one outcome: the picture was not taken
    fun import(
        open: () -> InputStream?, choice: Long = beginChoice(), watch: ImportWatch = ImportWatch.NONE, animatedAsStill: Boolean = false,
    ): Outcome = taking { work, start ->
        val givenUp = { watch.cancelled || folder.chosen.get() != choice }
        makeFolder()
        val (bytes, mayMove) = copy(open() ?: throw WallpaperFailure(WallpaperProblem.NOT_READABLE), work.incoming, watch, givenUp, animatedAsStill)
        val probe = if (mayMove) decoder?.probe(work.incoming) else null
        if (probe != null) return@taking stage(choice, work.incoming, probe, givenUp)
        // A moving format that does not move is a photo, with a photo's limit.
        if (bytes > WallpaperFrame.MAX_SOURCE_BYTES) throw WallpaperFailure(WallpaperProblem.TOO_BIG)
        val info = keepFirst(work, work.incoming)
        val kept = !(mayMove && watch.cancelled) && swapIn(choice, work.original, work.frame)
        if (kept) {
            val took = (clockNs() - start) / NS_PER_MS
            log("wallpaper: kept ${info.mime} ${info.width}x${info.height} (${bytes / 1024} KiB) as ${info.keptW}x${info.keptH}, $took ms")
        }
        if (kept) Outcome.Done else Outcome.Superseded
    }

    /**
     * The piece [cut] of the moving picture waiting in [stagedFile], framed as [params] say, becomes the picture kept: its pictures and the first of them. The staged copy goes only when that
     * worked. [watch] is told how it goes and asked whether to go on. [address] is the original's, kept beside the pictures ([WallpaperSource]) so it can be cut again. Not for the main thread.
     */
    fun convert(
        cut: MotionCut, params: WallpaperParams, choice: Long = beginChoice(), watch: ImportWatch = ImportWatch.NONE, address: String? = null,
    ): Outcome = taking { work, start ->
        val reader = decoder
        if (reader == null || stagedFile.length() == 0L) return@taking Outcome.Failed(WallpaperProblem.MISSING)
        val givenUp = { watch.cancelled || folder.chosen.get() != choice }
        watch.moving()
        val sample = reader.picture(stagedFile, cut.startMs + cut.lengthMs / 2, MotionLimits.MAX_SIDE)
        val motion = reader.decode(stagedFile, work.pack, cut, imaging.placer(params.sanitized(), sample), givenUp) { watch.progress(it) }
            ?: throw WallpaperFailure(WallpaperProblem.UNSUPPORTED)
        imaging.keepFramed(MotionPack.Reader(work.pack).use { it.jpeg(0) }, work.incoming)
        keepFirst(work, work.incoming)
        val source = WallpaperSource(WallpaperKind.ofMime(motion.mime), address, cut.startMs, cut.lengthMs, params.sanitized())
        val kept = !watch.cancelled && swapIn(choice, work.original, work.frame, work.pack, source, work.source)
        if (!kept) return@taking Outcome.Superseded
        stagedFile.delete()
        if (motion.shorter) watch.shortened()
        log(keptLine(motion, cut, (clockNs() - start) / NS_PER_MS))
        Outcome.Done
    }

    /** The staged copy of a moving picture goes (the rider gave it up). */
    fun unstage() {
        stagedFile.delete()
    }

    // One taking of a picture, with its temporary files and its failures.
    @Suppress("TooGenericExceptionCaught") // as in import
    private fun taking(take: (Work, start: Long) -> Outcome): Outcome {
        val start = clockNs()
        val work = Work()
        return try {
            take(work, start)
        } catch (_: CancellationException) {
            log("wallpaper: the choice was given up while it was converted")
            Outcome.Superseded
        } catch (e: Exception) {
            val problem = WallpaperProblems.ofChoosing(e)
            log("wallpaper: the picture was not kept ($problem, ${e.javaClass.simpleName}), ${(clockNs() - start) / NS_PER_MS} ms")
            Outcome.Failed(problem)
        } catch (e: OutOfMemoryError) {
            log("wallpaper: the picture was not kept (${WallpaperProblem.TOO_BIG}, ${e.javaClass.simpleName})")
            Outcome.Failed(WallpaperProblem.TOO_BIG)
        } finally {
            work.all.forEach(folder::drop)
        }
    }

    private fun stage(choice: Long, copy: File, probe: MotionProbe, givenUp: () -> Boolean): Outcome {
        if (givenUp() || choice != folder.chosen.get()) return Outcome.Superseded
        replace(copy, stagedFile)
        val told = "${probe.mime} ${probe.width}x${probe.height}, ${probe.durationMs} ms, ${stagedFile.length() / 1024} KiB"
        log("wallpaper: a moving picture waits for its cut: $told")
        return Outcome.NeedsCut(probe)
    }

    /** The temporary files of one taking. */
    private inner class Work {
        val incoming = folder.temp(INCOMING)
        val original = folder.temp(ORIGINAL + TEMP)
        val frame = folder.temp(FRAME + TEMP)
        val pack = folder.temp(MOTION_FRAMES + TEMP)
        val source = folder.temp(SOURCE + TEMP)
        val all get() = listOf(incoming, original, frame, pack, source)
    }

    // The still picture of what was taken ([from]: the photo itself, or the first picture of what moves), ready to be swapped in.
    private fun keepFirst(work: Work, from: File): Imaging.Info {
        val info = imaging.keepOriginal(from, work.original)
        imaging.drawFrame(work.original, work.frame, WallpaperParams.DEFAULT)
        // Both are there before either takes its place: a half of a new picture never stands beside the other half of the old.
        if (work.original.length() == 0L || work.frame.length() == 0L) throw IOException("the copy or the frame is empty")
        return info
    }

    private fun keptLine(motion: MotionInfo, cut: MotionCut, took: Long): String =
        "wallpaper: kept ${motion.mime} ${motion.width}x${motion.height} as a moving picture of ${motion.keptW}x${motion.keptH}, ${motion.frames} pictures, " +
            "${cut.lengthMs} ms from ${cut.startMs} ms, ${motionFramesFile.length() / 1024} KiB, read by ${motion.route}, $took ms"

    // The source into [to]: a photo up to its own limit; what may move up to the larger one, with the phone's room looked at before and as it grows. The size, and whether it may move.
    private fun copy(input: InputStream, to: File, watch: ImportWatch, givenUp: () -> Boolean, animatedAsStill: Boolean): Pair<Long, Boolean> {
        if (decoder == null) return copyLimited(input, to) to false
        return BufferedInputStream(input).use { from ->
            val head = headOf(from)
            val mayMove = MotionSniff.mayMove(head) && !(animatedAsStill && MotionSniff.kind(head) in ANIMATIONS)
            if (mayMove) watch.moving()
            to.outputStream().use { out -> (if (mayMove) copyMoving(from, out, givenUp) else copyUpTo(from, out)) to mayMove }
        }
    }

    private fun headOf(input: BufferedInputStream): ByteArray {
        input.mark(MotionSniff.HEAD_BYTES)
        val head = ByteArray(MotionSniff.HEAD_BYTES)
        var n = 0
        while (n < head.size) {
            val read = input.read(head, n, head.size - n)
            if (read <= 0) break
            n += read
        }
        input.reset()
        return head.copyOf(n)
    }

    private fun needRoom() {
        if (freeBytes() < ROOM_TO_LEAVE) throw WallpaperFailure(WallpaperProblem.NO_ROOM)
    }

    private fun copyMoving(from: InputStream, out: OutputStream, givenUp: () -> Boolean): Long {
        val buffer = ByteArray(BUFFER)
        var total = 0L
        var lookAt = 0L
        while (true) {
            if (givenUp()) throw CancellationException()
            if (total >= lookAt) {
                needRoom()
                lookAt = total + ROOM_LOOK_EVERY
            }
            val n = from.read(buffer)
            if (n < 0) return total
            total += n
            if (total > MotionLimits.MAX_SOURCE_BYTES) throw WallpaperFailure(WallpaperProblem.TOO_BIG)
            out.write(buffer, 0, n)
        }
    }

    /** Whether the kept picture moves. */
    fun hasMotion(): Boolean = motionFramesFile.length() > 0L

    /** The pictures of the movement; null when there is none. */
    fun motionFrames(): File? = motionFramesFile.takeIf { hasMotion() }

    /** The time between the pictures of the movement, in ms, and how long one round of it takes; null when there is none (or its file does not open). */
    fun motionPace(): Pair<Int, Long>? = motionFrames()?.let { file ->
        runCatching { MotionPack.Reader(file).use { it.frameMs to it.count.toLong() * it.frameMs } }.getOrNull()
    }

    /** What is kept of the moving picture's original; null when there is none, or its file does not read. */
    fun source(): WallpaperSource? = WallpaperSource.parse(runCatching { sourceFile.takeIf { it.isFile }?.readText() }.getOrNull())

    /** What the kept picture is. One that moves with no kind kept (from before it was) is a video. */
    fun kind(): WallpaperKind = if (!hasMotion()) WallpaperKind.IMAGE else source()?.kind ?: WallpaperKind.VIDEO

    // Under [swap].
    private fun dropMotion() {
        motionFramesFile.delete()
        sourceFile.delete()
    }

    // Under [swap]. A write that fails leaves the moving picture as it is, only with nothing to cut it again from; the log says the failure's class, never the address.
    private fun keepSource(source: WallpaperSource, temp: File) {
        try {
            temp.writeText(source.serialized())
            replace(temp, sourceFile)
        } catch (e: IOException) {
            log("wallpaper: the original's address could not be kept (${e.javaClass.simpleName})")
        }
    }

    // The app's own folder that cannot be made is the phone's room, not the picture (the file inside it would only say it was not found).
    private fun makeFolder() {
        dir.mkdirs()
        if (!dir.isDirectory) throw WallpaperFailure(WallpaperProblem.NO_ROOM)
    }

    // The files of [choice] take their place only if it is still the latest choice made: one that was passed by while it was being read leaves the later one's frame alone.
    private fun swapIn(
        choice: Long, original: File, frame: File, pack: File? = null, source: WallpaperSource? = null, sourceTemp: File? = null,
    ): Boolean = synchronized(folder.swap) {
        (choice == folder.chosen.get()).also { latest ->
            if (latest) {
                // The movement of the picture before goes first: a process that dies from here on leaves a still picture, never the movement of another.
                dropMotion()
                replace(original, originalFile)
                replace(frame, frameFile)
                // A photo just chosen is placed whole; what the editor saved of the one before is not its.
                paramsFile.delete()
                pendingFile.delete()
                pack?.let { replace(it, motionFramesFile) }
                if (source != null && sourceTemp != null) keepSource(source, sourceTemp)
                folder.applied = choice
                folder.revision++
                WallpaperChanges.bump()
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
        // An edit that did not end (the process died between its two files) leaves the marker: the frame in place may not be the one of the parameters in place, so it is drawn again from them.
        // One try for each marker in this process: a drawing that fails is not repeated for every thumbnail and every slide, and the frame in place goes on being the one read.
        val (seen, unsure) = synchronized(folder.swap) {
            val unsure = pendingFile.exists() && !folder.repairTried
            if (unsure) folder.repairTried = true
            folder.revision to unsure
        }
        return when {
            !force && !unsure && hasFrame() -> true
            originalFile.length() == 0L -> false
            else -> redraw(seen, force || unsure, damaged = force, repairing = unsure)
        }
    }

    @Suppress("TooGenericExceptionCaught") // as in import
    private fun redraw(seen: Long, force: Boolean, damaged: Boolean, repairing: Boolean): Boolean {
        val frame = folder.temp(FRAME + TEMP)
        return try {
            imaging.drawFrame(originalFile, frame, params())
            val taken = synchronized(folder.swap) {
                (folder.revision == seen && (force || !hasFrame())).also {
                    if (it) {
                        replace(frame, frameFile)
                        pendingFile.delete()
                        WallpaperChanges.bump()
                    }
                }
            }
            if (taken) log("wallpaper: the frame was drawn again from the kept picture")
            hasFrame()
        } catch (e: Exception) {
            log("wallpaper: the frame could not be drawn again (${e.javaClass.simpleName})")
            kept(damaged)
        } catch (e: OutOfMemoryError) {
            log("wallpaper: the frame could not be drawn again (${e.javaClass.simpleName})")
            // A shortage of memory passes: the repair of the marker is tried again by the next read (one try for each read, never a loop). Any other failure is tried once.
            if (repairing) synchronized(folder.swap) { folder.repairTried = false }
            kept(damaged)
        } finally {
            folder.drop(frame)
        }
    }

    // After a drawing that failed: the frame in place is still what the ride reads, unless it was found damaged (that is why it was being drawn again).
    private fun kept(damaged: Boolean): Boolean = !damaged && hasFrame()

    /** The kept picture goes (the rider went back to the default one); a choice still being read is passed by, and leftovers of dead processes go. */
    fun clear() {
        synchronized(folder.swap) {
            originalFile.delete()
            frameFile.delete()
            paramsFile.delete()
            pendingFile.delete()
            dropMotion()
            unstage()
            folder.applied = folder.chosen.incrementAndGet()
            folder.revision++
            WallpaperChanges.bump()
        }
        folder.sweep()
    }

    /**
     * The editor's "Salvar": the kept photo drawn again as [params] say, and both the frame and the parameters take their place. The drawing is outside the lock; the swap is under it
     * and only if the photo in place is still the one drawn from (a choice made meanwhile has its own frame) and no edit begun after this one has taken its place already: of two saves
     * that overlap the later one stays, whichever ends first ([Outcome.Replaced] for the other, which is still saved: the later one is the picture's); [Outcome.Superseded] is for a picture that
     * was chosen again, removed or cleared meanwhile (this save is not for it, nothing of it is kept). [Outcome.Failed] leaves what was kept as it was.
     *
     * The two files cannot be replaced as one: the parameters go first, under a marker ([PENDING]) that is removed only when the frame is in place too. A process that died in between
     * leaves the marker, and the next [rebuildFrame] draws the frame again from the parameters that are in place, so the two never stay apart. A move that fails while the process lives
     * puts the earlier parameters back and removes the marker: [Outcome.Failed] leaves everything as it was.
     */
    @Suppress("TooGenericExceptionCaught") // as in import
    fun edit(params: WallpaperParams): Outcome {
        if (originalFile.length() == 0L) return Outcome.Failed(WallpaperProblem.MISSING)
        val saved = params.sanitized()
        val seen = synchronized(folder.swap) { folder.applied }
        val ticket = folder.edits.incrementAndGet()
        val frame = folder.temp(FRAME + TEMP)
        val kept = folder.temp(PARAMS + TEMP)
        return try {
            imaging.drawFrame(originalFile, frame, saved)
            kept.writeText(saved.serialized())
            // 0 taken, 1 passed by a later save of the same picture, 2 the picture was chosen again, removed or cleared meanwhile.
            val state = synchronized(folder.swap) {
                when {
                    folder.applied != seen -> STATE_GONE
                    ticket <= folder.editTaken -> STATE_REPLACED
                    else -> STATE_TAKEN.also {
                        swapEdit(frame, kept)
                        folder.editTaken = ticket
                        folder.revision++
                        WallpaperChanges.bump()
                    }
                }
            }
            when (state) {
                STATE_TAKEN -> Outcome.Done.also { log("wallpaper: the frame was drawn again with the editor's parameters") }
                STATE_REPLACED -> Outcome.Replaced
                else -> Outcome.Superseded
            }
        } catch (e: Exception) {
            log("wallpaper: the editor's frame could not be drawn (${e.javaClass.simpleName})")
            Outcome.Failed(WallpaperProblems.ofDrawing(e))
        } catch (e: OutOfMemoryError) {
            log("wallpaper: the editor's frame could not be drawn (${e.javaClass.simpleName})")
            Outcome.Failed(WallpaperProblem.TOO_BIG)
        } finally {
            folder.drop(frame)
            folder.drop(kept)
        }
    }

    // Under [swap]: the marker, the parameters, the frame, and the marker gone. A process that dies in between leaves the marker, so the frame is drawn again from what is in place. A move that
    // fails (the process lives) puts the parameters that were there back (moved from a copy made before, never written over: a write that failed would leave them empty) and takes the marker
    // away: the save is Failed and everything is as it was. If putting them back fails too, the new parameters and the marker stay, and the frame is drawn again from them at the next read.
    private fun swapEdit(frame: File, kept: File) {
        if (frame.length() == 0L || kept.length() == 0L) throw IOException("an empty frame or parameters")
        val backup = backupOfParams()
        try {
            pendingFile.writeText(PENDING)
            folder.repairTried = false
            var placed = false
            try {
                replace(kept, paramsFile)
                placed = true
                midEdit()
                replace(frame, frameFile)
            } catch (e: IOException) {
                if (!placed || putBack(backup)) pendingFile.delete()
                throw e
            }
            pendingFile.delete()
        } finally {
            backup?.let(folder::drop)
        }
    }

    // A copy of the parameters in place (null: there are none). A copy that fails is dropped here, at once: the caller never sees it, so nobody else would.
    private fun backupOfParams(): File? {
        if (!paramsFile.isFile) return null
        val copy = folder.temp(PARAMS + TEMP)
        var copied = false
        try {
            copyFile(paramsFile, copy)
            copied = true
        } finally {
            if (!copied) folder.drop(copy)
        }
        return copy
    }

    // The parameters that were in place come back (none: there were none); false when that failed too.
    private fun putBack(backup: File?): Boolean = try {
        if (backup != null) Files.move(backup.toPath(), paramsFile.toPath(), StandardCopyOption.REPLACE_EXISTING) else Files.deleteIfExists(paramsFile.toPath())
        true
    } catch (e: IOException) {
        log("wallpaper: the earlier parameters could not be put back (${e.javaClass.simpleName})")
        false
    }

    /** The number of a new choice: the caller that may have to give it up ([supersede]) takes it first and hands it to [import]. */
    fun beginChoice(): Long = folder.chosen.incrementAndGet()

    /**
     * The [choice] that is being read is given up (it took too long and the rider was told so): if it ends later, it is thrown away and does not take the place of the picture the rider
     * has. Only that one: if a later choice was made, it is already passed by and the later one is left alone.
     */
    fun supersede(choice: Long) {
        folder.chosen.compareAndSet(choice, choice + 1)
    }

    private fun replace(from: File, to: File) {
        if (from.length() == 0L) throw IOException("an empty ${to.name}")
        Files.move(from.toPath(), to.toPath(), StandardCopyOption.REPLACE_EXISTING)
    }

    companion object {
        private val folders = ConcurrentHashMap<String, Folder>()

        const val ORIGINAL = "original.jpg"
        const val FRAME = "frame.png"
        const val PARAMS = "params.txt"
        private const val PENDING = "edit.pending"
        const val MOTION_FRAMES = "motion.frames"
        const val STAGED = "source.staged"
        const val SOURCE = "source.txt"

        /** The room a moving picture's copy never takes from the phone, and how often it is looked at. */
        private const val ROOM_TO_LEAVE = 100L * 1024 * 1024
        private const val ROOM_LOOK_EVERY = 8L * 1024 * 1024

        private const val STATE_TAKEN = 0
        private const val STATE_REPLACED = 1
        private const val STATE_GONE = 2

        /** The pictures that may move ([MotionSniff]): the ones an earlier version kept as a photo of their first picture. */
        private val ANIMATIONS = setOf(MotionKind.GIF, MotionKind.WEBP, MotionKind.PNG)
        private const val INCOMING = "incoming.tmp"
        private const val TEMP = ".tmp"

        /** Whether [name] is a temporary file of a taking or of an edit. */
        fun isTemporary(name: String): Boolean = "$TEMP." in name
        private const val NS_PER_MS = 1_000_000L
    }
}

private const val BUFFER = 64 * 1024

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

// The room really free: the copy must not make the system throw away other apps' caches.
@SuppressLint("UsableSpace")
private fun freeOn(dir: File): Long = dir.usableSpace
