package com.reau.app.bikes

import com.reau.app.dash.DashName
import com.reau.app.settings.PanelType

/** What is looked at of the connection, as it publishes it: whether the dash is ready or the Pod linked, and what the Pod said. */
internal data class BikeSight(
    val dash: Boolean = false,
    val pod: Boolean = false,
    val serial: String? = null,
    val version: String? = null,
    val session: Int = 0,
) {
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
    /** A Pod is linked that has said no serial, which it may never do. */
    val podCame: () -> Unit = {},
)

/**
 * Which motorcycle is connected now ([live]), told from what the connection publishes: a dash by its name, once it is ready, and a Pod by its serial, and by its address until the serial comes. It changes nothing of the
 * connection. Not thread safe: one thread sees it all ([BikeWatch]).
 */
internal class BikeRides(private val book: BikeBook, private val from: BikeSources) {
    @Volatile var live: Int? = null
        private set
    @Volatile private var before = BikeSight()

    /** [live], while no other connection of the dash has begun since it was told ([session] counts them): what is not yet looked at is not taken for the motorcycle before. */
    fun liveAt(session: Int): Int? = live.takeIf { session == before.session }

    /** What the connection says now. True when [live] changed. */
    fun see(now: BikeSight): Boolean {
        val had = live
        when {
            // Another session is another look, also when the drop between the two was not seen.
            now.dash -> if (!before.dash || now.session != before.session) dash()
            now.pod -> pod(now)
            else -> live = null
        }
        before = now
        return had != live
    }

    private fun dash() {
        // The prefix that every dash's name begins with is no motorcycle.
        val bike = runCatching { from.wifiName().takeIf(DashName::isDashName)?.let { book.connectedDash(it, from.wallMs()) } }.getOrNull()
        live = bike?.number
        // Before what the connection said goes into its set: what was kept with no number is older, and comes first. Whatever fails there, what was held is not held for good.
        val told = runCatching { bike?.let(from.found) }.isSuccess
        from.dashCame(live.takeIf { told })
    }

    private fun pod(now: BikeSight) {
        val serial = now.serial
        if (serial == null) {
            // First, since it may be the one being added, and then the book has it from now on.
            runCatching(from.podCame)
            live = from.podAddress()?.let { book.podAt(it) }?.number
            // One whose deleting was left half done is the rider's again, as one that says its serial is ([BikeSteps.found]).
            if (live != null && book.leaving == live) book.leaving = null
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
