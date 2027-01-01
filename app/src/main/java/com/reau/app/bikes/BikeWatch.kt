package com.reau.app.bikes

import android.content.Context
import com.reau.app.dash.DashPairing
import com.reau.app.dash.DashReadings
import com.reau.app.dash.DashReadingsStore
import com.reau.app.pod.PodReadings
import com.reau.app.pod.PodStore
import com.reau.app.service.DashLink
import com.reau.app.service.Phase
import com.reau.app.service.ProjectionService
import com.reau.app.settings.PanelType
import com.reau.app.settings.REauSettings
import com.reau.app.trips.TripWatch
import com.reau.app.trips.adoptParked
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
    val live: Int? get() = rides?.live

    /** At the app's start: what an earlier version kept is given to the motorcycles, and from then on the connection is followed. */
    fun start(context: Context, settings: REauSettings) {
        val app = context.applicationContext
        scope.launch {
            if (rides != null) return@launch
            val book = BikeBook.open(app)
            runCatching { migrate(app, book, settings) }
            runCatching { book.shownOf(PanelType.DASH)?.let { DashReadings.use(it.number) } }
            val all = BikeRides(book, sources(app, book)).also { rides = it }
            combine(ProjectionService.projection, PodReadings.shared.state) { projection, pod ->
                val linked = projection.podLinked
                BikeSight(
                    dash = projection.phase == Phase.RUNNING && !projection.podMode && projection.dash == DashLink.READY,
                    pod = linked, serial = pod.serial.takeIf { linked }, version = pod.version.takeIf { linked },
                )
            }.distinctUntilChanged().collect { now -> runCatching { if (all.see(now)) tellTrips(app) } }
        }
    }

    private fun migrate(app: Context, book: BikeBook, settings: REauSettings) {
        if (book.migrated) return
        shareOutPlace(app, settings)
        val store = TripWatch.store(app)
        val panel = com.reau.app.settings.PanelChoice.inUse(settings)
        val known = BikeKnown(DashPairing.open(app).ssid, PodStore.open(app).address, panel)
        BikeMigration(book, store) { adopt(app, it) }.run(known)
    }

    /** Hands [bike] what was kept with no number. */
    private fun adopt(app: Context, bike: Bike): Boolean {
        val store = TripWatch.store(app)
        val pod = bike.type == PanelType.POD
        val read = pod || DashReadingsStore.open(app).adopt(bike.number)
        return store.adoptParked(bike.number, pod) && read
    }

    private fun sources(app: Context, book: BikeBook) = BikeSources(
        wifiName = { DashPairing.open(app).ssid },
        podAddress = { PodStore.open(app).address },
        wallMs = System::currentTimeMillis,
        dashCame = { DashReadings.use(it, connected = true) },
        found = { bike ->
            book.joinTwins(bike) { from, into -> TripWatch.store(app).joinBikes(from, into) && DashReadingsStore.open(app).join(from, into) }
            // The first of its type takes what was kept while none was known.
            if (book.all().count { it.type == bike.type } == 1) adopt(app, bike)
            if (bike.type == PanelType.DASH) DashReadings.use(bike.number)
        },
    )

    /** The rider picks the current motorcycle. The connection is not touched; what the screen shows of the panel's mode is the caller's to change. */
    fun choose(context: Context, number: Int) = change(context) { book ->
        val bike = book.of(number) ?: return@change
        book.current = number
        if (bike.type == PanelType.DASH) DashReadings.use(number)
    }

    fun rename(context: Context, number: Int, nickname: String) = change(context) { it.rename(number, nickname) }

    /** The rider forgot the dash of this Wi-Fi [name]: what it said goes, that motorcycle's alone. */
    fun forgetDash(context: Context, name: String) = change(context) { book ->
        val bike = book.dashNamed(name)
        if (bike == null) {
            DashReadings.clear()
        } else {
            DashReadings.clear(bike.number)
            book.forget(bike.number)
        }
    }

    /** The rider forgot the Pod that was kept, at [address], which had said [serial]. */
    fun forgetPod(context: Context, address: String?, serial: String?) = change(context) { book ->
        val bike = address?.let(book::podAt) ?: book.all().firstOrNull { it.type == PanelType.POD && it.key.name == serial }
        bike?.let { book.forget(it.number) }
    }

    private fun change(context: Context, step: (BikeBook) -> Unit) {
        val app = context.applicationContext
        scope.launch {
            runCatching { step(BikeBook.open(app)) }
            runCatching { tellTrips(app) }
        }
    }

    /** The motorcycles, or which one is connected, changed: the recording looks again, and so do the screens. */
    private suspend fun tellTrips(app: Context) {
        TripWatch.runs?.run?.look()
        TripWatch.change(app) { true }
    }
}
