package com.reau.app.card

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import com.reau.app.data.KeystoreBackedPrefsTest.FakePrefs
import com.reau.app.settings.REauSettings
import com.reau.app.settings.SettingsStore
import kotlinx.coroutines.CancellationException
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
import java.io.InputStream

/**
 * What the rider does with the gallery when its file cannot be written (a phone with no room left): the app does not fall, no mark and no setting changes, his pictures stay and he is told.
 * The write fails for real: a folder stands where the gallery writes its temporary file ([full]).
 */
class WallpaperIntakeFullPhoneTest {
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
    private var told = 0

    private val imaging = object : WallpaperStore.Imaging {
        override fun keepOriginal(source: File, original: File): WallpaperStore.Imaging.Info {
            original.writeText("original of ${source.readText()}")
            return WallpaperStore.Imaging.Info("image/jpeg", 10, 10, 10, 10)
        }

        override fun drawFrame(original: File, frame: File, params: WallpaperParams) = frame.writeText("frame of ${original.readText()}")
    }
    private val gallery get() = WallpaperGallery(root, listOf("x_a", "x_b")) { dir -> WallpaperStore(dir, imaging) }
    private val intake = WallpaperIntake(context, scope, { gallery }) { told++ }
    private val settings get() = SettingsStore.open(context)

    private fun photo(text: String): () -> InputStream? = { ByteArrayInputStream(text.toByteArray()) }

    private fun full() = assertTrue(File(root, "gallery.txt.tmp").mkdirs())
    private fun roomAgain() = assertTrue(File(root, "gallery.txt.tmp").delete())
    private fun cardImage(value: String?) = settings.save(settings.load().copy(cardImage = value))

    /** Two photos of the rider's, the newer one marked and on the dash. */
    @Before
    fun twoPhotos() {
        WallpaperNotice.clear()
        assertEquals(WallpaperStore.Outcome.Done, intake.take(open = photo("one")))
        assertEquals(WallpaperStore.Outcome.Done, intake.take(open = photo("two")))
        cardImage(REauSettings.OWN_CARD)
        assertEquals(setOf("u2"), gallery.state().marked)
    }

    @After
    fun over() = WallpaperNotice.clear()

    /** [act] with the phone full: nothing thrown, the gallery and the settings as they were, the pictures there, the notice up. */
    private fun changesNothing(said: WallpaperProblem = WallpaperProblem.CHANGE_NOT_SAVED, act: () -> Unit) {
        val marks = gallery.state()
        val card = settings.load().cardImage
        full()
        act()
        assertEquals("nothing escaped the coroutine", emptyList<Throwable>(), fallen)
        assertEquals(marks, gallery.state())
        assertEquals(card, settings.load().cardImage)
        for (id in listOf("u1", "u2")) assertTrue(id, gallery.store(id).hasPicture())
        assertEquals(said, WallpaperNotice.problem.value)
    }

    @Test
    fun `a name that cannot be reserved is a picture not kept, and the source is not even opened`() = changesNothing(WallpaperProblem.NO_ROOM) {
        var opened = false
        val outcome = intake.take { opened = true; null }
        assertEquals(WallpaperStore.Outcome.Failed(WallpaperProblem.NO_ROOM), outcome)
        assertFalse(opened)
        WallpaperNotice.raise((outcome as WallpaperStore.Outcome.Failed).problem)
    }

    @Test
    fun `a picture copied that cannot enter the gallery is not kept, and its folder goes`() {
        val marks = gallery.state()
        val outcome = intake.take {
            full()
            photo("three")()
        }
        assertEquals(WallpaperStore.Outcome.Failed(WallpaperProblem.NO_ROOM), outcome)
        assertFalse("nothing of it stays on a full phone", gallery.dirOf("u3").exists())
        assertEquals(marks.users, gallery.state().users)
        assertEquals(marks.marked, gallery.state().marked)
    }

    @Test
    fun `a mark that cannot be written is not made`() {
        changesNothing { intake.toggle("u1") }
        assertEquals("the screen reads again", 1, told)
    }

    @Test
    fun `a last mark that cannot be taken off keeps the wallpaper`() = changesNothing { intake.toggle("u2") }

