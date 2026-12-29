package com.reau.app.phone

import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build

/** [HeadsetAudio] on [AudioManager]: the communication device on Android 12+, Bluetooth SCO before. Never the audio mode. */
internal class AndroidHeadsetAudio(private val audio: AudioManager) : HeadsetAudio {
    override val legacy: Boolean get() = Build.VERSION.SDK_INT < Build.VERSION_CODES.S

    override fun headset(): Headset? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        audio.availableCommunicationDevices.firstOrNull { HelmetMic.present(listOf(it.type)) }?.let { Headset(it.type, it.address) }
    } else {
        // A headset's output may be listed while its input is not yet.
        val both = AudioManager.GET_DEVICES_INPUTS or AudioManager.GET_DEVICES_OUTPUTS
        Headset(AudioDeviceInfo.TYPE_BLUETOOTH_SCO, null).takeIf { HelmetMic.present(audio.getDevices(both).map { it.type }) }
    }

    @Suppress("DEPRECATION")
    override fun linkAvailable(): Boolean = audio.isBluetoothScoAvailableOffCall

    override fun request(headset: Headset?): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val kind = audio.availableCommunicationDevices.filter { it.type == headset?.type }
            val device = kind.firstOrNull { it.address == headset?.address } ?: kind.firstOrNull() ?: return false
            return audio.setCommunicationDevice(device)
        }
        @Suppress("DEPRECATION")
        audio.startBluetoothSco()
        return true
    }

    override fun release() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            audio.clearCommunicationDevice()
        } else {
            @Suppress("DEPRECATION")
            audio.stopBluetoothSco()
        }
    }

    override fun inputs(): List<HeadsetInput> = audio.getDevices(AudioManager.GET_DEVICES_INPUTS).map { HeadsetInput(it.type, it.address, it.id, it) }

    override fun mode(): Int = audio.mode
}
