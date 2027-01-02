package com.reau.app.dash

import android.Manifest
import android.annotation.SuppressLint
import android.app.ActivityManager
import android.content.Context
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.LocationManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.SystemClock
import android.util.Log
import com.reau.app.dash.DashSsid.maskSsid
import com.reau.app.dash.DashSsid.matchesPendingSsid
import com.reau.app.dash.DashSsid.scanVerdict
import com.reau.app.service.ProjectionService
import com.reau.app.util.MonotonicClock

/** The scan lookups of every manager in the process: one at a time, and not again within a second (the managers of the projection and of the screen). */
private val dashSearches = RecentSearch<DashFound>()

/** What a scan lookup found: the name and whether the dash was seen recently (the scan list keeps a bike that left for minutes). */
private data class DashFound(val name: String?, val fresh: Boolean)

/**
 * What [DashWifiManager] reads from Android's list of Wi-Fi networks (the last scan). It keeps nothing of the request: the name asked
 * for and the network in use are given at each call, read by the manager at that moment. One per manager (its [ScanLookLog] is the
 * manager's own), while [dashSearches] is one for the whole process.
 *
 * The list is read from the system in six places on purpose: [search] and [read] note the reading in [ScanHistory.trail], [verdict],
 * [newestSightingUs], [dashBssids] and [accessPoints] do not. For a dash already approved a scan is asked for in one place only ([askForScan]; for one never approved see [ScanPace]), on Android 10 to 12: between two
 * requests for a dash that is not there, or under a window where Android looks for it no more ([DashWindow]), since [android.net.wifi.WifiManager.startScan] is limited by Android and costs battery.
 */
