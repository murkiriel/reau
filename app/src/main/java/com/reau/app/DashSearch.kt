package com.reau.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.wifi.WifiManager
import androidx.activity.ComponentActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.reau.app.dash.DashFinder
import com.reau.app.dash.DashName
import com.reau.app.dash.ScanPace
import com.reau.app.settings.REauSettings
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Finds and fills in the dash's Wi-Fi by itself. While REau is on screen and the dash's whole Wi-Fi name is not known
 * ([DashFinder]): with the Wi-Fi list allowed, a scan is asked of Android, again every [SCAN_EVERY_MS], and every new list is read ([learn]) until
 * the dash's name is in it; without it, Android is asked once ([ask]). Nothing runs with REau off screen (Android gives
 * the list only to an app in use).
 *
 * Whether the name is known is read from the pairing (preferences under a Keystore key, a decrypt at the first read after the process starts): [known] runs on [io],
 * never on the thread that asks (the main one), and what to do is decided by [decide], back on [scope]'s thread, from what was read. A decision that is still
 * waiting for the read when the screen goes off is dropped ([onPause]): nothing is listened to after the screen left. So is a decision a newer one overtakes (two
 * lists of networks close together, or a list and the screen coming back): only the last asked is acted on, so an old read ("not known") that ends after a newer one
 * ("known", which stopped the listening) does not start a learning or a search again.
 *
 * [searchOff] (read on [Offload.io] with [known]) says the search is not wanted at all: the Tripper Pod mode, which has no dash. Then nothing is searched for or asked, as when the name cannot be searched for.
 */
