package com.reau.app.card

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.graphics.Bitmap
import com.reau.app.card.motion.MotionCut
import com.reau.app.card.motion.MotionDecoder
import com.reau.app.card.motion.MotionInfo
import com.reau.app.card.motion.MotionPack
import com.reau.app.card.motion.MotionProbe
import com.reau.app.data.KeystoreBackedPrefsTest.FakePrefs
import com.reau.app.settings.REauSettings
import com.reau.app.settings.SettingsStore
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileNotFoundException
import java.io.InputStream

/**
 * A video or GIF cut again from its original: what is kept of the original, the new one taking the old one's place, the old one left as it was when anything goes wrong, and the permission to
 * read the original given back only when nothing uses it. The phone's parts are fakes: "video:N" is N pictures of a video, "gif:N" of a GIF, anything else a photo.
 */
class WallpaperRecutTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val root get() = File(tmp.root, "wallpaper")
    private val prefs = FakePrefs()
    private val context = object : ContextWrapper(null) {
        override fun getApplicationContext(): Context = this
        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences = prefs
    }
    private val fallen = mutableListOf<Throwable>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined + CoroutineExceptionHandler { _, e -> fallen += e })
    private val lines: MutableList<String> = java.util.Collections.synchronizedList(mutableListOf())
    private val released = mutableListOf<String>()
    private val originals = HashMap<String, String>()
    private var openFails: Exception? = null
    private var decodeFails = false
    private var decodeShorter = false

    private val imaging = object : WallpaperStore.Imaging {
        override fun keepOriginal(source: File, original: File): WallpaperStore.Imaging.Info {
            original.writeText("original of ${source.readText()}")
            return WallpaperStore.Imaging.Info("image/jpeg", 10, 10, 10, 10)
        }

        override fun drawFrame(original: File, frame: File, params: WallpaperParams) = frame.writeText("frame of ${original.readText()}")

        override fun placer(params: WallpaperParams, sample: Bitmap?): (Bitmap) -> Bitmap = { it }
    }

    private val decoder = object : MotionDecoder {
        private fun mime(text: String) = when (text.substringBefore(':')) {
            "video" -> "video/avc"
            "gif" -> "image/gif"
            else -> null
        }

        override fun probe(source: File): MotionProbe? = mime(source.readText())?.let { MotionProbe(it, 1920, 1080, 90_000L) }

        override fun picture(source: File, atMs: Long, maxSide: Int): Bitmap? = null

        override fun decode(source: File, pack: File, cut: MotionCut, place: (Bitmap) -> Bitmap, cancelled: () -> Boolean, progress: (Int) -> Unit): MotionInfo? {
            if (decodeFails) throw WallpaperFailure(WallpaperProblem.UNSUPPORTED)
            MotionPack.Writer(pack, 100).use { writer ->
                repeat(3) { writer.add("picture $it".toByteArray()) }
                writer.finish()
            }
            return MotionInfo(mime(source.readText())!!, 1920, 1080, 528, 304, 3, false, "fake", decodeShorter)
        }
    }

    private val gallery get() = WallpaperGallery(root, listOf("x_a")) { dir ->
        WallpaperStore(dir, imaging, { lines += it }, decoder = decoder, freeBytes = { 1L shl 40 })
    }
    private val intake = WallpaperIntake(
        context, scope, { gallery }, openOld = { open(it) }, release = { released += it },
    ) {}
    private val settings get() = SettingsStore.open(context)

    private fun open(address: String): InputStream? {
        openFails?.let { throw it }
        return originals[address]?.let { ByteArrayInputStream(it.toByteArray()) }
    }

    private fun choose(address: String, content: String) {
        originals[address] = content
        intake.pickFrom(address) { open(address) }
    }

    private val cut = MotionCut(2_000L, 5_000L)
    private val framing = WallpaperParams(zoom = 2.0, cx = 0.4, cy = 0.6, turns = 1)

    /** Chosen and converted: the new picture's name. */
    private fun keep(address: String, content: String): String {
        choose(address, content)
        val id = WallpaperCutting.pending.value!!.id
        intake.confirmCut(cut, framing)
        return id
    }

    @Before
    fun clean() {
        WallpaperCutting.take()
        WallpaperNotice.clear()
    }

    @After
    fun over() {
        WallpaperCutting.take()
        WallpaperNotice.clear()
        assertEquals(emptyList<Throwable>(), fallen)
    }

    @Test
    fun `the kind and the original are kept with a converted picture`() {
        val video = keep("content://v/1", "video:1")
        val gif = keep("content://g/1", "gif:1")
        assertEquals(WallpaperKind.VIDEO, gallery.store(video).kind())
        assertEquals(WallpaperKind.GIF, gallery.store(gif).kind())
        assertEquals(WallpaperSource(WallpaperKind.GIF, "content://g/1", 2_000L, 5_000L, framing), gallery.store(gif).source())
        assertEquals("both are in use", emptyList<String>(), released)
    }

    @Test
    fun `a conversion that stopped short is kept and said, once the rider knows nothing is said again`() {
        keep("content://v/1", "video:1")
        assertNull("a whole one says nothing", WallpaperNotice.problem.value)
        decodeShorter = true
        val id = keep("content://v/2", "video:2")
        assertEquals(WallpaperProblem.CUT_SHORTER, WallpaperNotice.problem.value)
        assertTrue("kept all the same", gallery.store(id).hasMotion())
        assertTrue(id in gallery.state().marked)
        WallpaperNotice.clear()
        intake.focus(id)
        assertNull(WallpaperNotice.problem.value)
        // Cut again, in the place of the one before: said too.
        intake.recut(id)
        intake.confirmCut(cut, framing)
        assertEquals(WallpaperProblem.CUT_SHORTER, WallpaperNotice.problem.value)
    }

    @Test
    fun `a moving picture from before the kind was kept is a video, and a still one an image`() {
        val video = keep("content://v/1", "gif:1")
        assertTrue(gallery.store(video).sourceFile.delete())
        assertEquals(WallpaperKind.VIDEO, gallery.store(video).kind())
        gallery.store(video).sourceFile.writeText("rubbish")
        assertEquals(WallpaperKind.VIDEO, gallery.store(video).kind())
        choose("content://p/1", "photo")
        assertEquals(WallpaperKind.IMAGE, gallery.store(gallery.state().focus!!).kind())
    }

    @Test
    fun `an original that cannot be written down does not spoil the wallpaper, and its permission is given back`() {
        choose("content://v/1", "video:1")
        val id = WallpaperCutting.pending.value!!.id
        File(gallery.dirOf(id), "source.txt/in the way").apply { parentFile!!.mkdirs() }.writeText("x")
        intake.confirmCut(cut, framing)
        assertEquals(setOf(id), gallery.state().marked)
        assertTrue(gallery.store(id).hasMotion())
        assertNull(gallery.store(id).source())
        assertEquals(listOf("content://v/1"), released)
    }

    @Test
    fun `a photo keeps no address and gives its permission back at once`() {
        choose("content://p/1", "photo")
        assertEquals(listOf("content://p/1"), released)
        assertFalse(gallery.store(gallery.state().focus!!).sourceFile.exists())
    }

    @Test
    fun `cut again, the new one takes the old one's place, number, mark and focus`() {
        choose("content://p/1", "photo")
        val old = keep("content://v/1", "video:1")
        choose("content://p/2", "photo two")
        intake.toggle(old)
        intake.focus(old)
        val before = gallery.state()
        released.clear()
        intake.recut(old)
        val pending = WallpaperCutting.pending.value!!
        assertEquals(old, pending.replaces)
        assertEquals("content://v/1", pending.address)
        assertEquals(WallpaperSource(WallpaperKind.VIDEO, "content://v/1", 2_000L, 5_000L, framing), pending.before)
        assertEquals("nothing changes while it waits", before.users, gallery.state().users)
        intake.confirmCut(MotionCut(1_000L, 3_000L), framing)
        val after = gallery.state()
        assertEquals(before.users.map { if (it == old) pending.id else it }, after.users)
        assertEquals(before.numberOf(old), after.numberOf(pending.id))
        assertEquals(before.marked - old + pending.id, after.marked)
        assertEquals(pending.id, after.focus)
        assertFalse("the old one's files go", gallery.dirOf(old).exists())
        assertEquals(1_000L, gallery.store(pending.id).source()!!.startMs)
        assertEquals("the new one uses the same original", emptyList<String>(), released)
        assertEquals(REauSettings.OWN_CARD, settings.load().cardImage)
    }

    @Test
    fun `cutting an unmarked one again leaves the default wallpaper chosen`() {
        val old = keep("content://v/1", "video:1")
        intake.toggle(old)
        assertEquals(REauSettings.DEFAULT_CARD, settings.load().cardImage)
        intake.recut(old)
        intake.confirmCut(cut, framing)
        assertTrue(gallery.state().marked.isEmpty())
        assertEquals(REauSettings.DEFAULT_CARD, settings.load().cardImage)
    }

    @Test
    fun `going back from the cut leaves the old one`() {
        val old = keep("content://v/1", "video:1")
        val before = gallery.state()
        intake.recut(old)
        val pending = WallpaperCutting.pending.value!!
        intake.discardCut()
        assertEquals(before.users, gallery.state().users)
        assertEquals(before.marked, gallery.state().marked)
        assertTrue(gallery.store(old).hasMotion())
        assertFalse(gallery.dirOf(pending.id).exists())
        assertEquals("the old one still uses it", emptyList<String>(), released)
    }

    @Test
    fun `a conversion that fails leaves the old one`() {
        val old = keep("content://v/1", "video:1")
        val before = gallery.state()
        intake.recut(old)
        decodeFails = true
        intake.confirmCut(cut, framing)
        assertEquals(before.users, gallery.state().users)
        assertTrue(gallery.store(old).hasMotion())
        assertEquals(WallpaperProblem.UNSUPPORTED, WallpaperNotice.problem.value)
        assertEquals(emptyList<String>(), released)
    }

    private fun gone(old: String) {
        val before = gallery.state()
        WallpaperNotice.clear()
        intake.recut(old)
        assertNull(WallpaperCutting.pending.value)
        assertEquals(WallpaperProblem.ORIGINAL_GONE, WallpaperNotice.problem.value)
        assertEquals(before.users, gallery.state().users)
        assertEquals(before.marked, gallery.state().marked)
        assertEquals(REauSettings.OWN_CARD, settings.load().cardImage)
        assertTrue(gallery.store(old).hasMotion())
    }

    @Test
    fun `an original that does not open any more is said and changes nothing`() {
        val old = keep("content://v/1", "video:1")
        openFails = SecurityException("content://v/1")
        gone(old)
        openFails = FileNotFoundException("content://v/1")
        gone(old)
        openFails = null
        originals.remove("content://v/1")
        gone(old)
        originals["content://v/1"] = "now a photo"
        gone(old)
        assertEquals("the address stays with the picture", emptyList<String>(), released)
        assertTrue(lines.none { "content://" in it })
    }

    @Test
    fun `an old item with no address kept is said`() {
        val old = keep("content://v/1", "video:1")
        gallery.store(old).sourceFile.delete()
        gone(old)
    }

    @Test
    fun `the old one removed while its new cut waits, the new one comes in as any other`() {
        val old = keep("content://v/1", "video:1")
        intake.recut(old)
        val id = WallpaperCutting.pending.value!!.id
        intake.delete(old)
        assertEquals("the waiting cut uses it", emptyList<String>(), released)
        intake.confirmCut(cut, framing)
        assertEquals(listOf(id), gallery.state().users)
        assertEquals(setOf(id), gallery.state().marked)
        assertEquals(emptyList<String>(), released)
    }

    @Test
    fun `the permission goes only with the last picture that uses the original`() {
        val first = keep("content://v/1", "video:1")
        val second = keep("content://v/1", "video:1")
        intake.delete(first)
        assertEquals(emptyList<String>(), released)
        intake.delete(second)
        assertEquals(listOf("content://v/1"), released)
    }

    @Test
    fun `a choice given up at the cut gives its permission back`() {
        choose("content://v/1", "video:1")
        assertEquals("the cut waiting uses it", emptyList<String>(), released)
        intake.discardCut()
        assertEquals(listOf("content://v/1"), released)
    }

    @Test
    fun `a choice that takes the place of one waiting gives the first one's permission back`() {
        choose("content://v/1", "video:1")
        choose("content://v/2", "video:1")
        assertEquals(listOf("content://v/1"), released)
    }

    @Test
    fun `an address being copied is not given back`() {
        WallpaperHeld.hold("content://v/1")
        try {
            val id = keep("content://v/1", "video:1")
            intake.delete(id)
            assertEquals(emptyList<String>(), released)
        } finally {
            WallpaperHeld.done("content://v/1")
        }
    }

    @Test
    fun `the address is in no log line and in no description`() {
        val old = keep("content://v/secret-name", "video:1")
        intake.recut(old)
        assertFalse("secret-name" in WallpaperCutting.pending.value.toString())
        intake.confirmCut(cut, framing)
        assertTrue(lines.isNotEmpty())
        assertTrue(lines.none { "secret-name" in it })
    }
}
