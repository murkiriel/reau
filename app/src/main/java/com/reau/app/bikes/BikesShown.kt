package com.reau.app.bikes

import com.reau.app.settings.PanelType
import kotlinx.coroutines.flow.MutableStateFlow

/** One motorcycle as the screens show it. [name] is its dash's whole Wi-Fi name or its Pod's serial, empty when this phone has none: shown masked, and written nowhere. */
internal data class BikeShown(
    val number: Int,
    val type: PanelType,
    val nickname: String = "",
    val name: String = "",
    val version: String = "",
    /** Paired with this phone ([Bike.here]). */
    val here: Boolean = true,
    /** Only a copy brought it ([Bike.imported]). */
    val imported: Boolean = false,
) {
    override fun toString(): String = "BikeShown"
}

/** The motorcycles for the screens, by their numbers: [current] is the one in use in the whole app, [live] the one connected now. */
internal data class BikesShown(val all: List<BikeShown> = emptyList(), val current: Int? = null, val live: Int? = null) {
    override fun toString(): String = "BikesShown"

    val shown: BikeShown? get() = all.firstOrNull { it.number == current }

    /** With two or more, what is on the screens is of one of them, and they say which. With one, nothing of this shows. */
    val several: Boolean get() = all.size >= 2
}

internal fun BikeBook.snapshot(live: Int?): BikesShown = BikesShown(
    all().map { BikeShown(it.number, it.type, it.nickname, it.key.name, it.version, it.here, it.imported) }, shownNow()?.number, live,
)

/** What choosing a motorcycle does to the panel's mode. */
internal enum class PanelAnswer { STAY, SWITCH, WAIT }

/** [inUse] is the mode now, and [stopped] that no projection is on or connecting. One that only a copy brought is looked at, and changes no mode. */
internal fun panelAnswer(bike: BikeShown?, inUse: PanelType, stopped: Boolean): PanelAnswer = when {
    bike == null || bike.imported || bike.type == inUse -> PanelAnswer.STAY
    stopped -> PanelAnswer.SWITCH
    else -> PanelAnswer.WAIT
}

/** The motorcycle chosen while the projection was on, whose mode of the panel waits for it to stop; null when none waits. */
internal object PanelWait {
    val chosen = MutableStateFlow<Int?>(null)

    /**
     * What the wait of [number] comes to: nothing yet while the projection is not [stopped]; then the mode to change to (null: none), and the wait is over. Another motorcycle that became the current one meanwhile
     * ended it.
     */
    fun due(number: Int?, bikes: BikesShown?, inUse: PanelType, stopped: Boolean): Pair<Boolean, PanelType?> {
        if (number == null || bikes == null || !stopped) return false to null
        val bike = bikes.shown?.takeIf { it.number == number }
        return true to bike?.type?.takeIf { panelAnswer(bike, inUse, stopped = true) == PanelAnswer.SWITCH }
    }
}
