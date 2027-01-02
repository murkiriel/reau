package com.reau.app.bikes

import com.reau.app.settings.PanelType

/**
 * The book as a copy of the trips has it: of each motorcycle its number, type and nickname and a print of its key ([BikePrints]), one to a line. Never the dash's name, the serial or the address.
 * Two lines more say that there are trips of a motorcycle that was deleted ([BikeBook.apart]), and which trips the copy has, by their starts, as their files are called in it, with those of the ones that a joined one was made of: an REau of before passes over them, as over any
 * line that is no motorcycle.
 */
internal object BikeCopy {
    private const val FIELDS = 6
    private const val APART = "apart"
    private const val TRIPS = "trips "

    /** With these the line is half of what is read of the book in a copy; the trips past them are told when their turn comes. */
    private const val MOST_TRIPS = 9_000
    private const val RADIX = 16

    /** Whether a copy has [bike]: one with neither its key nor a print is not told from any other. */
    fun has(bike: Bike): Boolean = bike.here || bike.print != null

    private fun keyOf(bike: Bike) = bike.key.name.ifEmpty { bike.key.address }

    /** Works out, ahead of [write], the prints that it needs, which takes seconds: what is not done when [goOn] throws, between two of them, is left for it. */
    fun ready(book: BikeBook, goOn: () -> Unit = {}) {
        try {
            for (key in book.all().map(::keyOf).filter { it.isNotEmpty() }) {
                goOn()
                book.prints.of(key, book.salt)
            }
        } finally {
            // One may have been forgotten meanwhile.
            book.tidyPrints(ownSalt = true)
        }
    }

    /** A motorcycle with its key here is printed with this book's salt, always the same, so that two copies say the same of it; one that a copy brought keeps the print it came with. [trips]: the ones of the copy. [goOn] throws when nobody waits for it. */
    fun write(book: BikeBook, trips: List<Long> = emptyList(), goOn: () -> Unit = {}): ByteArray {
        ready(book, goOn)
        val salt = book.salt
        return book.all().mapNotNull { bike ->
            val key = keyOf(bike)
            val print = if (key.isEmpty()) bike.print else BikePrint(salt, book.prints.of(key, salt), bike.key.name.isEmpty())
            print?.let {
                val nickname = bike.nickname.encodeToByteArray().joinToString("") { byte -> "%02x".format(byte) }
                "${bike.number} ${bike.type.name} ${it.salt} ${it.hash} ${if (it.ofAddress) 1 else 0} $nickname\n"
            }
        }.joinToString("").plus(if (book.apart) "$APART\n${trips.take(MOST_TRIPS).joinToString(" ", TRIPS)}\n" else "").toByteArray()
    }

    /** What reads as a motorcycle in [bytes], which may be anybody's; each with the number it had there. */
    fun read(bytes: ByteArray): List<Bike> = bytes.decodeToString().lineSequence().take(MOST_LINES).mapNotNull(::one).take(MOST_IMPORTED).toList()

    /** Whether the copy [bytes] is of a phone where the trips of no motorcycle are not of the one left alone. */
    fun isApart(bytes: ByteArray): Boolean = APART in bytes.decodeToString().lineSequence().take(MOST_LINES)

    /** The trips that the copy [bytes] says it has; none of one that does not say. */
    fun trips(bytes: ByteArray): Set<Long> {
        val line = bytes.decodeToString().lineSequence().take(MOST_LINES).firstOrNull { it.startsWith(TRIPS) }.orEmpty()
        return line.split(' ').mapNotNullTo(HashSet()) { it.toLongOrNull() }
    }

    private fun one(line: String): Bike? {
        val fields = line.split(' ').takeIf { it.size == FIELDS } ?: return null
        val number = fields[0].toIntOrNull() ?: return null
        val type = PanelType.entries.firstOrNull { it.name == fields[1] } ?: return null
        if (!BikePrints.isPrint(fields[2], fields[3])) return null
        val nickname = runCatching { fields[5].chunked(2).map { it.toInt(RADIX).toByte() }.toByteArray().decodeToString() }.getOrDefault("")
        val print = BikePrint(fields[2], fields[3], fields[4] == "1")
        return Bike(number, type, print = print, nickname = nickname.filterNot(Char::isISOControl).take(NICKNAME_MOST))
    }

    private const val MOST_LINES = 1_000
}

/** The most motorcycles that copies may have brought to a book: whoever made the copy does not fill it. */
internal const val MOST_IMPORTED = 50

/** The numbers of this phone for the ones of the copy's motorcycles [theirs]; [book] gets the ones it has not, when they are first asked for. */
internal class BikeReturn(private val book: BikeBook, theirs: List<Bike>) {
    private val theirs = theirs.associateBy { it.number }
    private val ours = HashMap<Int, Int?>()
    private val worked = HashMap<Pair<String, String>, String>()

    /**
     * This phone's number for the copy's [number]; null when the copy does not say which motorcycle that is, or it could not be kept. One that the book has no more (it turned out to be another one, [joinTwins], while
     * the copy was being read) is looked for again.
     */
    fun local(number: Int): Int? {
        ours[number]?.takeIf(book::has)?.let { return it }
        return theirs[number]?.let(::find).also { ours[number] = it }
    }

    /**
     * Works out, ahead of [local], the prints that it will compare for [number]: they are slow on purpose, and whoever holds the trips, or the book, is not to wait for them.
     */
    fun ready(number: Int) {
        val their = theirs[number] ?: return
        val print = their.print ?: return
        book.all().forEach { if (it.type == their.type) isIt(it, print) }
    }

    private fun find(their: Bike): Int? {
        val print = their.print ?: return null
        ready(their.number)
        return book.locked {
            val known = book.all().firstOrNull { it.type == their.type && isIt(it, print) }
            if (known != null && known.nickname.isEmpty() && their.nickname.isNotEmpty()) book.put(known.copy(nickname = their.nickname))
            known?.number ?: their.takeIf { book.all().count { it.imported } < MOST_IMPORTED }?.let(book::add)?.number
        }
    }

    private fun isIt(bike: Bike, print: BikePrint): Boolean {
        val key = if (print.ofAddress) bike.key.address else bike.key.name
        return if (key.isEmpty()) bike.print == print else worked.getOrPut(key to print.salt) { book.prints.of(key, print.salt) } == print.hash
    }
}
