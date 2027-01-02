package com.reau.app.util

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import androidx.core.content.ContextCompat

/**
 * Hears [action], a broadcast that only Android may send: the unlock ([Intent.ACTION_USER_PRESENT]) and the Bluetooth's state. The unlock comes from the lock screen, which is not the core of Android, and to a receiver that
 * is not exported it never comes; the Bluetooth's state may come from either. Exported, no other app can send them, for the system refuses it. Nothing but such an action goes here. [handler] is the thread that hears it,
 * the main one with none.
 */
internal fun hearFromAndroid(context: Context, receiver: BroadcastReceiver, action: String, handler: Handler? = null) {
    require(action in FROM_ANDROID_ALONE) { "$action is not known to be Android's alone" }
    ContextCompat.registerReceiver(context, receiver, IntentFilter(action), null, handler, ContextCompat.RECEIVER_EXPORTED)
}

/** The actions that [hearFromAndroid] takes: protected broadcasts, each. */
internal val FROM_ANDROID_ALONE = setOf(Intent.ACTION_USER_PRESENT, android.bluetooth.BluetoothAdapter.ACTION_STATE_CHANGED)
