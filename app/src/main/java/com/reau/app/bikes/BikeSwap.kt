package com.reau.app.bikes

import com.reau.app.settings.PanelType

/** What [BikeSwap] asks of the running app. */
internal class SwapWorld(
    /** No projection is on, being turned on or being turned off: only then does what the connection reads change. */
    val idle: () -> Boolean,
    /** The phone's clock: an addition may outlive the process. */
    val wallMs: () -> Long,
)

/**
 * Which motorcycle the connection goes to, with the switch "Parear mais de uma moto" on. The connection reads one pairing for each kind of panel, where it always was ([BikePlaces]); the one of the motorcycle that the rider
 * chose takes that place, and only with nothing on. What is to be done is written before it is begun and stays written until it is done ([kept]), so that a process that ends in the middle does it at its next start.
 * It never chooses by itself: a dash's name typed or found by a search stays where it is, and so does the motorcycle chosen with another one near. Not thread safe ([BikeLinks]).
 */
internal class BikeSwap(private val book: BikeBook, val kept: BikeLinkStore, private val places: BikePlaces, private val world: SwapWorld) {
    /** Nothing is on, and the book is whole: what the connection reads may change. */
    private val ready: Boolean get() = world.idle() && !book.waits && book.migrated

    /** The app began: each motorcycle paired here has its pairing kept, and what waited is done, unless it [holds] for a projection that goes on. */
    fun begin(on: Boolean, holds: Boolean = false) {
        if (on && !book.waits && book.migrated) places.keepAll()
        if (!holds) settle(on)
    }

    /** The switch was turned on: if what is in use is another motorcycle's than the current one, chosen when the choice did not reach the connection, now it does. */
    fun turnedOn() {
        begin(on = true)
        val current = book.current?.let(book::of) ?: return
        if (inUse(current.type).let { it != null && it != current.number }) choose(current.number) {}
    }

    /** The motorcycle whose pairing is in use with the panel [type]; null with none that the book has. */
    fun inUse(type: PanelType): Int? = places.owner(type)?.number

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
            // None, or one that cannot be read now: it is tried again.
            bike == null -> if (kept.wanted?.let(book::has) == false) kept.wanted = null
            // Nothing was chosen: only an empty place is filled, by the current one. A name typed and erased, or an addition cut as it began.
            kept.wanted == null -> if (places.missing(bike)) places.put(bike)
            places.put(bike) -> {
                // It is already, unless the process ended in the middle of [choose] or of a connection ([came]).
                book.current = bike.number
                kept.wanted = null
            }
        }
    }

    /** Ends [addition] when it is over: it has its motorcycle, or what was in use before is put back. False while it goes on, and when that has to be tried again. */
    private fun over(addition: BikeAddition): Boolean {
        val slot = places.slots.getValue(addition.type)
        // The one that connected is told by its connection ([came]), but for a Pod that said no serial, or a process that ended just then.
        val new = if (slot.read()?.proven == true && !addition.givenUp) places.owner(addition.type) else null
        return when {
            slot.unreadable -> false
            new != null && new.number != addition.back -> {
                book.current = new.number
                came(new)
                true
            }
            addition.live(world.wallMs()) -> false
            else -> (book.of(addition.back)?.let(places::put) ?: !book.has(addition.back)) && kept.add(null)
        }
    }

    /** The rider adds a motorcycle with the panel [type]: its place is left empty for the next one found, and what was there is kept under its own. False when it cannot be done now: nothing changed. */
    fun add(type: PanelType): Boolean {
        giveUp()
        settle(on = true)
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
     * may connect after the choice, or again after a drop, and that takes no choice back.
     */
    fun came(bike: Bike) {
        if (kept.adding?.type == bike.type) kept.add(null)
        places.keep(bike)
        kept.wanted?.takeIf(book::has)?.let { book.current = it }
    }

    /** The kind of panel of the motorcycle being added; null with none. */
    val adding: PanelType? get() = kept.adding?.takeIf { it.live(world.wallMs()) }?.type

    /** What a search with no name passes over, by the kind of panel: while a motorcycle is added, the ones already paired with it. Also once it was given up, until that is done: what is on goes on looking for a new one, and asks for no other. */
    val passedOver: Map<PanelType, Set<String>>
        get() {
            val type = kept.adding?.type ?: return emptyMap()
            return mapOf(type to book.all().filter { it.type == type && it.panelId.isNotEmpty() }.mapTo(HashSet()) { it.panelId })
        }
}
