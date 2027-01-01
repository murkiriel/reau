package com.reau.app.bikes

import com.reau.app.dash.DashPairing
import com.reau.app.pod.PodStore
import com.reau.app.settings.PanelType

/**
 * A rider's phone for the tests of the pairings: the app's own stores over disks that may stop taking writings ([writes], one count for them all, and [FailingPrefs.own] for one of the [files]: the book, the dash, the Pod and
 * the pairings kept), a projection that is on or not ([idle]) and a clock ([now]).
 * [restart] is the process ended at that moment and begun again.
 */
internal class BikeGarage {
    val writes = Writes()
    val files = List(4) { FailingPrefs(writes = writes) }
    var idle = true
    var now = 1_800_000_000_000L
    val swapped = ArrayList<PanelType>()
    lateinit var book: BikeBook private set
    lateinit var dash: DashPairing private set
    lateinit var pod: PodStore private set
    lateinit var kept: BikeLinkStore private set
    lateinit var places: BikePlaces private set
    lateinit var swap: BikeSwap private set

    init {
        begin()
        book.migrated = true
    }

    private fun begin() {
        book = BikeBook(files[0])
        dash = DashPairing(files[1])
        pod = PodStore(files[2])
        kept = BikeLinkStore(files[3])
        places = BikePlaces(book, kept, linkSlots(dash, pod)) { swapped += it }
        swap = BikeSwap(book, kept, places, SwapWorld({ idle }) { now })
    }

    /** The process ends and the app is opened again: only what reached the disk is there. [first] is done before the pairings are looked at. */
    fun restart(switchedOn: Boolean = true, first: () -> Unit = {}) {
        files.forEach { it.restart() }
        writes.left = Int.MAX_VALUE
        idle = true
        begin()
        first()
        if (switchedOn) places.keepAll()
        swap.settle(switchedOn)
    }

    fun choose(bike: Bike) = swap.choose(bike.number) { book.current = bike.number }

    /** The phone joins the dash [name], found or typed, and it takes what REau sends: what the connection writes, in its order. Null when the book could not be written. */
    fun tryDash(name: String, password: String = "", points: List<Int> = emptyList()): Bike? {
        idle = false
        dash.ssid = name
        if (password.isNotEmpty()) dash.password = password
        dash.joinedSsid = name
        dash.joinedPoints = points
        return book.connectedDash(name, now)?.also(swap::came).also { idle = true }
    }

    fun rideDash(name: String, password: String = "", points: List<Int> = emptyList()): Bike = tryDash(name, password, points)!!

    /** The Pod at [address] takes the PIN, and says its [serial] when it has one to say. */
    fun ridePod(address: String, serial: String? = null): Bike? {
        idle = false
        pod.remember(address)
        pod.markPaired()
        return serial?.let { book.connectedPod(it, address, now) }?.also(swap::came).also { idle = true }
    }

    /** The pairings of the two kinds, as the connection reads them now. */
    val inUse: List<BikeLink?> get() = listOf(DashSlot(dash).read(), PodSlot(pod).read())
}
