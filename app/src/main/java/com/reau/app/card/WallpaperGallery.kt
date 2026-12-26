package com.reau.app.card

import java.io.File
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * The gallery of the wallpaper's pictures in the app's own folder: `gallery.txt` ([WallpaperGalleryState], what is marked, looked at and the interval) and one folder for each picture,
 * `img/<name>`, kept by a [WallpaperStore] of its own (the photo reduced, its framing, and the finished frame), so every picture keeps the framing the rider gave it and the ride reads only the
 * finished frames. [storeOf] makes the store of a folder (the part that needs Android is in it), so the rest is tested on the JVM.
 *
 * The first time it is read after an update that had one picture only (the files `original.jpg`, `params.txt` and `frame.png` right in the folder), that picture is moved into the gallery as
 * its first, marked and looked at ([migrate]): whoever had a wallpaper keeps it, now as the one picture marked.
 */
@Suppress("TooManyFunctions") // one small entry per thing the folder is asked, all over the one lock
class WallpaperGallery(
    private val root: File,
    private val examples: List<String>,
    private val log: (String) -> Unit = {},
    private val storeOf: (File) -> WallpaperStore,
) {
    private val stateFile = File(root, STATE)

    /** The gallery as it is (what was kept, with a single picture of an earlier version carried over; never throws: a list that was lost is begun again with the pictures of the rider's in the folder). */
    fun state(): WallpaperGalleryState = synchronized(LOCK) { read() }

    /** The gallery after [change], kept at once (all of it or nothing, an [IOException] saying nothing); the pictures' own files are not touched. */
    fun update(change: (WallpaperGalleryState) -> WallpaperGalleryState): WallpaperGalleryState = synchronized(LOCK) {
        change(read()).checked(examples).also(::keep)
    }

    /** The pictures marked, in the order they come (what the slides play). */
    fun playlist(): List<String> = state().playlist(examples)

    /** The folder of the picture named [id]; [id] must be a name of this gallery. */
    fun dirOf(id: String): File {
        require(WallpaperGalleryState.isId(id)) { "not a name of the gallery" }
        return File(File(root, IMAGES), id)
    }

    fun store(id: String): WallpaperStore = storeOf(dirOf(id))

    /** A name for a picture of the rider's own that is about to be taken (it is in the gallery only when [adopt] says so). */
    fun reserve(): String = synchronized(LOCK) {
        val (counted, id) = read().reserved()
        keep(counted)
        takenHere += dirOf(id).absolutePath
        id
    }

    /** The picture [id], taken into its folder, is now in the gallery and the one looked at: the only one marked, or one more of the slides if two or more were marked ([WallpaperGalleryState.adopted]).
     * [wanted], asked of the gallery as it is at that very moment, says whether it still is to be: if not, the picture is not in it and nothing changes. */
    fun adopt(id: String, wanted: (WallpaperGalleryState) -> Boolean = { true }): WallpaperGalleryState = update { if (wanted(it)) it.adopted(id) else it }

    /** [state] is the gallery after [replace]; [inPlace] when the old picture was still there and the new one took its place. */
    data class Replacement(val state: WallpaperGalleryState, val inPlace: Boolean)

    /**
     * The picture [new], taken into its folder, takes the place of [old] ([WallpaperGalleryState.replaced]). The gallery is written first (all of it or nothing, an [IOException] leaves [old]
     * as it was) and only then do [old]'s files go.
     */
    fun replace(old: String, new: String): Replacement = synchronized(LOCK) {
        var inPlace = false
        val after = update {
            inPlace = old in it.users
            it.replaced(old, new)
        }
        if (inPlace) discard(old)
        Replacement(after, inPlace)
    }

    /** The addresses of the originals that the pictures in the folder were cut from, listed or not. */
    fun sourceAddresses(): Set<String> = synchronized(LOCK) {
        File(root, IMAGES).list().orEmpty().filter(WallpaperGalleryState::isUserId).mapNotNull { store(it).source()?.address }.toSet()
    }

    /** What came of a picture that was not taken: its folder goes (nothing of a failed choice stays on the phone). */
    fun discard(id: String) {
        val store = store(id)
        store.clear()
        dirOf(id).deleteRecursively()
    }

    /**
     * The rider's own picture [id] is gone from the gallery and from the phone. The examples are not removed (they are the app's own). The gallery is written first, so an app that ends in the middle
     * leaves files nothing reads and not a picture without them. On a full phone the files go and make the room, and it is written after; if even then it cannot be, the picture is out all the
     * same: what is read never has a picture with no files ([read]).
     */
    fun delete(id: String): WallpaperGalleryState = synchronized(LOCK) {
        require(WallpaperGalleryState.isUserId(id)) { "only a picture of the rider's own is deleted" }
        val kept = read().without(id).checked(examples)
        val written = tryKeep(kept)
        discard(id)
        if (!written) tryKeep(kept)
        kept
    }

    private fun tryKeep(state: WallpaperGalleryState): Boolean = try {
        keep(state)
        true
    } catch (e: IOException) {
        log("wallpaper: a picture is being removed and the gallery could not be written yet (${e.javaClass.simpleName})")
        false
    }

    /**
     * What an app that ended in the middle of a taking or of a removal left behind goes: of the folders of the rider's own pictures that the gallery does not list, the ones with no picture in them,
     * and the temporary files of the others. A folder with a picture is never removed, listed or not: a list that was lost and begun again may not know the pictures of before. Nor is anything of
     * one taken in this run of the app touched (it may be still on its way, [reserve]), and nothing at all unless `gallery.txt` is there and reads whole, exactly as it is written.
     */
    fun sweep() = synchronized(LOCK) {
        val text = runCatching { stateFile.readText() }.getOrNull().orEmpty()
        val written = WallpaperGalleryState.parse(text)
        if (written.serialized() == text) {
            val left = File(root, IMAGES).listFiles().orEmpty()
                .filter { WallpaperGalleryState.isUserId(it.name) && it.name !in written.users && it.absolutePath !in takenHere }
            val (pictures, empty) = left.partition { dir -> listOf(WallpaperStore.ORIGINAL, WallpaperStore.FRAME).any { File(dir, it).exists() } }
            pictures.forEach { dir -> dir.listFiles().orEmpty().filter { WallpaperStore.isTemporary(it.name) }.forEach { it.delete() } }
            empty.forEach { it.deleteRecursively() }
            if (left.isNotEmpty()) log("wallpaper: ${empty.size} folder(s) of no picture were removed, ${pictures.size} with a picture not in the list stay")
        }
    }

    private fun read(): WallpaperGalleryState {
        migrate()
        val text = runCatching { stateFile.takeIf { it.isFile }?.readText() }.getOrNull()
        val written = WallpaperGalleryState.parse(text)
        val folders = runCatching { File(root, IMAGES).list().orEmpty() }.getOrDefault(emptyArray()).filter(WallpaperGalleryState::isUserId)
            .sortedByDescending(::count)
        // The list was lost (it is not there, or it is not a list at all): the pictures still in the folder come back to it, with no mark. A removal takes the files with it, so none comes
        // back that the rider removed. Not with a list that reads, which is what says what he removed, nor with one that is there and could not be opened just now.
        val lost = !singlePending() && (!stateFile.exists() || text != null && !WallpaperGalleryState.isList(text))
        // A picture whose files are gone (removed when the file could not be written, [delete], or by an app that ended in the middle) is not in the gallery.
        val state = written.copy(users = (if (lost) folders else written.users).filter { WallpaperGalleryState.isUserId(it) && hasFiles(it) }).checked(examples)
        // A name is never given twice: the folders that are there count, even when the file that counted them is gone or did not read.
        val highest = folders.maxOfOrNull(::count) ?: 0
        return if (state.nextUser > highest) state else state.copy(nextUser = highest + 1)
    }

    private fun count(id: String): Int = id.removePrefix(WallpaperGalleryState.USER_PREFIX).toInt()

    private fun hasFiles(id: String): Boolean = listOf(WallpaperStore.ORIGINAL, WallpaperStore.FRAME).any { File(dirOf(id), it).length() > 0L }

    // A change of the rider's. While a single picture of an earlier version is still to be moved ([migrate] failed just now), nothing is written: `gallery.txt` is what says the move is done, and
    // that picture is the only copy there is.
    private fun keep(state: WallpaperGalleryState) {
        if (singlePending()) throw IOException("the picture of an earlier version is still to be moved")
        write(state)
    }

    private fun singlePending(): Boolean = !stateFile.isFile && File(root, WallpaperStore.ORIGINAL).length() > 0L

    private fun write(state: WallpaperGalleryState) {
        root.mkdirs()
        val temp = File(root, "$STATE.tmp")
        temp.writeText(state.serialized())
        // At once: the list is the old one or the new one, with no moment without any (the plain move takes the old one away first).
        try {
            Files.move(temp.toPath(), stateFile.toPath(), StandardCopyOption.ATOMIC_MOVE)
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(temp.toPath(), stateFile.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
        WallpaperChanges.bump()
    }

    /**
     * A single picture of an earlier version (its files right in the folder) becomes the gallery's first, marked and looked at. The frame is left to be drawn again, as the automatic lightness says.
     * The files are copied first, then `gallery.txt` is written (that is what makes it done), and only then are the old ones removed, as far as that can be: a failure before the file
     * is written leaves the old files whole and the next read starts again; one after it leaves old files that nothing reads.
     */
    @Suppress("TooGenericExceptionCaught") // a move that fails leaves the old files where they are, and the next read tries again
    private fun migrate() {
        if (!singlePending()) return
        val original = File(root, WallpaperStore.ORIGINAL)
        try {
            val (counted, id) = WallpaperGalleryState().reserved()
            val dir = dirOf(id)
            dir.mkdirs()
            Files.copy(original.toPath(), File(dir, WallpaperStore.ORIGINAL).toPath(), StandardCopyOption.REPLACE_EXISTING)
            val params = File(root, WallpaperStore.PARAMS)
            if (params.isFile) Files.copy(params.toPath(), File(dir, WallpaperStore.PARAMS).toPath(), StandardCopyOption.REPLACE_EXISTING)
            write(counted.withUser(id).onlyMarked(id))
            listOf(original, params, File(root, WallpaperStore.FRAME)).forEach { it.delete() }
        } catch (e: IOException) {
            // The old files are whole until gallery.txt is written; the gallery is empty until the next read tries again.
            log("wallpaper: the picture of an earlier version could not be moved into the gallery (${e.javaClass.simpleName})")
            // Not for want of room: the picture itself does not read any more. It is put aside (not removed), so the gallery goes on without it.
            if (runCatching { original.readBytes() }.isFailure) original.renameTo(File(root, "${WallpaperStore.ORIGINAL}.unread"))
        }
    }

    companion object {
        private const val STATE = "gallery.txt"
        private const val IMAGES = "img"
        private val LOCK = Any()

        /** The folders given in this run of the app ([reserve]); only under [LOCK]. */
        private val takenHere = HashSet<String>()
    }
}
