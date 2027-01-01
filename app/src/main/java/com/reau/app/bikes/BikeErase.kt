package com.reau.app.bikes

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import com.reau.app.R
import com.reau.app.dash.DashPairing
import com.reau.app.dash.DashReadings
import com.reau.app.dash.DashReadingsStore
import com.reau.app.data.RideDiagnostics
import com.reau.app.pod.PodReadings
import com.reau.app.pod.PodStore
import com.reau.app.pod.leavePodCompanion
import com.reau.app.settings.PanelType
import com.reau.app.trips.TripWatch
import com.reau.app.trips.erasingBike
import com.reau.app.trips.letGoOf
import com.reau.app.trips.tripsOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** What there is of a motorcycle outside the book. Each step says whether all of it went, which is also so when there was nothing, and may be done again. */
internal interface BikeThings {
    /** Nothing is on that connects to a motorcycle or records a trip of it. */
    val idle: Boolean

    /** [idle], and nothing brings trips back from a copy or erases them. */
    val free: Boolean

    /** How many trips are of it, or have a piece that is. */
    fun trips(bike: Bike): Int

    /** The phone keeps a panel of its type that is not its own ([BikeUnpairing.another]). */
    fun another(bike: Bike): Boolean

    /** Its trips are of none, and where it was left goes. [last]: there is no other of its type. */
    fun letTripsGo(bike: Bike, last: Boolean): Boolean

    /** Its panel is forgotten whole, and until [released] no other motorcycle's takes its place. */
    fun unpair(bike: Bike, last: Boolean): Boolean

    fun forgetReadings(bike: Bike, last: Boolean): Boolean

    /** [next] is the current motorcycle, and the panel is the one that it has. */
    fun become(next: Bike)

    /** The motorcycle [number] is in the book no more; null: it stays. */
    fun released(number: Int?)
}

/**
 * The rider deletes a motorcycle: its nickname, what its panel said, where it was left and its pairing go, and its trips stay, of none. That it is to go is written before anything of it goes and until all of it went
 * ([BikeBook.leaving]), and the book lets go of it last: the app ended in the middle, or a Ligar that comes meanwhile and waits for nothing, has it gone on with later ([finish]), and no trip is ever of a motorcycle that there
 * is not. The same panel paired again is a new motorcycle, since nothing is left to know it by.
 */
internal class BikeErasing(private val book: BikeBook, private val things: BikeThings) {
    /** Its trips went in this turn. */
    private var begun = false

    /**
     * Deletes the motorcycle [number]. False when it was not done whole: then, with nothing of it gone, it is not to be deleted any more, and is as it was; with something gone, it stays written that it is
     * ([BikeBook.leaving]), and what is left goes when it can. Another one left half done goes first.
     */
    fun erase(number: Int): Boolean {
        if (book.waits || !book.migrated || !things.free) return false
        if (book.leaving != number && !finish()) return false
        return book.of(number)?.let(::goes) ?: false
    }

    private fun goes(bike: Bike): Boolean {
        val again = book.leaving == bike.number
        val trips = things.trips(bike)
        val apart = book.apart
        if (trips > 0) book.apart = true
        book.leaving = bike.number
        begun = false
        // What could not be written is not there: with nothing said to go, nothing goes, and with the trips not apart they would be of another.
        val said = book.leaving == bike.number && (trips == 0 || book.apart)
        val gone = said && finish()
        val whole = !begun && things.trips(bike) == trips
        if (!gone && !again && whole) {
            book.leaving = null
            book.apart = apart
        }
        return gone
    }

    /** Goes on with the one that was being deleted, while nothing is on; true when there is none, or none any more. */
    fun finish(): Boolean {
        val number = book.leaving ?: return true
        // It is there and cannot be read now: what is of it is not known.
        val bike = book.of(number) ?: return !book.has(number)
        if (!things.idle) return false
        val others = book.all().filter { it.number != number }
        val last = others.none { it.type == bike.type } && !things.another(bike)
        var gone = false
        try {
            begun = things.letTripsGo(bike, last)
            // The trips may take long, and a Ligar does not wait for them.
            gone = begun && things.idle && things.unpair(bike, last) && things.forgetReadings(bike, last) && leave(bike, others)
            // Again: a copy brought back meanwhile may have said that a trip is of it.
            if (gone) things.letTripsGo(bike, last = false)
        } finally {
            things.released(number.takeIf { gone })
        }
        return gone
    }

    /**
     * It is in the book no more, and the app is about the one of the [others] seen last, if it was about this one. With none of the panel in use on show the app was about none, and its panel stays: then only one that has that
     * panel takes its place, as when the app ended with the panel of the next one written and the next one not yet.
     */
    private fun leave(bike: Bike, others: List<Bike>): Boolean {
        val shown = book.shownNow()?.number
        val next = others.maxWithOrNull(compareBy({ it.seenAtMs }, { it.here }))
            ?.takeIf { bike.number == shown || bike.number == book.current && it.number == shown }
        if (next != null) {
            if (!things.idle) return false
            things.become(next)
        }
        return book.remove(bike.number)
    }
}

/** How the panel of a motorcycle that is deleted goes: from what the connection reads ([slots]), from what is kept of each one ([turns]) and from Android ([out]). */
internal class BikeUnpairing(private val slots: Map<PanelType, LinkSlot>, private val turns: BikeTurns, private val out: Out) {
    /** What is told of it, outside what REau keeps. */
    class Out(
        /** Nothing is in the place of this kind of panel any more. */
        val emptied: (PanelType) -> Unit,
        /** Android's association with its Pod goes, or, when told so, every one that REau has. */
        val leavePod: (bike: Bike, all: Boolean) -> Unit,
        /** Android has the dash of this name to join no more. False when that was not written. */
        val unjoin: (name: String) -> Boolean,
    )

