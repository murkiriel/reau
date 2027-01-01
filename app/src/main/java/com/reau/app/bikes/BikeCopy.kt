package com.reau.app.bikes

import com.reau.app.settings.PanelType

/**
 * The book as a copy of the trips has it: of each motorcycle its number, type and nickname and a print of its key ([BikePrints]), one to a line. Never the dash's name, the serial or the address.
 */
internal object BikeCopy {
    private const val FIELDS = 6
    private const val RADIX = 16

    fun write(book: BikeBook): ByteArray {
        val salt = BikePrints.salt()
        return book.all().mapNotNull { bike ->
            val key = bike.key.name.ifEmpty { bike.key.address }
            val print = if (key.isEmpty()) bike.print else BikePrint(salt, BikePrints.of(key, salt), bike.key.name.isEmpty())
            print?.let {
                val nickname = bike.nickname.encodeToByteArray().joinToString("") { byte -> "%02x".format(byte) }
                "${bike.number} ${bike.type.name} ${it.salt} ${it.hash} ${if (it.ofAddress) 1 else 0} $nickname\n"
            }
        }.joinToString("").toByteArray()
    }

    /** What reads as a motorcycle in [bytes], which may be anybody's; each with the number it had there. */
    fun read(bytes: ByteArray): List<Bike> = bytes.decodeToString().lineSequence().take(MOST).mapNotNull(::one).toList()

    private fun one(line: String): Bike? {
        val fields = line.split(' ').takeIf { it.size == FIELDS } ?: return null
        val number = fields[0].toIntOrNull() ?: return null
        val type = PanelType.entries.firstOrNull { it.name == fields[1] } ?: return null
        val nickname = runCatching { fields[5].chunked(2).map { it.toInt(RADIX).toByte() }.toByteArray().decodeToString() }.getOrDefault("")
        val print = BikePrint(fields[2], fields[3], fields[4] == "1")
        return Bike(number, type, print = print, nickname = nickname.filterNot(Char::isISOControl).take(NICKNAME_MOST))
    }

    private const val MOST = 1_000
}

/** The numbers of this phone for the ones of the copy's motorcycles [theirs]; [book] gets the ones it has not, when they are first asked for. */
internal class BikeReturn(private val book: BikeBook, theirs: List<Bike>) {
    private val theirs = theirs.associateBy { it.number }
    private val ours = HashMap<Int, Int?>()

    /** This phone's number for the copy's [number]; null when the copy does not say which motorcycle that is, or it could not be kept. */
    fun local(number: Int): Int? = ours.getOrPut(number) { theirs[number]?.let(::find) }

    private fun find(their: Bike): Int? = book.locked {
        val print = their.print ?: return@locked null
        val known = book.all().firstOrNull { it.type == their.type && isIt(it, print) }
        if (known != null && known.nickname.isEmpty() && their.nickname.isNotEmpty()) book.put(known.copy(nickname = their.nickname))
        known?.number ?: book.add(their)?.number
    }

    private fun isIt(bike: Bike, print: BikePrint): Boolean {
        val key = if (print.ofAddress) bike.key.address else bike.key.name
        return if (key.isEmpty()) bike.print == print else BikePrints.of(key, print.salt) == print.hash
    }
}
