package com.reau.app.dash

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import com.reau.app.data.KeystoreBackedPrefs

/**
 * Which dash this phone talks to: its Wi-Fi name and password, kept on the device.
 *
 * Every dash is an access point named `RE_…` (e.g. `RE_AB12_345678`) with the panel's default passphrase
 * `12345678`, so out of the box the app can look for a dash by [ssidPrefix] and the rider picks theirs in the
 * system dialog once. The exact name is then remembered in [ssid]: the dash checks it inside the encrypted
 * handshake ([DashAuth]), and Android 13+ hides the name of the connected network, so it has to be known up front.
 *
 * Give it [open]'s store: the name and the password identify one rider's bike and are encrypted at rest.
 */
class DashPairing(private val prefs: SharedPreferences) : JoinMemory {

    /** Broadest match across dash variants; rider-overridable. Never blank: that would match any network. */
    var ssidPrefix: String
        get() = prefs.getString(KEY_PREFIX, null).orDefault(DEFAULT_PREFIX)
        set(v) = prefs.edit { putString(KEY_PREFIX, v.trim()) }

    /** The exact name once learned or typed in. Empty = not known yet, discover by prefix. */
    var ssid: String
        get() = prefs.getString(KEY_SSID, null).orEmpty()
        set(v) = prefs.edit { putString(KEY_SSID, v.trim()) }

    /** A name is kept and cannot be read now (the Keystore): not the same as none. */
    val ssidUnreadable: Boolean get() = prefs.contains(KEY_SSID) && prefs.getString(KEY_SSID, null) == null

    /** The same for the password, which reads as [DEFAULT_PASSWORD] then. */
    val passwordUnreadable: Boolean get() = prefs.contains(KEY_PASSWORD) && prefs.getString(KEY_PASSWORD, null) == null

    /** Kept exactly as typed: a passphrase may begin or end with a space. */
    var password: String
        get() = prefs.getString(KEY_PASSWORD, null).let { if (it.isNullOrEmpty()) DEFAULT_PASSWORD else it }
        set(v) = prefs.edit { putString(KEY_PASSWORD, v) }

    /**
     * The name of the dash network this phone last joined from REau, or empty if it never has. Android asks the rider
     * once, in its own dialog, whether the app may join that network; having joined it is the sign that the question was
     * answered (see [DashJoin]). Kept apart from [ssid]: a name learned from the Wi-Fi list, or typed, was never approved.
     */
    override var joinedSsid: String
        get() = prefs.getString(KEY_JOINED, null).orEmpty()
        set(v) = prefs.edit {
            val names = (listOf(v.trim()) + joinedSsids).filter { it.isNotBlank() }.distinct().take(MAX_JOINED)
            putString(KEY_JOINED_ALL, names.joinToString("\n"))
            putString(KEY_JOINED, v.trim())
        }

    /** Two bikes on one phone: the dash joined before the last one is still one Android lets REau join. An install from before the list has [joinedSsid] alone. */
    override val joinedSsids: List<String>
        get() = (prefs.getString(KEY_JOINED_ALL, null).orEmpty().split('\n') + joinedSsid).filter { it.isNotBlank() }.distinct()

    /** Kept when the dash is forgotten: it is a fact of the phone, not of one dash. */
    override var joinsHeard: Boolean
        get() = prefs.getBoolean(KEY_JOINS_HEARD, false)
        set(v) = prefs.edit { putBoolean(KEY_JOINS_HEARD, v) }

    /** Forgotten with the dash: a fingerprint is enough to tell one bike from another. */
    override var joinedPoints: List<Int>
        get() = prefs.getString(KEY_JOINED_POINTS, null).orEmpty().split('\n').mapNotNull { it.toIntOrNull() }
        set(v) = prefs.edit { putString(KEY_JOINED_POINTS, v.joinToString("\n")) }

    /** Kept when the dash is forgotten: the window is Android's. */
    override var windowLeft: Boolean
        get() = prefs.getBoolean(KEY_WINDOW_LEFT, false)
        set(v) = prefs.edit { putBoolean(KEY_WINDOW_LEFT, v) }

