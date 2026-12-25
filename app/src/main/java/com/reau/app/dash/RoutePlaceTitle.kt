package com.reau.app.dash

import com.reau.app.util.MonotonicClock

/**
 * The trial [DashTrial.ROUTE_PLACE]: the route's destination and the road the rider is on, in turns with the next street in the title of the dash's card. The street
 * stays [STREET_MS], then one of the two for [PLACE_MS], then the street again and the other one. It comes after every other use of the title: a tap's name, a page of
 * the info and a call go first ([hold], and the turns wait). Nearer than [InfoTitle.NEAR_METERS] to the maneuver, the street only, and the turns start over. The
 * texts are cut where the card cuts every title. The log says whether each text came, never the text.
 */
class RoutePlaceTitle(
    private val nowMs: () -> Long = MonotonicClock::nowMs,
    private val log: (String) -> Unit = {},
) {
    private var destination = ""
    private var road = ""
    private var came: Pair<Boolean, Boolean>? = null
    private var anchorMs: Long? = null
    private var heldSinceMs: Long? = null

    /** What Android Auto says of the route now; blank for what it does not say. */
    @Synchronized
    fun said(destination: String, road: String) {
        this.destination = clean(destination)
        this.road = clean(road)
        val now = this.destination.isNotEmpty() to this.road.isNotEmpty()
        if (now != came) {
            came = now
            log("route in the title: destination ${word(now.first)}, current road ${word(now.second)}")
        }
    }

    /** No route any more: nothing of it is kept. */
    @Synchronized
    fun forget() {
        destination = ""
        road = ""
        came = null
        anchorMs = null
        heldSinceMs = null
    }

    /** Something else is the title now: the turns wait. */
    @Synchronized
    fun hold() {
        if (heldSinceMs == null) heldSinceMs = nowMs()
    }

    /** The text to show as the title now, or null when it is the street's time; [metersToManeuver] is null with no route. */
    @Synchronized
    fun title(metersToManeuver: Int?): String? {
        val now = nowMs()
        heldSinceMs?.let { since -> anchorMs = anchorMs?.plus(now - since) }
        heldSinceMs = null
        val texts = listOf(destination, road).filter { it.isNotEmpty() }
        if (metersToManeuver == null || metersToManeuver < InfoTitle.NEAR_METERS || texts.isEmpty()) {
            anchorMs = null
            return null
        }
        val elapsed = (now - (anchorMs ?: now.also { anchorMs = it })).coerceAtLeast(0L)
        val round = elapsed / (STREET_MS + PLACE_MS)
        return if (elapsed % (STREET_MS + PLACE_MS) < STREET_MS) null else texts[(round % texts.size).toInt()]
    }

    private fun clean(text: String): String = text.replace(SPACES, " ").trim()

    private fun word(yes: Boolean) = if (yes) "came" else "did not come"

    companion object {
        /** How long the next street stays before a text of the route: as long as it holds after a maneuver for the info's pages. */
        const val STREET_MS = InfoTitle.AFTER_MANEUVER_HOLD_MS

        /** How long a text of the route stays. */
        const val PLACE_MS = InfoTitle.ROUTE_PAGE_MS

        private val SPACES = Regex("""[\s\p{Cntrl}]+""")
    }
}
