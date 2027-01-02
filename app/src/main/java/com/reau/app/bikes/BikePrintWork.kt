package com.reau.app.bikes

/**
 * The prints that were worked out since REau opened ([BikePrints.of], some seconds for each on an old phone), each by its key and its salt: asked for again, or while it is being worked out, it is not worked out twice. In the
 * memory alone, and never said anywhere: it has keys in the clear. [BikeBook] takes out the ones of a motorcycle that it has no more.
 */
internal class BikePrintWork(private val work: (key: String, salt: String) -> String = BikePrints::of) {
    private val kept = HashMap<Pair<String, String>, Lazy<String>>()

    val count: Int get() = synchronized(kept) { kept.size }

    /** Who asks for one that another thread is working out waits for that one, and holds up nobody who asks for others. */
    fun of(key: String, salt: String): String = synchronized(kept) { kept.getOrPut(key to salt) { lazy { work(key, salt) } } }.value

    fun keepOnly(wanted: (key: String, salt: String) -> Boolean) {
        synchronized(kept) { kept.keys.retainAll { (key, salt) -> wanted(key, salt) } }
    }
}

/** Of the prints worked out only the ones of the keys that the book has stay, and with [ownSalt] only those made with its own: what a copy was compared by is of no more use after it. */
internal fun BikeBook.tidyPrints(ownSalt: Boolean = false) {
    if (prints.count == 0) return
    val keys = runCatching { all().flatMapTo(HashSet()) { listOf(it.key.name, it.key.address) } }.getOrDefault(HashSet())
    val own = if (ownSalt) salt else null
    prints.keepOnly { key, salt -> key in keys && (own == null || salt == own) }
}
