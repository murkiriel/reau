package com.reau.app.bikes

import com.reau.app.settings.PanelType

/** What the connection finds this motorcycle by: the dash's Wi-Fi name, or the Pod's address; empty when this phone has none. */
internal val Bike.panelId: String get() = if (type == PanelType.DASH) key.name else key.address

/**
 * What is in the place of each kind of panel ([slots]), and how the pairing of a motorcycle goes in and comes out of it: what is there is kept under its own motorcycle first ([kept]), and only then written over.
 * [swapped] hears each time that it was. Not thread safe ([BikeLinks]).
 */
internal class BikePlaces(
    private val book: BikeBook, private val kept: BikeLinkStore, val slots: Map<PanelType, LinkSlot>, private val swapped: (PanelType) -> Unit,
) {
    /**
     * The motorcycle whose pairing is in use; null with none, and for one that the book does not have: a dash's name typed or found that never connected. A Pod that took the PIN is the rider's, also one that never said its
     * serial, and is put in the book.
     */
    fun owner(type: PanelType): Bike? = slots.getValue(type).read()?.let { ownerOf(type, it) }

    private fun ownerOf(type: PanelType, held: BikeLink): Bike? = when {
        type == PanelType.DASH -> book.dashNamed(held.id)
        held.proven -> book.ensurePod(held.id)
        else -> book.podAt(held.id)
    }

    /** Puts the pairing of [bike] in use, when it has one. False when that has to be tried again: what is there could not be kept, or the new one written. */
    fun put(bike: Bike): Boolean {
        val link = link(bike) ?: return true
        val slot = slots.getValue(bike.type)
        val held = slot.read()
        return when {
            slot.unreadable -> false
            // There already, unless it is only its name that is, typed, and what is kept did connect. Written again for a writing that failed.
            held?.id == link.id && (held.proven || !link.proven) -> slot.write(held)
            held == null || park(bike.type, held) -> slot.write(link).also { swapped(bike.type) }
            else -> false
        }
    }

    /** Leaves none in use, as "Esquecer" does, with what was there kept under its motorcycle. False when that was not done whole. */
    fun clear(type: PanelType): Boolean {
        val slot = slots.getValue(type)
        val held = slot.read()
        return (held == null || park(type, held)) && slot.write(null).also { swapped(type) }
    }

    /** What is in use goes under its motorcycle. One of none is let go; and a name typed that never connected like that does not take the place of a pairing that did. */
    private fun park(type: PanelType, held: BikeLink): Boolean {
        val owner = ownerOf(type, held) ?: return type == PanelType.DASH || !held.proven
        return !held.proven && kept.has(owner.number) || kept.keep(owner.number, held)
    }

    /** The pairing of [bike]: as it is kept, as it is in use, or, for one paired before there was where to keep it, made of what the book has; null when this phone has none. */
    private fun link(bike: Bike, password: String = ""): BikeLink? {
        val id = bike.panelId.ifEmpty { return null }
        val slot = slots.getValue(bike.type)
        return kept.of(bike.number)?.takeIf { it.id == id } ?: slot.read()?.takeIf { it.id == id } ?: BikeLink(id, password, slot.joined(id))
    }

    /** What [bike] is in use with is kept, as it is now; but a name alone, as of a dash that the phone joined by itself, takes the place of no pairing ([park]). */
    fun keep(bike: Bike) {
        val slot = slots.getValue(bike.type)
        val held = slot.read()?.takeIf { it.id == bike.panelId && !slot.unreadable } ?: return
        if (!held.proven && kept.has(bike.number)) return
        if (kept.of(bike.number) != held) kept.keep(bike.number, held)
    }

    /**
     * Each motorcycle paired here gets its pairing kept, for the ones from before there was where. One that is kept and cannot be read now stays; and with what is in use unreadable, none is made of less. With nothing in use
     * none is made either: the one of a process that ended in the middle of an "Esquecer" ([letGo]) would be again. It is made when it is chosen ([link]).
     */
    fun keepAll() {
        val whole = slots.filterValues { it.read() != null && !it.unreadable }
        val shared = sharedPassword(book, kept, slots.getValue(PanelType.DASH))
        for (bike in book.all()) if (!kept.has(bike.number) && bike.type in whole) {
            link(bike, shared.takeIf { bike.type == PanelType.DASH && bike.number == book.current }.orEmpty())?.let { kept.keep(bike.number, it) }
        }
    }

    /**
     * With nothing chosen: an empty place is filled by what is kept of [bike], the current motorcycle, after a name typed and erased, or an addition cut as it began; and where there is a name alone, typed or found by a search,
     * of a motorcycle whose pairing is kept, that one goes in, so that Android is not asked again for what it allowed.
     */
    fun mend(bike: Bike?) {
        for ((type, slot) in slots) {
            val held = slot.read()
            when {
                // Also one that cannot be read now, which is not written over ([put]).
                held == null -> bike?.takeIf { it.type == type && kept.has(it.number) }?.let(::put)
                !held.proven -> ownerOf(type, held)?.takeIf { kept.of(it.number)?.proven == true }?.let(::put)
            }
        }
    }

    /** The rider forgets what is in use with the panel [type]: nothing of it stays kept, nor is it chosen any more, before it goes from its place. In the other order a process that ended between the two would find it kept, and put it back. */
    fun letGo(type: PanelType) {
        val id = slots.getValue(type).read()?.id ?: return
        val bike = if (type == PanelType.DASH) book.dashNamed(id) else book.podAt(id)
        bike?.let { kept.forget(it.number) }
    }
}

/**
 * Before each motorcycle had its own pairing there was one password, whichever dash the name was of: the one in use is what this phone would have joined any of them with, and it goes to the current one, made now. Empty once
 * they were kept apart: at a later start, or when a Dash kept has another one.
 */
private fun sharedPassword(book: BikeBook, kept: BikeLinkStore, dash: LinkSlot): String {
    val password = dash.read()?.password.orEmpty()
    val apart = kept.takenOn || book.all().any { it.type == PanelType.DASH && kept.of(it.number)?.let { link -> link.password != password } == true }
    return if (apart) "" else password
}
