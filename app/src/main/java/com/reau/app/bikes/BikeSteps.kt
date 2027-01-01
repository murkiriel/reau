package com.reau.app.bikes

import com.reau.app.pod.PodFacts
import com.reau.app.service.DashLink
import com.reau.app.service.Phase
import com.reau.app.service.Projection
import com.reau.app.settings.PanelType

/** What is looked at of what the connection publishes: the projection, what the Pod said and the count of the dash's connections ([session]). */
internal fun bikeSight(projection: Projection, pod: PodFacts, session: Int): BikeSight {
    val linked = projection.podLinked
    return BikeSight(
        dash = projection.phase == Phase.RUNNING && !projection.podMode && projection.dash == DashLink.READY,
        pod = linked, serial = pod.serial.takeIf { linked }, version = pod.version.takeIf { linked }, session = session,
    )
}

/** What is kept of the motorcycles outside the book; the app's is [BikeWatch]'s. */
internal interface BikeShelf {
    /** Hands [bike] what was kept with no number; false when it could not. */
    fun adopt(bike: Bike): Boolean

    /** What is kept under the number [from] goes under [into]; false when not all of it went. */
    fun move(from: Int, into: Int): Boolean

    fun useReadings(number: Int?, connected: Boolean)

    /** What the motorcycle [number] said goes; null: what was said by none that is known, and no other's. */
    fun forgetReadings(number: Int?)

    // What follows is of each motorcycle's pairing (a debug build): without it each of them does nothing more than what is here.

    /** The rider chose the motorcycle [number]: [become] makes it the current one, and the connection goes to it when it may. */
    fun choose(number: Int, become: () -> Unit) = become()

    /** [bike] connected, and is the current one: one chosen that the connection does not go to yet ([chosen]) is that again. */
    fun came(bike: Bike) = Unit

    /** A Pod is linked and said no serial: if one is being added, it is this. */
    fun podCame() = Unit

    /** The motorcycle that the rider chose with another one in use, until the connection goes to it. */
    fun chosen(): Int? = null

    /** The panel of the motorcycle [number] was forgotten; null: of none that is known. */
    fun forgot(number: Int?) = Unit

    /** The motorcycle whose pairing is in use with the panel [type], when more than one may be kept. */
    fun paired(type: PanelType): Int? = null
}

/** What [BikeWatch] does with the book, apart from its thread and from Android. */
internal class BikeSteps(private val book: BikeBook, private val shelf: BikeShelf) {
    /**
     * At the app's start: from the first moment what a connection says is held until its motorcycle is known, also with none yet; [migrate] then gives what an earlier version kept.
     */
    fun start(migrate: () -> Unit) {
        runCatching { showReadings() }
        runCatching(migrate)
        runCatching { showReadings() }
    }

    private fun showReadings() = shelf.useReadings(book.shownOf(PanelType.DASH)?.number, connected = false)

    /** [bike] is connected: whatever turns out to be the same is made one with it, and the first of its type takes what was kept while none was known. One whose deleting was left half done is the rider's again. */
    fun found(bike: Bike) {
        if (book.leaving == bike.number) book.leaving = null
        book.joinTwins(bike, shelf::move)
        if (!book.waits && book.all().count { it.type == bike.type } == 1) shelf.adopt(bike)
        if (bike.type == PanelType.DASH) shelf.useReadings(bike.number, connected = false)
        shelf.came(bike)
    }

    /** A dash is ready, and it is the motorcycle [live] (null: it is not known which): what it said goes into its set. The screens look at the one chosen meanwhile, if there is one, as they did before it came. */
    fun dashCame(live: Int?) {
        shelf.useReadings(live, connected = true)
        val chosen = runCatching { shelf.chosen()?.let(book::of) }.getOrNull() ?: return
        if (chosen.type == PanelType.DASH && chosen.number != live) shelf.useReadings(chosen.number, connected = false)
    }

    /** A Pod is linked, and its serial, by which a motorcycle is [found], is not known. */
    fun podCame() = shelf.podCame()

    fun choose(number: Int) {
        val bike = book.of(number) ?: return
        shelf.choose(number) { book.current = number }
        if (bike.type == PanelType.DASH) shelf.useReadings(number, connected = false)
    }

    /**
     * The rider chose the panel of [type] in the settings: the app is about the motorcycle that it connects to, or the last one of that type, also one that was forgotten or that a copy brought; with none of it, about none
     * ([shownNow]). When a motorcycle of it was just chosen, which is what changed the panel, it is that one.
     */
    fun panelChosen(type: PanelType) {
        if (book.current?.let(book::of)?.type == type) return
        shelf.paired(type)?.let(::choose) ?: book.lastOf(type)?.let { choose(it.number) }
    }

    fun rename(number: Int, nickname: String) {
        book.rename(number, nickname)
    }

    /** The rider forgot the dash of this Wi-Fi [name]: what it said goes, that motorcycle's alone. Whatever fails, the shelf hears that it is over: the other motorcycles wait for it. */
    fun forgetDash(name: String) {
        var number: Int? = null
        try {
            number = book.dashNamed(name)?.number
            shelf.forgetReadings(number)
            number?.let(book::forget)
        } finally {
            shelf.forgot(number)
        }
    }

    /** The rider forgot the Pod that was kept, at [address], which had said [serial]; the shelf hears that it is over as for a dash. */
    fun forgetPod(address: String?, serial: String?) {
        var number: Int? = null
        try {
            number = (address?.let(book::podAt) ?: book.all().firstOrNull { it.type == PanelType.POD && it.key.name == serial })?.number
            number?.let(book::forget)
        } finally {
            shelf.forgot(number)
        }
    }
}
