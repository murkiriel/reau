package com.reau.app.phone

import android.content.Context
import android.media.AudioManager
import android.os.Build

/**
 * Whether the assistant's voice has a helmet to listen through (the owner's decision of 14/12/2026): a Bluetooth headset microphone, the helmet's intercom (the headset link, SCO, or a BLE
 * headset). Without one the phone's own microphone listens and the wind may disturb it: the rider is told in the settings' line of the voice and in the help, and, in the pod mode only, the ride
 * log says it at each listening. The decisions are pure ([presence], [windWarning], [noticeLine], [afterOpen]) so the JVM tests cover them; [read] is the Android side. Only kinds: never a
 * device's name or address.
 */
object HelmetMic {
    /** What is known of the helmet's headset: there ([HERE]), known not to be there ([NONE]) or not known ([UNKNOWN]: Android 10 and 11 do not list the devices a call can use). */
    enum class Presence { HERE, NONE, UNKNOWN }

    /** AudioDeviceInfo's TYPE_BLUETOOTH_SCO and TYPE_BLE_HEADSET (the last is from Android 12): the kinds of headset that carry a microphone. */
    private const val TYPE_BLUETOOTH_SCO = 7
    private const val TYPE_BLE_HEADSET = 26

    /** The line of the ride log when the voice listens through the phone's own microphone with no headset to be had. */
    const val NO_HELMET_LINE = "microphone: no Bluetooth headset, the phone's own microphone listens (the wind may disturb it)"

    /** Whether one of the audio input kinds [types] is a Bluetooth headset's. */
    fun present(types: Collection<Int>): Boolean = types.any { it == TYPE_BLUETOOTH_SCO || it == TYPE_BLE_HEADSET }

    /** Whether there is a headset of the call link (SCO) among the two lists: the kind that voice recognition opens, a BLE headset needs none. */
    fun needsLink(inputs: Collection<Int>, calls: Collection<Int>?): Boolean = TYPE_BLUETOOTH_SCO in inputs || calls?.contains(TYPE_BLUETOOTH_SCO) == true

    /**
     * What the lists say: a headset in the inputs ([inputs]) or in the devices a call can use ([calls], null where Android does not give that list: before Android 12) is [Presence.HERE]. With
     * none, the answer is [Presence.NONE] only when both lists could be read: a headset that is connected but absent from the inputs alone (what Android 10 and 11 may do) must not be told as
     * "no helmet", so the answer is [Presence.UNKNOWN] there.
     */
    fun presence(inputs: Collection<Int>, calls: Collection<Int>?): Presence = when {
        present(inputs) || (calls != null && present(calls)) -> Presence.HERE
        calls == null -> Presence.UNKNOWN
        else -> Presence.NONE
    }

    /** Whether the settings tell the rider about the wind: the voice is on and it is known that there is no headset to listen through. */
    fun windWarning(geminiOn: Boolean, helmet: Presence): Boolean = geminiOn && helmet == Presence.NONE

    /**
     * The ride log's notice for one listening: [headsetType] is the headset the recorder was pointed at (null: none) and [helmet] what is known of the headsets. A voice that listens through a
     * headset says nothing more; the phone's own microphone with no headset known to be there says [NO_HELMET_LINE]; the phone's own microphone while a headset is there (the headset's choice
     * failed) or when it is not known says nothing here, the line of the route already said which one it was.
     */
    fun noticeLine(headsetType: Int?, helmet: Presence): String? = NO_HELMET_LINE.takeIf { headsetType == null && helmet == Presence.NONE }

    /**
     * What the voice writes after it is up: nothing at all, and no question to Android ([read] is never called), unless the pod mode asked for the notice ([wanted]); the dash's voice writes
     * exactly what it always did.
     */
    fun afterOpen(wanted: Boolean, headsetType: Int?, read: () -> Presence): String? = if (wanted) noticeLine(headsetType, read()) else null

    /** The kinds of the audio inputs and, from Android 12, of the devices Android offers for a call (null before). */
    fun readTypes(context: Context): Pair<List<Int>, List<Int>?> = runCatching {
        val audio = context.getSystemService(AudioManager::class.java)
        val inputs = audio.getDevices(AudioManager.GET_DEVICES_INPUTS).map { it.type }
        val calls = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) audio.availableCommunicationDevices.map { it.type } else null
        inputs to calls
    }.getOrDefault(emptyList<Int>() to null)

    /** What is known of the helmet's headset now; a phone that will not say is [Presence.UNKNOWN]. */
    fun read(context: Context): Presence {
        val (inputs, calls) = readTypes(context)
        return presence(inputs, calls)
    }
}
