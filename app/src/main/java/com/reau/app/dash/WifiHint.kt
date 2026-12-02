package com.reau.app.dash

/**
 * The band and channel hint of the dash's network request (a TEST of the debug build only; no setting on the screen). Android scans for the
 * network of a request the moment it goes out and every 10 s after, over every band and channel; measured in the dash's behaviour, it only uses
 * 2.4 GHz, and a few channels are most of its sightings. Saying so in the request ([android.net.wifi.WifiNetworkSpecifier.Builder.setBand], and from
 * Android 14 [android.net.wifi.WifiNetworkSpecifier.Builder.setPreferredChannelsFrequenciesMhz]) should shorten the scan. The decisions are here, pure,
 * so the JVM tests cover them; the manager reads the system and calls the builder.
 *
 * The switch is the file [FILE] under the app's `files` folder, read at each request and used only in a debug build: absent (or anything but
 * `off`) = on, so it can be turned over by adb without a reinstall.
 */
internal object WifiHint {
    /** The switch's file, under the app's `files` folder: `on` or `off`. */
    const val FILE = "debug/wifi_hint"

    /** Android 12, the first with the band in the builder. */
    const val BAND_FROM_SDK = 31

    /** Android 14, the first with the preferred channels in the builder. */
    const val CHANNELS_FROM_SDK = 34

    /** A request ended "unavailable" this soon after it went out was refused by the system, not left to time out. */
    const val QUICK_REFUSAL_MS = 1_500L

    /** The line written when the system refused a request with the hint, which then goes out again without it. */
    const val REFUSED_LINE = "wifi hint: refused, asking again without it"

    // The channels that the dash was heard on most, then every other of the 2.4 GHz band (channels 1 to 13).
    private val MOST_HEARD = listOf(2452, 2412, 2457)
    private val BAND_24 = (2412..2472 step 5).toList()
    private const val BAND_24_FIRST_MHZ = 2412
    private const val BAND_24_LAST_MHZ = 2484

    /** The dash's channel at the last sighting of it (in the list of networks, or in a join), for the process; null until one. */
    @Volatile var lastDashMhz: Int? = null

    /** What to ask: the [channels] (empty before Android 14) of the 2.4 GHz band. */
    data class Plan(val channels: List<Int>)

    /** [plan] null = no hint, and [line] is what the log says of the request in either case. */
    data class Decision(val plan: Plan?, val line: String)

    /** The switch's text (null: no file): off only for `off`, whatever the case or the spaces; anything else, a missing file included, is on. */
    fun switchOn(text: String?): Boolean = text?.trim()?.lowercase() != "off"

    /**
     * The channels to prefer: the one the dash was last on ([last], when it is a 2.4 GHz channel), then [MOST_HEARD], then the rest of the band,
     * none twice, the first [max] of them (the system's limit; 0 or less = none).
     */
    fun channels(last: Int?, max: Int): List<Int> {
        if (max <= 0) return emptyList()
        val own = listOfNotNull(last?.takeIf { it in BAND_24_FIRST_MHZ..BAND_24_LAST_MHZ })
        return (own + MOST_HEARD + BAND_24).distinct().take(max)
    }

    /** Whether a request that just ended unavailable is to go out again without the hint: it carried it, none was refused in this attempt yet, and the end was quick. */
    fun retryWithoutDue(hinted: Boolean, alreadyRefused: Boolean, tookMs: Long): Boolean =
        hinted && !alreadyRefused && tookMs < QUICK_REFUSAL_MS

    /** The hint of the request about to go out, and its log line. */
    @Suppress("LongParameterList") // the facts of one decision, each read from a different place
    fun decide(debugBuild: Boolean, switchText: String?, sdk: Int, last: Int?, maxChannels: Int, refusedInAttempt: Boolean): Decision = when {
        !debugBuild -> off("release")
        !switchOn(switchText) -> off("debug switch")
        sdk < BAND_FROM_SDK -> off("Android too old")
        refusedInAttempt -> off("refused earlier in this attempt")
        else -> {
            val plan = Plan(if (sdk >= CHANNELS_FROM_SDK) channels(last, maxChannels) else emptyList())
            Decision(plan, if (plan.channels.isEmpty()) "wifi hint: on band=2.4" else "wifi hint: on channels=[${plan.channels.joinToString(",")}]")
        }
    }

    private fun off(why: String) = Decision(null, "wifi hint: off ($why)")

    /** Keeps the channel of the newest sighting of the dash in [seen] (the network list); nothing changes when it is not there. */
    fun noteSighting(seen: List<ScanSeen>?, ssid: String, prefix: Boolean) {
        seen?.filter { DashSsid.matchesPendingSsid(it.ssid, ssid, prefix) && it.frequency > 0 }
            ?.maxByOrNull { it.timestampUs }
            ?.let { lastDashMhz = it.frequency }
    }
}
