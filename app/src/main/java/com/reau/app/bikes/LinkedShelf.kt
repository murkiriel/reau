package com.reau.app.bikes

import com.reau.app.settings.PanelType

// What the app's own code asks of the pairings of the motorcycles ([BikeTurns]), apart from its threads and from Android.

/**
 * What is kept of the motorcycles outside the book: [rest], and their pairings ([turns]) where each motorcycle keeps its own (a debug build). Without that it is [rest] alone, but for a motorcycle joined to another or forgotten, which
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

/**
 * Once in each install: what turning on the pairing of each motorcycle did ([BikeSwap.turnedOn]), for one that updates from when it was a switch, off. Not with one being added, which says that the switch was on: turning on
 * would give it up. Marked when it is done, so that a process that ends in the middle does it again at its next start, and one that cannot yet does it when it can.
 */
internal fun BikeSwap.takeOn() {
    if (kept.takenOn || !ready) return
    if (kept.adding?.givenUp != false) turnedOn()
    kept.takenOn = true
}

/** Nothing is on: what waited for that is done. */
internal fun BikeTurns.settle() {
    step { on ->
        if (on) takeOn()
        settle(on)
    }
}

/**
 * In how long the time of the addition that goes on runs out, with [LATE_SLACK_MS] over: a timer may wake a little early, and its clock is not the one the addition is counted by. Null with none that has time left.
 */
internal fun BikeTurns.addEndsIn(nowMs: Long): Long? =
    step { kept.adding?.takeIf { it.live(nowMs) }?.let { it.sinceMs + BikeAddition.MOST_MS - nowMs + LATE_SLACK_MS } }

private const val LATE_SLACK_MS = 1_000L

/** Before a Ligar reads the panel's mode: an addition whose time ran out, not one given up, is undone. */
internal fun BikeTurns.endLate() {
    step { on -> if (adding == null && kept.adding?.givenUp == false) settle(on) }
}

/** The rider adds a motorcycle with the panel [type]. */
internal fun BikeTurns.add(type: PanelType): Boolean = step { on -> on && add(type) } == true

/** The rider adds none any more: what was in use before comes back. */
internal fun BikeTurns.stopAdding() {
    step { on ->
        giveUp()
        settle(on)
    }
}

/** [bikes], and what each motorcycle's pairing adds to what the screens show. */
internal fun BikeTurns.shown(bikes: BikesShown): BikesShown = step { on ->
    val since = adding?.let { kept.adding?.sinceMs } ?: 0
    bikes.linkedBy(on, adding, waiting).copy(addingSinceMs = since, addingOver = on && kept.late)
} ?: bikes

/** The rider was told that the time of an addition ran out. */
internal fun BikeTurns.heardAddOver() {
    step { kept.late = false }
}

/** The rider forgets the panel of [type], and nothing is on: the other motorcycles wait for it ([BikeTurns.holdForForget]), and what is kept of this one goes before the panel does ([BikePlaces.letGo]). */
internal fun BikeTurns.forgets(type: PanelType) {
    holdForForget()
    runCatching { step(evenOff = true) { places.letGo(type) } }
}