internal class DashSearch(
    private val scans: Scans,
    private val offload: Offload,
    private val known: () -> Boolean,
    private val decide: (nameKnown: Boolean) -> DashFinder.Step,
    private val ask: () -> Unit,
    private val learn: () -> Unit,
) : DefaultLifecycleObserver {
    /** Whether the search is not wanted at all (the Tripper Pod mode, which has no dash), read on [Offload.io] with [known]. Set once, by whoever builds this. */
    @Volatile internal var searchOff: () -> Boolean = { false }

    /** Where the reads go: [io] is the dispatcher they run on, [scope] the one (the screen's thread) the decision that follows is taken on. The scans are asked for again every [scanEveryMs]. */
    class Offload(val scope: CoroutineScope, val io: CoroutineDispatcher, val scanEveryMs: Long = SCAN_EVERY_MS)

    /** What the search needs of Android's Wi-Fi: the broadcast of a new list of networks, and a scan asked for. A test puts its own here. */
    interface Scans {
        fun listen(receiver: BroadcastReceiver)
        fun unlisten(receiver: BroadcastReceiver)

        /** Asks Android for a new list; with [onlyIfDue], not if one was asked for a moment ago, here or by the projection ([ScanPace]). */
        fun scan(onlyIfDue: Boolean)
    }

    /** [Scans] of an activity: the receiver lives as long as the activity's screen does. */
    private class OfActivity(private val activity: ComponentActivity) : Scans {
        override fun listen(receiver: BroadcastReceiver) {
            ContextCompat.registerReceiver(
                activity, receiver, IntentFilter(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION), ContextCompat.RECEIVER_NOT_EXPORTED,
            )
        }

        override fun unlisten(receiver: BroadcastReceiver) {
            runCatching { activity.unregisterReceiver(receiver) }
        }

        // A fresh list, as Android allows (a few a minute); the system's own scans arrive here too.
        override fun scan(onlyIfDue: Boolean) = ScanPace.ask(activity, onlyIfDue)
    }

    constructor(
        activity: ComponentActivity,
        offload: Offload,
        known: () -> Boolean,
        decide: (nameKnown: Boolean) -> DashFinder.Step,
        ask: () -> Unit,
        learn: () -> Unit,
    ) : this(OfActivity(activity), offload, known, decide, ask, learn)

    private var listening = false

    /** The scans asked for again while the lists are listened to. Main thread only. */
    private var scanning: Job? = null

    /** The screen is on, between [onResume] and [onPause]. Main thread only. */
    private var resumed = false

    /** The dash's name was known when last looked at ([decideThen], and each turn of the scans) or typed ([afterName]). Main thread only. */
    private var named = false

    /** The parent of the decisions waiting for a read; it exists while the screen is on, and [onPause] ends it with whatever still waits. Main thread only. */
    private var onScreen: Job? = null

    /** The decision waiting for its read, if any; a newer one cancels it. Main thread only. */
    private var deciding: Job? = null

    /**
     * Reads whether the name is known off the main thread, then [act]s on the decision, on [scope]'s thread, unless the screen went off meanwhile or a newer
     * decision was asked (the older one is cancelled here, so it never acts after the newer one: the wait for the read ends in a cancellation, with no [act]).
     */
    private fun decideThen(act: (DashFinder.Step) -> Unit) {
        val parent = onScreen ?: Job(offload.scope.coroutineContext[Job]).also { onScreen = it }
        deciding?.cancel()
        deciding = offload.scope.launch(parent) {
            val (nameKnown, off) = withContext(offload.io) { known() to searchOff() }
            named = nameKnown
            // The Tripper Pod mode has no dash: nothing about the dash's Wi-Fi is searched for or asked, whatever is known of its name.
            act(if (off) DashFinder.Step.CANNOT else decide(nameKnown))
        }
    }

    private val results = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            decideThen { if (it == DashFinder.Step.SEARCH) learn() else stop() }
        }
    }

    override fun onResume(owner: LifecycleOwner) {
        resumed = true
        again()
    }

    /**
     * Looks anew at what is to be done, with the screen on: what [onResume] does, for a change made on the screen itself (the dash forgotten, the Pod
     * changed for the dash), which no [onResume] follows. Nothing with the screen off: the next [onResume] looks. Main thread only.
     */
    fun again() {
        if (!resumed) return
        decideThen {
            when (it) {
                DashFinder.Step.SEARCH -> search()
                DashFinder.Step.ASK -> ask()
                DashFinder.Step.KNOWN, DashFinder.Step.CANNOT -> stop()
            }
        }
    }

    /** The dash's name as it is now typed on the screen, letter by letter: one that stops being a dash's has the search start again, and only then (each start spends a scan). */
    fun afterName(typed: String) {
        val was = named
        named = DashName.isDashName(typed)
        if (was && !named) again()
    }

    /** The Pod changed for the dash (or back) on the screen: the dash's name may now be to find. */
    fun afterSettings(before: REauSettings, after: REauSettings) {
        if (before.tripperPodInUse() != after.tripperPodInUse()) again()
    }

    override fun onPause(owner: LifecycleOwner) {
        resumed = false
        onScreen?.cancel()
        onScreen = null
        deciding = null
        stop()
    }

    private fun search() {
        if (!listening) {
            scans.listen(results)
            listening = true
        }
        // A phone at rest on the house's Wi-Fi makes no scan of its own: the one asked for as the screen came on would be the only one, and a motorcycle switched on after it never seen.
        scanning?.cancel()
        scanning = offload.scope.launch(onScreen ?: return) {
            var repeated = false
            while (isActive) {
                withContext(offload.io) { scans.scan(onlyIfDue = repeated) }
                repeated = true
                delay(offload.scanEveryMs)
                // The name may have become known with no new list to say so: typed, or learned by the projection.
                val nameKnown = withContext(offload.io) { known() }
                named = nameKnown
                if (decide(nameKnown) != DashFinder.Step.SEARCH) return@launch
            }
        }
    }

    private fun stop() {
        scanning?.cancel()
        scanning = null
        if (!listening) return
        scans.unlisten(results)
        listening = false
    }

    internal companion object {
        /** A little over [ScanPace.EVERY_MS], so that each turn finds its scan due. */
        const val SCAN_EVERY_MS = 31_000L
    }
}
