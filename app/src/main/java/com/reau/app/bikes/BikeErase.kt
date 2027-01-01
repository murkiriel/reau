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
import com.reau.app.service.Phase
import com.reau.app.service.ProjectionService
import com.reau.app.settings.PanelType
import com.reau.app.trips.TripWatch
import com.reau.app.trips.erasingBike
import com.reau.app.trips.hasTripsOf
import com.reau.app.trips.letGoOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** What there is of a motorcycle outside the book. Each step says whether all of it went, which is also so when there was nothing, and may be done again. */
internal interface BikeThings {
    /** Nothing is on that connects to a motorcycle, records a trip of it or brings it back from a copy. */
    val free: Boolean

    fun hasTrips(bike: Bike): Boolean

    /** Its trips are of none, and where it was left goes. [last]: the book has no other of its type. */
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
 * ([BikeBook.leaving]), and the book lets go of it last: the app ended in the middle goes on at the next start ([finish]), and no trip is ever of a motorcycle that there is not. The same panel paired again is a new
 * motorcycle, since nothing is left to know it by.
 */
internal class BikeErasing(private val book: BikeBook, private val things: BikeThings) {
    /** Deletes the motorcycle [number]. False when it could not be begun, and then nothing changed, or done whole. */
    fun erase(number: Int): Boolean {
        if (book.waits || !book.migrated || !things.free) return false
        val bike = book.of(number) ?: return false
        if (things.hasTrips(bike)) book.apart = true
        book.leaving = number
        return finish()
    }

    /** Goes on with the one that was being deleted; true when there is none, or none any more. */
    fun finish(): Boolean {
        val number = book.leaving ?: return true
        // It is there and cannot be read now: what is of it is not known.
        val bike = book.of(number) ?: return !book.has(number)
        val others = book.all().filter { it.number != number }
        val last = others.none { it.type == bike.type }
        var gone = false
        try {
            gone = things.letTripsGo(bike, last) && things.unpair(bike, last) && things.forgetReadings(bike, last) && leave(bike, others)
            // Again: a copy brought back meanwhile may have said that a trip is of it.
            if (gone) things.letTripsGo(bike, last = false)
        } finally {
            things.released(number.takeIf { gone })
        }
        return gone
    }

    /** It is in the book no more, and the app is about the one of the [others] seen last, if it was about this one. */
    private fun leave(bike: Bike, others: List<Bike>): Boolean {
        val next = others.maxWithOrNull(compareBy({ it.seenAtMs }, { it.here }))
        if (bike.number == book.current || bike.number == book.shownNow()?.number) next?.let(things::become)
        return book.remove(bike.number)
    }
}

/** What there is of the motorcycles on this phone ([bikeShelf]); [steps] are the app's. */
private fun bikeThings(app: Context, book: BikeBook, steps: BikeSteps): BikeThings = object : BikeThings {
    private val trips get() = TripWatch.store(app)

    override val free: Boolean get() = nothingOn() && trips.restoring.get() == 0 && !erasingBike.value

    override fun hasTrips(bike: Bike): Boolean = trips.hasTripsOf(bike.number)

    override fun letTripsGo(bike: Bike, last: Boolean): Boolean = trips.letGoOf(bike, last)

    override fun unpair(bike: Bike, last: Boolean): Boolean {
        BikeLinks.of(app).holdForForget()
        val dash = bike.type == PanelType.DASH
        val slot = if (dash) DashSlot(DashPairing.open(app)) else PodSlot(PodStore.open(app))
        val inUse = bike.panelId.isNotEmpty() && slot.read()?.id == bike.panelId
        if (slot.unreadable || inUse && !slot.write(null)) return false
        if (inUse) BikeLinks.emptied(app, bike.type)
        if (!dash) leavePod(bike, last)
        // Before the book lets go of it, or an end of the app just then would leave what is kept there for good.
        val dropped = BikeLinks.of(app).step(evenOff = true) { kept.drop(bike.number) } != false
        return dropped && (!dash || DashPairing.open(app).unjoin(bike.key.name))
    }

    private fun leavePod(bike: Bike, last: Boolean) {
        if (PodReadings.shared.state.value.serial == bike.key.name) PodReadings.shared.clearAnswers()
        runCatching { leavePodCompanion(app, bike.key.address, all = last) }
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
        PanelWait.keep(app, next.number, next.type)
        steps.choose(next.number)
        PanelWait.apply(app)
    }

    override fun released(number: Int?) {
        BikeLinks.of(app).forgotten(number)
        DashReadings.use(book.shownOf(PanelType.DASH)?.number)
    }
}

/** At the app's start, before anything else is done to the motorcycles: one that was being deleted goes. Not while something kept cannot be read ([BikeBook.waits]). */
internal fun finishErasing(app: Context, book: BikeBook, steps: BikeSteps) {
    if (!book.waits && book.leaving != null) BikeErasing(book, bikeThings(app, book, steps)).finish()
}

private val waits = CoroutineScope(SupervisorJob() + Dispatchers.Default)

/** How long what the projection left is waited for. */
private const val MOST_WAIT_MS = 5_000L
private const val LOOK_MS = 100L

private fun nothingOn(): Boolean = ProjectionService.projection.value.let { it.phase == Phase.STOPPED && !it.stopping } && TripWatch.runs?.run == null

/** The rider deletes the motorcycle [number], with the projection off: what the last one left is waited for, and it is done whole, also with the page left at once. A word says it when it is not done. */
internal fun eraseMotorcycle(context: Context, number: Int) {
    val app = context.applicationContext
    waits.launch {
        withTimeoutOrNull(MOST_WAIT_MS) { while (!nothingOn()) delay(LOOK_MS) }
        BikeWatch.change(app) { steps ->
            val book = BikeBook.open(app)
            val gone = runCatching { BikeErasing(book, bikeThings(app, book, steps)).erase(number) }.getOrDefault(false)
            RideDiagnostics.log("ui", "the rider deleted a motorcycle${if (gone) "" else ": not done"}")
            if (!gone) Handler(Looper.getMainLooper()).post { Toast.makeText(app, R.string.moto_delete_failed, Toast.LENGTH_LONG).show() }
        }
    }
}
