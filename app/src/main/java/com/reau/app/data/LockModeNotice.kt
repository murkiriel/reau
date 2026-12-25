package com.reau.app.data

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import com.reau.app.settings.SettingsStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * The ONE notice of REau's lock mode (0.4.1, the owner's decisions of 28/11/2026), which takes the place of the notice of 0.4.0 for Xiaomi and realme phones: there
 * are never two. It says how the lock mode works (tap Lock, pocket the phone and ride; drag to leave) and, on the phones whose makers close an app with the screen
 * off (the list: [com.reau.app.ui.KeepAliveGuide.lockListed]), points to the maker's steps the app already has. Four cases ([Kind]), one at a time ([pick]):
 *
 * - [Kind.AUTO_ON], on any phone: the system closed REau during a projection with the screen off, so the lock mode was turned on by itself ([autoOn]); told once.
 * - [Kind.CLEANED], on any phone, after [Kind.AUTO_ON] and before the others: the rider's own clearing of the recent apps ("OneKeyClean", "remove task", "swipeupclean")
 *   ended REau during a projection ([cleaned], 30/11/2026); told once for each such exit, and it points to the padlock in the recent apps. It is not the system's
 *   work, so it turns no lock mode on and says nothing of the system.
 * - [Kind.HOW]: how it works. On a phone of the list the mode comes on from the factory and this is shown only with the dash connected and ready and REau in front
 *   (the state that shows the "Lock the screen" button, [panelReady]), at most [MAX_HOW] times in all (a count kept on the phone, one per opening of the app at
 *   most, apart from the suggestion's), and never again once the rider used the lock ([lockUsed]) or turned the mode off. On any other phone it is shown once,
 *   when the rider turns the switch on ([turnedOn]).
 * - [Kind.SUGGEST], on a phone of the list whose rider turned the mode off: turning it on is recommended, with "Turn on now" and "Not now", at most
 *   [MAX_SUGGESTIONS] times in all (a count kept on the phone, one per opening of the app at most), and never again once the mode is on.
 *
 * The rules are pure; what is kept ([Book]) is whether "how it works" was shown, the count of the suggestions, and what the automatic turning on did and was told.
 */
@Suppress("TooManyFunctions") // the rules, what the screen reads, one entry per moment of the app, each over the kept book too (for the tests)
object LockModeNotice {
    enum class Kind { HOW, SUGGEST, AUTO_ON, CLEANED }

    /** The most times the suggestion to turn the mode on is shown, in all. */
    const val MAX_SUGGESTIONS = 3

    /** The most times "how it works" is shown on a phone of the list, in all (its own count, apart from the suggestion's). */
    const val MAX_HOW = 3

    /**
     * What [pick] reads: the phone is of the list, the switch as it is, and what the book keeps ([howCount] of "how it works", [suggestions], [autoOnPending],
     * [lockUsed]: the rider went into the lock at least once, [cleanedPending]: the rider's clearing of the recent apps ended REau and the notice of it is not answered).
     * [panelReady]: REau is in front and the dash is connected and ready ([ScreenLock.buttonShown]).
     */
    data class Facts(
        val listed: Boolean, val lockMode: Boolean, val howCount: Int, val suggestions: Int, val autoOnPending: Boolean,
        val lockUsed: Boolean = false, val panelReady: Boolean = false, val cleanedPending: Boolean = false,
    )

    /** The notice to show now, or none. */
    fun pick(f: Facts): Kind? = when {
        f.autoOnPending -> Kind.AUTO_ON
        f.cleanedPending -> Kind.CLEANED
        f.listed && f.lockMode && f.panelReady && !f.lockUsed && f.howCount < MAX_HOW -> Kind.HOW
        f.listed && !f.lockMode && f.suggestions < MAX_SUGGESTIONS -> Kind.SUGGEST
        else -> null
    }

    /** The rider turned the switch on in the settings: how it works, if it was never shown (on any phone). */
    fun turnedOn(howShown: Boolean): Kind? = if (howShown) null else Kind.HOW

    /**
     * Whether a past [exit] turns the lock mode on by itself: the switch is off ([lockMode]), the rider did not turn it off after an earlier automatic turning on
     * ([declined]), the exit is newer than the last one looked at ([handledUpTo]), the system ended the process during a projection (not a crash, not the rider:
     * [SystemClosedRide.decide]) and, by what the process said of itself as it died ([ProcessStateSummary.facts]), the projection was on and the screen was off.
     * An exit with no summary (another build's) says nothing of the screen, and turns nothing on.
     */
    fun autoOnFor(exit: PastExit, lockMode: Boolean, declined: Boolean, handledUpTo: Long, nowMs: Long): Boolean {
        if (lockMode || declined || exit.timestampMs <= handledUpTo) return false
        if (!SystemClosedRide.decide(exit.reason, exit.importance, exit.description, exit.timestampMs, nowMs)) return false
        val facts = ProcessStateSummary.facts(exit.stateSummary) ?: return false
        return facts.projecting && facts.screenOff
    }

    /** The ride log's line of the automatic turning on, with Android's reason of the exit. */
    fun autoOnLine(reason: Int): String = "lock mode auto-on after system kill (${ExitReasons.reasonName(reason)})"

    /** The ride log's line when the rider turns the mode off after it was turned on by itself. */
    const val DECLINED_LINE = "lock mode turned off by the rider after the auto-on: it will not be turned on by itself again"

    // -- what the screen reads -----------------------------------------------------------------------------------------------------------

    private val now = MutableStateFlow<Kind?>(null)

    /** The notice the app shows now, or null. */
    val pending: StateFlow<Kind?> get() = now

    private val touched = MutableStateFlow(0)

    /** Counts the times the settings were changed here, behind the screen's back (the automatic turning on): the screen reads the settings again at each. */
    val settingsTouched: StateFlow<Int> get() = touched

    private var openedInThisProcess = false

    /** A notice was shown since this process began: an opening shows one at most, whatever its kind ([opened], [panelReady]). */
    private var shownInThisProcess = false

    /** The count "how it works" took when it went to the screen ([panelReady]), until it is covered ([uncountHow]); an answered one is no longer on the screen, so it is never covered. */
    private var howCountedAt: Int? = null

    /**
     * The app opened (once for a process): the notice due, if any, goes to [pending]; a suggestion is counted as shown here. [listed] and [lockMode] as they are now.
     * The dash is not connected at this moment, so "how it works" of a phone of the list is not due here: it waits for [panelReady].
     */
    fun opened(context: Context, listed: Boolean, lockMode: Boolean) = opened(Book.open(context), listed, lockMode)

    @Synchronized
    internal fun opened(book: Book, listed: Boolean, lockMode: Boolean) {
        if (openedInThisProcess) return
        openedInThisProcess = true
        val kind = pick(
            Facts(listed, lockMode, book.howCount(), book.suggestions(), book.autoOnPending(), book.lockUsed(), cleanedPending = book.cleanedPending()),
        ) ?: return
        if (kind == Kind.SUGGEST) {
            book.suggested()
            // A rider who had the mode off is told how it works by the suggestion itself, and is not told again once he turns it on.
            book.howStopped()
        }
        shownInThisProcess = true
        show(book, kind)
        val count = if (kind == Kind.SUGGEST) " (${book.suggestions()} of $MAX_SUGGESTIONS)" else ""
        runCatching { RideDiagnostics.log("ui", "lock mode notice shown: ${kind.name.lowercase()}$count") }
    }

    /**
     * REau is in front and the dash is connected and ready ([ScreenLock.buttonShown], the state of the "Lock the screen" button), with the switch [lockMode] as it is:
     * on a phone of the [listed] makers, "how it works" is due now, if the count and the rider's use of the lock allow it ([pick]). It is counted as shown here, once
     * for a process, and not when another notice was already shown in it. Called again at each such moment, and a dash that connected with REau in the background
     * is seen when REau comes back to the front with the dash still connected; with no dash nothing shows and nothing is counted.
     */
    fun panelReady(context: Context, listed: Boolean, lockMode: Boolean) = panelReady(Book.open(context), listed, lockMode)

    @Synchronized
    internal fun panelReady(book: Book, listed: Boolean, lockMode: Boolean) {
        if (shownInThisProcess || now.value != null) return
        val kind = pick(
            Facts(
                listed, lockMode, book.howCount(), book.suggestions(), book.autoOnPending(), book.lockUsed(), panelReady = true,
                cleanedPending = book.cleanedPending(),
            ),
        )
        if (kind != Kind.HOW) return
        book.howCounted()
        howCountedAt = book.howCount()
        shownInThisProcess = true
        now.value = kind
        runCatching { RideDiagnostics.log("ui", "lock mode notice shown: how (${book.howCount()} of $MAX_HOW)") }
    }

    /**
     * [kind] goes to the screen. "How it works" that is up (shown by [panelReady] before the opening's own look, or before the exit history's) and is covered by another
     * notice was never read: its count is given back ([uncountHow]), so the three times are three that stayed on the screen (30/11/2026).
     */
    private fun show(book: Book, kind: Kind) {
        if (now.value == Kind.HOW && kind != Kind.HOW) uncountHow(book)
        now.value = kind
    }

    /** The "how it works" on the screen was covered, or forgotten, with no answer: the count it took goes back, unless the count was changed meanwhile (it was closed for good). */
    private fun uncountHow(book: Book) {
        val counted = howCountedAt ?: return
        howCountedAt = null
        if (book.howCount() != counted) return
        book.howUncounted(counted - 1)
        runCatching { RideDiagnostics.log("ui", "lock mode notice not read: how, not counted (${book.howCount()} of $MAX_HOW)") }
    }

    /**
     * The notice on the screen was left there with no touch until the idle count closed it ([com.reau.app.ui.IdleLockWatch]): it goes without being answered, so nothing
     * of it is spent ("how it works" gives its count back; the others stay kept as due and come at a later opening).
     */
    fun forgotten(context: Context) = forgotten(Book.open(context))

    @Synchronized
    internal fun forgotten(book: Book) {
        val kind = now.value ?: return
        if (kind == Kind.HOW) uncountHow(book)
        now.value = null
        runCatching { RideDiagnostics.log("ui", "lock mode notice closed untouched: ${kind.name.lowercase()}") }
    }

    /**
     * The rider went into the lock mode ([com.reau.app.ui.ScreenLockMode.enter], by the button or by the idle count): he knows it, so "how it works" is not shown
     * again on a phone of the list. Kept on the phone.
     */
    fun lockUsed(context: Context) = lockUsed(Book.open(context))

    internal fun lockUsed(book: Book) = book.lockWasUsed()

    /**
     * The rider answered the notice [kind]: it goes, and "how it works" counts as shown (every kind says it). [turnOn]: "Turn on now" of the suggestion, which the
     * caller then does in the settings; it is kept before that, so the switch going on does not show the same words again.
     */
    fun answered(context: Context, kind: Kind, turnOn: Boolean = false) = answered(Book.open(context), kind, turnOn)

    internal fun answered(book: Book, kind: Kind, turnOn: Boolean = false) {
        // The notice of the cleaning says nothing of how the lock mode works: it only goes, and that occurrence is not told again.
        if (kind == Kind.CLEANED) {
            book.cleanedTold()
            now.value = null
            runCatching { RideDiagnostics.log("ui", "lock mode notice answered: cleaned") }
            return
        }
        if (kind != Kind.SUGGEST || turnOn) book.howWasShown()
        if (kind == Kind.AUTO_ON) book.autoOnTold()
        now.value = null
        val how = if (kind != Kind.SUGGEST) "" else if (turnOn) " (turn on now)" else " (not now)"
        runCatching { RideDiagnostics.log("ui", "lock mode notice answered: ${kind.name.lowercase()}$how") }
    }

    /**
     * The rider changed the switch in the settings, from [before] to [after] ([listed]: a phone of the makers' list). Turned on: how it works, once ([turnedOn]), on a
     * phone that is not of the list. Turned off after the mode was turned on by
     * itself: kept, so it is never turned on by itself again ([DECLINED_LINE]), and a notice of it still waiting goes.
     */
    fun switched(context: Context, before: Boolean, after: Boolean, listed: Boolean) = switched(Book.open(context), before, after, listed)

    internal fun switched(book: Book, before: Boolean, after: Boolean, listed: Boolean) {
        if (before == after) return
        if (after) {
            // On a phone of the list "how it works" is only for the dash connected ([panelReady]); the other phones are told at once, once.
            if (!listed) turnedOn(book.howShown())?.let { now.value = it }
            if (now.value == Kind.SUGGEST) now.value = null
        } else {
            // A rider who turns the mode off is not told how it works again (on a phone of the list the suggestion takes over).
            book.howStopped()
            if (book.autoOnAt() > 0L && !book.declined()) {
                book.decline()
                if (now.value == Kind.AUTO_ON) now.value = null
                runCatching { RideDiagnostics.log("ui", DECLINED_LINE) }
            }
        }
    }

    /**
     * Looks at the past [exits] (the exit history, read at every opening of the app and at every start of a projection, a resume's included): the newest one that
     * [autoOnFor] takes turns the lock mode on in the settings, is kept and written in the ride log, and its notice waits in [pending]. Every exit seen is marked as
     * looked at, so none is judged twice. True when the mode was turned on.
     */
    @Suppress("ReturnCount") // nothing new to look at first, then no exit that asks for it, each its own early answer
    fun autoOn(context: Context, exits: List<PastExit>, nowMs: Long): Boolean {
        val book = Book.open(context)
        val handled = book.handledUpTo()
        val newest = exits.maxOfOrNull { it.timestampMs }?.takeIf { it > handled } ?: return false
        val store = SettingsStore.open(context)
        val settings = store.load()
        val exit = exits.filter { autoOnFor(it, settings.lockMode, book.declined(), handled, nowMs) }.maxByOrNull { it.timestampMs }
        book.handled(newest)
        if (exit == null) return false
        store.save(settings.copy(lockMode = true))
        book.autoOnAt(exit.timestampMs)
        synchronized(this) { show(book, Kind.AUTO_ON) }
        touched.value += 1
        runCatching { RideDiagnostics.log("ui", autoOnLine(exit.reason)) }
        return true
    }

    /** The ride log's line when the rider's clearing of the recent apps ended a projection ([exit] is the one told). */
    fun cleanedLine(exit: PastExit): String =
        "the rider's clearing of the recent apps ended REau during the last projection " +
            "(reason ${ExitReasons.reasonName(exit.reason)} (${exit.reason})): the rider is told"

    /**
     * Looks at the past [exits] (the exit history, read at every opening of the app and at every start of a projection): the newest one that
     * [SystemClosedRide.clearedByRider] takes and that came after the last one looked at asks for the notice of the cleaning, kept until the rider answers it
     * ([Kind.CLEANED]); another notice that is up is not replaced, the notice then comes at the next opening. Every exit seen is marked as looked at, so
     * none is told twice. True when a notice is due from this look.
     */
    fun cleaned(context: Context, exits: List<PastExit>, nowMs: Long, projectionOn: (PastExit) -> Boolean = { true }): Boolean =
        cleaned(Book.open(context), exits, nowMs, projectionOn)

    @Suppress("ReturnCount") // nothing new to look at first, then no exit that asks for it, each its own early answer
    internal fun cleaned(book: Book, exits: List<PastExit>, nowMs: Long, projectionOn: (PastExit) -> Boolean = { true }): Boolean {
        val handled = book.cleanedHandledUpTo()
        val newest = exits.maxOfOrNull { it.timestampMs }?.takeIf { it > handled } ?: return false
        val exit = exits
            .filter {
                it.timestampMs > handled && SystemClosedRide.clearedByRider(it.reason, it.importance, it.description, it.timestampMs, nowMs) && projectionOn(it)
            }
            .maxByOrNull { it.timestampMs }
        book.cleanedHandled(newest)
        if (exit == null) return false
        book.cleanedAt(exit.timestampMs)
        synchronized(this) { if (now.value == null) now.value = Kind.CLEANED }
        runCatching { RideDiagnostics.log("ui", cleanedLine(exit)) }
        return true
    }

    /** For the tests: nothing shown, as in a new process. */
    internal fun testOnlyReset() {
        now.value = null
        openedInThisProcess = false
        shownInThisProcess = false
        howCountedAt = null
    }

    /** For the screen's own test: [kind] is the notice due now (null: none), as [opened] or [autoOn] would hand it. */
    internal fun testOnlyShow(kind: Kind?) {
        now.value = kind
    }

    /** What is kept on the phone. */
    @Suppress("TooManyFunctions") // one small function per fact kept; splitting them would only scatter the same keys
    internal class Book(private val prefs: SharedPreferences) {
        fun howShown(): Boolean = prefs.getBoolean(HOW, false)

        fun howWasShown() = prefs.edit { putBoolean(HOW, true) }

        /** How many times "how it works" was shown on a phone of the list (at [MAX_HOW] it is over, for good). */
        fun howCount(): Int = prefs.getInt(HOW_COUNT, 0)

        fun howCounted() = prefs.edit { putInt(HOW_COUNT, howCount() + 1) }

        /** The count of "how it works" goes back to [count]: the notice was covered before the rider could read it. */
        fun howUncounted(count: Int) = prefs.edit { putInt(HOW_COUNT, count.coerceAtLeast(0)) }

        /** "How it works" is over on this phone: the rider turned the mode off, or was suggested to turn it on. */
        fun howStopped() = prefs.edit { putInt(HOW_COUNT, maxOf(howCount(), MAX_HOW)) }

        /** The rider went into the lock mode at least once. */
        fun lockUsed(): Boolean = prefs.getBoolean(LOCK_USED, false)

        fun lockWasUsed() = prefs.edit { putBoolean(LOCK_USED, true) }

        fun suggestions(): Int = prefs.getInt(SUGGESTED, 0)

        fun suggested() = prefs.edit { putInt(SUGGESTED, suggestions() + 1) }

        /** The time of the exit that turned the mode on by itself (0: it never was). */
        fun autoOnAt(): Long = prefs.getLong(AUTO_AT, 0L)

        fun autoOnPending(): Boolean = prefs.getBoolean(AUTO_PENDING, false)

        /** `commit`: it is written as a process starts after a death by the system, and the system may end this one too within seconds. */
        fun autoOnAt(exitMs: Long) = prefs.edit(commit = true) {
            putLong(AUTO_AT, exitMs)
            putBoolean(AUTO_PENDING, true)
        }

        fun autoOnTold() = prefs.edit { putBoolean(AUTO_PENDING, false) }

        fun declined(): Boolean = prefs.getBoolean(DECLINED, false)

        fun decline() = prefs.edit(commit = true) {
            putBoolean(DECLINED, true)
            putBoolean(AUTO_PENDING, false)
        }

        /** The time of the newest exit already looked at. */
        fun handledUpTo(): Long = prefs.getLong(HANDLED, 0L)

        fun handled(exitMs: Long) = prefs.edit(commit = true) { putLong(HANDLED, exitMs) }

        /** The time of the newest exit already looked at for the notice of the cleaning ([cleaned]); apart from [handledUpTo], which is the lock mode's. */
        fun cleanedHandledUpTo(): Long = prefs.getLong(CLEANED_HANDLED, 0L)

        fun cleanedHandled(exitMs: Long) = prefs.edit(commit = true) { putLong(CLEANED_HANDLED, exitMs) }

        /** The notice of the cleaning is due and not answered. */
        fun cleanedPending(): Boolean = prefs.getBoolean(CLEANED_PENDING, false)

        /** `commit`: it is written as a process starts after the rider's clearing, and the system may end this one too within seconds. */
        fun cleanedAt(exitMs: Long) = prefs.edit(commit = true) {
            putLong(CLEANED_AT, exitMs)
            putBoolean(CLEANED_PENDING, true)
        }

        fun cleanedTold() = prefs.edit { putBoolean(CLEANED_PENDING, false) }

        companion object {
            private const val NAME = "reau_lock_notice"
            private const val HOW = "how_shown"
            private const val HOW_COUNT = "how_count"
            private const val LOCK_USED = "lock_used"
            private const val SUGGESTED = "suggested"
            private const val AUTO_AT = "auto_on_at"
            private const val AUTO_PENDING = "auto_on_pending"
            private const val DECLINED = "auto_on_declined"
            private const val HANDLED = "exits_handled_up_to"
            private const val CLEANED_HANDLED = "cleaned_handled_up_to"
            private const val CLEANED_PENDING = "cleaned_pending"
            private const val CLEANED_AT = "cleaned_at"

            fun open(context: Context) = Book((context.applicationContext ?: context).getSharedPreferences(NAME, Context.MODE_PRIVATE))
        }
    }
}
