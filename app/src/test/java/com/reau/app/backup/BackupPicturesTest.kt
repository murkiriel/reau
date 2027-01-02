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
        assertEquals(2 to 0, said.pictures to said.picturesLeft)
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
        assertEquals(0 to 2, said.pictures to said.picturesLeft)
        phone.desk().choose()
        assertEquals("with none of those shown there, the one of here goes on", listOf("picture mine"), phone.pictures)
        assertEquals(listOf("picture mine"), phone.shown)
    }

    @Test
    fun `a movement with a picture of another size stays out`() {
        filled().move("u2", "frame 1", "huge")
        assertEquals(1 to 1, phone.take(from.export()).let { it.pictures to it.picturesLeft })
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
}
