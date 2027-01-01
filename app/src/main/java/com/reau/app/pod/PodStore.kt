package com.reau.app.pod

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import com.reau.app.data.KeystoreBackedPrefs

/**
 * What the app keeps of the pod it was last connected to: its Bluetooth address, and whether the pod took the app's PIN (so the next connection resumes instead of
 * asking for it). The pod's clock is set in the phone's own format ([PodClockFormat.ofPhone]): there is no other source of it. The address identifies one pod, so it is kept in the encrypted preferences (as the dash's
 * Wi-Fi name is), never leaves the phone and never goes to a log, a registry or a shared file: [describe] is what a line may say. [onKept] is told whether a pod is kept, when the store opens
 * and at each change (the screen "Dados da moto" follows it). The PIN is not kept: the pod shows it again at each new pairing.
 */
class PodStore(private val prefs: SharedPreferences, private val onKept: (Boolean) -> Unit = {}) {
    init {
        onKept(hasPod)
    }

    /** The address of the last pod found, or null when there is none (or what is kept is not an address). */
    val address: String?
        get() = prefs.getString(KEY_ADDRESS, null)?.takeIf { isAddress(it) }

    /** An address is kept and cannot be read now (the Keystore): not the same as none. */
    val addressUnreadable: Boolean get() = prefs.contains(KEY_ADDRESS) && prefs.getString(KEY_ADDRESS, null) == null

    /** Whether the pod at [address] took the PIN: only then is the connection a resumed one (`21 00`) and not a new one (`21 01`). */
    val paired: Boolean
        get() = address != null && prefs.getBoolean(KEY_PAIRED, false)

    /** Whether a pod is kept. */
    val hasPod: Boolean get() = address != null

    /** Keeps [found] as the pod; another address than the one kept is another pod, so it starts as not paired. A value that is not an address is ignored. */
    fun remember(found: String) {
        val clean = found.uppercase()
        if (!isAddress(clean) || clean == address) return
        prefs.edit {
            putString(KEY_ADDRESS, clean)
            putBoolean(KEY_PAIRED, false)
        }
        onKept(true)
    }

    /** The pod took the PIN. */
    fun markPaired() {
        if (address != null) prefs.edit { putBoolean(KEY_PAIRED, true) }
    }

    /** Forgets the pod (its address and that it was paired). */
    fun forget() {
        prefs.edit {
            remove(KEY_ADDRESS)
            remove(KEY_PAIRED)
        }
        onKept(false)
    }

    /** Another pod of the rider's in the place of this one, in one writing, with whether it took the PIN; null: none, as after [forget]. False when it did not go to the disk. */
    @SuppressLint("ApplySharedPref", "UseKtx") // what is written is asked whether it was: the KTX edit does not say
    fun swap(address: String?, paired: Boolean): Boolean {
        val edit = prefs.edit()
        if (address == null) edit.remove(KEY_ADDRESS).remove(KEY_PAIRED) else edit.putString(KEY_ADDRESS, address).putBoolean(KEY_PAIRED, paired)
        return edit.commit().also { onKept(hasPod) }
    }

    /** What a log line or a screen may say of the pod: never the address. */
    fun describe(): String = when {
        address == null -> "no pod known"
        paired -> "a pod (paired)"
        else -> "a pod (not paired)"
    }

    companion object {
        private const val FILE = "pod_link"
        private const val KEY_ADDRESS = "address"
        private const val KEY_PAIRED = "paired"
        private val ADDRESS = Regex("([0-9A-F]{2}:){5}[0-9A-F]{2}")

        /** Whether [text] is a Bluetooth address (six pairs of capital hexadecimal digits). */
        internal fun isAddress(text: String): Boolean = ADDRESS.matches(text)

        private val shared = com.reau.app.util.Once<PodStore>()

        /** The store of this install, in a preferences file whose values are encrypted under an Android Keystore key. */
        fun open(context: Context): PodStore = shared.get { PodStore(KeystoreBackedPrefs.open(context.applicationContext, FILE), PodReadings.shared::setSaved) }
    }
}
