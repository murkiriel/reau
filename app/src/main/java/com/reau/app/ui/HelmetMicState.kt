package com.reau.app.ui

import android.Manifest
import android.content.pm.PackageManager
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.reau.app.R
import com.reau.app.phone.HelmetMic

/**
 * The words under the assistant's voice switch ([voiceRows]): with the switch on and no microphone permission, that the permission is missing (it comes first: nothing is heard without it,
 * whatever the helmet); then, with the switch on and no Bluetooth headset known to be there, the wind's notice ([HelmetMic.windWarning], the owner's decision of 14/12/2026); otherwise the
 * line it always had. Pure, so the JVM tests cover it.
 */
internal fun voiceSub(geminiOn: Boolean, helmet: HelmetMic.Presence, microphoneGranted: Boolean = true): Int = when {
    geminiOn && !microphoneGranted -> R.string.voice_gemini_sub_no_permission
    HelmetMic.windWarning(geminiOn, helmet) -> R.string.voice_gemini_sub_no_helmet
    else -> R.string.voice_gemini_sub
}

/**
 * Whether a Bluetooth headset microphone is there, followed while the screen is on (a helmet coming or going changes the line at once). Only the audio manager's device callback, which asks no
 * permission; a phone that will not say, and Android 10 and 11 where the devices of a call are not listed, are "not known" (no notice).
 */
@Composable
internal fun rememberHelmetMic(): HelmetMic.Presence {
    val context = LocalContext.current
    var present by remember { mutableStateOf(HelmetMic.read(context)) }
    DisposableEffect(context) {
        val audio = context.getSystemService(AudioManager::class.java)
        val callback = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) {
                present = HelmetMic.read(context)
            }

            override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) {
                present = HelmetMic.read(context)
            }
        }
        val registered = runCatching { audio.registerAudioDeviceCallback(callback, Handler(Looper.getMainLooper())) }.isSuccess
        onDispose { if (registered) runCatching { audio.unregisterAudioDeviceCallback(callback) } }
    }
    return present
}

/**
 * Whether the microphone permission is granted, read again at each return to the screen (the rider answers Android's question, or goes to its settings page, and comes back).
 */
@Composable
internal fun rememberMicrophoneGranted(): Boolean {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    fun now() = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    var granted by remember { mutableStateOf(now()) }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) granted = now() }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    return granted
}
