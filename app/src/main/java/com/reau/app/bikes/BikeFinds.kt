package com.reau.app.bikes

import com.reau.app.settings.PanelType

/** What is looked up in the [BikeBook]. */
internal fun BikeBook.dashNamed(name: String): Bike? = all().firstOrNull { it.type == PanelType.DASH && name.isNotEmpty() && it.key.name == name }

/** The Pod at [address], whether its serial is known or not. */
internal fun BikeBook.podAt(address: String): Bike? = all().firstOrNull { it.type == PanelType.POD && address.isNotEmpty() && it.key.address == address }

/** The one of [type] whose key, which is not in the clear here, is [key] ([BikePrint]); [ofAddress]: [key] is a Pod's address. */
internal fun BikeBook.printed(type: PanelType, key: String, ofAddress: Boolean = false): Bike? {
    if (key.isEmpty()) return null
    val worked = HashMap<String, String>()
    return all().firstOrNull { bike ->
        val print = bike.print.takeIf { bike.type == type && bike.key.name.isEmpty() }
        print != null && print.ofAddress == ofAddress && worked.getOrPut(print.salt) { BikePrints.of(key, print.salt) } == print.hash
    }
}

/** The others of [bike]'s type that are the same motorcycle as it: with a print of its key and no name, or a Pod kept by its address alone. */
internal fun BikeBook.twinsOf(bike: Bike): List<Bike> {
    val worked = HashMap<String, String>()
    fun printOfKey(other: Bike): Boolean {
        val print = other.print ?: return false
        val key = if (print.ofAddress) bike.key.address else bike.key.name
        return key.isNotEmpty() && worked.getOrPut("${print.ofAddress} ${print.salt}") { BikePrints.of(key, print.salt) } == print.hash
    }
    return all().filter {
        it.number != bike.number && it.type == bike.type && it.key.name.isEmpty() &&
            (bike.key.address.isNotEmpty() && it.key.address == bike.key.address || printOfKey(it))
    }
}

/** The motorcycle that the panel of [type] shows: the current one when it is of that type, else the last one of it ([lastOf]), which on a new phone may be one that only a copy brought; null with none. */
internal fun BikeBook.shownOf(type: PanelType): Bike? = current?.let(::of)?.takeIf { it.type == type } ?: lastOf(type)

/**
 * The motorcycle that the app is about: the one of the panel that the app is about ([shownOf]), never one of the other kind, whatever the book says is current; null with none of it. A book that is told of no panel
 * ([BikeBook.panel]) has the current one, or, with none said yet, the one seen last.
 */
internal fun BikeBook.shownNow(): Bike? = panel().let { if (it != null) shownOf(it) else currentOrLast() }

/** The motorcycle whose trips the screens show: the one that the app is about, and, with none of the panel in use, the current one or the one seen last, since the kilometres of two are never one sum. */
internal fun BikeBook.ofTrips(): Bike? = shownNow() ?: currentOrLast()

private fun BikeBook.currentOrLast(): Bike? = current?.let(::of) ?: all().maxByOrNull { it.seenAtMs }

/** The one of [type] seen last, before any that is not paired here; null with none. */
internal fun BikeBook.lastOf(type: PanelType): Bike? = all().filter { it.type == type }.maxWithOrNull(compareBy({ it.here }, { it.seenAtMs }))

/** What no zip of logs may have: the names of the dashes, and the serials and addresses of the Pods. */
internal fun BikeBook.names(type: PanelType): List<String> =
    all().filter { it.type == type }.flatMap { listOf(it.key.name, it.key.address) }.filter { it.isNotEmpty() }
