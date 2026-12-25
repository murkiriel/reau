package com.reau.app.card

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream

/** The gallery in the app's folder: one folder for each picture with its own framing, the file of marks, and what an earlier version's single picture becomes. */
class WallpaperGalleryTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val root get() = File(tmp.root, "wallpaper")
    private val examples = listOf("x_a", "x_b")

    private val imaging = object : WallpaperStore.Imaging {
        override fun keepOriginal(source: File, original: File): WallpaperStore.Imaging.Info {
            original.writeText("original of ${source.readText()}")
            return WallpaperStore.Imaging.Info("image/jpeg", 10, 10, 10, 10)
        }

        override fun drawFrame(original: File, frame: File, params: WallpaperParams) {
            frame.writeText("frame of ${original.readText()} with ${params.serialized()}")
        }
    }

    private fun gallery() = WallpaperGallery(root, examples) { dir -> WallpaperStore(dir, imaging) }
    private fun photo(text: String): () -> InputStream? = { ByteArrayInputStream(text.toByteArray()) }

    private fun take(gallery: WallpaperGallery, text: String): String {
        val id = gallery.reserve()
        assertEquals(WallpaperStore.Outcome.Done, gallery.store(id).import(photo(text)))
        gallery.adopt(id)
        return id
    }

    @Test
    fun `an empty folder is the empty gallery`() {
        assertEquals(WallpaperGalleryState(), gallery().state())
        assertTrue(gallery().playlist().isEmpty())
    }

    @Test
    fun `each picture has a folder of its own and a framing of its own`() {
        val gallery = gallery()
        val one = take(gallery, "one")
        val two = take(gallery, "two")
        assertEquals(listOf("u2", "u1"), listOf(two, one))
        assertEquals("original of one", gallery.store(one).originalFile.readText())
        assertEquals("original of two", gallery.store(two).originalFile.readText())
        gallery.store(one).edit(WallpaperParams(zoom = 2.0))
        assertEquals(2.0, gallery.store(one).params().zoom, 0.0)
        assertEquals("the other keeps the whole photo", 1.0, gallery.store(two).params().zoom, 0.0)
        assertEquals(File(File(root, "img"), "u1"), gallery.dirOf(one))
    }

    @Test
    fun `a picture just taken is the only one marked and the one looked at when one or none was marked`() {
        val gallery = gallery()
        val one = take(gallery, "one")
        val two = take(gallery, "two")
        val state = gallery.state()
        assertEquals(setOf(two), state.marked)
        assertEquals(two, state.focus)
        assertEquals(listOf(two, one), state.users)
    }

    @Test
    fun `the marks are kept in a file and read again by another gallery of the same folder`() {
        val gallery = gallery()
        take(gallery, "one")
        gallery.update { it.toggled("x_b").withInterval(SlideInterval.FIVE_MINUTES) }
        val again = gallery().state()
        assertEquals(setOf("u1", "x_b"), again.marked)
        assertEquals(SlideInterval.FIVE_MINUTES, again.interval)
        assertEquals(listOf("u1", "x_b"), gallery().playlist())
        assertTrue(File(root, "gallery.txt").isFile)
        assertFalse("nothing is left of the writing", File(root, "gallery.txt.tmp").exists())
    }

    @Test
    fun `a picture that was not taken is not in the gallery and its folder goes`() {
        val gallery = gallery()
        val id = gallery.reserve()
        val failed = gallery.store(id).import(open = { null })
        assertTrue(failed is WallpaperStore.Outcome.Failed)
        gallery.discard(id)
        assertFalse(gallery.dirOf(id).exists())
        assertTrue(gallery.state().users.isEmpty())
        assertEquals("the next one does not take its name", "u2", gallery.reserve())
    }

    @Test
    fun `a picture of the rider's own is removed from the gallery and from the phone, an example is not`() {
        val gallery = gallery()
        val one = take(gallery, "one")
        val two = take(gallery, "two")
        gallery.update { it.toggled(one) }
        val after = gallery.delete(two)
        assertEquals(listOf(one), after.users)
        assertEquals(setOf(one), after.marked)
        assertFalse(gallery.dirOf(two).exists())
        assertTrue(gallery.store(one).originalFile.isFile)
        val failure = runCatching { gallery.delete("x_a") }.exceptionOrNull()
        assertTrue(failure is IllegalArgumentException)
    }

    @Test
    fun `a name that is not a plain word has no folder`() {
        val failure = runCatching { gallery().dirOf("../outside") }.exceptionOrNull()
        assertTrue(failure is IllegalArgumentException)
    }

    @Test
    fun `the single picture of an earlier version becomes the first of the gallery, marked, with its framing and its frame to be drawn again`() {
        root.mkdirs()
        File(root, WallpaperStore.ORIGINAL).writeText("original of old")
        File(root, WallpaperStore.FRAME).writeText("a frame with a tone of the old editor")
        File(root, WallpaperStore.PARAMS).writeText("v1;zoom=2.5;cx=0.4;cy=0.5;turns=1;brightness=0.5;contrast=-0.2;softness=STRONG")
        val gallery = gallery()
        val state = gallery.state()
        assertEquals(listOf("u1"), state.users)
        assertEquals(setOf("u1"), state.marked)
        assertEquals("u1", state.focus)
        assertEquals(SlideInterval.DEFAULT, state.interval)
        val store = gallery.store("u1")
        assertEquals("original of old", store.originalFile.readText())
        assertEquals(WallpaperParams(zoom = 2.5, cx = 0.4, turns = 1), store.params())
        assertFalse("the old frame is drawn again, without the tone", store.frameFile.exists())
        assertTrue(store.rebuildFrame())
        assertEquals("frame of original of old with ${WallpaperParams(zoom = 2.5, cx = 0.4, turns = 1).serialized()}", store.frameFile.readText())
        assertFalse(File(root, WallpaperStore.ORIGINAL).exists())
        assertFalse(File(root, WallpaperStore.PARAMS).exists())
        assertFalse(File(root, WallpaperStore.FRAME).exists())
        assertEquals("a second reading changes nothing", state, gallery().state())
        assertEquals("u2", gallery.reserve())
    }

    @Test
    fun `the old files are removed only after the gallery is written, so a failure in the middle starts again from the whole`() {
        root.mkdirs()
        File(root, WallpaperStore.ORIGINAL).writeText("original of old")
        File(root, WallpaperStore.FRAME).writeText("old frame")
        File(root, WallpaperStore.PARAMS).writeText("v1;zoom=2.5;cx=0.4;cy=0.5;turns=1")
        // The file the gallery is written through cannot be made: the copies are in the picture's folder, but nothing says so yet.
        File(root, "gallery.txt.tmp").mkdirs()
        val gallery = gallery()
        assertTrue(gallery.state().users.isEmpty() && gallery.state().marked.isEmpty())
        assertEquals("original of old", File(root, WallpaperStore.ORIGINAL).readText())
        assertEquals("old frame", File(root, WallpaperStore.FRAME).readText())
        assertTrue(File(root, WallpaperStore.PARAMS).isFile)
        assertFalse(File(root, "gallery.txt").exists())
        File(root, "gallery.txt.tmp").deleteRecursively()
        val state = gallery.state()
        assertEquals(setOf("u1"), state.marked)
        assertEquals("original of old", gallery.store("u1").originalFile.readText())
        assertEquals(2.5, gallery.store("u1").params().zoom, 0.0)
        for (old in listOf(WallpaperStore.ORIGINAL, WallpaperStore.PARAMS, WallpaperStore.FRAME)) assertFalse(old, File(root, old).exists())
    }

    @Test
    fun `while the single picture could not be moved no change is written over it, and it is moved when it can be`() {
        root.mkdirs()
        File(root, WallpaperStore.ORIGINAL).writeText("original of old")
        // Only the copy fails (a file stands where the picture's folder goes); the small file of the gallery could be written.
        File(root, "img").writeText("in the way")
        val gallery = gallery()
        assertTrue(runCatching { gallery.reserve() }.exceptionOrNull() is java.io.IOException)
        assertTrue(runCatching { gallery.update { it.toggled("x_a") } }.exceptionOrNull() is java.io.IOException)
        assertFalse("nothing says the move is done", File(root, "gallery.txt").exists())
        assertEquals("original of old", File(root, WallpaperStore.ORIGINAL).readText())
        File(root, "img").delete()
        gallery.update { it.toggled("x_a") }
        assertEquals(setOf("u1", "x_a"), gallery.state().marked)
        assertEquals("original of old", gallery.store("u1").originalFile.readText())
    }

    @Test
    fun `an empty folder, or one with none of the picture's files, is not a picture`() {
        val gallery = gallery()
        val one = take(gallery, "one")
        val two = take(gallery, "two")
        val three = take(gallery, "three")
        gallery.dirOf(one).listFiles()!!.forEach { it.delete() }
        File(gallery.dirOf(two), WallpaperStore.ORIGINAL).delete()
        File(gallery.dirOf(three), WallpaperStore.FRAME).delete()
        assertEquals("a frame or an original is a picture still", listOf(three, two), gallery.state().users)
        gallery.dirOf(two).listFiles()!!.forEach { it.delete() }
        File(gallery.dirOf(two), WallpaperStore.PARAMS).writeText("v1;zoom=2.0;cx=0.5;cy=0.5;turns=0")
        assertEquals("the framing alone is not one", listOf(three), gallery.state().users)
    }

    private fun leftover(name: String, file: String = WallpaperStore.ORIGINAL) = File(root, "img/$name").also {
        it.mkdirs()
        File(it, file).writeText("left behind")
    }

    @Test
    fun `the list is lost, the rider does something else and the app opens again, and the old pictures are still on the phone`() {
        // Folders of an earlier run of the app, each with a picture (whole, only the copy, only the frame), and a list that went away.
        leftover("u1")
        leftover("u1", WallpaperStore.FRAME)
        leftover("u2")
        leftover("u3", WallpaperStore.FRAME)
        val temporary = File(leftover("u2"), "incoming.tmp.4").also { it.writeText("half") }
        assertFalse(File(root, "gallery.txt").exists())
        // A list begun again by a version that did not bring them back: whole, and it knows none of them.
        File(root, "gallery.txt").writeText(WallpaperGalleryState().toggled("x_a").checked(examples).serialized())
        assertTrue(gallery().state().users.isEmpty())
        gallery().sweep()
        for (left in listOf("u1/original.jpg", "u1/frame.png", "u2/original.jpg", "u3/frame.png")) assertTrue(left, File(root, "img/$left").isFile)
        assertFalse("only what a taking left half done goes", temporary.exists())
        assertEquals("and none of their names is given again", "u4", gallery().reserve())
    }

    @Test
    fun `what an app that ended in the middle left behind is swept, and no picture of the list, no example and no other file is`() {
        val gallery = gallery()
        val one = take(gallery, "one")
        val two = take(gallery, "two")
        val orphan = leftover("u9", "incoming.tmp.1")
        val framing = leftover("u8", WallpaperStore.PARAMS)
        val kept = listOf(leftover("x_a", WallpaperStore.PARAMS), leftover("other", WallpaperStore.PARAMS))
        val before = gallery.state()
        gallery.sweep()
        assertFalse(orphan.exists() || framing.exists())
        for (folder in kept) assertTrue(folder.name, File(folder, WallpaperStore.PARAMS).isFile)
        for (id in listOf(one, two)) assertTrue(id, gallery.store(id).originalFile.isFile)
        assertEquals(before.users to before.marked, gallery.state().let { it.users to it.marked })
    }

    @Test
    fun `a picture being taken now is never swept, not even by another opening of the app's screen`() {
        val gallery = gallery()
        take(gallery, "one")
        val id = gallery.reserve()
        val outcome = gallery.store(id).import({ gallery().sweep(); photo("two")() })
        gallery().sweep()
        assertEquals(WallpaperStore.Outcome.Done, outcome)
        gallery.adopt(id)
        assertEquals("original of two", gallery.store(id).originalFile.readText())
        assertTrue(id in gallery.state().users)
    }

    @Test
    fun `with no list, or one cut anywhere, no picture is swept`() {
        // Folders of an earlier run of the app: none of them was given in this one.
        val names = listOf("u12", "u2", "u1")
        // Not even folders with no picture, the only ones a whole list would let go.
        names.forEach { leftover(it, WallpaperStore.PARAMS) }
        val file = File(root, "gallery.txt")
        fun allThere() = names.all { File(root, "img/$it/${WallpaperStore.PARAMS}").isFile }
        gallery().sweep()
        assertTrue("no list", allThere())
        val whole = WallpaperGalleryState(users = names, marked = setOf("u2"), focus = "u2", nextUser = 13).checked(examples).serialized()
        for (cut in whole.indices) {
            file.writeText(whole.substring(0, cut))
            gallery().sweep()
            assertTrue("cut at $cut", allThere())
        }
        for (bad in listOf("\u0000garbage", whole.replace("gallery-v1", "gallery-v2"), whole.replace("u12,", "u12?,"), "$whole\nmore=1")) {
            file.writeText(bad)
            gallery().sweep()
            assertTrue(bad, allThere())
        }
        file.writeText(whole)
        gallery().sweep()
        assertTrue("the whole list", allThere())
    }

    @Test
    fun `a removal that could not be written is written with the room its files gave back`() {
        val one = take(gallery(), "one")
        val two = take(gallery(), "two")
        val block = File(root, "gallery.txt.tmp").also { it.mkdirs() }
        // The phone is full until the files of the picture go.
        val gallery = WallpaperGallery(root, examples) { dir -> WallpaperStore(dir, imaging).also { block.delete() } }
        gallery.delete(two)
        assertTrue("written on the disk, not only left out when read", "users=$one\n" in File(root, "gallery.txt").readText())
        assertFalse(gallery.dirOf(two).exists())
    }

    @Test
    fun `the list is changed in one move`() {
        val write = File("src/main/java/com/reau/app/card/WallpaperGallery.kt").readText().substringAfter("private fun write(").substringBefore("\n    }\n")
        assertTrue(write, write.indexOf("StandardCopyOption.ATOMIC_MOVE)") in 0 until write.indexOf("catch (_: AtomicMoveNotSupportedException)"))
    }

    @Test
    fun `a removal is written before the files go`() {
        val gallery = gallery()
        val one = take(gallery, "one")
        val two = take(gallery, "two")
        var listed: Boolean? = null
        val watched = WallpaperGallery(root, examples) { dir ->
            if (dir.name == two) listed = two in File(root, "gallery.txt").readText()
            WallpaperStore(dir, imaging)
        }
        watched.delete(two)
        assertEquals("the files are asked for with the picture already out", false, listed)
        assertEquals(listOf(one), gallery.state().users)
    }

    @Test
    fun `a single picture that does not read is put aside and does not hold the gallery for ever`() {
        root.mkdirs()
        val original = File(root, WallpaperStore.ORIGINAL).also { it.writeText("original of old") }
        org.junit.Assume.assumeTrue(original.setReadable(false) && !original.canRead())
        val gallery = gallery()
        gallery.update { it.toggled("x_a") }
        assertEquals(setOf("x_a"), gallery.state().marked)
        assertFalse(original.exists())
        assertTrue("nothing is removed", File(root, "${WallpaperStore.ORIGINAL}.unread").isFile)
    }

    @Test
    fun `a folder with a gallery file is not migrated again, and one with no picture is not either`() {
        val gallery = gallery()
        gallery.update { it.toggled("x_a") }
        root.mkdirs()
        File(root, WallpaperStore.ORIGINAL).writeText("stray")
        assertEquals(setOf("x_a"), gallery().state().marked)
        assertTrue("the stray file is left alone", File(root, WallpaperStore.ORIGINAL).isFile)
        val other = WallpaperGallery(File(tmp.root, "empty"), examples) { dir -> WallpaperStore(dir, imaging) }
        assertEquals(WallpaperGalleryState(), other.state())
    }

    @Test
    fun `a list that is lost is begun again with the pictures in the folder, and no folder that is there is given again`() {
        val gallery = gallery()
        val one = take(gallery, "one")
        val two = take(gallery, "two")
        assertEquals(listOf("u1", "u2"), listOf(one, two))
        for (lost in listOf("\u0000garbage", "", null)) {
            val file = File(root, "gallery.txt")
            if (lost == null) file.delete() else file.writeText(lost)
            val back = gallery().state()
            assertEquals("$lost", listOf(two, one), back.users)
            assertEquals("$lost", emptySet<String>(), back.marked)
            assertEquals("$lost", listOf(2, 1), back.users.map(back::numberOf))
        }
        assertEquals("u3", gallery().reserve())
        File(root, "gallery.txt").delete()
        assertEquals("a name that was only counted has no folder, so it may be given", "u3", gallery().reserve())
        assertEquals("original of two", gallery().store(two).originalFile.readText())
    }

    @Test
    fun `a change of the rider's after the list was lost keeps the pictures that came back`() {
        leftover("u1")
        leftover("u2", WallpaperStore.FRAME)
        gallery().update { it.toggled("x_a") }
        assertEquals(listOf("u2", "u1"), gallery().state().users)
        assertEquals(setOf("x_a"), gallery().state().marked)
    }

    @Test
    fun `a removed picture does not come back, with the list whole or lost, and a list that could not be opened is not taken for lost`() {
        val gallery = gallery()
        val one = take(gallery, "one")
        val two = take(gallery, "two")
        leftover("u7")
        assertEquals("a list that reads says what is in", listOf(two, one), gallery().state().users)
        gallery.delete(one)
        val file = File(root, "gallery.txt")
        org.junit.Assume.assumeTrue(file.setReadable(false) && !file.canRead())
        assertEquals(emptyList<String>(), gallery().state().users)
        file.setReadable(true)
        file.delete()
        assertEquals(listOf("u7", two), gallery().state().users)
    }

    @Test
    fun `a single picture still to be moved is not a lost list`() {
        root.mkdirs()
        File(root, WallpaperStore.ORIGINAL).writeText("original of old")
        // The move copies the picture and cannot write the list.
        File(root, "gallery.txt.tmp").mkdirs()
        assertEquals(emptyList<String>(), gallery().state().users)
    }

    @Test
    fun `a picture taken while the slides play joins them, and one taken with a single picture marked replaces it`() {
        val gallery = gallery()
        val one = take(gallery, "one")
        assertEquals(setOf(one), gallery.state().marked)
        val two = take(gallery, "two")
        assertEquals(setOf(two), gallery.state().marked)
        gallery.update { it.toggled(one).toggled("x_a") }
        assertEquals(3, gallery.state().marked.size)
        val three = take(gallery, "three")
        assertEquals(setOf(one, two, "x_a", three), gallery.state().marked)
        assertEquals(three, gallery.state().focus)
    }

    @Test
    fun `a gallery file with a low count does not hand out a folder that exists`() {
        val gallery = gallery()
        take(gallery, "one")
        take(gallery, "two")
        File(root, "gallery.txt").writeText("gallery-v1\nusers=u2,u1\nmarked=u2\nfocus=u2\ninterval=30\nnext=1")
        assertEquals("u3", gallery.reserve())
    }

    @Test
    fun `every change is told to whoever watches, and the number only goes up`() {
        val before = WallpaperChanges.version.value
        val gallery = gallery()
        gallery.update { it.toggled("x_a") }
        val middle = WallpaperChanges.version.value
        assertTrue(middle > before)
        take(gallery, "one")
        assertTrue(WallpaperChanges.version.value > middle)
    }

    @Test
    fun `a picture removed does not renumber the others, and the one taken after it has a new number`() {
        val gallery = gallery()
        val one = take(gallery, "one")
        val two = take(gallery, "two")
        val three = take(gallery, "three")
        gallery.delete(two)
        val after = gallery.state()
        assertEquals(listOf(three to 3, one to 1), after.users.map { it to after.numberOf(it) })
        val four = take(gallery, "four")
        val last = gallery().state()
        assertEquals(listOf(four to 4, three to 3, one to 1), last.users.map { it to last.numberOf(it) })
    }

    @Test
    fun `a gallery file with no numbers is numbered by its order and the numbers stay after the next change`() {
        val gallery = gallery()
        take(gallery, "one")
        take(gallery, "two")
        // The file as an earlier build wrote it: the same pictures, no numbers.
        File(root, "gallery.txt").writeText(gallery.state().serialized().lines().filterNot { it.startsWith("numbers=") || it.startsWith("top=") }.joinToString("\n"))
        val read = gallery().state()
        assertEquals(listOf(2, 1), read.users.map(read::numberOf))
        gallery().delete("u1")
        val kept = gallery().state()
        assertEquals("the one that is left keeps its number", listOf("u2" to 2), kept.users.map { it to kept.numberOf(it) })
    }

    @Test
    fun `the number of the newest picture removed is not given to the next one, after the file is read again`() {
        val gallery = gallery()
        take(gallery, "one")
        take(gallery, "two")
        val three = take(gallery, "three")
        gallery.delete(three)
        val four = take(gallery(), "four")
        val state = gallery().state()
        assertEquals(listOf(four to 4, "u2" to 2, "u1" to 1), state.users.map { it to state.numberOf(it) })
    }
}