    @Test
    fun `a look that cannot be written leaves the one before`() = changesNothing { intake.focus("u1") }

    @Test
    fun `a removal goes through, and makes room, even when the gallery cannot be written`() {
        gallery.update { it.toggled("u1") }
        full()
        intake.delete("u1")
        assertEquals(emptyList<Throwable>(), fallen)
        assertFalse("the space is given back", gallery.dirOf("u1").exists())
        assertEquals("what is read has no picture that is gone", listOf("u2"), gallery.state().users)
        assertEquals("the other stays on the dash", setOf("u2"), gallery.state().marked)
        assertEquals(listOf("u2"), gallery.playlist())
        assertEquals(REauSettings.OWN_CARD, settings.load().cardImage)
        assertNull("it was done: nothing to tell", WallpaperNotice.problem.value)
        roomAgain()
        intake.interval(SlideInterval.FIVE_MINUTES)
        assertFalse("the next change writes it", "u1" in File(root, "gallery.txt").readText())
        assertEquals("its name is not given again", "u3", gallery.reserve())
    }

    @Test
    fun `the only marked picture removed on a full phone brings the default one back`() {
        full()
        intake.delete("u2")
        assertEquals(listOf("u1"), gallery.state().users)
        assertTrue(gallery.state().marked.isEmpty())
        assertNull(gallery.state().focus)
        assertEquals(REauSettings.DEFAULT_CARD, settings.load().cardImage)
    }

    @Test
    fun `an interval that cannot be written is not chosen`() = changesNothing { intake.interval(SlideInterval.FIVE_MINUTES) }

    @Test
    fun `a going back to the default that cannot be written puts the setting back beside the marks`() = changesNothing {
        // The screen saves the default picture and then asks for the marks to go.
        cardImage(REauSettings.DEFAULT_CARD)
        intake.reset()
    }

    @Test
    fun `the default chosen with marks left does not fall at each opening, and is settled when there is room`() {
        cardImage(REauSettings.DEFAULT_CARD)
        full()
        repeat(2) { intake.migrate() }
        assertEquals(emptyList<Throwable>(), fallen)
        assertEquals(REauSettings.DEFAULT_CARD, settings.load().cardImage)
        assertNull("the rider did nothing: nothing to tell him", WallpaperNotice.problem.value)
        roomAgain()
        intake.migrate()
        assertTrue(gallery.state().marked.isEmpty())
    }

    @Test
    fun `the picture of an earlier version keeps its address on a full phone, for the next opening to try again`() {
        val old = "content://media/external/images/media/7"
        cardImage(old)
        full()
        intake.migrate()
        assertEquals(WallpaperProblem.NO_ROOM, WallpaperNotice.problem.value)
        // Dismissed, it does not come back for the same reason: not at a rotation, nor at another opening of the app.
        WallpaperNotice.clear()
        intake.migrate()
        WallpaperIntake(context, scope, { gallery }) { told++ }.migrate()
        assertNull(WallpaperNotice.problem.value)
        assertEquals(emptyList<Throwable>(), fallen)
        assertEquals(old, settings.load().cardImage)
    }

    @Test
    fun `the opening of the app sweeps what was left behind`() {
        val orphan = File(root, "img/u9").also { it.mkdirs() }
        intake.migrate()
        assertFalse(orphan.exists())
        assertEquals(listOf("u2", "u1"), gallery.state().users)
    }

    @Test
    fun `with room every act goes through as always`() {
        intake.toggle("u1")
        assertEquals(setOf("u1", "u2"), gallery.state().marked)
        intake.focus("u2")
        assertEquals("u2", gallery.state().focus)
        intake.interval(SlideInterval.FIVE_MINUTES)
        assertEquals(SlideInterval.FIVE_MINUTES, gallery.state().interval)
        intake.delete("u2")
        assertEquals(listOf("u1"), gallery.state().users)
        intake.reset()
        assertTrue(gallery.state().marked.isEmpty())
        assertEquals(emptyList<Throwable>(), fallen)
        assertNull(WallpaperNotice.problem.value)
    }

    @Test(expected = CancellationException::class)
    fun `a cancellation is not taken for a full phone`() {
        writtenOrNull { throw CancellationException("over") }
    }
}
