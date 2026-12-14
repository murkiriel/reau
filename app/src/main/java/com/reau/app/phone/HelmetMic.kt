package com.reau.app.phone

import android.content.Context
import android.media.AudioManager
import android.os.Build

/**
 * Whether the assistant's voice has a helmet to listen through (the owner's decision of 14/12/2026): a Bluetooth headset microphone, the helmet's intercom (the headset link, SCO, or a BLE
 * headset). Without one the phone's own microphone listens and the wind may disturb it: the rider is told in the settings' line of the voice and in the help, and the ride log says it at
 * each listening. The decision is pure ([present], [windWarning], [noticeLine]) so the JVM tests cover it; [read] is the Android side. Only kinds: never a device's name or address.
 */
object HelmetMic {
    /** AudioDeviceInfo's TYPE_BLUETOOTH_SCO and TYPE_BLE_HEADSET (the last is from Android 12): the kinds of headset that carry a microphone. */
    private const val TYPE_BLUETOOTH_SCO = 7
    private const val TYPE_BLE_HEADSET = 26

    /** The line of the ride log when the voice listens through the phone's own microphone with no headset to be had. */
    const val NO_HELMET_LINE = "microphone: no Bluetooth headset, the phone's own microphone listens (the wind may disturb it)"

    /** Whether one of the audio input kinds [types] is a Bluetooth headset's. */
    fun present(types: Collection<Int>): Boolean = types.any { it == TYPE_BLUETOOTH_SCO || it == TYPE_BLE_HEADSET }

    /** Whether the settings tell the rider about the wind: the voice is on and there is no headset to listen through. */
    fun windWarning(geminiOn: Boolean, helmetMic: Boolean): Boolean = geminiOn && !helmetMic

    /**
     * The ride log's notice for one listening: [headsetType] is the headset the recorder was pointed at (null: none) and [helmetMic] whether Android lists one at all. A voice that listens
     * through a headset says nothing more; the phone's own microphone with no headset in sight says [NO_HELMET_LINE]; the phone's own microphone while a headset is there (the headset's
     * choice failed) says nothing here, the line of the route already said which one it was.
     */
    fun noticeLine(headsetType: Int?, helmetMic: Boolean): String? = NO_HELMET_LINE.takeIf { headsetType == null && !helmetMic }

    /** The kinds of the audio inputs that count: the inputs Android lists and, from Android 12, the devices it offers for a call. */
    fun readTypes(context: Context): List<Int> = runCatching {
        val audio = context.getSystemService(AudioManager::class.java)
        val inputs = audio.getDevices(AudioManager.GET_DEVICES_INPUTS).map { it.type }
        val calls = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) audio.availableCommunicationDevices.map { it.type } else emptyList()
        inputs + calls
    }.getOrDefault(emptyList())

    /** Whether a headset microphone is there now; a phone that will not say counts as none. */
    fun read(context: Context): Boolean = present(readTypes(context))
}
