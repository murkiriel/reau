package com.reau.app.bikes

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import com.reau.app.data.KeystoreBackedPrefs
import com.reau.app.settings.PanelType
import com.reau.app.util.Once
import java.io.File

/** A motorcycle being added: the kind of its panel, the motorcycle that was in use there until then ([back], 0 for none) and since when, by the phone's clock. */
internal data class BikeAddition(val type: PanelType, val back: Int, val sinceMs: Long) {
    override fun toString(): String = "BikeAddition"

    /** The rider gave it up; it is undone as soon as it can be. */
    val givenUp: Boolean get() = sinceMs == 0L

    /** Not given up, nor open for so long that the rider may have forgotten it: until it ends, the motorcycle that was in use does not connect. */
    fun live(nowMs: Long): Boolean = !givenUp && nowMs - sinceMs in 0 until MOST_MS

    companion object {
        const val MOST_MS = 30 * 60_000L
    }
}

/**
 * The pairings of the rider's motorcycles, by their numbers in the book: the ones in use too, so that nothing typed over one takes it away. [prefs] is an encrypted store of its own, out of the backup, which only a debug
 * build makes ([BikeLinks]). Beside them is what is still to be done: the motorcycle [wanted] and the one being added ([adding]).
 */
@SuppressLint("ApplySharedPref", "UseKtx") // what is written is asked whether it was: the KTX edit does not say
internal class BikeLinkStore(private val prefs: SharedPreferences) {
    fun of(number: Int): BikeLink? = prefs.getString("$ONE$number", null)?.let(BikeLink::of)

    /** Whether there is one of this number, also when it cannot be read now. */
    fun has(number: Int): Boolean = prefs.contains("$ONE$number")

    fun keep(number: Int, link: BikeLink): Boolean = prefs.edit().putString("$ONE$number", link.record()).commit()

    fun drop(number: Int): Boolean = !has(number) || prefs.edit().remove("$ONE$number").commit()

    /** The rider forgot the motorcycle [number]: nothing of its pairing stays. */
    fun forget(number: Int) {
        drop(number)
        if (wanted == number) wanted = null
    }

    /** The motorcycle [from] turned out to be [into]: its pairing is that one's, unless it has its own. False when not all of it went. */
    fun join(from: Int, into: Int): Boolean {
        val link = of(from)
        return (link == null || has(into) || keep(into, link)) && drop(from)
    }

    /** The motorcycle that the rider chose and the connection does not go to yet. */
    var wanted: Int?
        get() = prefs.getInt(WANTED, 0).takeIf { it > 0 }
        set(value) {
            if (value != null) prefs.edit().putInt(WANTED, value).commit() else if (prefs.contains(WANTED)) prefs.edit().remove(WANTED).commit()
        }

    val adding: BikeAddition?
        get() {
            val fields = prefs.getString(ADDING, null)?.split(' ')?.takeIf { it.size == 3 } ?: return null
            return PanelType.entries.firstOrNull { it.name == fields[0] }?.let { BikeAddition(it, fields[1].toInt(), fields[2].toLong()) }
        }

    /** Writes [addition]; null: it is over. False when it did not go to the disk. */
    fun add(addition: BikeAddition?): Boolean = when {
        addition != null -> prefs.edit().putString(ADDING, "${addition.type.name} ${addition.back} ${addition.sinceMs}").commit()
        else -> !prefs.contains(ADDING) || prefs.edit().remove(ADDING).commit()
    }

    /** What the first start with a pairing for each motorcycle does was done ([takeOn]). */
    var takenOn: Boolean
        get() = prefs.getBoolean(TAKEN_ON, false)
        set(value) {
            prefs.edit().putBoolean(TAKEN_ON, value).commit()
        }

    /** The time of an addition ran out, and the rider has not been told ([BikeSwap.settle]). */
    var late: Boolean
        get() = prefs.getBoolean(LATE, false)
        set(value) {
            if (value) prefs.edit().putBoolean(LATE, true).commit() else if (prefs.contains(LATE)) prefs.edit().remove(LATE).commit()
        }

    /** Something is still to be done. */
    val open: Boolean get() = prefs.contains(WANTED) || prefs.contains(ADDING)

    companion object {
        private const val FILE = "bike_links"
        private const val ONE = "link."
        private const val WANTED = "wanted"
        private const val ADDING = "adding"
        private const val TAKEN_ON = "taken_on"
        private const val LATE = "late"
        private val shared = Once<BikeLinkStore>()

        fun open(context: Context): BikeLinkStore = shared.get { BikeLinkStore(KeystoreBackedPrefs.open(context.applicationContext, FILE)) }

        /** The one that is there: it is not made to be asked. */
        fun made(context: Context): BikeLinkStore? = if (File(context.dataDir, "shared_prefs/$FILE.xml").exists()) open(context) else null

        /** Test-only: the next [open] makes a new one. */
        internal fun testOnlyForget() = shared.forget()
    }
}
