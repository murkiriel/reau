package com.reau.app.card

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.OutputStream

/** A picture that Android could not write: on a full disk `Bitmap.compress` answers false and throws nothing, and that is a phone with no room, not a picture that cannot be read. */
class WallpaperPictureWriteTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val old = "content://media/external/images/media/7"

    /** The two writes of a taking, each through [writePicture] as [WallpaperImaging] does them. */
    private fun imaging(copyWrite: (OutputStream) -> Boolean, frameWrite: (OutputStream) -> Boolean) = object : WallpaperStore.Imaging {
        override fun keepOriginal(source: File, original: File): WallpaperStore.Imaging.Info {
            writePicture(original, copyWrite)
            return WallpaperStore.Imaging.Info("image/jpeg", 10, 10, 10, 10)
        }

        override fun drawFrame(original: File, frame: File, params: WallpaperParams) = writePicture(frame, frameWrite)
    }

    private val goes: (OutputStream) -> Boolean = { it.write(1); true }
    private val stops: (OutputStream) -> Boolean = { it.write(1); false }
    private val throws: (OutputStream) -> Boolean = { throw IOException("write failed: ENOSPC (No space left on device)") }

    private fun taken(folder: String, imaging: WallpaperStore.Imaging) =
        WallpaperMigration.run(old, { true }) { WallpaperStore(File(tmp.root, folder), imaging).import({ ByteArrayInputStream(byteArrayOf(1)) }) }

    @Test
    fun `a picture of an earlier version keeps its address when either file could not be written whole`() {
        val kept = WallpaperMigration.Result(old, WallpaperProblem.NO_ROOM)
        assertEquals("the copy", kept, taken("a", imaging(stops, goes)))
        assertEquals("the frame", kept, taken("b", imaging(goes, stops)))
        assertEquals("a stream that throws", kept, taken("c", imaging(throws, goes)))
    }

    @Test
    fun `a folder that cannot be made is a phone with no room, and the source is not opened`() {
        File(tmp.root, "file").writeText("in the way")
        var opened = false
        val outcome = WallpaperStore(File(tmp.root, "file/u1"), imaging(goes, goes)).import({ opened = true; ByteArrayInputStream(byteArrayOf(1)) })
        assertEquals(WallpaperStore.Outcome.Failed(WallpaperProblem.NO_ROOM), outcome)
        assertFalse(opened)
    }

    @Test
    fun `written whole, it is the rider's own`() {
        assertEquals(com.reau.app.settings.REauSettings.OWN_CARD, taken("d", imaging(goes, goes))?.cardImage)
    }

    @Test
    fun `both pictures of the wallpaper are written that way`() {
        val source = File("src/main/java/com/reau/app/card/WallpaperImaging.kt").readText()
        assertTrue("writePicture(original) { flat.compress(" in source && "writePicture(frame) { bitmap.compress(" in source)
        assertFalse("nothing else reads the answer of a compress", "check(" in source)
    }
}
