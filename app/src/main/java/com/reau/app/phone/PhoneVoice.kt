// Written for REau after OpenCfMoto (AGPL-3.0): app/src/main/java/dev/zanderp/opencfmoto/aa/AaMicrophone.kt,
// commit 0abbe2a. Kept: the VOICE_RECOGNITION input at 16 kHz, 16-bit mono, a buffer of at least four chunks, and the
// Bluetooth headset's microphone preferred (setCommunicationDevice on Android 12+, Bluetooth SCO before), let go when
// it closes. Changes: behind VoiceSource; the recorder is also pointed at the headset's input (setPreferredDevice);
// a recorder that does not start is refused at once instead of reading silence; the microphone the recording really gets
// is watched and the headset asked for once more if it is not the one (MicRouteWatch); no change to the service's type here
// (the projection asks for the microphone type when it starts, ForegroundTypes).
package com.reau.app.phone

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.SystemClock
import com.reau.app.aa.AaMicrophone
import com.reau.app.aa.VoiceSource

/**
 * The rider's voice for Gemini: the Bluetooth headset's microphone (the helmet's intercom) when one is connected, else
 * the phone's own.
 */
class PhoneVoice(
    private val context: Context,
    private val clockMs: () -> Long = SystemClock::elapsedRealtime,
    /** The pod mode's wind notice ([HelmetMic.NO_HELMET_LINE]) in the ride log; off (the dash mode's voice writes what it always did and asks Android nothing more). */
    private val windNotice: Boolean = false,
    private val log: (String) -> Unit,
) : VoiceSource {
    private val audio = context.getSystemService(AudioManager::class.java)
    @Volatile private var recorder: AudioRecord? = null
    private var routed = false
    private var routedAtMs = 0L

    /** The headset asked for in this listening ([device] null below Android 12, where there is only the link to ask for); [accepted] is Android's answer. */
    private class Asked(val device: AudioDeviceInfo?, val type: Int, var accepted: Boolean)
    private var asked: Asked? = null
    @Volatile private var watch: MicRouteWatch? = null

    private val recording = object : MicRouteWatch.Recording {
        override fun routedType(): Int? = recorder?.routedDevice?.type

        override fun askAgain() = askOnceMore()
    }

    fun permitted(): Boolean = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    // The permission is checked first: without it, open() refuses and Android Auto is told the microphone failed.
    @Synchronized
    override fun open(): Boolean {
        if (!permitted()) {
            log("microphone: no permission to record, Gemini cannot hear")
            return false
        }
        val beganMs = clockMs()
        asked = null
        val headset = preferHeadset()
        val started = newRecorder()?.let { start(it, asked) }
        if (started == null) {
            releaseHeadset()
        } else {
            recorder = started
            // With no headset to ask for, the line that was always said; with one, what was asked, and the watch says what took.
            val wanted = asked
            if (wanted == null) {
                log(CallAudioRoute.microphoneLine(headset?.type))
            } else {
                log(CallAudioRoute.askedLine(wanted.type, wanted.accepted))
            }
            watch = wanted?.let { MicRouteWatch(it.type, beganMs, clockMs, recording, log) }
            // The measuring line comes after what was always said, and can never keep the voice from opening.
            runCatching { log(CallAudioRoute.microphoneUpLine(clockMs() - beganMs)) }
            // The wind's notice (a phone's own microphone, no helmet): also only a line, never in the way of the voice.
            runCatching { HelmetMic.afterOpen(windNotice, headset?.type) { HelmetMic.read(context) }?.let(log) }
        }
        return started != null
    }

    /** A recorder ready to start, or null (released) if Android would not make one. */
    @SuppressLint("MissingPermission") // open() checked it
    private fun newRecorder(): AudioRecord? {
        val min = AudioRecord.getMinBufferSize(AaMicrophone.SAMPLE_RATE, CHANNEL, ENCODING)
        val size = maxOf(min, AaMicrophone.CHUNK_SAMPLES * 2 * MIN_CHUNKS)
        val r = runCatching { AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, AaMicrophone.SAMPLE_RATE, CHANNEL, ENCODING, size) }
            .onFailure { log("microphone: the recorder could not be made: $it") }
            .getOrNull()
        if (r != null && r.state != AudioRecord.STATE_INITIALIZED) r.release()
        return r?.takeIf { it.state == AudioRecord.STATE_INITIALIZED }
    }

    /** [r] pointed at the headset's input and recording, or null (released) if it would not start. */
    private fun start(r: AudioRecord, wanted: Asked?): AudioRecord? {
        wanted?.takeIf { it.accepted }?.let { w -> runCatching { inputOf(w)?.let { r.preferredDevice = it } } }
        runCatching { r.startRecording() }
        if (r.recordingState == AudioRecord.RECORDSTATE_RECORDING) return r
        log("microphone: the recorder did not start (the microphone busy?)")
        r.release()
        return null
    }

    override fun read(into: ShortArray): Int {
        val n = recorder?.read(into, 0, into.size) ?: -1
        // Under close()'s lock: a second request never restarts a recorder that is being let go.
        if (n >= 0 && watch != null) synchronized(this) { watch?.check() }
        return n
    }

    /** The second and last request, on the reading thread: the headset asked for again and the same recorder restarted on it. */
    private fun askOnceMore() {
        val r = recorder ?: return
        val wanted = asked ?: return
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val devices = audio.availableCommunicationDevices
                val kind = devices.filter { it.type == wanted.type }
                val device = kind.firstOrNull { it.address == wanted.device?.address } ?: kind.firstOrNull()
                if (device != null) {
                    wanted.accepted = audio.setCommunicationDevice(device)
                    routed = routed || wanted.accepted
                }
            } else {
                @Suppress("DEPRECATION")
                audio.stopBluetoothSco()
                @Suppress("DEPRECATION")
                audio.startBluetoothSco()
            }
        }.onFailure { log("microphone: the headset could not be chosen ($it), the phone's own microphone goes") }
        runCatching { r.stop() }
        // A recorder that will not restart is replaced by a plain one: the voice never ends up mute for having asked.
        if (start(r, wanted) == null) recorder = newRecorder()?.let { start(it, null) }
    }

    @Synchronized
    override fun close() {
        watch?.let { w -> runCatching { w.closed() } }
        watch = null
        asked = null
        recorder?.let { r ->
            runCatching { r.stop() }
            r.release()
        }
        recorder = null
        releaseHeadset()
    }

    /** The headset for the voice, if one is connected; null for the phone's own microphone. */
    private fun preferHeadset(): AudioDeviceInfo? = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val headset = audio.availableCommunicationDevices.firstOrNull {
                it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO || it.type == AudioDeviceInfo.TYPE_BLE_HEADSET
            }
            routedAtMs = clockMs()
            if (headset != null) {
                val wanted = Asked(headset, headset.type, accepted = false)
                asked = wanted
                routed = audio.setCommunicationDevice(headset)
                wanted.accepted = routed
            }
            headset?.takeIf { routed }
        } else {
            @Suppress("DEPRECATION")
            if (audio.isBluetoothScoAvailableOffCall) {
                routedAtMs = clockMs()
                audio.startBluetoothSco()
                routed = true
                // The link is asked for whether or not there is a headset (as before); only with one there is something to watch.
                // A headset's output may be listed while its input is not yet.
                val both = AudioManager.GET_DEVICES_INPUTS or AudioManager.GET_DEVICES_OUTPUTS
                val there = runCatching { HelmetMic.present(audio.getDevices(both).map { it.type }) }
                if (there.getOrDefault(false)) asked = Asked(null, AudioDeviceInfo.TYPE_BLUETOOTH_SCO, accepted = true)
            }
            null
        }
    }.onFailure { log("microphone: the headset could not be chosen ($it), the phone's own microphone goes") }.getOrNull()

    /** The input side of the asked headset (its microphone), to point the recorder at. */
    private fun inputOf(wanted: Asked): AudioDeviceInfo? {
        val inputs = audio.getDevices(AudioManager.GET_DEVICES_INPUTS)
        val index = MicRouteWatch.pickInput(inputs.map { it.type to it.address }, wanted.type, wanted.device?.address)
        return index?.let { inputs[it] }
    }

    private fun releaseHeadset() {
        if (!routed) return
        routed = false
        val heldMs = clockMs() - routedAtMs
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                audio.clearCommunicationDevice()
            } else {
                @Suppress("DEPRECATION")
                audio.stopBluetoothSco()
            }
        }
        // The measuring line comes after the link is let go, and can never keep it held.
        runCatching { log(CallAudioRoute.headsetHeldLine(heldMs)) }
    }

    private companion object {
        const val CHANNEL = AudioFormat.CHANNEL_IN_MONO
        const val ENCODING = AudioFormat.ENCODING_PCM_16BIT
        const val MIN_CHUNKS = 4
    }
}
