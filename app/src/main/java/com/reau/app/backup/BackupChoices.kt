package com.reau.app.backup

import com.reau.app.settings.PanelChoice
import com.reau.app.settings.PanelQuestionStore
import com.reau.app.trips.TripChoices
import kotlin.reflect.KMutableProperty0

/**
 * One choice of the rider's that is kept apart from the settings: its [name] in the file, and how it is read and put here; what [set] is given may be of any type, and it
 * says whether the screens are to be made again for it. [devOnly]: a release does not have it. [last]: it is put after all the rest, for that reason (the language). [back] is for one that needs more than what goes in
 * the file to be as it was when a backup does not go through.
 */
internal class BackupChoice(
    val name: String, val devOnly: Boolean = false, val last: Boolean = false, val get: () -> Any?, private val back: Back? = null, val set: (Any) -> Boolean,
) {
    /** All that is to be known of a choice ([kept]), and what has it so again. */
    class Back(val kept: () -> Any?, val put: (Any) -> Unit)

    fun kept(): Any? = (back?.kept ?: get)()

    fun putBack(was: Any) {
        if (back == null) set(was) else back.put(was)
    }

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

    /** As they are, for [putBack]. The [BackupChoice.last] ones are not in it: they are put only when nothing is to go back any more. */
    fun kept(): Map<String, Any> = buildMap { for (choice in here) if (!choice.last) choice.kept()?.let { put(choice.name, it) } }

    /** Each is done, whatever the others said; false when one did not go. */
    fun putBack(before: Map<String, Any>): Boolean =
        here.map { choice -> runCatching { before[choice.name]?.let(choice::putBack) }.isSuccess }.all { it }
}

/** How the trips are shown, as [trips] keeps it. */
internal fun choicesOf(trips: TripChoices): List<BackupChoice> = listOf(
    BackupChoice.flag("trips_solid", trips::solid),
    BackupChoice.flag("trips_moving", trips::moving),
    BackupChoice.flag("trips_full_hd", trips::fullHd),
    BackupChoice.flag("trips_places", trips::places),
    BackupChoice.flag("trips_signs", trips::signs, devOnly = true),
    BackupChoice.flag("trips_light", trips::light),
    BackupChoice.words("trips_picture_numbers", trips::pictureNumbers),
    BackupChoice.words("trips_video_numbers", trips::videoNumbers),
)

/** Whether the question of the panel was answered: only that goes, and one that is still to be asked is asked. */
internal fun choiceOf(question: PanelQuestionStore): BackupChoice = BackupChoice(
    "panel_answered",
    get = { true.takeIf { question.question() == PanelChoice.Question.DONE } },
    back = BackupChoice.Back({ question.question().name }) { was -> PanelChoice.Question.entries.firstOrNull { it.name == was }?.let(question::putBack) },
) {
    if (it == true) question.answered()
    false
}
