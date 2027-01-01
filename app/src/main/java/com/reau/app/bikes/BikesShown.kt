package com.reau.app.bikes

import com.reau.app.settings.PanelType

/** One motorcycle as the screens show it. [name] is its dash's whole Wi-Fi name or its Pod's serial, empty when this phone has none: shown masked, and written nowhere. */
internal data class BikeShown(
    val number: Int,
    val type: PanelType,
    val nickname: String = "",
    val name: String = "",
    val version: String = "",
    /** Paired with this phone ([Bike.here]). */
    val here: Boolean = true,
    /** Another one of its type is also with no nickname and no [name]: its number tells them apart. */
    val numbered: Boolean = false,
) {
    /** With no nickname and no [name]: it is called by its panel. */
    val unnamed: Boolean get() = nickname.isEmpty() && name.isEmpty()

    override fun toString(): String = "BikeShown"
}

/** The motorcycles for the screens, by their numbers: [current] is the one in use in the whole app, [live] the one connected now, [paired] the one that each type of panel is paired with. */
internal data class BikesShown(
    val all: List<BikeShown> = emptyList(), val current: Int? = null, val live: Int? = null, val paired: Map<PanelType, Int> = emptyMap(),
    /** Each motorcycle has its own pairing, and the connection goes to the current one (a debug build). What follows is false and null without it. */
    val linked: Boolean = false,
    /** The panel of the motorcycle being added. */
    val adding: PanelType? = null,
    /** When it began to be added, by the phone's clock; 0 with none. */
    val addingSinceMs: Long = 0,
    /** The time of an addition ran out, and the rider has not been told. */
    val addingOver: Boolean = false,
    /** The connection goes to the current one only when the projection stops. */
    val pending: Boolean = false,
    /** The one that the book has as current, also while the panel is of the other kind and [current] is not it: the one there was before a motorcycle began to be added. */
    val before: Int? = null,
    /** There are trips of a motorcycle that was deleted, and they are not of the one left alone. */
    val apart: Boolean = false,
    /** The one whose trips are on the screens ([ofTrips]): [current], or another when the panel in use has none. */
    val trips: Int? = current,
) {
    override fun toString(): String = "BikesShown"

    val shown: BikeShown? get() = all.firstOrNull { it.number == current }

    /** The one that the main screen's shortcut names with the panel [type] in use: one that has a nickname, or any when there are others to take it for. Null leaves what the shortcut says of the panel. */
    fun onTile(type: PanelType): BikeShown? = shown?.takeIf { it.type == type && (it.nickname.isNotEmpty() || all.size >= 2) }

    /** Of which motorcycle the trips on the screens are, when they say it ([several]). */
    val shownTrips: BikeShown? get() = if (several) all.firstOrNull { it.number == trips } else null

    /** With two or more, what is on the screens is of one of them, and they say which. With one, nothing of this shows, unless there are trips [apart]. */
    val several: Boolean get() = all.size >= 2 || apart && all.size == 1
}

/** What each motorcycle's pairing adds: whether it is [on], the panel of the motorcycle being [added], and the one [chosen] that the connection does not go to yet, unless it is the one that it is with. */
internal fun BikesShown.linkedBy(on: Boolean, added: PanelType?, chosen: Int?): BikesShown =
    copy(linked = on, adding = added, pending = on && chosen != null && chosen !in paired.values)

internal fun BikeBook.snapshot(live: Int?, paired: Map<PanelType, Int> = emptyMap(), apart: Boolean = false): BikesShown {
    val all = all().map { BikeShown(it.number, it.type, it.nickname, it.key.name, it.version, it.here) }
    val alike = all.filter { it.unnamed }.groupingBy { it.type }.eachCount()
    val named = all.map { if (it.unnamed && (alike[it.type] ?: 0) > 1) it.copy(numbered = true) else it }
    return BikesShown(named, shownNow()?.number, live, paired, before = current, apart = apart, trips = ofTrips()?.number)
}

/** What choosing a motorcycle does to the panel's mode. */
internal enum class PanelAnswer { STAY, SWITCH, WAIT }

/** [inUse] is the mode now, and [stopped] that no projection is on or connecting. Any motorcycle brings its panel, also one that was forgotten or that a copy brought: the card and the settings never say two. */
internal fun panelAnswer(bike: BikeShown?, inUse: PanelType, stopped: Boolean): PanelAnswer = when {
    bike == null || bike.type == inUse -> PanelAnswer.STAY
    stopped -> PanelAnswer.SWITCH
    else -> PanelAnswer.WAIT
}
