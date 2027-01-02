package com.reau.app.bikes

import com.reau.app.settings.PanelType

/** What [BikeSwap] asks of the running app. */
internal class SwapWorld(
    /** No projection is on, being turned on or being turned off: only then does what the connection reads change. */
    val idle: () -> Boolean,
    /** The phone's clock: an addition may outlive the process. */
    val wallMs: () -> Long,
) {
    /** An addition ran out of time and what was in use came back; heard with the current motorcycle, whose panel's mode comes back too. Nothing on. */
    var expired: (Bike) -> Unit = {}
}

/**
 * Which motorcycle the connection goes to, where each one keeps its own pairing (a debug build). The connection reads one pairing for each kind of panel, where it always was ([BikePlaces]); the one of the motorcycle that the rider
 * chose takes that place, and only with nothing on. What is to be done is written before it is begun and stays written until it is done ([kept]), so that a process that ends in the middle does it at its next start.
 * It never chooses by itself: a dash's name typed or found by a search stays where it is, and so does the motorcycle chosen with another one near. Not thread safe ([BikeLinks]).
 */
internal class BikeSwap(private val book: BikeBook, val kept: BikeLinkStore, val places: BikePlaces, private val world: SwapWorld) {
    /** Nothing is on, and the book is whole: what the connection reads may change. */
    val ready: Boolean get() = world.idle() && !book.waits && book.migrated

    /** The app began: each motorcycle paired here has its pairing kept, and what waited is done, unless it [holds] for a projection that goes on. */
    fun begin(on: Boolean, holds: Boolean = false) {
        if (on && !book.waits && book.migrated) places.keepAll()
        if (!holds) settle(on)
    }

    /**
     * The switch was turned on: if what is in use is another motorcycle's than the current one, chosen when the choice did not reach the connection, now it does. So too when it is only to be in use, once what is on stops: an
     * addition that turning the switch off gave up.
     */
    fun turnedOn() {
        begin(on = true)
        val current = book.current?.let(book::of) ?: return
        val other = kept.adding?.takeIf { it.type == current.type && it.givenUp }?.back ?: places.owner(current.type)?.number
        if (other != null && other != current.number) choose(current.number) {}
    }

    /** The rider chose the motorcycle [number], and [become] makes it the current one: the connection goes to it now, or when what is on ends. An addition is given up. */
    fun choose(number: Int, become: () -> Unit) {
        giveUp()
        kept.wanted = number
        become()
        settle(on = true)
    }

    /**
     * With nothing on: an addition that is over is undone, and the motorcycle chosen takes its place, whichever connected since it was chosen. With the switch off ([on] false) there is no choice to follow and no addition:
     * what is in use stays, and one left open is undone.
     */
    fun settle(on: Boolean) {
        if (!on) {
            giveUp()
            kept.wanted = null
        }
        if (!ready) return
        val addition = kept.adding
        if (addition != null && !over(addition) || !on) return
        val bike = (kept.wanted ?: book.current)?.let(book::of)
        when {
            kept.wanted == null -> places.mend(bike)
            // None, or one that cannot be read now: it is tried again.
            bike == null -> if (kept.wanted?.let(book::has) == false) kept.wanted = null
            places.put(bike) -> {
                // It is already, unless the process ended in the middle of [choose] or of a connection ([came]).
                book.current = bike.number
                kept.wanted = null
            }
        }
    }

