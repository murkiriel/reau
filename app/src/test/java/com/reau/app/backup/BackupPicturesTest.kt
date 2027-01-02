package com.reau.app.backup

import com.reau.app.card.SlideInterval
import com.reau.app.card.WallpaperKind
import com.reau.app.card.WallpaperParams
import com.reau.app.card.WallpaperSource
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class BackupPicturesTest {
    @get:Rule val folder = TemporaryFolder()
    private val from by lazy { BackupRig(File(folder.root, "from")) }
    private val phone by lazy { BackupRig(File(folder.root, "phone")) }
    private val BackupRig.pictures get() = gallery.state().users.map { gallery.store(it).originalFile.readText() }
    private val BackupRig.shown get() = gallery.playlist().map { gallery.store(it).originalFile.readText() }
    private val longest = SlideInterval.entries.last()

    private fun filled() = from.apply {
        val one = picture("picture one")
        gallery.store(one).edit(WallpaperParams(zoom = 2.0))
        val two = picture("picture two")
        move(two, "frame 1", "frame 2")
        gallery.store(two).sourceFile.writeText(WallpaperSource(WallpaperKind.GIF, "content://media/secret", 5, 6).serialized())
        gallery.update { it.toggled(one).withInterval(longest) }
    }

    @Test
    fun `they come with their framing and their movement, and the ones that are here stay`() {
        phone.picture("picture mine")
        val said = phone.take(filled().export())
        assertEquals(BackupSummary.Pictures(2, 0), said.pictures)
        assertEquals("looking changes nothing", listOf("picture mine"), phone.pictures)
        phone.desk().choose()
        assertEquals(listOf("picture two", "picture one", "picture mine"), phone.pictures)
        assertEquals("shown as the file says", listOf("picture two", "picture one"), phone.shown)
        assertEquals(longest, phone.gallery.state().interval)
        val (two, one) = phone.gallery.state().users.map(phone.gallery::store)
        assertEquals(2.0, one.params().zoom, 0.0)
        assertTrue("the finished frame is made here", "zoom=2.0" in one.frameFile.readText())
        assertTrue(two.hasMotion() && two.kind() == WallpaperKind.GIF)
        assertEquals(WallpaperSource(WallpaperKind.GIF, null, 5, 6), two.source())
    }

    @Test
    fun `brought twice, or back to where they are from, none is there twice`() {
        val bytes = filled().export()
        from.bring(bytes)
        assertEquals(listOf("picture two", "picture one"), from.pictures)
        phone.bring(bytes)
        phone.bring(bytes)
        assertEquals(listOf("picture two", "picture one"), phone.pictures)
    }

    @Test
    fun `the one whose photo was lost goes by its frame, and is known again`() {
        val id = from.picture("picture one")
        from.gallery.store(id).originalFile.delete()
        from.gallery.store(id).frameFile.writeText("picture of a frame")
        val bytes = from.export()
        phone.bring(bytes)
        phone.bring(bytes)
        assertEquals(listOf("picture of a frame"), phone.pictures)
        from.bring(bytes)
        assertEquals(listOf(id), from.gallery.state().users)
    }

    @Test
    fun `what is no picture stays out, and is counted`() {
        val parts = unzipped(filled().export())
        phone.picture("picture mine")
        val bad = parts + ("pictures/u1/original.jpg" to "a program".toByteArray()) + ("pictures/u2/motion.frames" to "no pack".toByteArray())
        val said = phone.take(zipped(bad))
        assertEquals(BackupSummary.Pictures(0, 2), said.pictures)
        phone.desk().choose()
        assertEquals("with none of those shown there, the one of here goes on", listOf("picture mine"), phone.pictures)
        assertEquals(listOf("picture mine"), phone.shown)
    }

    @Test
    fun `a movement with a picture of another size stays out`() {
        filled().move("u2", "frame 1", "huge")
        assertEquals(BackupSummary.Pictures(1, 1), phone.take(from.export()).pictures)
    }

    @Test
    fun `no address of an original leaves, and none that a file says is kept`() {
        val parts = unzipped(filled().export())
        assertTrue("pictures/u2/source.txt" in parts)
        assertFalse(parts.values.any { "secret" in it.decodeToString() })
        val theirs = WallpaperSource(WallpaperKind.GIF, "content://theirs").serialized().toByteArray()
        phone.bring(zipped(parts + ("pictures/u2/source.txt" to theirs)))
        assertEquals(emptySet<String>(), phone.gallery.sourceAddresses())
    }

    @Test
    fun `with no picture shown there, the default wallpaper is shown here, and the pictures stay`() {
        phone.picture("picture mine")
        from.save { it }
        phone.bring(from.export())
        assertEquals(listOf("picture mine"), phone.pictures)
        assertEquals(emptyList<String>(), phone.shown)
    }

    @Test
    fun `which are here already is known from the looking, and not worked out again as they are put in place`() {
        val bytes = filled().export()
        phone.bring(bytes)
        phone.take(bytes)
        // Not read any more: it is no longer the same, and it is still known for it.
        phone.gallery.store(phone.gallery.state().users.first()).originalFile.writeText("picture changed")
        phone.desk().choose()
        assertEquals(listOf("picture changed", "picture one"), phone.pictures)
    }

    @Test
    fun `one that went from here since it was looked at comes as a new one`() {
        val bytes = filled().export()
        phone.bring(bytes)
        phone.take(bytes)
        val gone = phone.gallery.state().users
        for (id in gone) phone.gallery.discard(id)
        phone.gallery.update { it.copy(users = emptyList(), marked = emptySet(), focus = null) }
        phone.desk().choose()
        assertEquals(listOf("picture two", "picture one"), phone.pictures)
        assertEquals("under a name that no other had", emptySet<String>(), gone intersect phone.gallery.state().users.toSet())
    }

    @Test
    fun `an example that came goes back with the rest, and one that was here stays`() {
        val (came, here) = BackupRig.EXAMPLES
        for (id in BackupRig.EXAMPLES) from.gallery.store(id).import({ "picture $id".byteInputStream() })
        phone.gallery.store(here).import({ "picture mine".byteInputStream() })
        filled().kept["one"] = "theirs"
        phone.take(from.export())
        phone.refuseOne()
        assertEquals(BackupProblem.NOT_APPLIED, phone.problemOf { phone.desk().choose() })
        assertFalse(phone.gallery.store(came).hasPicture())
        assertEquals("picture mine", phone.gallery.store(here).originalFile.readText())
        assertEquals(emptyList<String>(), phone.pictures)
    }
}
