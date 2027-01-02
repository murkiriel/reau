package com.reau.app.backup

import com.reau.app.card.WallpaperGallery
import com.reau.app.card.WallpaperGalleryState
import com.reau.app.card.WallpaperStore
import com.reau.app.card.motion.MotionPack
import com.reau.app.trips.writeWhole
import java.io.File
import java.io.InputStream

/** What tells a picture that came in a file from anything else before the ride reads it: [photo], a picture no larger than REau keeps, and [frame], one of a movement, of the size of the dash's video. */
internal class PictureLook(val photo: (File) -> Boolean, val frame: (ByteArray) -> Boolean)

/** The name that each picture of a file has here, kept beside them in [folder], under a [name] that no file of a backup has. */
private class PictureNames(folder: File, name: String) {
    private val file = File(folder, name)

    fun read(): Map<String, String>? = file.takeIf { it.isFile }?.readLines()?.associate { it.substringBefore(' ') to it.substringAfter(' ') }

    /** What is not written is for this phone's lack of room, and not for the file. */
    fun keep(names: Map<String, String>) {
        val text = names.entries.joinToString("") { "${it.key} ${it.value}\n" }
        if (!file.writeWhole { it.write(text.toByteArray()) }) fail(BackupProblem.NO_ROOM)
    }
}

/**
 * The wallpaper's [gallery] in a backup: the rider's own pictures and the [examples] he touched, each as it is kept, with its framing and its movement; never the address of the original it was cut from, which is of this
 * phone and may say a name. Back from one, the pictures are added to those that are here, one that is here already is not added again, and none is removed; which are shown, and for how long, is as the file says.
 */
