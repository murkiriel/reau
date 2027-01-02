package com.reau.app.bikes

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.reau.app.BuildConfig
import com.reau.app.dash.DashPassOver
import com.reau.app.pod.PodPassOver
import com.reau.app.service.Phase
import com.reau.app.service.ProjectionService
import com.reau.app.settings.PanelType
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map

// When the pairings of the motorcycles ([BikeTurns]) have their steps, in the running app: all of them on the book's thread ([BikeWatch]), but the one of a Ligar.

/** The searches pass over the motorcycles already paired while one is being added. In a release they are left as they are. */
internal fun passOverPaired(app: Context) {
    if (!BuildConfig.DEBUG) return
    DashPassOver.names = { BikeLinks.of(it).passedOver(PanelType.DASH) }
    PodPassOver.addresses = { BikeLinks.of(app).passedOver(PanelType.POD) }
}

/**
 * Each time that nothing is on any more, what waited for it is done. After what the stop left to the main thread: the Pod's link ends there. The first look is no stop: the app's start has its own step ([BikeTurns.begin]).
 * When something is on again the screens are told too: a choice that still waits is said only then ([BikeSwap.waiting]).
 */
internal suspend fun followStops(app: Context) =
    ProjectionService.projection.map { it.phase == Phase.STOPPED && !it.stopping }.distinctUntilChanged().drop(1).collect { idle ->
        if (idle) {
            Handler(Looper.getMainLooper()).post { settleBikes(app) }
            finishErasingSoon(app)
        } else if (BikeLinks.of(app).open) BikeWatch.refresh(app)
    }

/** No projection is on, nor one that lets go of what it had, nor a Ligar that has not said yet that it is one. A Ligar goes from the tap to the worker and to the projection: looked at in this order, it is not missed between two. */
internal fun projectionOff(app: Context): Boolean =
    BikeLinks.of(app).let { !it.asked.on && !it.starting } && ProjectionService.projection.value.let { it.phase == Phase.STOPPED && !it.stopping }

internal fun settleBikes(app: Context) = BikeWatch.change(app, due = { BikeLinks.of(app).open }) { BikeLinks.of(app).settle() }

/**
 * The rider adds a motorcycle with the panel [type]: with the projection off, the next one found is it. Left open, it ends by itself. [then] hears, on the main thread, whether it began: one that cannot changes nothing.
 */
internal fun addBike(context: Context, type: PanelType, then: (Boolean) -> Unit) {
    val app = context.applicationContext
    BikeWatch.change(app) {
        val began = BikeLinks.of(app).add(type)
        armAddEnd(app)
        Handler(Looper.getMainLooper()).post { then(began) }
    }
}

/** Looks again when the time of the addition that goes on runs out: asked when one begins, at the app's start, and again after a look that came early. */
internal fun armAddEnd(app: Context) {
    val left = BikeLinks.of(app).addEndsIn(System.currentTimeMillis()) ?: return
    Handler(Looper.getMainLooper()).postDelayed({
        settleBikes(app)
        BikeWatch.change(app) { armAddEnd(app) }
    }, left)
}

/** The rider adds none any more: what was in use before comes back. */
internal fun stopAddingBike(context: Context) = BikeWatch.change(context) { BikeLinks.of(context).stopAdding() }

/** The rider was told that the time of an addition ran out. */
internal fun heardBikeAddOver(context: Context) = BikeWatch.change(context) { BikeLinks.of(context).heardAddOver() }

/** The time of the addition ran out with its page open: what was in use before comes back, with nothing on. */
internal fun endLateBikeAdd(context: Context) = settleBikes(context.applicationContext)

/** What each motorcycle's pairing adds to what the screens show. */
internal fun BikesShown.withLinks(app: Context): BikesShown = BikeLinks.of(app).shown(this)
