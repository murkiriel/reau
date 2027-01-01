package com.reau.app.bikes

import com.reau.app.settings.PanelType

/** What identifies a motorcycle: the [name] is the dash's Wi-Fi name or the Pod's serial, and the [address] is the Pod's Bluetooth address, which stands in until the serial comes. */
data class BikeKey(val name: String = "", val address: String = "") {
    override fun toString(): String = "BikeKey"
}

/**
 * A key that is no longer, or never was, on this phone in the clear: of a motorcycle forgotten, or brought back from a copy of the trips. [hash] is [BikePrints.of] the key with [salt]; [ofAddress]: the key was the Pod's
 * address, and not its serial.
 */
data class BikePrint(val salt: String, val hash: String, val ofAddress: Boolean = false) {
    override fun toString(): String = "BikePrint"
}

/**
 * One motorcycle of the rider's. [number] is short and never used again: it is all that is written beside the trips and the places. Nothing of it goes to a log, a file that is shared or a name of a file, and its text
 * says nothing of it.
 */
data class Bike(
    val number: Int,
    val type: PanelType,
    val key: BikeKey = BikeKey(),
    val print: BikePrint? = null,
    val nickname: String = "",
    val seenAtMs: Long = 0,
    /** The Pod's version, as it said it. */
    val version: String = "",
) {
    override fun toString(): String = "Bike"

    /** Paired with this phone, and not forgotten since: one that only a copy brought, or that was forgotten, has no key. */
    val here: Boolean get() = key != BikeKey()

    /** No panel was ever seen with it: only a copy brought it, or an update made it and it was forgotten before it connected. What is counted of what copies may bring ([MOST_IMPORTED]), and nothing for the screens to tell. */
    val imported: Boolean get() = !here && seenAtMs == 0L && print != null

    /** As the book keeps it: one field to a line, none with a line break in it. */
    internal fun record(): String {
        val kept = listOf(print?.salt.orEmpty(), print?.hash.orEmpty(), if (print?.ofAddress == true) "1" else "0")
        return (listOf(type.name, key.name, key.address) + kept + listOf(seenAtMs.toString(), version, nickname)).joinToString("\n") { it.oneLine() }
    }

    internal companion object {
        private const val FIELDS = 9

        fun of(number: Int, record: String): Bike? {
            val fields = record.split('\n')
            val type = PanelType.entries.firstOrNull { it.name == fields[0] }
            if (type == null || fields.size != FIELDS) return null
            val key = BikeKey(name = fields[1], address = fields[2])
            val print = if (BikePrints.isPrint(fields[3], fields[4])) BikePrint(fields[3], fields[4], fields[5] == "1") else null
            return Bike(number, type, key, print, fields[8], fields[6].toLongOrNull() ?: 0, fields[7])
        }

        private fun String.oneLine() = filterNot { it.isISOControl() }
    }
}
