package com.reau.app.pod

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import androidx.core.content.ContextCompat

/**
 * The phone's Bluetooth switch as the Tripper Pod mode needs it (a debug build's only): whether to ask the rider to turn it on, what Android's state numbers mean, and the system's own window.
 * The deciding parts are pure and tested on the JVM; the reads and the broadcast below are Android's.
 */
object PodBluetooth {
    private const val ANDROID_12 = 31

    /**
     * Whether a Ligar asks Android's window to turn the Bluetooth on: only for a run of the pod mode ([pod]), and only when the phone has a Bluetooth adapter ([adapterPresent]) and it is not on ([enabled]).
     * The dash mode never asks.
     */
    fun askWanted(pod: Boolean, adapterPresent: Boolean, enabled: Boolean): Boolean = pod && adapterPresent && !enabled

    /** Whether Bluetooth is known to be off ([enabled] null: no adapter, so nothing to turn on). */
    fun isOff(enabled: Boolean?): Boolean = enabled == false

    /** Whether Android's window may be opened: from Android 12 it needs the connect permission ([connectGranted]); before, none. */
    fun windowAllowed(sdk: Int, connectGranted: Boolean): Boolean = sdk < ANDROID_12 || connectGranted

    /** What a state of [BluetoothAdapter.ACTION_STATE_CHANGED] says: on only when fully on, off from the moment it starts going down, and nothing while it comes up. */
    fun of(state: Int): Boolean? = when (state) {
        BluetoothAdapter.STATE_ON -> true
        BluetoothAdapter.STATE_OFF, BluetoothAdapter.STATE_TURNING_OFF -> false
        else -> null
    }

    /** Android's window "Allow REau to turn on Bluetooth?". */
    fun requestIntent(): Intent = Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)

    /** Whether the phone's Bluetooth is on; null when the phone has no adapter. Asks Android only, no permission. */
    fun enabledNow(context: Context): Boolean? =
        context.applicationContext.getSystemService(BluetoothManager::class.java)?.adapter?.isEnabled
}

/**
 * Hears the phone's Bluetooth going on or off ([BluetoothAdapter.ACTION_STATE_CHANGED], a broadcast of the system that asks no permission) and tells [changed] on [handler]'s thread. Started and stopped
 * by whoever follows it (the pod mode's sides for the length of a run; the screen while it is started); a second [start] does nothing.
 */
class PodBluetoothWatch(private val context: Context, private val handler: Handler, private val changed: (Boolean) -> Unit) {
    private var receiver: BroadcastReceiver? = null

    fun start() {
        if (receiver != null) return
        val mine = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                PodBluetooth.of(intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR))?.let(changed)
            }
        }
        val registered = runCatching {
            val filter = IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED)
            ContextCompat.registerReceiver(context, mine, filter, null, handler, ContextCompat.RECEIVER_NOT_EXPORTED)
        }
        if (registered.isSuccess) receiver = mine
    }

    fun stop() {
        val mine = receiver ?: return
        receiver = null
        runCatching { context.unregisterReceiver(mine) }
    }
}
