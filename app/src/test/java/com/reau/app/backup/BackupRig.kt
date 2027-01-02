package com.reau.app.backup

import com.reau.app.bikes.BikeBook
import com.reau.app.bikes.FailingPrefs
import com.reau.app.card.WallpaperGallery
import com.reau.app.card.WallpaperParams
import com.reau.app.card.WallpaperStore
import com.reau.app.card.motion.MotionPack
import com.reau.app.data.KeystoreBackedPrefsTest.FakePrefs
import com.reau.app.settings.REauSettings
import com.reau.app.settings.SettingsStore
import com.reau.app.trips.TripChoices
import com.reau.app.trips.TripFiles
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** The settings as [prefs] has them, by the rules of the app, on a phone of no list and with no MediaTek processor. */
internal fun settingsOver(prefs: android.content.SharedPreferences, dev: Boolean, mediaTek: Boolean = false) =
    SettingsStore(prefs, lockListed = { false }, mediaTek = { mediaTek }, debugBuild = dev)

/** What a zip has, by name, in its order. */
internal fun unzipped(bytes: ByteArray): LinkedHashMap<String, ByteArray> {
    val all = LinkedHashMap<String, ByteArray>()
    ZipInputStream(ByteArrayInputStream(bytes)).use { zip -> for (entry in generateSequence { zip.nextEntry }) all[entry.name] = zip.readBytes() }
    return all
}

internal fun zipped(files: Map<String, ByteArray>): ByteArray = ByteArrayOutputStream().also { out ->
    ZipOutputStream(out).use { zip ->
        for ((name, bytes) in files) {
            zip.putNextEntry(ZipEntry(name))
            zip.write(bytes)
        }
    }
}.toByteArray()

/** One phone with an REau in it, in [root]: all that a backup takes, and the desk that makes one and takes one in. A picture here is a text, and reads when it begins with "picture". */
internal class BackupRig(private val root: File, private val dev: Boolean = true) {
    val prefs = FailingPrefs()
    val files = TripFiles(File(root, "trips"))
    val store = files.store.also { it.book = BikeBook(FakePrefs()) }
    val book get() = checkNotNull(store.book)
    val staging = File(root, "backup")
    val kept = HashMap<String, Any>()
    var projecting = false
    var idle = { !projecting }
    var free = Long.MAX_VALUE / 2
    var room = { free }

    /** What happens as the choice "one" is put, after the pictures and before the settings. */
    var meanwhile: (() -> Unit)? = null

    /** That choice does not go, once. */
    fun refuseOne() {
        meanwhile = {
            meanwhile = null
            error("it does not go")
        }
    }

    val ways = TripChoices(File(root, "trips"))
    val said = ArrayList<String>()

    private val imaging = object : WallpaperStore.Imaging {
        override fun keepOriginal(source: File, original: File): WallpaperStore.Imaging.Info {
            source.copyTo(original, overwrite = true)
            return WallpaperStore.Imaging.Info("image/jpeg", 10, 10, 10, 10)
        }

        override fun drawFrame(original: File, frame: File, params: WallpaperParams) =
            frame.writeText("frame of ${original.readText()} with ${params.serialized()}")
    }
    private val storeOf = { dir: File ->
        passed()
        WallpaperStore(dir, imaging)
    }
    val gallery = WallpaperGallery(File(root, "wallpaper"), EXAMPLES, { said += it }, storeOf)

    val settings get() = settingsOver(prefs, dev)
    fun save(change: (REauSettings) -> REauSettings) = settings.run { save(change(load())) }

    private fun choice(name: String, devOnly: Boolean = false, last: Boolean = false) = BackupChoice(name, devOnly, last, { kept[name] }) {
        if (name == "one") meanwhile?.invoke()
        passed()
        kept[name] = it
        last
    }

    private val look = PictureLook({ it.readText().startsWith("picture") }) { it.decodeToString().startsWith("frame") }