    /** Ends [addition] when it is over: it has its motorcycle, or, to [undo] it, what was in use before is put back. False while it goes on, and when that has to be tried again. */
    private fun over(addition: BikeAddition, undo: Boolean = true): Boolean {
        val slot = places.slots.getValue(addition.type)
        // The one that connected is told by its connection ([came]), but for a process that ended just then, with that one current already, or for a Pod that said no serial: given up, that one is not chosen for the rider.
        val new = places.owner(addition.type)?.takeIf { it.number == book.current || slot.read()?.proven == true && !addition.givenUp }
        return when {
            slot.unreadable -> false
            new != null && new.number != addition.back -> {
                book.current = new.number
                came(new)
                true
            }
            !undo || addition.live(world.wallMs()) -> false
            else -> {
                val back = book.of(addition.back)?.let(places::put) ?: !book.has(addition.back)
                // The panel's mode goes back too ([SwapWorld.expired]), while the addition is still kept: a process that ends between the two writes does both again.
                if (back && !addition.givenUp) book.current?.let(book::of)?.let(world.expired)
                (back && kept.add(null)).also { if (it && !addition.givenUp) kept.late = true }
            }
        }
    }

    /** The rider adds a motorcycle with the panel [type]: its place is left empty for the next one found, and what was there is kept under its own. False when it cannot be done now: nothing changed. */
    fun add(type: PanelType): Boolean {
        giveUp()
        settle(on = true)
        kept.late = false
        val can = ready && kept.adding == null && kept.wanted == null && !places.slots.getValue(type).unreadable
        val back = if (can) places.owner(type) else null
        val begun = can && places.clear(type) && kept.add(BikeAddition(type, back?.number ?: 0, world.wallMs()))
        if (can && !begun) {
            kept.add(null)
            back?.let(places::put)
        }
        return begun
    }

    /** The rider chose the panel [type] in the settings: whether a motorcycle with it is being added. One with the other kind of panel is given up. */
    fun adds(type: PanelType): Boolean {
        val now = adding
        if (now != null && now != type) {
            giveUp()
            settle(on = true)
        }
        return now == type
    }

    /** The addition that goes on is given up: what was in use before comes back at the next [settle]. */
    fun giveUp() {
        kept.adding?.takeUnless { it.givenUp }?.let { kept.add(it.copy(sinceMs = 0)) }
    }

    /**
     * [bike] connected: its pairing is kept as it is now, and an addition of its kind of panel has its motorcycle. It is the current one, unless the rider chose another that the connection does not go to yet: what was on then
     * may connect after the choice, or again after a drop, and that takes no choice back. With the switch off ([on] false) it only ends the addition, if one was left open: undone later, it would take this one out of use.
     */
    fun came(bike: Bike, on: Boolean = true) {
        if (kept.adding?.type == bike.type) kept.add(null)
        if (!on) return
        places.keep(bike)
        kept.wanted?.takeIf(book::has)?.let { book.current = it }
    }

    /**
     * A Pod is linked and said no serial, which it may never do: once it took the PIN, it is the one being added. Not with one in the book that was forgotten, or that a copy brought: the serial may still come and say that it
     * is that one, and with none this is settled when what is on stops.
     */
    fun podLinked() {
        val addition = kept.adding?.takeIf { it.type == PanelType.POD } ?: return
        if (book.all().none { it.type == PanelType.POD && !it.here }) over(addition, undo = false)
    }

    /** The kind of panel of the motorcycle being added; null with none. One open for too long goes on until it is undone, when what is on stops: what is on looks for a new one until then ([passedOver]). */
    val adding: PanelType? get() = kept.adding?.takeIf { it.live(world.wallMs()) || !it.givenUp && !world.idle() }?.type

    /** The motorcycle chosen, while it waits for what is on to stop; null with nothing on, since the next Ligar goes to it. */
    val waiting: Int? get() = kept.wanted?.takeUnless { world.idle() }

    /** What a search with no name passes over, by the kind of panel: while a motorcycle is added, the ones already paired with it. Also once it was given up, until that is done: what is on goes on looking for a new one, and asks for no other. */
    val passedOver: Map<PanelType, Set<String>>
        get() {
            val type = kept.adding?.type ?: return emptyMap()
            return mapOf(type to book.all().filter { it.type == type && it.panelId.isNotEmpty() }.mapTo(HashSet()) { it.panelId })
        }
}
