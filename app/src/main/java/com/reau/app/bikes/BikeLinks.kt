package com.reau.app.bikes

import android.content.Context
import com.reau.app.BuildConfig
import com.reau.app.dash.DashPairing
import com.reau.app.dash.DashWifiSuggestions
import com.reau.app.data.RideDiagnostics
import com.reau.app.pod.PodReadings
import com.reau.app.pod.PodStore
import com.reau.app.service.ProjectionResume
import com.reau.app.service.ProjectionResumeBook
import com.reau.app.service.ProjectionService
import com.reau.app.settings.PanelType
import com.reau.app.settings.SettingsStore
import com.reau.app.util.Once
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** The pairings of the motorcycles in the running app ([BikeTurns]): each motorcycle keeps its own in a debug build, never in a release. */
internal object BikeLinks {
    private val turns = Once<BikeTurns>()
    private val swaps = MutableStateFlow(0)

    /** Counts the times that what is in use became another motorcycle's, or none's: whoever holds something of the panel that was there makes it again. */
    val changes: StateFlow<Int> = swaps.asStateFlow()

    fun of(context: Context): BikeTurns = turns.get { open(context.applicationContext) }

    /** The rider tapped Ligar ([LigarAsked]). Whatever fails here, the Ligar goes on. */
    fun ligarAsked(context: Context) {
        runCatching { of(context).asked.begin() }
    }

    private fun open(app: Context) = BikeTurns(
        BikeTurns.Phone(
            on = { BuildConfig.DEBUG },
            // A release does not even look for the file of the pairings, which it never has.
            made = { if (BuildConfig.DEBUG) BikeLinkStore.made(app) else null },
            projection = { ProjectionService.projection.value },
            comesBack = { comesBack(app) },
            swap = { idle ->
                val book = BikeBook.open(app)
                val kept = BikeLinkStore.open(app)
                val slots = linkSlots(DashPairing.open(app), PodStore.open(app))
                val places = BikePlaces(book, kept, slots) { swapped(app, it, none = slots.getValue(it).read() == null) }
                val world = SwapWorld(idle, System::currentTimeMillis)
                // The mode of the panel goes back with the motorcycle, as when one is chosen ([BikeErasing]'s become).
                world.expired = { bike ->
                    PanelWait.keep(app, bike.number, bike.type, atOnce = true)
                    if (idle()) PanelWait.apply(app)
                }
                BikeSwap(book, kept, places, world)
            },
        ),
    )

    /** The projection that was on when the system ended the process may be brought back. Not with the other kind of panel: one that waited ([PanelWait]) changed as the process began, and its motorcycle goes with it. */
    fun comesBack(app: Context): Boolean = PanelWait.applied.value == 0 &&
        ProjectionResume.mayComeBack(ProjectionResumeBook.open(app).read(), SettingsStore.open(app).load().resumeAfterKillInUse(), System.currentTimeMillis())

    /** The motorcycle whose pairing of [type] was in use was deleted: nothing is in its place. */
    fun emptied(context: Context, type: PanelType) = swapped(context.applicationContext, type, none = true)

    /** What the phone holds of the panel of [type] that was in use goes, and the screens look again. The log says that it changed, and nothing of which motorcycle it is. */
    private fun swapped(app: Context, type: PanelType, none: Boolean) {
        swaps.update { it + 1 }
        val now = if (none) "none, until one is paired" else "another motorcycle's"
        RideDiagnostics.log("bikes", "the ${type.name.lowercase()} that REau connects to is now $now")
        runCatching { if (type == PanelType.DASH) DashWifiSuggestions.sync(app) else PodReadings.shared.clearAnswers() }
        BikeWatch.refresh(app)
    }
}
