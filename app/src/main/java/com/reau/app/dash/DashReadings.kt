package com.reau.app.dash

import android.annotation.SuppressLint
import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * One thing the dash said, as the screen "Dados da moto" keeps it: the last [hex] value of one code, when it came
 * ([atMs], the phone's clock) and how many times it came since REau started. The 0F values (the firmware parts)
 * come to it already decrypted; see [DashReadings.onValue].
 */
data class DashReading(val hex: String, val atMs: Long, val count: Int)

/** What [DashSession] hands over of what the dash says, and the end of a session; [DashReadings] is the real one. */
interface DashReadingSink {
    /** The value [value] of TLV ([type], [sub]); for the 0F group already decrypted (except `0F04`, which never is). */
    fun onValue(type: Int, sub: Int, value: ByteArray)

    /** A connection begins: from here until [flush] the engine can be told. */
    fun onConnectionStart() = Unit

    /** The engine as [EngineWatch] tells it in this connection (null: it does not know); ignored once the connection has ended. */
    fun onEngine(running: Boolean?) = Unit

    /** The session ended: whatever was held back goes to the screen and the storage. */
    fun flush()
}

/**
 * What the dash has told REau, by code (`"0303"` is TLV type 03, sub 03): the live end of the screen "Dados da moto".
 * [DashSession] hands every TLV it hears to [onValue]; the screen reads [all], and [DashReport] turns the hex into words.
 * Kept in the phone between runs ([attach]), so the screen shows the last reading, with its time, while the dash is off.
 *
 * The dash says some things several times a second; the screen is told at most once a second ([PUBLISH_EVERY_MS]) and the
 * phone's storage at most every [SAVE_EVERY_MS], or when the session ends ([flush]).
 * Only the codes [DashReport.isShown] accepts are kept (no VIN, no serial), and the storage is
 * [com.reau.app.data.KeystoreBackedPrefs] (encrypted); nothing here ever reaches the ride log or the diagnostics zip, but one line: the
 * firmware's version, once in each session with the dash and again if it changes ([FirmwareChange]).
 *
 * Each motorcycle has its own set ([use]), by its number in the book of the motorcycles; one that is not known has the set with no number. With the motorcycles in use, what a connection says is held until it is known
 * which one it is, so that nothing of one goes into the set of another; what a connection that ended before that had said goes to the set with no number.
 *
 * The storage is never read holding the lock that the receive thread of the dash takes ([use]): the Keystore decrypts each value.
 */
object DashReadings : DashReadingSink {
    private val lock = Any()
    private val map = HashMap<String, DashReading>()
    private val state = MutableStateFlow<Map<String, DashReading>>(emptyMap())
    private val settingsState = MutableStateFlow(DashReport.Settings())
    @Volatile private var store: DashReadingsStore? = null
    private var publishedAtMs = 0L
    private var savedAtMs = 0L

    /** Where the firmware line goes: the ride log's "dash" lines; a test collects them. */
    @Volatile internal var say: (String) -> Unit = { com.reau.app.data.RideDiagnostics.log("dash", it) }

    // The codes whose value changed since the last save: only those are written (each write is an encryption by the Keystore).
    private val dirty = HashSet<String>()
    private var unpublished = false

    // The motorcycle whose set [map] is, and into which what is heard goes; the motorcycles are in use once it was said ([use]).
    private var bike: Int? = null
    private var perBike = false

    // What a connection said while it is not known which motorcycle it is; null once it is.
    private var held: HashMap<String, DashReading>? = null

    // The set of another motorcycle that the rider looks at while a connection is on, shown in place of [map].
    private var peek: Map<String, DashReading>? = null

    // Counts what makes a set read a moment ago be of no use any more: another motorcycle, one forgotten, the storage let go.
    private var turn = 0

    private val sessionState = MutableStateFlow(0)

    /** How many connections began since REau started ([onConnectionStart]): a drop and a return that nobody saw pass are still told apart by it. */
    val sessions: StateFlow<Int> get() = sessionState

    /** The engine of the connection that is on, in memory only ([engine]). */
    private val engineState = MutableStateFlow(DashReport.Engine.OFFLINE)

    /** Whether this session's log already has the firmware's version: said once in each session, so any ride's log tells it ([flush] ends the session). */
    private var firmwareSaid = false

    /**
     * Where the storage work runs: one thread of its own, in order. Saving re-encrypts each value through the Android Keystore
     * (up to 14 of them), and it used to run on the thread that receives the dash's packets, delaying the joystick's replies and
     * the frame acknowledgements (audit of 20/10/2026). A test gives it an executor it runs by hand.
     */
    @Volatile internal var saver: java.util.concurrent.Executor = java.util.concurrent.Executors.newSingleThreadExecutor { task ->
        Thread(task, "dash-readings-save").apply { isDaemon = true }
    }

    /** Everything heard so far, from this run and from the last ones. */
    val all: StateFlow<Map<String, DashReading>> get() = state

    /** The engine now: never kept, and [DashReport.Engine.OFFLINE] whenever there is no connection. */
    val engine: StateFlow<DashReport.Engine> get() = engineState

    /**
     * The dash's own settings alone: it changes only when a setting does, so a screen that follows it (the theme) is not
     * redrawn at every second the dash speaks, as one that follows [all] would be.
     */
    val settings: StateFlow<DashReport.Settings> get() = settingsState

    /** Takes the storage and loads what an earlier run kept. Null (a test's) leaves both the storage and the motorcycles, so that nothing of it follows into the next. */
    fun attach(store: DashReadingsStore?) {
        synchronized(lock) {
            this.store = store
            turn++
            if (store == null) {
                bike = null
                perBike = false
                held = null
                peek = null
                return
            }
            // What the dash already said in this run (the store may load a moment after it connects) is newer than the file.
            map.fill(store.load(bike))
            publish(System.currentTimeMillis())
        }
    }

    /**
     * The motorcycle [number] is the one in use; [connected]: it is the one of the connection that is on, and what that said while it was not known goes into its set. Without it, while a connection is on, the set is only
     * looked at, and what is heard goes on into the set of the connected one.
     */
    fun use(number: Int?, connected: Boolean = false) {
        // Before anything is read: a connection that begins meanwhile is held.
        synchronized(lock) { perBike = true }
        val said = ArrayList<String>()
        var done = false
        while (!done) {
            var target: DashReadingsStore? = null
            var seen = 0
            synchronized(lock) {
                target = store
                seen = turn
            }
            val kept = target?.load(number).orEmpty()
            done = synchronized(lock) {
                val still = seen == turn
                if (still) {
                    val now = System.currentTimeMillis()
                    val live = !connected && held == null && engineState.value != DashReport.Engine.OFFLINE
                    peek = if (live && number != bike) kept else null
                    if (!live && number != bike) {
                        if (dirty.isNotEmpty()) save(now)
                        bike = number
                        turn++
                        map.clear()
                        map.fill(kept)
                    }
                    if (connected) {
                        held?.let { takeIn(map, it) }?.let(said::add)
                        dirty += held?.keys.orEmpty()
                        held = null
                        if (said.isNotEmpty()) firmwareSaid = true
                    }
                    publish(now)
                    if (dirty.isNotEmpty()) save(now)
                }
                still
            }
        }
        said.forEach(say)
    }

    /** Forgets all that the motorcycle [only] said, the stored copy too ("Esquecer a moto"); by default, the one in use. */
    fun clear(only: Int? = bike) {
        synchronized(lock) {
            val target = store
            turn++
            if (only != bike) {
                peek = null
                if (target != null) saver.execute { target.clear(only) }
                publish(System.currentTimeMillis())
                return
            }
            held?.clear()
            peek = null
            map.clear()
            state.value = emptyMap()
            settingsState.value = DashReport.Settings()
            // After any save already queued, so a value saved a moment ago does not come back.
            if (target != null) saver.execute { target.clear(only) }
            dirty.clear()
            unpublished = false
            if (engineState.value != DashReport.Engine.OFFLINE) engineState.value = DashReport.Engine.UNKNOWN
            // A new bike starts the pace of publishing and saving over.
            publishedAtMs = 0L
            savedAtMs = 0L
        }
    }

    /** [DashSession]'s hand-over: the value [value] of TLV ([type], [sub]), now; for the 0F group already decrypted. */
    override fun onValue(type: Int, sub: Int, value: ByteArray) = onValue(type, sub, value, System.currentTimeMillis())

    internal fun onValue(type: Int, sub: Int, value: ByteArray, nowMs: Long) {
        val key = DashReport.key(type, sub)
        // Only what the screen shows is kept; the dash says the `0C` group alone several times a second.
        if (!DashReport.isShown(key)) return
        val hex = value.joinToString("") { "%02X".format(it) }
        var firmware: String? = null
        synchronized(lock) {
            // Held while it is not known which motorcycle says it; its firmware is said once that is known ([use]).
            held?.let {
                it[key] = heard(it[key], hex, nowMs)
                return
            }
            val before = map[key]
            // The answer kept from the last session (or the last answer of this one) is the version seen before.
            if (key == FIRMWARE_KEY) {
                firmware = FirmwareChange.line(before?.hex, hex) ?: if (firmwareSaid) null else FirmwareChange.line(null, hex)
                if (firmware != null) firmwareSaid = true
            }
            map[key] = heard(before, hex, nowMs)
            unpublished = true
            if (before == null || before.hex != hex) dirty += key
            if (nowMs - publishedAtMs >= PUBLISH_EVERY_MS) publish(nowMs)
            if (dirty.isNotEmpty() && nowMs - savedAtMs >= SAVE_EVERY_MS) save(nowMs)
        }
        firmware?.let(say)
    }

    override fun onConnectionStart() {
        synchronized(lock) {
            engineState.value = DashReport.Engine.UNKNOWN
            if (perBike) held = HashMap()
            sessionState.value++
        }
    }

    override fun onEngine(running: Boolean?) {
        synchronized(lock) {
            // The receive thread may still hold a reading when the session ends: it must not bring the engine back.
            if (engineState.value == DashReport.Engine.OFFLINE) return
            engineState.value = when (running) {
                true -> DashReport.Engine.RUNNING
                false -> DashReport.Engine.STOPPED
                null -> DashReport.Engine.UNKNOWN
            }
        }
    }

    /** The session ended: the screen and the storage get the latest. What is still held, of no motorcycle known, goes to the set with no number. */
    override fun flush() {
        var ofHeld: String? = null
        synchronized(lock) {
            val now = System.currentTimeMillis()
            engineState.value = DashReport.Engine.OFFLINE
            val left = held?.takeIf { it.isNotEmpty() }
            if (left != null) {
                // Empty, and not null: a straggler of the receive thread is of that session, not of the motorcycle before it.
                held = HashMap()
                ofHeld = left[FIRMWARE_KEY]?.let { FirmwareChange.line(null, it.hex) }
                val target = store
                if (bike == null) {
                    takeIn(map, left)
                    dirty += left.keys
                    unpublished = true
                } else if (target != null) {
                    saver.execute { target.addLoose(left) }
                }
            }
            if (unpublished) publish(now)
            if (dirty.isNotEmpty()) save(now)
            firmwareSaid = false
        }
        ofHeld?.let(say)
    }

    private fun publish(nowMs: Long) {
        state.value = peek ?: HashMap(map)
        settingsState.value = DashReport.settings(map)
        publishedAtMs = nowMs
        unpublished = false
    }

    /** Hands what changed to the storage's thread; the caller (the dash's receive loop) does not wait for the Keystore. */
    private fun save(nowMs: Long) {
        val target = store
        if (target != null) {
            val changed = dirty.mapNotNull { key -> map[key]?.let { key to it } }.toMap()
            val number = bike
            if (changed.isNotEmpty()) saver.execute { target.save(changed, number) }
        }
        savedAtMs = nowMs
        dirty.clear()
    }

    private const val PUBLISH_EVERY_MS = 1_000L
    private const val SAVE_EVERY_MS = 5_000L
}

/** [hex] heard at [atMs], once more than [before] was. */
private fun heard(before: DashReading?, hex: String, atMs: Long) = DashReading(hex, atMs, (before?.count ?: 0) + 1)

/** Puts into this what was [kept]; what is there already is newer. A key that is not shown (an engine state some test build kept) is left aside. */
private fun HashMap<String, DashReading>.fill(kept: Map<String, DashReading>) {
    kept.forEach { (key, reading) -> if (DashReport.isShown(key) && key !in this) this[key] = reading }
}

/** Adds what a connection [said] to the set with no number. */
private fun DashReadingsStore.addLoose(said: Map<String, DashReading>) {
    val kept = HashMap(load(null))
    takeIn(kept, said)
    save(kept.filterKeys { it in said }, null)
}

/** Puts what a connection [said] into [into], the set of its motorcycle; the line about the firmware, if it said it. */
private fun takeIn(into: HashMap<String, DashReading>, said: Map<String, DashReading>): String? {
    val line = said[FIRMWARE_KEY]?.let { FirmwareChange.line(into[FIRMWARE_KEY]?.hex, it.hex) ?: FirmwareChange.line(null, it.hex) }
    said.forEach { (key, reading) -> into[key] = reading.copy(count = (into[key]?.count ?: 0) + reading.count) }
    return line
}

/** The firmware partitions, as the dash answers `0A02` ([DashReport.partitions]). */
private const val FIRMWARE_KEY = "0B02"

/**
 * The phone's storage of [DashReadings]: one preference per code, `hex|time|count`, under the number of its motorcycle (`3/0303`), or the code alone for one that is not known; [prefs] is the encrypted store.
 */
class DashReadingsStore(private val prefs: SharedPreferences) {
    fun load(bike: Int? = null): Map<String, DashReading> = prefs.all.mapNotNull { (key, value) ->
        val code = codeOf(key, bike) ?: return@mapNotNull null
        val parts = (value as? String)?.split('|') ?: return@mapNotNull null
        val atMs = parts.getOrNull(1)?.toLongOrNull() ?: return@mapNotNull null
        code to DashReading(parts[0], atMs, parts.getOrNull(2)?.toIntOrNull() ?: 1)
    }.toMap()

    fun save(readings: Map<String, DashReading>, bike: Int? = null) {
        prefs.edit {
            readings.forEach { (code, r) -> putString(under(bike, code), "${r.hex}|${r.atMs}|${r.count}") }
        }
    }

    /** What the motorcycle [bike] said goes, and no other's. */
    fun clear(bike: Int? = null) = prefs.edit { prefs.all.keys.filter { codeOf(it, bike) != null }.forEach(::remove) }

    /** [clear], told whether it went to the disk. */
    @SuppressLint("ApplySharedPref", "UseKtx") // the KTX edit does not say whether it was written
    fun erase(bike: Int): Boolean = prefs.edit().also { edit -> prefs.all.keys.filter { codeOf(it, bike) != null }.forEach(edit::remove) }.commit()

    /** Hands what the motorcycle [from] said to [into], in one writing, the newest of each code; for two that turn out to be one. False when it could not be written. */
    @SuppressLint("UseKtx") // the KTX edit does not say whether it was written
    fun join(from: Int, into: Int): Boolean {
        val moved = load(from)
        if (moved.isEmpty()) return true
        val kept = load(into)
        val edit = prefs.edit()
        moved.forEach { (code, r) ->
            if (r.atMs > (kept[code]?.atMs ?: Long.MIN_VALUE)) edit.putString(under(into, code), "${r.hex}|${r.atMs}|${r.count}")
            edit.remove(under(from, code))
        }
        return edit.commit()
    }

    /** The highest number of a motorcycle that has a set here; 0 with none. */
    fun highest(): Int = prefs.all.keys.maxOfOrNull { it.substringBefore('/', "").toIntOrNull() ?: 0 } ?: 0

    /** Hands the set with no number to the motorcycle [bike], in one writing; not over what it has already. False when it could not be written. */
    @SuppressLint("UseKtx") // the KTX edit does not say whether it was written
    fun adopt(bike: Int): Boolean {
        val loose = load(null)
        if (loose.isEmpty() || load(bike).isNotEmpty()) return true
        val edit = prefs.edit()
        loose.forEach { (code, r) ->
            edit.putString(under(bike, code), "${r.hex}|${r.atMs}|${r.count}")
            edit.remove(code)
        }
        return edit.commit()
    }

    private fun under(bike: Int?, code: String): String = if (bike == null) code else "$bike/$code"

    /** The code in [key], or null when it is not of [bike]. */
    private fun codeOf(key: String, bike: Int?): String? = when {
        bike == null -> key.takeIf { '/' !in it }
        else -> key.removePrefix("$bike/").takeIf { key.startsWith("$bike/") }
    }

    companion object {
        private const val FILE = "dash_readings"

        fun open(context: android.content.Context): DashReadingsStore =
            DashReadingsStore(com.reau.app.data.KeystoreBackedPrefs.open(context.applicationContext, FILE))
    }
}
