package com.reau.app.devtools

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import com.reau.app.data.RideDiagnostics
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Debug builds only: the phone's brand, faked (26/11/2026). The owner's phone is a Motorola, so the "Mantenha o REau vivo neste celular" card and the page with the
 * Xiaomi steps and the Autostart button never showed for him. With a faked brand, [com.reau.app.ui.KeepAliveGuide.current] answers that family, and everything that asks
 * it (the card's eligibility, the page's steps and ticks, the button, the ride log's line of the ticks, the lock mode's default and notice) follows, as a rider of that
 * brand would see it. The other rules of the card are not touched (the phone joined the dash, not answered yet, or the system closed REau after the answer), and the
 * button on a Motorola faked as Xiaomi fails on the two screens of the maker and falls to the app's details, which shows the chain at work. The release build has a
 * [BrandFake] that answers none (`src/release`), so in a release the brand is always the real one, and nothing is ever stored there.
 *
 * Since 28/11/2026 the choice is KEPT (the owner's request): it is written to the debug build's own preferences ([Store], the file `reau_debug_brand`) and read back when
 * the process starts ([com.reau.app.debug.BrandFakeStarter], before the application), so it survives a restart of the app and of the phone until "Real" is picked
 * again, which removes the stored value. What turns the lock mode on after the system kills REau happens exactly when the process dies, and could not be tried otherwise.
 */
object BrandFake {
    /**
     * What the row offers: the real brand (the default) or one brand of each family of the lock mode's list (Xiaomi for Redmi and POCO, realme for OPPO and OnePlus,
     * vivo for iQOO, Huawei for Honor); [maker] is the name the guide reads as the maker.
     */
    enum class Choice(val maker: String?) { REAL(null), XIAOMI("xiaomi"), REALME("realme"), VIVO("vivo"), HUAWEI("huawei") }

    /** Where the choice is kept: the name of the [Choice] under one key, and no key at all for the real brand. */
    internal class Store(private val prefs: SharedPreferences) {
        fun read(): Choice = prefs.getString(KEY, null)?.let { name -> Choice.entries.firstOrNull { it.name == name } } ?: Choice.REAL

        fun write(choice: Choice) = prefs.edit { if (choice == Choice.REAL) remove(KEY) else putString(KEY, choice.name) }

        companion object {
            internal const val NAME = "reau_debug_brand"
            internal const val KEY = "brand_fake"

            fun open(context: Context) = Store((context.applicationContext ?: context).getSharedPreferences(NAME, Context.MODE_PRIVATE))
        }
    }

    private val chosen = MutableStateFlow(Choice.REAL)

    @Volatile private var store: Store? = null

    /** The choice now; what the row shows. */
    val choice: StateFlow<Choice> = chosen

    /** The maker to read in place of the phone's own, or null for the real one. */
    fun maker(): String? = chosen.value.maker

    /**
     * The start of the process: the choice a process before this one left in [from] is the choice again, and [from] is where the next one is written. No line here (the
     * log is not open yet): [logWhenActive] says it at the start of each projection and when the page opens.
     */
    internal fun restore(from: Store) {
        store = from
        chosen.value = from.read()
    }

    /** The line the log gets while a brand is faked, so a test's log is never taken for a real one. */
    internal fun line(maker: String) = "keepalive: brand faked as $maker (debug)"

    /** The line when the fake ends. */
    internal const val ENDED_LINE = "keepalive: brand fake ended, the real brand is back (debug)"

    /** Writes [line] when a brand is faked now; nothing otherwise. Called at the start of each projection and when the page opens, and by [choose]. */
    fun logWhenActive() {
        maker()?.let { RideDiagnostics.log("debug", line(it)) }
    }

    /** Picks [next], keeps it for the next process (the real brand takes the stored value away) and says so in the log (the fake line, or the end of it). */
    fun choose(next: Choice) {
        chosen.value = next
        store?.write(next)
        if (next == Choice.REAL) RideDiagnostics.log("debug", ENDED_LINE) else logWhenActive()
    }

    /** Back to the real brand in memory, with no line and no store (tests; a new process before [restore]). */
    internal fun reset() {
        chosen.value = Choice.REAL
        store = null
    }
}
