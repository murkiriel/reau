package com.reau.app.card

/**
 * The few finished pictures kept in memory, the ones read last (and the one that comes next): a slide is not read and decoded again at its change. A picture is [Keyed]
 * by what it was made from, so one that was edited is not the one kept. At most [capacity] are held; the one used longest ago goes first. Safe from several threads.
 */
class FrameCache<T : Any>(private val capacity: Int) {
    private val kept = object : LinkedHashMap<String, Pair<String, T>>(INITIAL, LOAD, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pair<String, T>>?): Boolean = size > capacity
    }

    /** What is kept under [name] if it was made from [stamp]; else [make] makes it (outside the lock) and it is kept. */
    fun get(name: String, stamp: String, make: () -> T): T {
        synchronized(kept) { kept[name]?.takeIf { it.first == stamp }?.let { return it.second } }
        val made = make()
        synchronized(kept) { kept[name] = stamp to made }
        return made
    }

    /** Whether [name] is kept as made from [stamp]. */
    fun has(name: String, stamp: String): Boolean = synchronized(kept) { kept[name]?.first == stamp }

    fun clear() = synchronized(kept) { kept.clear() }

    private companion object {
        const val INITIAL = 4
        const val LOAD = 0.75f
    }
}
