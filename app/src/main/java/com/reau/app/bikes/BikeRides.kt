package com.reau.app.bikes

import com.reau.app.dash.DashName
import com.reau.app.settings.PanelType

/** What is looked at of the connection, as it publishes it: whether the dash is ready or the Pod linked, and what the Pod said. */
internal data class BikeSight(val dash: Boolean = false, val pod: Boolean = false, val serial: String? = null, val version: String? = null) {
    override fun toString(): String = "BikeSight"
}

/** What a connection is told apart by, and who hears of the motorcycle that it is. */
internal class BikeSources(
    /** The dash's whole Wi-Fi name, as the pairing has it. */
    val wifiName: () -> String,
    /** The address of the Pod that is kept. */
    val podAddress: () -> String?,
    val wallMs: () -> Long,
    /** A dash is ready, and it is this motorcycle (null: it is not known which). */
    val dashCame: (Int?) -> Unit,
    /** A motorcycle is now the current one. */
    val found: (Bike) -> Unit,
)

/**
 * Which motorcycle is connected now ([live]), told from what the connection publishes: a dash by its name, once it is ready, and a Pod by its serial, and by its address until the serial comes. It changes nothing of the
 * connection. Not thread safe: one thread sees it all ([BikeWatch]).
 */
internal class BikeRides(private val book: BikeBook, private val from: BikeSources) {
    @Volatile var live: Int? = null
        private set
    private var before = BikeSight()

    /** What the connection says now. True when [live] changed. */
    fun see(now: BikeSight): Boolean {
        val had = live
        when {
            now.dash -> if (!before.dash) dash()
            now.pod -> pod(now)
            else -> live = null
        }
        before = now
        return had != live
    }

    private fun dash() {
        // The prefix that every dash's name begins with is no motorcycle.
        val name = from.wifiName()
        val bike = if (DashName.isDashName(name)) book.connectedDash(name, from.wallMs()) else null
        live = bike?.number
        // Before what the connection said goes into its set: what was kept with no number is older, and comes first.
        bike?.let(from.found)
        from.dashCame(live)
    }

    private fun pod(now: BikeSight) {
        val serial = now.serial
        if (serial == null) {
            live = from.podAddress()?.let { book.podAt(it) }?.number
            return
        }
        if (!before.pod || serial != before.serial) {
            val bike = book.connectedPod(serial, from.podAddress().orEmpty(), from.wallMs())
            live = bike?.number
            bike?.let(from.found)
        }
        val version = now.version ?: return
        book.locked { live?.let(book::of)?.takeIf { it.type == PanelType.POD && it.version != version }?.let { book.put(it.copy(version = version)) } }
    }
}
