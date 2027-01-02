package com.reau.app.bikes

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import com.reau.app.data.KeystoreBackedPrefs
import com.reau.app.settings.PanelType
import com.reau.app.util.Once

/** What the update from a version without the book decided of the trips kept then: the motorcycle they are of ([bike], 0 for none) and the newest of them ([upTo]). */
internal data class BikePlan(val bike: Int, val upTo: Long) {
    override fun toString(): String = "BikePlan"
}

/**
 * The book of the rider's motorcycles, with no limit of them. [prefs] is the encrypted store (out of the backup), with one value for each motorcycle, so that one that cannot be read takes no other with it, and its number
 * is not given again. Every writing is at once and whole ([SharedPreferences.Editor.commit]); whoever reads and then writes does both within [locked]. A motorcycle is only taken out of it once what had its number has another's, since the trips have its number.
 */
@SuppressLint("ApplySharedPref", "UseKtx") // what is written is asked whether it was: the KTX edit does not say
internal class BikeBook(private val prefs: SharedPreferences, val prints: BikePrintWork = BikePrintWork()) {
    private val lock = Any()

    fun <T> locked(step: () -> T): T = synchronized(lock) { step() }

    /** The highest number that anything kept outside the book has: a book begun anew gives none of those again. */
    var floor: () -> Int = { 0 }

    /** The panel that the app is about ([PanelWait.panel]); null when it is not asked, or does not say. */
    var panel: () -> PanelType? = { null }

    /** Something kept cannot be read in this start ([heedStart]): no motorcycle is made for a panel, since it may be one of those. */
    @Volatile var waits = false
        private set

    /** One of the motorcycles is there and cannot be read now. */
    val unreadable: Boolean get() = (1..MOST_NUMBERS).any { prefs.contains("$ONE$it") && prefs.getString("$ONE$it", null) == null }

    /**
     * At each start, with whether something could not be read ([broken]: the book, the dash's name or the Pod's address). The Keystore may answer the next time, so nothing is made or moved while it does not, and
     * nothing is erased. After [MOST_STARTS] starts in a row like that it is taken for lost, and REau goes on with new motorcycles beside what it cannot read. The count is in the names of the keys, which need no
     * reading.
     */
    fun heedStart(broken: Boolean) {
        val strikes = (1..MOST_STARTS).count { prefs.contains("$STRIKE$it") }
        val edit = prefs.edit()
        if (!broken) for (start in 1..MOST_STARTS) edit.remove("$STRIKE$start")
        if (broken && strikes < MOST_STARTS) edit.putBoolean("$STRIKE${strikes + 1}", true)
        edit.commit()
        waits = broken && strikes < MOST_STARTS
    }

    /** All of them, by their numbers. */
    fun all(): List<Bike> = prefs.all.mapNotNull { (key, value) ->
        val number = key.removePrefix(ONE).takeIf { key.startsWith(ONE) }?.toIntOrNull()
        number?.let { Bike.of(it, value as? String ?: return@mapNotNull null) }
    }.sortedBy { it.number }

    /** How many there are, also the ones that cannot be read now. */
    val count: Int get() = prefs.all.keys.count { it.startsWith(ONE) }

    fun of(number: Int): Bike? = prefs.getString("$ONE$number", null)?.let { Bike.of(number, it) }

    /** Whether the book has a motorcycle of this number, without reading it. */
    fun has(number: Int): Boolean = prefs.contains("$ONE$number")

    /** The one motorcycle in use in the whole app; null before there is any. */
    var current: Int?
        get() = prefs.getInt(CURRENT, 0).takeIf { it > 0 }
        set(value) {
            prefs.edit().putInt(CURRENT, value ?: 0).commit()
        }

    /** Keeps [bike] under a number of its own, whatever the one it came with; null when it could not be written. */
    fun add(bike: Bike): Bike? = locked {
        var number = maxOf(prefs.getInt(NEXT, 1), (all().lastOrNull()?.number ?: 0) + 1, floor() + 1)
        while (prefs.contains("$ONE$number")) number++
        val kept = bike.copy(number = number)
        kept.takeIf { prefs.edit().putInt(NEXT, number + 1).putString("$ONE$number", kept.record()).commit() }
    }

