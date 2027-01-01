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
    /** Only a copy brought it ([Bike.imported]). */
    val imported: Boolean = false,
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
    /** Each motorcycle has its own pairing, and the connection goes to the current one (the switch "Parear mais de uma moto"). What follows is false and null without it. */
    val linked: Boolean = false,
    /** The panel of the motorcycle being added. */
    val adding: PanelType? = null,
    /** The connection goes to the current one only when the projection stops. */
    val pending: Boolean = false,
) {
    override fun toString(): String = "BikesShown"

    val shown: BikeShown? get() = all.firstOrNull { it.number == current }

    /** With two or more, what is on the screens is of one of them, and they say which. With one, nothing of this shows. */
    val several: Boolean get() = all.size >= 2
}

/** What the switch "Parear mais de uma moto" adds: whether it is [on], the panel of the motorcycle being [added], and the one [chosen] that the connection does not go to yet, unless it is the one that it is with. */
internal fun BikesShown.linkedBy(on: Boolean, added: PanelType?, chosen: Int?): BikesShown =
    copy(linked = on, adding = added, pending = on && chosen != null && chosen !in paired.values)

internal fun BikeBook.snapshot(live: Int?, paired: Map<PanelType, Int> = emptyMap()): BikesShown {
    val all = all().map { BikeShown(it.number, it.type, it.nickname, it.key.name, it.version, it.here, it.imported) }
    val alike = all.filter { it.unnamed }.groupingBy { it.type }.eachCount()
    return BikesShown(all.map { if (it.unnamed && (alike[it.type] ?: 0) > 1) it.copy(numbered = true) else it }, shownNow()?.number, live, paired)
}

/** What choosing a motorcycle does to the panel's mode. */
internal enum class PanelAnswer { STAY, SWITCH, WAIT }

/** [inUse] is the mode now, and [stopped] that no projection is on or connecting. One that only a copy brought is looked at, and changes no mode. */
internal fun panelAnswer(bike: BikeShown?, inUse: PanelType, stopped: Boolean): PanelAnswer = when {
    bike == null || bike.imported || bike.type == inUse -> PanelAnswer.STAY
    stopped -> PanelAnswer.SWITCH
    else -> PanelAnswer.WAIT
}
