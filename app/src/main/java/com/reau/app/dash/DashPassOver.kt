package com.reau.app.dash

import android.content.Context

/**
 * The dashes that a search by the beginning of the name ([DashScan]) passes over, as if they were not in the list: the ones already paired, while another motorcycle is being added with the debug build's switch
 * ([com.reau.app.bikes.BikeTurns.passedOver]). Without it there is none, and a dash looked for by its whole name is never passed over.
 */
internal object DashPassOver {
    /** What says which, set once at the app's start. */
    @Volatile var names: (Context) -> Set<String> = { emptySet() }

    /** [seen] without them. */
    fun left(seen: List<ScanSeen>, passed: Set<String>): List<ScanSeen> = if (passed.isEmpty()) seen else seen.filterNot { it.ssid in passed }

    /** What a search for [prefix] is kept by: with others passed over, it is another search. */
    fun key(prefix: String, passed: Set<String>): String = if (passed.isEmpty()) prefix else (listOf(prefix) + passed.sorted()).joinToString("\n")

    /** For the ride log, after what was found: how many dashes in sight were passed over, and nothing of which; empty with none. */
    fun note(seen: List<ScanSeen>, passed: Set<String>): String {
        val count = seen.mapTo(HashSet()) { it.ssid }.count { it in passed }
        return if (count == 0) "" else " ($count already paired passed over)"
    }
}
