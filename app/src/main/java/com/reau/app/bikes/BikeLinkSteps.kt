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

/** The searches pass over the motorcycles already paired while one is being added. In a build without the switch they are left as they are. */
internal fun passOverPaired(app: Context) {
    if (!BuildConfig.DEBUG) return
    DashPassOver.names = { BikeLinks.of(it).passedOver(PanelType.DASH) }
    PodPassOver.addresses = { BikeLinks.of(app).passedOver(PanelType.POD) }
}

/** Each time that nothing is on any more, what waited for it is done. After what the stop left to the main thread: the Pod's link ends there. The first look is no stop: the app's start has its own step ([BikeTurns.begin]). */
internal suspend fun followStops(app: Context) =
    ProjectionService.projection.map { it.phase == Phase.STOPPED && !it.stopping }.distinctUntilChanged().drop(1).collect { idle ->
        if (idle) Handler(Looper.getMainLooper()).post { settleBikes(app) }
    }

private fun settleBikes(app: Context) = BikeWatch.change(app, due = { BikeLinks.of(app).open }) { BikeLinks.of(app).step { settle(it) } }

/** The switch was turned on, or off. */
internal fun bikeLinksSwitched(context: Context) = BikeWatch.change(context) { BikeLinks.of(context).step { on -> if (on) turnedOn() else settle(on = false) } }

/** The rider adds a motorcycle with the panel [type]: with the projection off, the next one found is it. Left open, it ends by itself. */
internal fun addBike(context: Context, type: PanelType) {
    val app = context.applicationContext
    BikeWatch.change(app) { BikeLinks.of(app).step { on -> if (on) add(type) } }
    Handler(Looper.getMainLooper()).postDelayed({ settleBikes(app) }, BikeAddition.MOST_MS)
}

/** The rider adds none any more: what was in use before comes back. */
internal fun stopAddingBike(context: Context) = BikeWatch.change(context) {
    BikeLinks.of(context).step { on ->
        giveUp()
        settle(on)
    }
}

/** What the switch adds to what the screens show. */
internal fun BikesShown.withLinks(app: Context): BikesShown = BikeLinks.of(app).step { on -> linkedBy(on, adding, kept.wanted) } ?: this
