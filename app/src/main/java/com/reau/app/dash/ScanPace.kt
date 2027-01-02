package com.reau.app.dash

import android.content.Context
import android.net.wifi.WifiManager
import com.reau.app.util.MonotonicClock

/**
 * The scans asked of Android while a dash never approved is looked for, by the screen ([com.reau.app.DashSearch]) and by the projection waiting for it
 * ([com.reau.app.service.WifiDashLinkUp]): one pace for the two, since Android counts them together. A phone at rest on the house's Wi-Fi makes no scan of its
 * own, so with none asked for a motorcycle switched on later is never in the list. The Bluetooth scans of a pod with nothing to show on it have a pace of their
 * own ([com.reau.app.pod.PodRestSearch]): Android counts them apart.
 */
internal class ScanPace(private val everyMs: Long = EVERY_MS, private val nowMs: () -> Long = MonotonicClock::nowMs) {
    private var askedMs: Long? = null

    /** Whether a scan is to be asked for now: always if it is not [onlyIfDue], else when the last one is [everyMs] old. The one allowed counts as asked. */
    @Synchronized
    fun take(onlyIfDue: Boolean): Boolean {
        val now = nowMs()
        if (onlyIfDue && askedMs?.let { now - it < everyMs } == true) return false
        askedMs = now
        return true
    }

    /** How long until one more is due, 0 when it is: for who sleeps until then. */
    @Synchronized
    fun leftMs(): Long = askedMs?.let { (it + everyMs - nowMs()).coerceAtLeast(0L) } ?: 0L

    companion object {
        /** Android takes four scans every two minutes from an app in use: more often than this, one would be refused. */
        const val EVERY_MS = 30_500L

        /** The process's own. */
        val shared = ScanPace()

        /** Asks Android for a new list, at the pace of [shared]; a refusal costs nothing. Not for while a request for a network is out: it has scans of its own. */
        fun ask(context: Context, onlyIfDue: Boolean) {
            if (!shared.take(onlyIfDue)) return
            @Suppress("DEPRECATION") // startScan: the only way to ask for a scan
            runCatching { context.applicationContext.getSystemService(WifiManager::class.java)?.startScan() }
        }
    }
}