    /** Puts [bike] in place of the one of its number. */
    fun put(bike: Bike): Boolean = locked { prefs.edit().putString("$ONE${bike.number}", bike.record()).commit().also { tidyPrints() } }

    /** What the prints of this book's motorcycles are made with: one for the whole of it, kept in it, so that two copies, and one forgotten, say the same of a key. */
    val salt: String
        get() = locked {
            prefs.getString(SALT, null)?.takeIf { BikePrints.isPrint(it, it) } ?: BikePrints.salt().also {
                if (!prefs.contains(SALT)) prefs.edit().putString(SALT, it).commit()
            }
        }

    /** Takes out one that turned out to be another one of the book ([joinTwins]), or that the rider deleted ([BikeErasing]), and with it, in one writing, what the book says of it; its number is not given again. */
    fun remove(number: Int): Boolean = locked {
        val edit = prefs.edit().remove("$ONE$number")
        if (current == number) edit.remove(CURRENT)
        if (leaving == number) edit.remove(LEAVING)
        edit.commit().also { tidyPrints() }
    }

    /** The motorcycle that the rider deleted, from before anything of it goes until all of it went: an end of the app in the middle is gone on with at the next start. */
    var leaving: Int?
        get() = prefs.getInt(LEAVING, 0).takeIf { it > 0 }
        set(value) {
            prefs.edit().putInt(LEAVING, value ?: 0).commit()
        }

    /** One that had trips was deleted: they are of none, and not of the one left alone. */
    var apart: Boolean
        get() = prefs.getBoolean(APART, false)
        set(value) {
            prefs.edit().putBoolean(APART, value).commit()
        }

    /** The trips here of which a marked copy is still to say the motorcycle: the reading of it may be cut, and the next one goes on ([com.reau.app.trips.TripCopyBikes]). */
    var owed: Set<Long>
        get() = prefs.getString(OWED, null).orEmpty().split(' ').mapNotNullTo(HashSet()) { it.toLongOrNull() }
        set(value) {
            prefs.edit().putString(OWED, value.joinToString(" ")).commit()
        }

    /** Whether all that an update has to move was moved. */
    var migrated: Boolean
        get() = prefs.getBoolean(MIGRATED, false)
        set(value) {
            prefs.edit().putBoolean(MIGRATED, value).commit()
        }

    val plan: BikePlan?
        get() = prefs.getString(PLAN, null)?.split(' ')?.takeIf { it.size == 2 }?.let { BikePlan(it[0].toInt(), it[1].toLong()) }

    /** Writes what was decided, also when it reads as written already: a writing that failed leaves it in memory alone. False when it did not go. */
    fun keepPlan(plan: BikePlan): Boolean = prefs.edit().putString(PLAN, "${plan.bike} ${plan.upTo}").commit()

    companion object {
        private const val FILE = "bike_book"
        private const val ONE = "bike."
        private const val NEXT = "next"
        private const val CURRENT = "current"
        private const val LEAVING = "leaving"
        private const val APART = "apart"
        private const val OWED = "owed"
        private const val MIGRATED = "migrated"
        private const val PLAN = "plan"
        private const val SALT = "salt"
        private const val STRIKE = "unread."
        private const val MOST_STARTS = 5
        private const val MOST_NUMBERS = 500
        private val shared = Once<BikeBook>()

        fun open(context: Context): BikeBook = shared.get {
            val app = context.applicationContext
            BikeBook(KeystoreBackedPrefs.open(app, FILE)).also { it.panel = { runCatching { PanelWait.panel(app) }.getOrNull() } }
        }

        /** Test-only: the next [open] makes a new one. */
        internal fun testOnlyForget() = shared.forget()
    }
}

/** Nothing of [ids] is waited for any more ([BikeBook.owed]); nothing is written when none was. */
internal fun BikeBook.settle(ids: Collection<Long>) = locked {
    val had = owed
    if (ids.any { it in had }) owed = had - ids.toSet()
}