    /**
     * Runs [onChange] each time a value of the pairing is written, by whoever writes it: the settings screen, the search that learns the name, or the projection's service
     * when the dash joins (`DashLinkUp.report` remembers the name and the join there, with the screen open on the main screen: 01/12/2026, "Nenhum painel conhecido" with the
     * projection already "Pronto"). May be called from any thread. Returns what ends the watch; the caller keeps the object for as long as it listens.
     */
    fun watch(onChange: () -> Unit): AutoCloseable {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key -> if (key == null || key in KEYS) onChange() }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        return AutoCloseable { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }

    /** Reads (and so decrypts and keeps) every value: called off the main thread at the start, so the screen's first reads cost nothing. */
    fun warm(): Int = prefs.all.size

    /** True until a specific dash has been identified. */
    val needsDiscovery: Boolean get() = ssid.isBlank()

    /**
     * Drops the remembered dash and the memory of having joined it; the prefix and the password stay, so the next one
     * is found the same way ("Esquecer o painel").
     */
    fun forget() = prefs.edit {
        remove(KEY_SSID)
        remove(KEY_JOINED)
        remove(KEY_JOINED_ALL)
        remove(KEY_JOINED_POINTS)
    }

    /**
     * Another dash of the rider's in the place of this one, in one writing: all of it goes, or none. [joined]: the phone joined its Wi-Fi from REau, and [points] are what [joinedPoints] was then. With no [name] there is none,
     * as after [forget], and the next one is looked for with the panel's own password. What is the phone's stays. False when it did not go to the disk.
     */
    @SuppressLint("ApplySharedPref", "UseKtx") // what is written is asked whether it was: the KTX edit does not say
    fun swap(name: String, password: String = "", joined: Boolean = false, points: List<Int> = emptyList()): Boolean {
        val approved = if (joined) name else ""
        val edit = prefs.edit()
        for ((key, value) in listOf(
            KEY_SSID to name, KEY_PASSWORD to password, KEY_JOINED to approved, KEY_JOINED_ALL to approved, KEY_JOINED_POINTS to points.joinToString("\n"),
        )) if (value.isEmpty()) edit.remove(key) else edit.putString(key, value)
        return edit.commit()
    }

    /** [name] is no dash of the rider's any more: it is not among the ones joined, whichever is the one remembered. False when that did not go to the disk. */
    @SuppressLint("ApplySharedPref", "UseKtx") // what is written is asked whether it was: the KTX edit does not say
    fun unjoin(name: String): Boolean {
        if (name !in joinedSsids) return true
        val edit = prefs.edit().putString(KEY_JOINED_ALL, (joinedSsids - name).joinToString("\n"))
        if (joinedSsid == name) edit.remove(KEY_JOINED).remove(KEY_JOINED_POINTS)
        return edit.commit()
    }

    private fun String?.orDefault(default: String): String = if (isNullOrBlank()) default else this

    companion object {
        const val DEFAULT_PREFIX = "RE_"
        const val DEFAULT_PASSWORD = "12345678"
        private const val FILE = "dash_pairing"
        private const val KEY_PREFIX = "ssid_prefix"
        private const val KEY_SSID = "ssid"
        private const val KEY_PASSWORD = "password"
        private const val KEY_JOINED = "joined_ssid"
        private const val KEY_JOINED_ALL = "joined_ssids"
        private const val KEY_JOINS_HEARD = "joins_heard"
        private const val KEY_JOINED_POINTS = "joined_points"
        private const val KEY_WINDOW_LEFT = "window_left"

        /** The names [joinedSsids] keeps. */
        const val MAX_JOINED = 4
        private val KEYS = setOf(KEY_PREFIX, KEY_SSID, KEY_PASSWORD, KEY_JOINED)

        private val shared = com.reau.app.util.Once<DashPairing>()

        /**
         * The pairing of this install, in a preferences file whose values are encrypted under an Android Keystore key. One for the
         * process: each `open` used to make a store of its own, with its own cipher and its own cache of what it had decrypted, and the
         * main screen opened it on the main thread at every resume, at the first draw, at every reload and at the tap on Ligar.
         */
        fun open(context: Context): DashPairing = shared.get { DashPairing(KeystoreBackedPrefs.open(context.applicationContext, FILE)) }

        /** Test-only: the next [open] makes a new one. */
        internal fun testOnlyForget() = shared.forget()
    }
}