internal class BackupPictures(
    private val gallery: WallpaperGallery, private val examples: List<String>, private val look: PictureLook, private val storeOf: (File) -> WallpaperStore,
) {
    fun entries(): List<BackupEntry> {
        val state = gallery.state()
        val there = state.users + examples.filter { stillOf(gallery.dirOf(it)) != null }
        return listOf(BackupEntry(BackupNames.GALLERY, state.serialized())) + there.flatMap(::entriesOf)
    }

    private fun entriesOf(id: String): List<BackupEntry> {
        val store = gallery.store(id)
        fun entry(name: String, file: File) = BackupEntry(BackupNames.ofPicture(id, name), packed = true) { out -> file.inputStream().use { it.copyTo(out) } }
        return listOfNotNull(
            stillOf(gallery.dirOf(id))?.let { entry(WallpaperStore.ORIGINAL, it) },
            BackupEntry(BackupNames.ofPicture(id, WallpaperStore.PARAMS), store.params().serialized()),
            store.motionFrames()?.let { entry(WallpaperStore.MOTION_FRAMES, it) },
            store.source()?.let { BackupEntry(BackupNames.ofPicture(id, WallpaperStore.SOURCE), it.copy(address = null).serialized()) },
        )
    }

    /**
     * Looks at the pictures of a file, unpacked in [folder], draws the finished frame of each, throws away there what is no picture, and writes down which are here already: that reads them whole, and is not for [place],
     * which may come on the main thread. Nothing of the gallery changes.
     */
    fun prepare(folder: File): BackupSummary.Pictures {
        val listed = theirs(folder)?.let { it.users + examples }.orEmpty().filter { dirIn(folder, it).isDirectory }
        val good = listed.filter { runCatching { isGood(dirIn(folder, it)) }.getOrDefault(false) }
        File(folder, BackupNames.PICTURES).listFiles().orEmpty().filter { it.name !in good }.forEach { it.deleteRecursively() }
        val mine = gallery.state().users
        val own = good.filterNot { WallpaperGalleryState.isExample(it) }
        val twins = own.associateWith { id -> mine.firstOrNull { isSame(dirIn(folder, id), gallery.dirOf(it)) } }
        PictureNames(folder, TWINS).keep(twins.mapNotNull { (their, our) -> our?.let { their to it } }.toMap())
        return BackupSummary.Pictures(good.size, listed.size - good.size)
    }

    private fun isGood(dir: File): Boolean {
        val store = storeOf(dir)
        val moves = store.motionFrames()?.let { file -> MotionPack.Reader(file).use { pack -> (0 until pack.count).all { look.frame(pack.jpeg(it)) } } }
        if (!look.photo(store.originalFile) || moves == false) return false
        // Written again as this REau writes them: nothing else of what the file had is kept.
        store.paramsFile.writeText(store.params().serialized())
        val source = store.source()?.takeIf { store.hasMotion() }
        if (source == null) store.sourceFile.delete() else store.sourceFile.writeText(source.copy(address = null).serialized())
        return store.rebuildFrame()
    }

    /** Writes the gallery as it is in the folder [before], for [undo]. */
    fun keepBefore(before: File) {
        check(File(before, BackupNames.GALLERY).writeWhole { it.write(gallery.state().serialized().toByteArray()) })
        val touched = examples.filter { stillOf(gallery.dirOf(it)) != null }
        check(File(before, TOUCHED).writeWhole { it.write(touched.joinToString("\n").toByteArray()) })
    }

    /**
     * Moves the prepared pictures of [folder] into the gallery, and then says so in it. Which name each has here is written down before the first is moved: done again after REau ended in the middle, it goes on from there
     * and adds none twice. True when a picture is marked to be shown.
     */
    fun place(folder: File): Boolean {
        val theirs = theirs(folder)
        if (theirs != null) {
            val names = PictureNames(folder, HERE).let { kept -> kept.read() ?: named(folder, theirs).also(kept::keep) }
            for ((their, our) in names) move(dirIn(folder, their), gallery.dirOf(our))
            val marks = theirs.marked.mapNotNull(names::get).toSet()
            gallery.update { here ->
                val all = theirs.users.asReversed().mapNotNull(names::get).fold(here) { state, id -> state.withUser(id) }
                // With none of the pictures shown there to be had, the ones shown here go on.
                if (marks.isEmpty() && theirs.marked.isNotEmpty()) all
                else all.copy(marked = marks, focus = theirs.focus?.let(names::get) ?: marks.firstOrNull(), interval = theirs.interval)
            }
        }
        return gallery.playlist().isNotEmpty()
    }

    /** The gallery is as the folder [before] says, with none of the pictures that came; it throws when that is not done whole. */
    fun undo(folder: File, before: File) {
        val was = WallpaperGalleryState.parse(File(before, BackupNames.GALLERY).readText()).checked(examples)
        gallery.update { was.copy(nextUser = it.nextUser) }
        val there = was.users + File(before, TOUCHED).readLines()
        PictureNames(folder, HERE).read().orEmpty().values.filter { it !in there }.forEach(gallery::discard)
    }

    private fun theirs(folder: File): WallpaperGalleryState? =
        File(folder, BackupNames.GALLERY).takeIf { it.isFile }?.let { WallpaperGalleryState.parse(it.readText()).checked(examples) }

    private fun named(folder: File, theirs: WallpaperGalleryState): Map<String, String> {
        val mine = gallery.state().users
        val twins = PictureNames(folder, TWINS).read().orEmpty()
        return (theirs.users + examples).filter { dirIn(folder, it).isDirectory }.associateWith { id ->
            // One that went from here since it was looked at is taken as new.
            if (WallpaperGalleryState.isExample(id)) id else twins[id]?.takeIf { it in mine } ?: gallery.reserve()
        }
    }

    /** One that has its picture already stays as it is. */
    private fun move(from: File, to: File) {
        if (!from.isDirectory || stillOf(to) != null) return
        to.deleteRecursively()
        to.parentFile?.mkdirs()
        check(from.renameTo(to))
    }

    private companion object {
        const val HERE = "pictures.here"
        const val TWINS = "pictures.twins"
        const val TOUCHED = "examples.txt"

        fun dirIn(folder: File, id: String) = File(File(folder, BackupNames.PICTURES), id)

        /** The picture as it was taken, or, of one that lost it, the finished frame; null with neither. */
        fun stillOf(dir: File): File? = listOf(WallpaperStore.ORIGINAL, WallpaperStore.FRAME).map { File(dir, it) }.firstOrNull { it.length() > 0 }

        fun isSame(one: File, other: File): Boolean =
            isSameFile(stillOf(one), stillOf(other)) && isSameFile(File(one, WallpaperStore.MOTION_FRAMES), File(other, WallpaperStore.MOTION_FRAMES))

        private fun isSameFile(one: File?, other: File?): Boolean {
            val (here, there) = listOf(one, other).map { file -> file?.takeIf { it.length() > 0 } }
            if (here == null || there == null) return here == there
            return here.length() == there.length() && here.inputStream().buffered().use { a -> there.inputStream().buffered().use { b -> isSameStream(a, b) } }
        }

        private fun isSameStream(one: InputStream, other: InputStream): Boolean {
            while (true) {
                val next = one.read()
                if (next != other.read()) return false
                if (next < 0) return true
            }
        }
    }
}
