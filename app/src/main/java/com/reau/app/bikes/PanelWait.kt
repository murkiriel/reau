package com.reau.app.bikes

import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import androidx.core.content.edit
import com.reau.app.dash.DashWifiSuggestions
import com.reau.app.settings.PanelChoice
import com.reau.app.settings.PanelType
import com.reau.app.settings.SettingsStore
import com.reau.app.trips.TripWatch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * The mode of the panel of a motorcycle chosen while the projection was on, which waits for it to stop. It is changed when it stops ([BikeWatch]), at the next Ligar and at the process's start, whichever comes first,
 * with no screen needed. What is kept on disk is the type of panel alone, in a file of its own that is read at once; which motorcycle it is of is in memory, for the screen's line.
 */
internal object PanelWait {
    private const val FILE = "panel_wait"
    private const val TYPE = "type"
    private val waiting = MutableStateFlow<Int?>(null)
    private val changes = MutableStateFlow(0)

    /** The motorcycle whose mode waits; null when none does. */
    val chosen: StateFlow<Int?> = waiting.asStateFlow()

    /** Counts the changes of mode made here: who holds the settings in memory reads them again. */
    val applied: StateFlow<Int> = changes.asStateFlow()

    private fun prefs(context: Context) = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    /** [type] waits, of the motorcycle [bike]; null: nothing waits any more. [atOnce]: it is on the disk when this ends. */
    fun keep(context: Context, bike: Int?, type: PanelType?, atOnce: Boolean = false) = keep(prefs(context), bike, type, atOnce)

    @Synchronized
    internal fun keep(prefs: SharedPreferences, bike: Int?, type: PanelType?, atOnce: Boolean = false) {
        prefs.edit(commit = atOnce) { if (type == null) remove(TYPE) else putString(TYPE, type.name) }
        waiting.value = bike.takeIf { type != null }
    }

    /** The panel that the app is about: the one that waits, or else the one of the settings. */
    fun panel(context: Context): PanelType = panel(prefs(context)) { SettingsStore.open(context.applicationContext) }

    // Not between the two writings of [take], when neither says it.
    @Synchronized
    internal fun panel(prefs: SharedPreferences, store: () -> SettingsStore): PanelType = kept(prefs) ?: PanelChoice.inUse(store().load())

    private fun kept(prefs: SharedPreferences): PanelType? = prefs.getString(TYPE, null)?.let { kept -> PanelType.entries.firstOrNull { it.name == kept } }

    /** Another motorcycle that became the [current] one ends the wait. */
    fun heed(context: Context, current: Int?) {
        val of = waiting.value
        if (of != null && of != current) keep(context, null, null)
    }

    /** At a Ligar, before the mode is read: also that of an addition whose time ran out unseen. */
    fun atLigar(context: Context) {
        runCatching { BikeLinks.of(context).endLate() }
        apply(context)
    }

    /** With the projection stopped: changes the mode that waited, if one did. */
    fun apply(context: Context) {
        val app = context.applicationContext
        val store = { SettingsStore.open(app) }
        val type = take(prefs(app), store) ?: return
        // What follows a change of panel made on a screen.
        if (type == PanelType.DASH) DashWifiSuggestions.syncSoon(app)
        Handler(Looper.getMainLooper()).post {
            val settings = store().load()
            if (settings.recordsTrips) TripWatch.follow(app, settings)
        }
    }

    /** Takes what waits into the settings; the type of panel when that changed them, else null. [store] is not asked for with nothing waiting. */
    @Synchronized
    internal fun take(prefs: SharedPreferences, store: () -> SettingsStore): PanelType? {
        val type = kept(prefs) ?: return null
        keep(prefs, null, null)
        val settings = store()
        val before = settings.load()
        if (PanelChoice.typeOf(before) == type) return null
        settings.save(PanelChoice.withType(before, type))
        changes.update { it + 1 }
        return type
    }
}