    /** A new one each time, as when REau is opened again. */
    fun desk() = BackupDesk(
        staging,
        BackupParts(
            BackupSettings(prefs, dev) { settingsOver(it, dev) },
            BackupChoices(listOf(choice("one"), choice("trial", devOnly = true), choice("language", last = true)) + choicesOf(ways), dev),
            BackupPictures(gallery, EXAMPLES, look, storeOf), BackupTrips(store) { NOW },
        ),
        BackupPhone("0.6.0", dev, { idle() }, { room() }) { NOW },
    )

    fun export(): ByteArray = ByteArrayOutputStream().also { desk().write(it) }.toByteArray()

    fun take(bytes: ByteArray): BackupSummary = desk().take({ ByteArrayInputStream(bytes) })

    /** All of it, as the rider's yes does. */
    fun bring(bytes: ByteArray, places: Boolean = true): BackupResult {
        take(bytes)
        return desk().run {
            choose()
            finish(places).result
        }
    }

    /** At which of the steps of an undoing REau ends, and how many there were until now. */
    private var endsAt = 0
    private var steps = 0
    private var then: () -> Unit = {}

    private fun passed() {
        if (endsAt == 0 || !File(staging, "undoing").exists() || ++steps != endsAt) return
        val map = prefs.map.toMap()
        val words = kept.toMap()
        val files = File(root.parentFile, "${root.name}.then")
        root.copyRecursively(files)
        then = {
            check(root.deleteRecursively() && files.renameTo(root))
            prefs.restart(map)
            kept.clear()
            kept.putAll(words)
        }
    }

    /** What was taken does not go, and REau ends at the step [at] of the undoing of it; false when it has fewer. */
    fun endUndoing(at: Int): Boolean {
        prefs.onWrite = ::passed
        endsAt = at
        refuseOne()
        check(problemOf { desk().choose() } == BackupProblem.NOT_APPLIED)
        endsAt = 0
        then()
        return steps >= at
    }

    /** REau ends while what was taken is being put in place, with the pictures there and the settings not: the files are as they were at that moment. */
    fun endInTheMiddle() {
        val then = File(root.parentFile, "${root.name}.then")
        meanwhile = {
            meanwhile = null
            root.copyRecursively(then)
            error("it ends")
        }
        check(problemOf { desk().choose() } == BackupProblem.NOT_APPLIED)
        check(root.deleteRecursively() && then.renameTo(root))
        kept["one"] = "theirs"
    }

    /** Why [bytes] is not taken; null when it is. */
    fun refusal(bytes: ByteArray): BackupProblem? = problemOf { take(bytes) }

    fun problemOf(step: () -> Unit): BackupProblem? = try {
        step()
        null
    } catch (failure: BackupFailure) {
        failure.problem
    }

    fun picture(text: String): String {
        val id = gallery.reserve()
        check(gallery.store(id).import({ ByteArrayInputStream(text.toByteArray()) }) == WallpaperStore.Outcome.Done)
        gallery.adopt(id)
        return id
    }

    fun move(id: String, vararg frames: String) = MotionPack.Writer(gallery.store(id).motionFramesFile, frameMs = 200).use { pack ->
        frames.forEach { pack.add(it.toByteArray()) }
        pack.finish()
    }

    /** Every file of the phone but the backup's own folder, by its path. */
    fun all(): Map<String, List<Byte>> =
        root.walkTopDown().filter { it.isFile && !it.startsWith(staging) }.associate { it.relativeTo(root).path to it.readBytes().toList() }

    fun ride(seconds: Int = 60) = files.run {
        turnOn().ride(seconds).turnOff()
        clock.pass(HOUR)
    }

    companion object {
        /** After every ride of a rig. */
        const val NOW = 4_000_000_000_000
        private const val HOUR = 3_600_000L
        val EXAMPLES = listOf("x_dunes", "x_relief")
    }
}
