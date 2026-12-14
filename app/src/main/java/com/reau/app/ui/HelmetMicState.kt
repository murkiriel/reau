package com.reau.app.ui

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
import com.reau.app.R
import com.reau.app.phone.HelmetMic

/**
 * The words under the assistant's voice switch ([voiceRows]): with the switch on and no Bluetooth headset to listen through, the wind's notice ([HelmetMic.windWarning], the owner's
 * decision of 14/12/2026); otherwise the line it always had. Pure, so the JVM tests cover it.
 */
internal fun voiceSub(geminiOn: Boolean, helmetMic: Boolean): Int =
    if (HelmetMic.windWarning(geminiOn, helmetMic)) R.string.voice_gemini_sub_no_helmet else R.string.voice_gemini_sub

/**
 * Whether a Bluetooth headset microphone is there, followed while the screen is on (a helmet coming or going changes the line at once). Only the audio manager's device callback, which asks no
 * permission; a phone that will not say counts as none.
 */
@Composable
internal fun rememberHelmetMic(): Boolean {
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