@Suppress("TooManyFunctions") // one reading of Android's Wi-Fi list for each question asked of it
internal class DashScan(
    private val context: Context,
    private val wifi: WifiManager,
    private val cm: ConnectivityManager,
) {
    private companion object {
        /** The manager's own tag: these lines were written from it, and are read under that name. */
        const val TAG = "DashWifiManager"
        const val MICROS_PER_MILLI = 1_000L
    }

    // The looks of the watches at the Wi-Fi list that went to the log (ScanLookLog).
    private val scanLooks = ScanLookLog()

    /** The dash's name in the last scan ([DashWifiManager.findDashSsid]): one search at a time in the process, and a recent sighting is told. */
    fun find(prefix: String): String? {
        val passed = DashPassOver.names(context)
        return dashSearches.get(DashPassOver.key(prefix, passed), after = { if (it.fresh) DashSighting.sighted() }) { search(prefix, passed) }.name
    }

    @SuppressLint("MissingPermission")
    // ScanResult.SSID is deprecated: the WifiSsid replacing it needs Android 13, and this app starts at Android 10 (minSdk 29)
    @Suppress("TooGenericExceptionCaught", "DEPRECATION") // a failed scan lookup is logged and means no SSID
    private fun search(prefix: String, passed: Set<String>): DashFound = try {
        val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        val seen = wifi.scanResults.mapNotNull { r ->
            r.SSID?.trim('"')?.takeIf { it.isNotBlank() }?.let { ScanSeen(it, r.level, r.frequency, r.timestamp) }
        }
        // With several dashes in sight (a meet, a parking lot) the one with the best recent signal is taken, not the first listed.
        val nowUs = SystemClock.elapsedRealtime() * MICROS_PER_MILLI
        ScanHistory.trail.note(seen.size, SystemClock.elapsedRealtime(), newestStamp(seen))
        val choice = DashPick.strongest(DashPassOver.left(seen, passed), prefix, nowUs)
        val said = (choice?.describe() ?: "not found") + DashPassOver.note(seen, passed)
        Log.i(TAG, "Scan lookup for '${maskSsid(prefix)}*' → $said")
        // Happens BEFORE any connect attempt is logged -- if the dash is never found here,
        // nothing else explains why connect() never even started.
        com.reau.app.data.RideDiagnostics.log("wifi", "scan lookup for '${maskSsid(prefix)}*' → $said")
        // Told by find, outside the search's lock, and only for a dash seen recently: an old entry of the scan list is no news.
        DashFound(choice?.name, fresh = choice != null && DashJoin.seenRecently(seen, choice.name, false, nowUs))
    } catch (e: Exception) {
        Log.w(TAG, "Scan lookup failed: ${e.message}")
        com.reau.app.data.RideDiagnostics.warn("wifi", "scan lookup failed: ${e.javaClass.simpleName}: ${e.message}")
        DashFound(null, fresh = false)
    }

    /** Whether the last scan has [ssid] (or, with [prefix], a network starting with it) seen recently ([DashWifiManager.seenInLastScan]). */
    fun seenRecently(ssid: String, prefix: Boolean): Boolean = seenRecently(read(), ssid, prefix)

    private fun seenRecently(list: List<ScanSeen>?, ssid: String, prefix: Boolean): Boolean {
        // A dash passed over is not the one asked for by the beginning of its name.
        val seen = if (prefix) list?.let { DashPassOver.left(it, DashPassOver.names(context)) } else list
        val nowUs = SystemClock.elapsedRealtime() * MICROS_PER_MILLI
        // Every look of every watch passes here: the log says when the list moved, so the dash's age at REau's look is on record (ScanLookLog).
        scanLooks.line(seen, ssid, prefix, nowUs)?.let { com.reau.app.data.RideDiagnostics.log("wifi", it) }
        StuckMemory.noteList(seen, ssid, prefix, nowUs, MonotonicClock.nowMs())
        return DashJoin.seenRecently(seen, ssid, prefix, nowUs)
    }

    /** Log only: what the last Wi-Fi scan says of the dash, and how old that sighting is. [network] is the one in use, if any. */
    @SuppressLint("MissingPermission")
    fun evidence(ssid: String, prefix: Boolean, network: Network?): String =
        scanEvidence(read(), ssid, prefix, SystemClock.elapsedRealtime() * MICROS_PER_MILLI) { emptyListState(network) }

    /** Log only, read when the list came back empty: the state that explains it (see [emptyScanState]). */
    private fun emptyListState(network: Network?): String {
        val locationManager = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
        val me = ActivityManager.RunningAppProcessInfo().also { ActivityManager.getMyMemoryState(it) }
        return emptyScanState(
            locationType = ProjectionService.acceptedTypes and ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION != 0,
            permission = context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED,
            systemLocationOn = locationManager?.isLocationEnabled,
            importance = me.importance,
            more = EmptyScanFacts(
                lastNonEmpty = ScanHistory.trail.describe(SystemClock.elapsedRealtime(), SystemClock.elapsedRealtime() * MICROS_PER_MILLI),
                wifiJoined = joinedWifi(network),
            ),
        )
    }

    /** Log only: whether the phone is joined to a Wi-Fi, and whether the dash's own network is the one ([joinedWifiWords]). */
    @Suppress("DEPRECATION") // allNetworks: the callbacks that replace it do not answer a one-off question
    private fun joinedWifi(network: Network?): String? = runCatching {
        val wifiNetworks = cm.allNetworks.filter { cm.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true }
        joinedWifiWords(wifiNetworks.size, network?.let { it in wifiNetworks } == true)
    }.getOrNull()

    /** Does [ssid] show up in the latest scan? Same scan API [find] already
     * uses — reused here only to disambiguate the final give-up message in the manager's
     * `onUnavailable()`. Null (not false) if the scan itself couldn't be read (e.g. no location
     * permission) — a caller must NOT treat "couldn't check" the same as "confirmed absent". */
    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION") // ScanResult.SSID, as in search
    fun verdict(ssid: String, prefix: Boolean): Boolean? = scanVerdict(
        runCatching { wifi.scanResults.mapNotNull { it.SSID?.trim('"')?.takeIf { s -> s.isNotBlank() } } }.getOrNull(),
        ssid, prefix,
    )

    /** The last scan as [ScanSeen]s; null when it cannot be read. */
    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION") // ScanResult.SSID, as in search
    fun read(): List<ScanSeen>? = runCatching {
        wifi.scanResults.mapNotNull { r ->
            r.SSID?.trim('"')?.takeIf { it.isNotBlank() }?.let { ScanSeen(it, r.level, r.frequency, r.timestamp) }
        }
    }.getOrNull()?.also { ScanHistory.trail.note(it.size, SystemClock.elapsedRealtime(), newestStamp(it)) }

    /** The newest stamp of the dash in the last scan; null for none, an empty scan or one that cannot be read. */
    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION") // ScanResult.SSID, as in search
    fun newestSightingUs(ssid: String, prefix: Boolean): Long? = runCatching {
        wifi.scanResults.filter { r ->
            r.SSID?.trim('"')?.let { it.isNotBlank() && matchesPendingSsid(it, ssid, prefix) } == true
        }.maxOfOrNull { it.timestamp }
    }.getOrNull()

    // When the last scan was asked for, and whether Android took it.
    private var scanAskedMs: Long? = null
    private var scanTaken = false

    // The joins of the phone's Wi-Fi that had begun by then.
    private var joinsWhenAsked = 0L

    /** Asks Android to scan, unless it was asked in the last [everyMs]; a refusal costs nothing. Whether a scan asked for is on its way. */
    @Synchronized
    @Suppress("DEPRECATION") // startScan: the only way to refresh the list with no request out
    fun askForScan(everyMs: Long, nowMs: Long = SystemClock.elapsedRealtime()): Boolean {
        if (scanAskedMs?.let { nowMs - it < everyMs } != true) {
            scanAskedMs = nowMs
            joinsWhenAsked = JoinTries.shared.totalStarted()
            scanTaken = runCatching { wifi.startScan() }.getOrDefault(false)
        }
        return scanOnItsWay(nowMs)
    }

    /** A scan that Android took was asked for a moment ago: its list may be about to come. */
    @Synchronized
    fun scanOnItsWay(nowMs: Long = SystemClock.elapsedRealtime()): Boolean =
        scanTaken && scanAskedMs?.let { nowMs - it < DashWindow.SCAN_WAIT_MS } == true

    /** [scanOnItsWay], with no list since it was asked for and no join of the phone's Wi-Fi, which would have cut it. */
    @Synchronized
    fun scanAwaited(nowMs: Long = SystemClock.elapsedRealtime()): Boolean = scanOnItsWay(nowMs) &&
        JoinTries.shared.totalStarted() == joinsWhenAsked && newestStamp(read().orEmpty()) <= (scanAskedMs ?: 0L) * MICROS_PER_MILLI

    /** [DashWindow.looksByItself], by the last scan. */
    @Synchronized
    fun cameByItself(sinceMs: Long): Boolean = DashWindow.looksByItself(newestStamp(read().orEmpty()), sinceMs, scanAskedMs.takeIf { scanTaken })

    /** [DashWindow.presence] of the dash in the last scan. */
    fun presence(ssid: String, prefix: Boolean, lostAtUs: Long): Boolean? {
        val seen = read()
        // The look of every watch, with its log line and its note to the stuck dash's memory, then the list judged as a whole.
        seenRecently(seen, ssid, prefix)
        return DashWindow.presence(seen, ssid, prefix, SystemClock.elapsedRealtime() * MICROS_PER_MILLI, lostAtUs)
    }

    /** The dash's access points in the last scan, for the request that names one ([AccessPointPin]); empty when none or unreadable. */
    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION") // ScanResult.SSID, as in search
    fun accessPoints(ssid: String): List<ApSeen> = runCatching {
        wifi.scanResults.filter { r -> r.SSID?.trim('"') == ssid }
            .mapNotNull { r -> r.BSSID?.let { ApSeen(it, r.level, r.timestamp) } }
    }.getOrDefault(emptyList())

    /** The addresses of the dash in the last scan, lowercase (for [AssociationInFlight.ofTheDash]; compared in memory, never written); empty when none or unreadable. */
    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION") // ScanResult.SSID, as in search
    fun dashBssids(ssid: String, prefix: Boolean): Set<String> = runCatching {
        wifi.scanResults.filter { r ->
            r.SSID?.trim('"')?.let { it.isNotBlank() && matchesPendingSsid(it, ssid, prefix) } == true
        }.mapNotNull { it.BSSID?.lowercase() }.toSet()
    }.getOrDefault(emptySet())
}

/**
 * The look at the list that a failed try judges by: the list, and its [DashStuck.Sighting] of the dash. The same read tells [StuckMemory]
 * whether the dash left the list since its verdict, before the verdict is asked for. Outside the class, which is at detekt's count of functions.
 */
internal fun DashScan.stuckLook(ssid: String, prefix: Boolean): DashStuck.Look {
    val seen = read()
    val nowUs = SystemClock.elapsedRealtimeNanos() / NANOS_PER_MICRO
    StuckMemory.noteList(seen, ssid, prefix, nowUs, MonotonicClock.nowMs())
    return DashStuck.Look(seen, DashStuck.sighting(seen, ssid, prefix, nowUs))
}

private const val NANOS_PER_MICRO = 1_000L
