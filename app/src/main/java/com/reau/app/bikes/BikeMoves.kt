package com.reau.app.bikes

import com.reau.app.settings.PanelType

/** What is done to the [BikeBook]: each is one step under its lock, so that two at once never make two of one motorcycle. */

/** The dash of this exact Wi-Fi [name] connected: it is the current motorcycle, new if the book has none of it. Null when the book could not be written. */
internal fun BikeBook.connectedDash(name: String, nowMs: Long): Bike? = locked {
    val known = ensureDash(name) ?: return@locked null
    val seen = known.copy(key = BikeKey(name), print = null, seenAtMs = nowMs)
    seen.takeIf(::put)?.also { current = it.number }
}

/** The Pod said its [serial], at [address]: as [connectedDash]. One that was known by its address alone takes the serial; another serial is another motorcycle. */
internal fun BikeBook.connectedPod(serial: String, address: String, nowMs: Long): Bike? = locked {
    val known = all().firstOrNull { it.type == PanelType.POD && it.key.name == serial }
        ?: podAt(address)?.takeIf { it.key.name.isEmpty() }
        ?: printed(PanelType.POD, serial)
        ?: printed(PanelType.POD, address, ofAddress = true)
        ?: add(Bike(0, PanelType.POD))
        ?: return@locked null
    // An address is of one Pod alone.
    all().filter { it.number != known.number && it.key.address == address && address.isNotEmpty() }.forEach { put(it.copy(key = it.key.copy(address = ""))) }
    val seen = known.copy(key = BikeKey(serial, address), print = null, seenAtMs = nowMs)
    seen.takeIf(::put)?.also { current = it.number }
}

/** The motorcycle of this dash [name], made if there is none; which one is current does not change. */
internal fun BikeBook.ensureDash(name: String): Bike? = locked {
    dashNamed(name)
        ?: printed(PanelType.DASH, name)?.let { it.copy(key = BikeKey(name), print = null).takeIf(::put) }
        ?: add(Bike(0, PanelType.DASH, BikeKey(name)))
}

/** The motorcycle of the Pod at [address], made if there is none. */
internal fun BikeBook.ensurePod(address: String): Bike? = locked { podAt(address) ?: add(Bike(0, PanelType.POD, BikeKey(address = address))) }

/**
 * The rider forgot the panel of the motorcycle [number]: the book keeps no more of its name, serial or address than a print, by which it is still known when it comes again. The motorcycle stays, with its nickname,
 * since its trips stay.
 */
internal fun BikeBook.forget(number: Int): Boolean = locked {
    val bike = of(number) ?: return@locked false
    val key = bike.key.name.ifEmpty { bike.key.address }
    val print = if (key.isEmpty()) {
        bike.print
    } else {
        val salt = BikePrints.salt()
        BikePrint(salt, BikePrints.of(key, salt), ofAddress = bike.key.name.isEmpty())
    }
    put(bike.copy(key = BikeKey(), print = print, version = ""))
}

/** The nickname of the motorcycle [number]; empty takes it away. */
internal fun BikeBook.rename(number: Int, nickname: String): Boolean =
    locked { of(number)?.let { put(it.copy(nickname = nickname.filterNot(Char::isISOControl).trim().take(NICKNAME_MOST))) } ?: false }

internal const val NICKNAME_MOST = 30
