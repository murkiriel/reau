package com.reau.app.bikes

import android.content.Context
import com.reau.app.dash.DashPairing
import com.reau.app.dash.DashReadings
import com.reau.app.dash.DashReadingsStore
import com.reau.app.pod.PodReadings
import com.reau.app.pod.PodStore
import com.reau.app.service.ProjectionService
import com.reau.app.settings.PanelType
import com.reau.app.settings.REauSettings
import com.reau.app.trips.TripWatch
import com.reau.app.trips.adoptParked
import com.reau.app.trips.highestBike
import com.reau.app.trips.joinBikes
import com.reau.app.trips.shareOutPlace
import java.util.concurrent.Executors
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/**
 * The motorcycles in the running app: it follows what the connection publishes ([ProjectionService.projection], [PodReadings]) and writes the book, on one thread of its own ("bike-book"), where the Keystore and the
 * prints cost nobody else. The screens ask it to choose, rename and forget. It says nothing to any log.
 */
internal object BikeWatch {
    private val executor = Executors.newSingleThreadExecutor { task -> Thread(task, "bike-book").apply { isDaemon = true } }
    private val scope = CoroutineScope(
        SupervisorJob() + object : CoroutineDispatcher() {
            override fun dispatch(context: CoroutineContext, block: Runnable) = executor.execute(block)
        },
    )
    @Volatile private var rides: BikeRides? = null

    /** The motorcycle connected now, or null when none is, or it is not known which. */
    val live: Int? get() = rides?.liveAt(DashReadings.sessions.value)

    /** At the app's start: what an earlier version kept is given to the motorcycles, and from then on the connection is followed. */
    fun start(context: Context, settings: REauSettings) {
        val app = context.applicationContext
        scope.launch {
            if (rides != null) return@launch
            val book = BikeBook.open(app)
            book.floor = { maxOf(TripWatch.store(app).highestBike, DashReadingsStore.open(app).highest()) }
            runCatching { book.heedStart(unreadable(app, book)) }
            val steps = BikeSteps(book, shelf(app))
            steps.start { migrate(app, book, settings) }
            val all = BikeRides(book, sources(app, steps)).also { rides = it }
            combine(ProjectionService.projection, PodReadings.shared.state, DashReadings.sessions, ::bikeSight)
                .distinctUntilChanged().collect { now -> runCatching { if (all.see(now)) tellTrips(app) } }
        }
    }

    private fun migrate(app: Context, book: BikeBook, settings: REauSettings) {
        if (book.migrated) return
        shareOutPlace(app, settings)
        val store = TripWatch.store(app)
        val panel = com.reau.app.settings.PanelChoice.inUse(settings)
        // Still unreadable here: it was given up on.
        val known = BikeKnown(DashPairing.open(app).ssid, PodStore.open(app).address, panel, unreadable(app, book))
        BikeMigration(book, store, shelf(app)::adopt).run(known)
    }

    private fun shelf(app: Context) = object : BikeShelf {
        override fun adopt(bike: Bike): Boolean {
            val pod = bike.type == PanelType.POD
            val read = pod || DashReadingsStore.open(app).adopt(bike.number)
            return TripWatch.store(app).adoptParked(bike.number, pod) && read
        }

        override fun move(from: Int, into: Int): Boolean = TripWatch.store(app).joinBikes(from, into) && DashReadingsStore.open(app).join(from, into)

        override fun useReadings(number: Int?, connected: Boolean) = DashReadings.use(number, connected)

        override fun forgetReadings(number: Int?) = DashReadings.clear(number)
    }

    private fun sources(app: Context, steps: BikeSteps) = BikeSources(
        wifiName = { DashPairing.open(app).ssid },
        podAddress = { PodStore.open(app).address },
        wallMs = System::currentTimeMillis,
        dashCame = { DashReadings.use(it, connected = true) },
        found = steps::found,
    )

    /** The rider picks the current motorcycle. The connection is not touched; what the screen shows of the panel's mode is the caller's to change. */
    fun choose(context: Context, number: Int) = change(context) { it.choose(number) }

    fun rename(context: Context, number: Int, nickname: String) = change(context) { it.rename(number, nickname) }

    /** The rider forgot the dash of this Wi-Fi [name] ([BikeSteps.forgetDash]). */
    fun forgetDash(context: Context, name: String) = change(context) { it.forgetDash(name) }

    /** The rider forgot the Pod that was kept ([BikeSteps.forgetPod]). */
    fun forgetPod(context: Context, address: String?, serial: String?) = change(context) { it.forgetPod(address, serial) }

    private fun change(context: Context, step: (BikeSteps) -> Unit) {
        val app = context.applicationContext
        scope.launch {
            runCatching { step(BikeSteps(BikeBook.open(app), shelf(app))) }
            runCatching { tellTrips(app) }
        }
    }

    /** The motorcycles, or which one is connected, changed: the recording looks again, and so do the screens. */
    private suspend fun tellTrips(app: Context) {
        TripWatch.runs?.run?.look()
        TripWatch.change(app) { true }
    }
}

/** Whether something that says which motorcycles there are is kept and cannot be read now. */
private fun unreadable(app: Context, book: BikeBook): Boolean =
    book.unreadable || DashPairing.open(app).ssidUnreadable || PodStore.open(app).addressUnreadable
