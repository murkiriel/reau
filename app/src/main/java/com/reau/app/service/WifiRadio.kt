package com.reau.app.service

import android.net.wifi.WifiManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The phone's Wi-Fi radio going on or off, from [SystemEvents] (which hears Android's broadcast for as long as the app lives) to the
 * projection that is running (which listens only while it does). One listener at a time, like [com.reau.app.dash.DashSighting]: the projection's
 * machine learns of the radio coming on and tries the dash at once, instead of at the end of its wait. Apart from that listener, [radioOn] keeps the last
 * word for the screens (the main one and the dash's Wi-Fi one), which show the radio being off with the projection stopped as well.
 */
internal object WifiRadio {
    private val lock = Any()
    @Volatile private var current: ((Boolean) -> Unit)? = null

    private val radio = MutableStateFlow<Boolean?>(null)

    /** Whether the radio is on as last heard or read; null until either. Its own flow, apart from the projection's [listener] (one owner). */
    val radioOn: StateFlow<Boolean?> = radio.asStateFlow()

    var listener: ((Boolean) -> Unit)?
        get() = current
        set(value) {
            synchronized(lock) { current = value }
        }

    /** Gives the listener back, but only if it is still [mine]: a projection going away late does not take the next one's. */
    fun release(mine: (Boolean) -> Unit) {
        synchronized(lock) { if (current === mine) current = null }
    }

    // How many times the radio has come on again after going off, by Android's broadcast alone.
    private val returns = MutableStateFlow(0)
    private var off = false

    /** The radio is now [on] (null: a state that says nothing yet, such as "enabling"). */
    fun heard(on: Boolean?) {
        if (on == null) return
        radio.value = on
        listener?.invoke(on)
        if (on && off) returns.value++
        off = !on
    }

    /** Waits for [ms], or only until the radio, once off, is on again. */
    suspend fun pause(ms: Long) {
        val before = returns.value
        withTimeoutOrNull(ms) { returns.first { it != before } }
    }

    /**
     * The radio as the screen read it from Android ([WifiManager.isWifiEnabled]) on coming back to the front: the switch in the quick settings does not pause
     * the screen and a frozen app may miss the broadcast. Only the screens' flow is told: the projection's listener hears the broadcast alone.
     */
    fun read(on: Boolean) {
        radio.value = on
    }

    /**
     * What the screen reads from [WifiManager.getWifiState] when it comes back: on while enabled and also while it is coming up (back from Android's Wi-Fi panel the radio
     * is still enabling for a second or two, and the card must not stay up for it); off when disabled, disabling or unknown.
     */
    fun readOn(state: Int): Boolean = state == WifiManager.WIFI_STATE_ENABLED || state == WifiManager.WIFI_STATE_ENABLING

    /**
     * What a `wifi_state` of [WifiManager.WIFI_STATE_CHANGED_ACTION] says: on only when enabled, off from the moment it starts going down, and nothing
     * while it is coming up or unknown (the enabled that follows says it).
     */
    fun of(state: Int): Boolean? = when (state) {
        WifiManager.WIFI_STATE_ENABLED -> true
        WifiManager.WIFI_STATE_DISABLED, WifiManager.WIFI_STATE_DISABLING -> false
        else -> null
    }
}
