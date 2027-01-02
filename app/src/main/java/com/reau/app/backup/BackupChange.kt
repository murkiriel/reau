package com.reau.app.backup

import com.reau.app.trips.vanish
import com.reau.app.trips.writeWhole
import java.io.File

/**
 * The part of a backup that changes what is of this phone, from what [BackupDesk] unpacked in [folder]: the pictures, the choices and the settings, all or none. What was there is written down first, so that it can be put
 * back also by another start of REau, and a mark says how far it is.
 */
internal class BackupChange(private val folder: File, private val parts: BackupParts) {
    private val inside = File(folder, BackupDesk.INSIDE)

    /** What this phone had. */
    private val before = File(folder, "before")

    /** Is there from the moment the rider said yes until all is done: how many starts of REau have gone on with it since it last went forward, and how far it was then ([far]). */
    private val going = File(folder, GOING)

    /** Is there once the settings are in place. */
    private val chosen = File(folder, "chosen")

    /** Is there while all goes back to what it was: how many times that was begun. */
    private val undoing = File(folder, "undoing")

    val isGoing: Boolean get() = going.exists()
    val isUndoing: Boolean get() = isGoing && undoing.exists()
    val isChosen: Boolean get() = chosen.exists()

    /** Writes down what is here, and that it begins. With nothing changed yet; false when it cannot be written. */
    fun begin(): Boolean = runCatching {
        before.mkdirs()
        keep(BackupNames.SETTINGS, parts.settings.kept())
        keep(BackupNames.CHOICES, parts.choices.kept())
        parts.pictures.keepBefore(before)
        check(chosen.vanish() && mark(0, far()))
    }.isSuccess

    /** Puts all in place; done again after REau ended in the middle, it goes on. The settings are last: written at once, they are what says that the rest is in place. False when some of it did not go. */
    fun putAll(): Boolean = runCatching {
        val manifest = BackupManifest.read(File(inside, BackupNames.MANIFEST).readText())
        val shown = parts.pictures.place(inside)
        parts.choices.write(BackupText.of(inside, BackupNames.CHOICES).orEmpty())
        parts.settings.write(BackupText.of(inside, BackupNames.SETTINGS).orEmpty(), manifest.dev, shown, parts.trips.anyPlace) && chosen.writeWhole { }
    }.getOrDefault(false)

    /**
     * All is as [begin] found it. That it is being undone is written first, or REau ended in the middle would go on putting in place, at its next start, a file of which a part is gone. Each step is done, whatever the
     * others said. False when one did not go: the marks and what was here stay, and it is to be done again; the last time of [BackupDesk.MOST_STARTS] after the first ends it all the same.
     */
    fun undo(): Boolean {
        val times = runCatching { undoing.readText().toInt() }.getOrDefault(0)
        undoing.writeWhole { it.write("${times + 1}".toByteArray()) }
        val steps = listOf(
            { parts.settings.putBack(checkNotNull(BackupText.of(before, BackupNames.SETTINGS))) },
            { parts.choices.putBack(checkNotNull(BackupText.of(before, BackupNames.CHOICES))) },
            {
                parts.pictures.undo(inside, before)
                true
            },
        )
        val over = steps.map { runCatching(it).getOrDefault(false) }.all { it } || times >= BackupDesk.MOST_STARTS
        if (over) end()
        return over
    }

    /** Whether one more start of REau may go on with it: [BackupDesk.MOST_STARTS] in a row with nothing more done are the most, or a file that ends REau each time would never let it open. */
    fun goesOn(): Boolean {
        val (starts, was) = runCatching { going.readText().split(' ').map(String::toInt) }.getOrNull()?.takeIf { it.size == 2 } ?: return false
        val now = far()
        val next = if (now > was) 1 else starts + 1
        return next <= BackupDesk.MOST_STARTS && mark(next, now)
    }

    /** It is over: without the marks, nothing of what is in the folder is gone on with. */
    fun end() {
        going.vanish()
        chosen.vanish()
        undoing.vanish()
    }

    /** Goes up with each step that is done: the settings, and each trip that is added. */
    private fun far(): Int = parts.trips.count + if (isChosen) 1 else 0

    private fun mark(starts: Int, far: Int) = going.writeWhole { it.write("$starts $far".toByteArray()) }

    private fun keep(name: String, values: Map<String, Any>) = check(File(before, name).writeWhole { it.write(BackupText.write(values).toByteArray()) })

    companion object {
        private const val GOING = "going"

        fun isGoingIn(folder: File): Boolean = File(folder, GOING).exists()
    }
}
