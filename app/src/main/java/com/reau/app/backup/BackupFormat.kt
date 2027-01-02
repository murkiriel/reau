package com.reau.app.backup

import com.reau.app.card.WallpaperGalleryState
import com.reau.app.card.WallpaperStore
import java.io.File
import java.io.OutputStream
import java.net.URLDecoder
import java.net.URLEncoder

/** Why a backup was not made, or not taken in. It is all that the screen is told, which puts each in words, and all that the log says. */
internal enum class BackupProblem {
    /** The projection is on: what is being used is not changed under it. */
    PROJECTING,

    /** The phone has too little room, looked at before anything is changed. */
    NO_ROOM,

    /** The file could not be written where the rider picked. */
    NOT_SAVED,

    /** The file picked could not be opened. */
    NOT_OPENED,

    /** It is another kind of file. */
    NOT_A_BACKUP,

    /** A later REau made it, in a way that this one does not know. */
    NEWER,

    /** It is a backup cut short or damaged. */
    BROKEN,

    /** It has more than any backup of REau's does. */
    TOO_MUCH,

    /** It could not be put in place, and the settings are as they were. */
    NOT_APPLIED,

    /** REau ended while one was being made: the file where the rider picked may be half of it. */
    NOT_ENDED,
}

/** What ends the making or the reading of a backup; it has no text, since a crash's report would carry it. */
internal class BackupFailure(val problem: BackupProblem) : Exception()

internal fun fail(problem: BackupProblem): Nothing = throw BackupFailure(problem)

/** One file of the backup: its [name] in the zip and what writes it. One that is [packed] already is not packed again. */
internal class BackupEntry(val name: String, val packed: Boolean = false, val write: (OutputStream) -> Unit) {
    constructor(name: String, text: String) : this(name, write = { it.write(text.toByteArray()) })

    override fun toString(): String = "BackupEntry"
}

/**
 * The first file of a backup, which says what the rest is: the version of the [format], the [app]'s, whether the Dev build made it ([dev]), when ([madeAtMs]), and the names of all the files after it ([entries]), by which
 * one that is lacking is known. A field that is not known is passed over, so that a later REau may add some without another format.
 */
internal data class BackupManifest(val app: String, val dev: Boolean, val madeAtMs: Long, val entries: List<String>, val format: Int = FORMAT) {
    fun text(): String =
        (listOf("$MARK $format", "app $app", "build ${if (dev) DEV else RELEASE}", "made $madeAtMs") + entries.map { "$ENTRY$it" })
            .joinToString("") { "$it\n" }

    companion object {
        /** To be raised only when an REau of before would take in something wrong: what it can pass over needs none. */
        const val FORMAT = 1
        private const val MARK = "reau-backup"
        private const val DEV = "dev"
        private const val RELEASE = "release"
        private const val ENTRY = "entry "
        private const val APP_MOST = 40
        private val FIRST = Regex("$MARK (\\d{1,9})")

        /** What [text] says; a [BackupFailure] when it is no manifest, or one of a later format. */
        fun read(text: String): BackupManifest {
            val lines = text.lines()
            val format = FIRST.matchEntire(lines.first())?.groupValues?.get(1)?.toInt() ?: 0
            if (format < 1) fail(BackupProblem.NOT_A_BACKUP)
            if (format > FORMAT) fail(BackupProblem.NEWER)
            fun field(name: String) = lines.firstOrNull { it.startsWith("$name ") }?.substringAfter(' ').orEmpty()
            return BackupManifest(
                app = field("app").filterNot(Char::isISOControl).take(APP_MOST),
                dev = field("build") == DEV,
                madeAtMs = field("made").toLongOrNull()?.coerceAtLeast(0) ?: 0,
                entries = lines.filter { it.startsWith(ENTRY) }.map { it.removePrefix(ENTRY) },
                format = format,
            )
        }
    }
}

/** Settings and choices as lines, `type name value`. What is read may be anybody's: a line that is none of these is passed over. */
internal object BackupText {
    private const val MOST_LINES = 2_000
    private const val MOST_TEXT = 8_192
    private const val FIELDS = 3
    private const val CODE = "UTF-8"

    fun write(values: Map<String, Any>): String = values.toSortedMap().mapNotNull { (name, value) ->
        when (value) {
            is Boolean -> "b $name $value\n"
            is Int -> "i $name $value\n"
            is String -> "s $name ${URLEncoder.encode(value, CODE)}\n"
            else -> null
        }
    }.joinToString("")

    /** What the file [name] of the folder [from] says; null when it is not there. */
    fun of(from: File, name: String): Map<String, Any>? = File(from, name).takeIf { it.isFile }?.let { read(it.readText()) }

    fun read(text: String): Map<String, Any> = text.lineSequence().take(MOST_LINES).mapNotNull(::one).toMap()

    private fun one(line: String): Pair<String, Any>? {
        val fields = line.split(' ', limit = FIELDS).takeIf { it.size == FIELDS } ?: return null
        val said = fields[2]
        val value: Any? = when (fields[0]) {
            "b" -> said.toBooleanStrictOrNull()
            "i" -> said.toIntOrNull()
            "s" -> said.takeIf { it.length <= MOST_TEXT }?.let { runCatching { URLDecoder.decode(it, CODE) }.getOrNull() }
            else -> null
        }
        return value?.let { fields[1] to it }
    }
}

/** The names of the files of a backup. Only these are taken out of one, each to a place made here of its parts: no name of the zip is ever a path. */
internal object BackupNames {
    const val MANIFEST = "backup.txt"
    const val SETTINGS = "settings.txt"
    const val CHOICES = "choices.txt"
    const val GALLERY = "gallery.txt"
    const val SPOTS = "spots.txt"
    const val TRIPS = "trips.zip"
    const val PICTURES = "pictures"

    /** The most that is read of each, far above what REau writes: a picture is of up to some megabytes, a minute of movement of some tens, and ten years of trips of some gigabytes. */
    private const val MOST_SMALL = 512L * 1024
    private const val MOST_PHOTO = 32L * 1024 * 1024
    private const val MOST_MOTION = 128L * 1024 * 1024
    private const val MOST_TRIPS = 8L * 1024 * 1024 * 1024

    private val FIXED = setOf(SETTINGS, CHOICES, GALLERY, SPOTS, TRIPS)
    private val PICTURE = Regex("$PICTURES/([a-z0-9_]{1,40})/([a-z.]{1,20})")
    private val OF_PICTURE = setOf(WallpaperStore.ORIGINAL, WallpaperStore.PARAMS, WallpaperStore.MOTION_FRAMES, WallpaperStore.SOURCE)

    fun ofPicture(id: String, file: String): String = "$PICTURES/$id/$file"

    /** Where the file [name] of a backup goes under [folder]; null for one that this REau does not know. */
    fun placeOf(name: String, folder: File): File? {
        if (name in FIXED) return File(folder, name)
        val (id, file) = PICTURE.matchEntire(name)?.destructured ?: return null
        if (file !in OF_PICTURE || !WallpaperGalleryState.isId(id)) return null
        return File(File(File(folder, PICTURES), id), file)
    }

    fun mostOf(name: String): Long = when {
        name == TRIPS -> MOST_TRIPS
        name.endsWith("/${WallpaperStore.MOTION_FRAMES}") -> MOST_MOTION
        name.endsWith("/${WallpaperStore.ORIGINAL}") -> MOST_PHOTO
        else -> MOST_SMALL
    }
}
