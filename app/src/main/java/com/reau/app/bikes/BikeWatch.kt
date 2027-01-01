package com.reau.app.bikes

import android.content.Context
import com.reau.app.dash.DashReadings
import com.reau.app.dash.DashReadingsStore
import com.reau.app.pod.PodReadings
import com.reau.app.service.Phase
import com.reau.app.service.ProjectionService
import com.reau.app.settings.PanelChoice
import com.reau.app.settings.PanelType
import com.reau.app.settings.REauSettings
import com.reau.app.trips.TripWatch
import com.reau.app.trips.anyLoose
import com.reau.app.trips.highestBike
import java.util.concurrent.Executors
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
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
    private val told = MutableStateFlow<BikesShown?>(null)

    /** The motorcycles for the screens; null until the book has been read. */
    val shown: StateFlow<BikesShown?> = told.asStateFlow()

    /** The motorcycle connected now, or null when none is, or it is not known which. */
    val live: Int? get() = rides?.liveAt(DashReadings.sessions.value)

    /** At the app's start: what an earlier version kept is given to the motorcycles, and from then on the connection is followed. */
    fun start(context: Context, settings: REauSettings) {
        val app = context.applicationContext
        // A mode of the panel that waited changes as soon as the projection is stopped, with any screen or none; one chosen while it lets go of everything, once that is over.
        scope.launch {
            ProjectionService.projection.map { (it.phase == Phase.STOPPED) to it.stopping }.distinctUntilChanged().collect { (stopped) ->
                if (stopped) runCatching { PanelWait.apply(app) }
            }
        }
        passOverPaired(app)
        scope.launch { followStops(app) }
        scope.launch {
            if (rides != null) return@launch
            val book = BikeBook.open(app)
            book.floor = { maxOf(TripWatch.store(app).highestBike, DashReadingsStore.open(app).highest()) }
            runCatching { book.heedStart(bikesUnreadable(app, book)) }
            val steps = BikeSteps(book, bikeShelf(app))
            runCatching { finishErasing(app, book, steps) }
            steps.start { migrateBikes(app, book, settings) }
            runCatching { BikeLinks.of(app).begin() }
            val all = BikeRides(book, bikeSources(app, steps)).also { rides = it }
            publish(app, book)
            combine(ProjectionService.projection, PodReadings.shared.state, DashReadings.sessions, ::bikeSight)
                .distinctUntilChanged().collect { now ->
                    runCatching { if (all.see(now)) tellTrips(app) }
                    publish(app, book)
                }
        }
    }

    /**
     * The rider picks the current motorcycle. The connection is not touched, unless each one has its pairing ([BikeLinks]): then it goes to this one with the projection off. Its panel's mode is the caller's to change now;
     * [wait] is the one that has to wait for the projection to stop ([PanelWait]).
     */
    fun choose(context: Context, number: Int, wait: PanelType? = null) {
        PanelWait.keep(context.applicationContext, null, wait)
        change(context) {
            it.choose(number)
            PanelWait.keep(context.applicationContext, number, wait)
            // What was letting go may have ended since the choice, before this was written: no other stop would take it.
            if (wait != null && projectionOff(context.applicationContext)) PanelWait.apply(context.applicationContext)
        }
    }

    /** The settings changed: a panel chosen says which motorcycle the app is about ([BikeSteps.panelChosen]), unless it is the one of a motorcycle being added. */
    fun panelChosen(context: Context, before: REauSettings, after: REauSettings) {
        if (after.severalBikes != before.severalBikes) bikeLinksSwitched(context)
        if (after.tripperPod == before.tripperPod) return
        PanelWait.keep(context.applicationContext, null, null)
        val type = PanelChoice.typeOf(after)
        change(context) { if (BikeLinks.of(context).step { on -> on && adds(type) } != true) it.panelChosen(type) }
    }

    /** The book may have more than was last told (a copy of the trips brought motorcycles): it is read again. */
    fun refresh(context: Context) {
        val app = context.applicationContext
        scope.launch { publish(app, BikeBook.open(app)) }
    }

    private fun publish(app: Context, book: BikeBook) {
        runCatching { PanelWait.heed(app, book.current) }
        runCatching {
            val apart = book.apart && runCatching { TripWatch.store(app).anyLoose() }.getOrDefault(false)
            told.value = book.snapshot(rides?.live, runCatching { pairedBikes(app, book) }.getOrDefault(emptyMap()), apart).withLinks(app)
        }
    }

    fun rename(context: Context, number: Int, nickname: String) = change(context) { it.rename(number, nickname) }

    /** The rider forgot the dash of this Wi-Fi [name] ([BikeSteps.forgetDash]). */
    fun forgetDash(context: Context, name: String) = change(context) { it.forgetDash(name) }

    /** The rider forgot the Pod that was kept ([BikeSteps.forgetPod]). */
    fun forgetPod(context: Context, address: String?, serial: String?) = change(context) { it.forgetPod(address, serial) }

    /** One [step] with the book, and what follows a change of it. None when it is not [due]: asked on the book's thread too. */
    fun change(context: Context, due: () -> Boolean = { true }, step: (BikeSteps) -> Unit) {
        val app = context.applicationContext
        scope.launch {
            if (!due()) return@launch
            val book = BikeBook.open(app)
            runCatching { step(BikeSteps(book, bikeShelf(app))) }
            publish(app, book)
            runCatching { tellTrips(app) }
        }
    }

    /** The motorcycles, or which one is connected, changed: the recording looks again, and so do the screens. */
    private suspend fun tellTrips(app: Context) {
        TripWatch.runs?.run?.look()
        TripWatch.change(app) { true }
    }
}
