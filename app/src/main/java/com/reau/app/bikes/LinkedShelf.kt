package com.reau.app.bikes

import com.reau.app.settings.PanelType

// What the app's own code asks of the pairings of the motorcycles ([BikeTurns]), apart from its threads and from Android.

/**
 * What is kept of the motorcycles outside the book: [rest], and their pairings ([turns]) with the switch "Parear mais de uma moto". With it off it is [rest] alone, but for a motorcycle joined to another or forgotten, which
 * takes its pairing along if there ever was where to keep one, and for a connection that finds an addition left open.
 */
internal class LinkedShelf(private val rest: BikeShelf, private val turns: BikeTurns) : BikeShelf by rest {
    override fun move(from: Int, into: Int): Boolean = rest.move(from, into) && turns.step(evenOff = true) { kept.join(from, into) } != false

    override fun choose(number: Int, become: () -> Unit) {
        if (turns.step { on -> if (on) choose(number, become) else null } == null) become()
    }

    override fun came(bike: Bike) {
        turns.step { on -> came(bike, on) }
    }

    override fun podCame() {
        turns.step { podLinked() }
    }

    override fun chosen(): Int? = turns.step { on -> if (on) kept.wanted else null }

    override fun forgot(number: Int?) = turns.forgotten(number)

    override fun paired(type: PanelType): Int? = turns.step { on -> if (on) places.owner(type)?.number else null }
}

/** Nothing is on: what waited for that is done. */
internal fun BikeTurns.settle() {
    step { on -> settle(on) }
}

/** The switch was turned on, or off. */
internal fun BikeTurns.switched() {
    step { on -> if (on) turnedOn() else settle(on = false) }
}

/** The rider adds a motorcycle with the panel [type]. */
internal fun BikeTurns.add(type: PanelType) {
    step { on -> if (on) add(type) }
}

/** The rider adds none any more: what was in use before comes back. */
internal fun BikeTurns.stopAdding() {
    step { on ->
        giveUp()
        settle(on)
    }
}

/** [bikes], and what the switch adds to what the screens show. */
internal fun BikeTurns.shown(bikes: BikesShown): BikesShown = step { on -> bikes.linkedBy(on, adding, waiting) } ?: bikes

/** The rider forgets the panel of [type], and nothing is on: the other motorcycles wait for it ([BikeTurns.holdForForget]), and what is kept of this one goes before the panel does ([BikePlaces.letGo]). */
internal fun BikeTurns.forgets(type: PanelType) {
    holdForForget()
    runCatching { step(evenOff = true) { places.letGo(type) } }
}
