package com.reau.app.bikes

import android.content.Context
import com.reau.app.dash.DashPairing
import com.reau.app.dash.DashReadings
import com.reau.app.dash.DashReadingsStore
import com.reau.app.pod.PodStore
import com.reau.app.settings.PanelType
import com.reau.app.settings.REauSettings
import com.reau.app.trips.TripWatch
import com.reau.app.trips.adoptParked
import com.reau.app.trips.joinBikes
import com.reau.app.trips.shareOutPlace

/** What an earlier version kept is given to the motorcycles, once. */
internal fun migrateBikes(app: Context, book: BikeBook, settings: REauSettings) {
    if (book.migrated) return
    shareOutPlace(app, settings)
    val store = TripWatch.store(app)
    val panel = com.reau.app.settings.PanelChoice.inUse(settings)
    // Still unreadable here: it was given up on.
    val known = BikeKnown(DashPairing.open(app).ssid, PodStore.open(app).address, panel, bikesUnreadable(app, book))
    BikeMigration(book, store, bikeShelf(app)::adopt).run(known)
}

/** What is kept of the motorcycles outside the book, on this phone. */
internal fun bikeShelf(app: Context): BikeShelf = object : BikeShelf {
    override fun adopt(bike: Bike): Boolean {
        val pod = bike.type == PanelType.POD
        val read = pod || DashReadingsStore.open(app).adopt(bike.number)
        return TripWatch.store(app).adoptParked(bike.number, pod) && read
    }

    override fun move(from: Int, into: Int): Boolean = TripWatch.store(app).joinBikes(from, into) && DashReadingsStore.open(app).join(from, into) &&
        BikeLinks.of(app).step(evenOff = true) { kept.join(from, into) } != false

    override fun useReadings(number: Int?, connected: Boolean) = DashReadings.use(number, connected)

    override fun forgetReadings(number: Int?) = DashReadings.clear(number)

    override fun choose(number: Int, become: () -> Unit) {
        if (BikeLinks.of(app).step { on -> if (on) choose(number, become) else null } == null) become()
    }

    override fun came(bike: Bike) {
        BikeLinks.of(app).step { on -> if (on) came(bike) }
    }

    override fun chosen(): Int? = BikeLinks.of(app).step { on -> if (on) kept.wanted else null }

    override fun forgot(number: Int?) = BikeLinks.of(app).forgotten(number)

    override fun paired(type: PanelType): Int? = BikeLinks.of(app).step { on -> if (on) inUse(type) else null }
}

/** What the connection is told apart by, on this phone. */
internal fun bikeSources(app: Context, steps: BikeSteps) = BikeSources(
    wifiName = { DashPairing.open(app).ssid },
    podAddress = { PodStore.open(app).address },
    wallMs = System::currentTimeMillis,
    dashCame = steps::dashCame,
    found = steps::found,
)

/** Whether something that says which motorcycles there are is kept and cannot be read now. */
internal fun bikesUnreadable(app: Context, book: BikeBook): Boolean =
    book.unreadable || DashPairing.open(app).ssidUnreadable || PodStore.open(app).addressUnreadable

/** The motorcycle that each type of panel is paired with on this phone, when the book has it. */
internal fun pairedBikes(app: Context, book: BikeBook): Map<PanelType, Int> =
    listOfNotNull(book.dashNamed(DashPairing.open(app).ssid), PodStore.open(app).address?.let(book::podAt)).associate { it.type to it.number }
