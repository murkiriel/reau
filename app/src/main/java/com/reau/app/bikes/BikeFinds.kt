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

/** The motorcycle that the panel of [type] shows: the current one when it is of that type, else the one of that type seen last; null with none. */
internal fun BikeBook.shownOf(type: PanelType): Bike? =
    current?.let(::of)?.takeIf { it.type == type } ?: all().filter { it.type == type }.maxByOrNull { it.seenAtMs }

/** What no zip of logs may have: the names of the dashes, and the serials and addresses of the Pods. */
internal fun BikeBook.names(type: PanelType): List<String> =
    all().filter { it.type == type }.flatMap { listOf(it.key.name, it.key.address) }.filter { it.isNotEmpty() }