    /** What the connection reads is of a panel that is not [bike]'s, or cannot be told: with none of its type left in the book, one that the book does not know. */
    fun another(bike: Bike): Boolean = slots.getValue(bike.type).let { slot -> slot.read()?.let { it.id != bike.panelId } ?: slot.unreadable }

    fun unpair(bike: Bike, last: Boolean): Boolean {
        turns.holdForForget()
        val dash = bike.type == PanelType.DASH
        val slot = slots.getValue(bike.type)
        val held = slot.read()
        val inUse = bike.panelId.isNotEmpty() && held?.id == bike.panelId
        // A password alone that cannot be read does not hold it: whose it is is known.
        val unknown = held == null && slot.unreadable
        if (unknown || inUse && !slot.write(null)) return false
        if (inUse) out.emptied(bike.type)
        if (!dash) runCatching { out.leavePod(bike, last) }
        // Before the book lets go of it, or an end of the app just then would leave what is kept there for good.
        val dropped = turns.step(evenOff = true) { kept.drop(bike.number) } != false
        return dropped && (!dash || out.unjoin(bike.key.name))
    }
}

/** What there is of the motorcycles on this phone ([bikeShelf]); [steps] are the app's. */
private fun bikeThings(app: Context, book: BikeBook, steps: BikeSteps): BikeThings = object : BikeThings {
    private val trips get() = TripWatch.store(app)
    private val pairing = BikeUnpairing(
        linkSlots(DashPairing.open(app), PodStore.open(app)), BikeLinks.of(app),
        BikeUnpairing.Out({ BikeLinks.emptied(app, it) }, ::leavePod, { DashPairing.open(app).unjoin(it) }),
    )

    override val idle: Boolean get() = nothingOn(app)

    override val free: Boolean get() = idle && trips.restoring.get() == 0 && !erasingBike.value

    override fun trips(bike: Bike): Int = trips.tripsOf(bike.number)

    override fun another(bike: Bike): Boolean = pairing.another(bike)

    override fun letTripsGo(bike: Bike, last: Boolean): Boolean = trips.letGoOf(bike, last)

    override fun unpair(bike: Bike, last: Boolean): Boolean = pairing.unpair(bike, last)

    private fun leavePod(bike: Bike, all: Boolean) {
        if (PodReadings.shared.state.value.serial == bike.key.name) PodReadings.shared.clearAnswers()
        leavePodCompanion(app, bike.key.address, all)
    }

    override fun forgetReadings(bike: Bike, last: Boolean): Boolean {
        if (bike.type != PanelType.DASH) return true
        DashReadings.clear(bike.number)
        // What was said by none that is known would be on show in its stead.
        if (last) DashReadings.clear(null)
        return DashReadingsStore.open(app).erase(bike.number)
    }

    override fun become(next: Bike) {
        // First on the disk: a start from here on has the panel of the one that is current.
        PanelWait.keep(app, next.number, next.type, atOnce = true)
        steps.choose(next.number)
        // Else it waits for what came on to stop, as any panel does.
        if (idle) PanelWait.apply(app)
    }

    override fun released(number: Int?) {
        BikeLinks.of(app).forgotten(number)
        DashReadings.use(book.shownOf(PanelType.DASH)?.number)
    }
}

/**
 * At the app's start, before anything else is done to the motorcycles, and each time that nothing is on any more: one that was being deleted goes. Not while something kept cannot be read ([BikeBook.waits]), nor at the start
 * of a process whose projection the system cut and may bring back.
 */
internal fun finishErasing(app: Context, book: BikeBook, steps: BikeSteps) {
    if (!book.waits && book.leaving != null && !BikeLinks.comesBack(app)) BikeErasing(book, bikeThings(app, book, steps)).finish()
}

/** The projection stopped: one whose deleting it cut is gone on with. */
internal fun finishErasingSoon(app: Context) {
    waits.launch {
        if (BikeBook.open(app).leaving == null) return@launch
        waitForNothing(app)
        BikeWatch.change(app, due = { BikeBook.open(app).leaving != null }) { finishErasing(app, BikeBook.open(app), it) }
    }
}

private val waits = CoroutineScope(SupervisorJob() + Dispatchers.Default)

/** How long what the projection left is waited for. */
private const val MOST_WAIT_MS = 5_000L
private const val LOOK_MS = 100L

/** No projection ([projectionOff]), nor a trip being recorded. */
private fun nothingOn(app: Context): Boolean = projectionOff(app) && TripWatch.runs?.run == null

private suspend fun waitForNothing(app: Context) {
    withTimeoutOrNull(MOST_WAIT_MS) { while (!nothingOn(app)) delay(LOOK_MS) }
}

/** The rider deletes the motorcycle [number], with the projection off: what the last one left is waited for, and it is done whole, also with the page left at once. A word says it when it is not done, or not all of it yet. */
internal fun eraseMotorcycle(context: Context, number: Int) {
    val app = context.applicationContext
    waits.launch {
        waitForNothing(app)
        BikeWatch.change(app) { steps ->
            val book = BikeBook.open(app)
            val gone = runCatching { BikeErasing(book, bikeThings(app, book, steps)).erase(number) }.getOrDefault(false)
            RideDiagnostics.log("ui", "the rider deleted a motorcycle${if (gone) "" else ": not done"}")
            val word = if (book.leaving == number) R.string.moto_delete_later else R.string.moto_delete_failed
            if (!gone) Handler(Looper.getMainLooper()).post { Toast.makeText(app, word, Toast.LENGTH_LONG).show() }
        }
    }
}
