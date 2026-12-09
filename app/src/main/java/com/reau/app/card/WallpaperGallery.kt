package com.reau.app.card

import java.io.File
import java.io.IOException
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

    /** The gallery as it is (what was kept, with a single picture of an earlier version carried over; never throws: a file that does not read is the empty gallery). */
    fun state(): WallpaperGalleryState = synchronized(LOCK) { read() }

    /** The gallery after [change], kept at once (all of it or nothing); the pictures' own files are not touched. */
    fun update(change: (WallpaperGalleryState) -> WallpaperGalleryState): WallpaperGalleryState = synchronized(LOCK) {
        change(read()).checked(examples).also(::write)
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
        write(counted)
        id
    }

    /** The picture [id], taken into its folder, is now in the gallery as the only one marked and the one looked at. */
    fun adopt(id: String): WallpaperGalleryState = update { it.withUser(id).onlyMarked(id) }

    /** What came of a picture that was not taken: its folder goes (nothing of a failed choice stays on the phone). */
    fun discard(id: String) {
        val store = store(id)
        store.clear()
        dirOf(id).deleteRecursively()
    }

    /** The rider's own picture [id] is gone from the gallery and from the phone. The examples are not removed (they are the app's own). */
    fun delete(id: String): WallpaperGalleryState {
        require(WallpaperGalleryState.isUserId(id)) { "only a picture of the rider's own is deleted" }
        val kept = update { it.without(id) }
        discard(id)
        return kept
    }

    private fun read(): WallpaperGalleryState {
        migrate()
        val text = runCatching { stateFile.takeIf { it.isFile }?.readText() }.getOrNull()
        return WallpaperGalleryState.parse(text).checked(examples)
    }

    private fun write(state: WallpaperGalleryState) {
        root.mkdirs()
        val temp = File(root, "$STATE.tmp")
        temp.writeText(state.serialized())
        Files.move(temp.toPath(), stateFile.toPath(), StandardCopyOption.REPLACE_EXISTING)
        WallpaperChanges.bump()
    }

    /** A single picture of an earlier version (its files right in the folder) becomes the gallery's first, marked and looked at. The frame is left to be drawn again, as the new lightness says. */
    @Suppress("TooGenericExceptionCaught") // a move that fails leaves the old files where they are, and the next read tries again
    private fun migrate() {
        if (stateFile.isFile) return
        val original = File(root, WallpaperStore.ORIGINAL)
        if (original.length() == 0L) return
        try {
            val (counted, id) = WallpaperGalleryState().reserved()
            val dir = dirOf(id)
            dir.mkdirs()
            Files.move(original.toPath(), File(dir, WallpaperStore.ORIGINAL).toPath(), StandardCopyOption.REPLACE_EXISTING)
            val params = File(root, WallpaperStore.PARAMS)
            if (params.isFile) Files.move(params.toPath(), File(dir, WallpaperStore.PARAMS).toPath(), StandardCopyOption.REPLACE_EXISTING)
            File(root, WallpaperStore.FRAME).delete()
            write(counted.withUser(id).onlyMarked(id))
        } catch (e: IOException) {
            // The files stay where they were; the gallery is empty until the next read tries again.
            log("wallpaper: the picture of an earlier version could not be moved into the gallery (${e.javaClass.simpleName})")
        }
    }

    companion object {
        private const val STATE = "gallery.txt"
        private const val IMAGES = "img"
        private val LOCK = Any()
    }
}
