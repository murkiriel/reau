package com.reau.app.backup

import kotlin.reflect.KMutableProperty0

/**
 * One choice of the rider's that is kept apart from the settings: its [name] in the file, and how it is read and put here; what [set] is given may be of any type, and it
 * says whether the screens are to be made again for it. [devOnly]: a release does not have it. [last]: it is put after all the rest, for that reason (the language).
 */
internal class BackupChoice(val name: String, val devOnly: Boolean = false, val last: Boolean = false, val get: () -> Any?, val set: (Any) -> Boolean) {
    companion object {
        private const val MOST_WORDS = 50

        fun flag(name: String, property: KMutableProperty0<Boolean>, devOnly: Boolean = false) =
            of(name, devOnly, { property.get() }) { if (it is Boolean) property.set(it) }

        fun number(name: String, property: KMutableProperty0<Int>) = of(name, false, { property.get() }) { if (it is Int) property.set(it) }

        fun words(name: String, property: KMutableProperty0<List<String>>) = of(name, false, { property.get().joinToString("\n") }) { said ->
            if (said is String) property.set(said.split('\n').filter { it.isNotBlank() }.take(MOST_WORDS))
        }

        private fun of(name: String, devOnly: Boolean, get: () -> Any?, set: (Any) -> Unit) = BackupChoice(name, devOnly, get = get) {
            set(it)
            false
        }
    }
}

/** The choices of [all] that this build has, in a backup and back. */
internal class BackupChoices(all: List<BackupChoice>, dev: Boolean) {
    private val here = all.filter { dev || !it.devOnly }

    fun read(): Map<String, Any> = buildMap { for (choice in here) choice.get()?.let { put(choice.name, it) } }

    /** Puts those of [values] that are to be put now: the [last] ones, or the others. True when the screens are to be made again. */
    fun write(values: Map<String, Any>, last: Boolean = false): Boolean =
        here.filter { it.last == last }.map { choice -> values[choice.name]?.let(choice.set) == true }.any { it }
}
