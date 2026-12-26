package com.reau.app.card

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.graphics.Bitmap
import com.reau.app.card.motion.MotionCut
import com.reau.app.card.motion.MotionDecoder
import com.reau.app.card.motion.MotionInfo
import com.reau.app.card.motion.MotionProbe
import com.reau.app.data.KeystoreBackedPrefsTest.FakePrefs
import com.reau.app.settings.REauSettings
import com.reau.app.settings.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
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
import java.io.InputStream

/** The picture of an earlier version is read for up to a minute, and the rider does not wait: what he chooses while it is being read is what stays, however the reading ends. */
class WallpaperMigrationChoiceTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val old = "content://media/external/images/media/7"
    private val prefs = FakePrefs()
    private val context = object : ContextWrapper(null) {
        override fun getApplicationContext(): Context = this
        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences = prefs
    }
    private val imaging = object : WallpaperStore.Imaging {
        override fun keepOriginal(source: File, original: File): WallpaperStore.Imaging.Info {
            original.writeText("original of ${source.readText()}")
            return WallpaperStore.Imaging.Info("image/jpeg", 10, 10, 10, 10)
        }

        override fun drawFrame(original: File, frame: File, params: WallpaperParams) = frame.writeText("frame of ${original.readText()}")
    }
    private val gallery get() = WallpaperGallery(File(tmp.root, "wallpaper"), listOf("x_a")) { dir -> WallpaperStore(dir, imaging) }
    private val settings get() = SettingsStore.open(context)
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private var whileReading: () -> Unit = {}

    private fun photo(text: String): InputStream = ByteArrayInputStream(text.toByteArray())
    private fun intake(opened: () -> InputStream?) =
        WallpaperIntake(context, scope, { gallery }, WallpaperMigrationGate(), { whileReading(); opened() }) {}

    @Before
    fun anEarlierVersion() {
        WallpaperNotice.clear()
        settings.save(settings.load().copy(cardImage = old))
    }

    @After
    fun over() = WallpaperNotice.clear()

    private fun unanswered() = intake { throw java.io.IOException("the provider does not answer") }.migrate()

    @Test
    fun `an address that does not answer is said once, and not again after it was dismissed`() {
        unanswered()
        assertEquals(WallpaperProblem.OLD_PICTURE_PENDING, WallpaperNotice.problem.value)
        assertEquals("the address is kept for another try", old, settings.load().cardImage)
        WallpaperNotice.clear()
        unanswered()
        assertNull(WallpaperNotice.problem.value)
    }

    @Test
    fun `the words of a picture not read yet go when a later try carries it over`() {
        unanswered()
        intake { photo("old") }.migrate()
        assertEquals(setOf("u2") to REauSettings.OWN_CARD, marked())
        assertNull(WallpaperNotice.problem.value)
    }

    @Test
    fun `a later try that carries it over leaves another notice up`() {
        unanswered()
        WallpaperNotice.raise(WallpaperProblem.CHANGE_NOT_SAVED)
        intake { photo("old") }.migrate()
        assertEquals(WallpaperProblem.CHANGE_NOT_SAVED, WallpaperNotice.problem.value)
    }

    @Test
    fun `a later try that gives up says so in place of the words of not read yet`() {
        unanswered()
        intake { throw SecurityException("the access was taken back") }.migrate()
        assertEquals(WallpaperProblem.OLD_PICTURE, WallpaperNotice.problem.value)
        assertEquals(REauSettings.DEFAULT_CARD, settings.load().cardImage)
    }

    private fun marked() = gallery.state().marked to settings.load().cardImage

    // A reader that takes whatever it is handed as moving: what reaches it waits for a cut, which nobody makes of a picture carried over.
    private val everythingMoves = object : MotionDecoder {
        override fun probe(source: File) = MotionProbe("video/mp4", 10, 10, 5_000L)

        override fun picture(source: File, atMs: Long, maxSide: Int): Bitmap? = null

        override fun decode(source: File, pack: File, cut: MotionCut, place: (Bitmap) -> Bitmap, cancelled: () -> Boolean, progress: (Int) -> Unit): MotionInfo? = null
    }

    private fun movingGallery(root: String) = WallpaperGallery(File(tmp.root, root), listOf("x_a")) { dir -> WallpaperStore(dir, imaging, decoder = everythingMoves) }

    private val gif = "GIF89a moving".toByteArray()
    private val webp = "RIFF....WEBPVP8X....".toByteArray() + byteArrayOf(2) + " moving".toByteArray()
    private val png = byteArrayOf(0x89.toByte()) + "PNG\r\n".toByteArray() + byteArrayOf(0x1A, 0x0A, 0, 0, 0, 0) + "acTL....".toByteArray()

    @Test
    fun `an old GIF, WebP or PNG that moves is carried over as its first picture`() {
        for ((name, bytes) in listOf("gif" to gif, "webp" to webp, "png" to png)) {
            settings.save(settings.load().copy(cardImage = old))
            val moving = movingGallery(name)
            WallpaperIntake(context, scope, { moving }, WallpaperMigrationGate(), { ByteArrayInputStream(bytes) }) {}.migrate()
            assertEquals(name, REauSettings.OWN_CARD, settings.load().cardImage)
            assertEquals(name, 1, moving.state().marked.size)
            assertEquals(name, "original of ${String(bytes)}", moving.store(moving.state().marked.single()).originalFile.readText())
            assertNull(name, WallpaperNotice.problem.value)
        }
    }

    @Test
    fun `a video at the old address is still not taken, and a moving picture chosen now still waits for its cut`() {
        val moving = movingGallery("video")
        val video = byteArrayOf(0, 0, 0, 24) + "ftypisom moving".toByteArray()
        val intake = WallpaperIntake(context, scope, { moving }, WallpaperMigrationGate(), { ByteArrayInputStream(video) }) {}
        intake.migrate()
        assertEquals(REauSettings.DEFAULT_CARD, settings.load().cardImage)
        assertEquals(WallpaperProblem.OLD_PICTURE, WallpaperNotice.problem.value)
        var waiting: PendingCut? = null
        assertTrue(intake.take(toCut = { waiting = it }) { ByteArrayInputStream(gif) } is WallpaperStore.Outcome.NeedsCut)
        assertEquals("video/mp4", waiting?.probe?.mime)
    }

    @Test
    fun `with nothing chosen meanwhile the old picture is carried over and marked`() {
        intake { photo("old") }.migrate()
        assertEquals(setOf("u1") to REauSettings.OWN_CARD, marked())
        assertEquals("original of old", gallery.store("u1").originalFile.readText())
    }

    @Test
    fun `a photo picked meanwhile stays the one marked`() {
        whileReading = {
            assertEquals(WallpaperStore.Outcome.Done, intake { null }.take { photo("new") })
            settings.save(settings.load().copy(cardImage = REauSettings.OWN_CARD))
        }
        intake { photo("old") }.migrate()
        assertEquals(setOf("u2") to REauSettings.OWN_CARD, marked())
        assertEquals("original of new", gallery.store("u2").originalFile.readText())
        assertEquals("the old one did not come in", listOf("u2"), gallery.state().users)
        assertFalse(gallery.dirOf("u1").exists())
    }

    @Test
    fun `a mark whose setting is not written yet already counts`() {
        whileReading = { gallery.update { it.toggled("x_a") } }
        intake { photo("old") }.migrate()
        assertEquals(setOf("x_a"), gallery.state().marked)
    }

    @Test
    fun `a going back to the default meanwhile stays, with no picture marked`() {
        whileReading = { settings.save(settings.load().copy(cardImage = REauSettings.DEFAULT_CARD)) }
        intake { photo("old") }.migrate()
        assertEquals(emptySet<String>() to REauSettings.DEFAULT_CARD, marked())
    }

    @Test
    fun `an old picture that could not be read says nothing to who already chose another`() {
        whileReading = {
            gallery.store("x_a").import({ photo("example") })
            gallery.update { it.toggled("x_a") }
            settings.save(settings.load().copy(cardImage = REauSettings.OWN_CARD))
        }
        intake { throw SecurityException("the access was taken back") }.migrate()
        assertEquals(setOf("x_a") to REauSettings.OWN_CARD, marked())
        assertNull(WallpaperNotice.problem.value)
    }
}
