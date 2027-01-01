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
        ?: fresh(Bike(0, PanelType.POD))
        ?: return@locked null
    // An address is of one Pod alone. One known by it alone keeps it: it is this same Pod, and [joinTwins] makes them one.
    val others = all().filter { it.number != known.number && it.key.name.isNotEmpty() && it.key.address == address && address.isNotEmpty() }
    others.forEach { put(it.copy(key = it.key.copy(address = ""))) }
    val seen = known.copy(key = BikeKey(serial, address), print = null, seenAtMs = nowMs)
    seen.takeIf(::put)?.also { current = it.number }
}

/** The motorcycle of this dash [name], made if there is none; which one is current does not change. */
internal fun BikeBook.ensureDash(name: String): Bike? = locked {
    dashNamed(name)
        ?: printed(PanelType.DASH, name)?.let { it.copy(key = BikeKey(name), print = null).takeIf(::put) }
        ?: fresh(Bike(0, PanelType.DASH, BikeKey(name)))
}

/** The motorcycle of the Pod at [address], made if there is none. */
internal fun BikeBook.ensurePod(address: String): Bike? = locked { podAt(address) ?: fresh(Bike(0, PanelType.POD, BikeKey(address = address))) }

/** A new motorcycle for a panel, unless the book waits for what it cannot read ([BikeBook.heedStart]). */
private fun BikeBook.fresh(bike: Bike): Bike? = if (waits) null else add(bike)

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
        val salt = this.salt
        BikePrint(salt, BikePrints.of(key, salt), ofAddress = bike.key.name.isEmpty())
    }
    put(bike.copy(key = BikeKey(), print = print, version = ""))
}

/**
 * Makes one of [bike], just connected, and of any other of the book that turns out to be the same: a copy brought it before it connected, or it was kept by the Pod's address alone. [move] hands what is kept under one
 * number to another, and says whether all of it went: until it does, the other stays, and is joined at a later connection.
 */
internal fun BikeBook.joinTwins(bike: Bike, move: (from: Int, into: Int) -> Boolean) {
    for (twin in twinsOf(bike)) {
        if (!move(twin.number, bike.number)) continue
        val gone = locked {
            val kept = of(bike.number) ?: return@locked false
            if (kept.nickname.isEmpty() && twin.nickname.isNotEmpty() && !put(kept.copy(nickname = twin.nickname))) return@locked false
            if (current == twin.number) current = kept.number
            remove(twin.number)
        }
        // Again: what was written under the old number while the first one went (a copy being brought back) goes too.
        if (gone) move(twin.number, bike.number)
    }
}

/** The nickname of the motorcycle [number]; empty takes it away. */
internal fun BikeBook.rename(number: Int, nickname: String): Boolean =
    locked { of(number)?.let { put(it.copy(nickname = nickname.filterNot(Char::isISOControl).trim().take(NICKNAME_MOST))) } ?: false }

internal const val NICKNAME_MOST = 30
