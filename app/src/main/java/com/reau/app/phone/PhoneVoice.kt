// Written for REau after OpenCfMoto (AGPL-3.0): app/src/main/java/dev/zanderp/opencfmoto/aa/AaMicrophone.kt,
// commit 0abbe2a. Kept: the VOICE_RECOGNITION input at 16 kHz, 16-bit mono, and the
// Bluetooth headset's microphone preferred (setCommunicationDevice on Android 12+, Bluetooth SCO before), let go when
// it closes. Changes: behind VoiceSource; a buffer of a second instead of four chunks; the recorder is also pointed at
// the headset's input (setPreferredDevice), once its link is proven open or, for a BLE one, from the start;
// a recorder that does not start is refused at once instead of reading silence; the headset is asked for and watched
// by HeadsetRoute, which never stops the recording; no change to the service's type here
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
import android.os.SystemClock
import com.reau.app.aa.AaMicrophone
import com.reau.app.aa.VoiceSource
import com.reau.app.settings.HeadsetBook
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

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
    private val headsets = AndroidHeadsetAudio(context, audio)
    private val holds = AtomicInteger()
    @Volatile private var listening: Listening? = null

    /** One listening's recorder and its headset. */
    private class Listening(val record: AudioRecord, val route: HeadsetRoute) : VoiceRecording {
        override fun routedType(): Int? = record.routedDevice?.type

        override fun prefer(input: HeadsetInput?): Boolean = record.setPreferredDevice(input?.device as AudioDeviceInfo?)
    }

    init {
        if (first.compareAndSet(true, false)) runCatching { AndroidVoiceLink.endLeftover(context) }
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
        val route = HeadsetRoute(headsets, holds, memory, clockMs, log)
        val headsetType = route.ask()
        val started = newRecorder()?.let { start(Listening(it, route)) }
        if (started == null) {
            route.close(null) {}
        } else {
            listening = started
            route.opened(headsetType)
            // The measuring line comes after what was always said, and can never keep the voice from opening.
            runCatching { log(CallAudioRoute.microphoneUpLine(clockMs() - beganMs)) }
            if (headsetType == AudioDeviceInfo.TYPE_BLUETOOTH_SCO) runCatching { headsetSeen() }
            // The wind's notice (a phone's own microphone, no helmet): also only a line, never in the way of the voice.
            runCatching { HelmetMic.afterOpen(windNotice, headsetType) { HelmetMic.read(context) }?.let(log) }
        }
        return started != null
    }

    /** For the row and the notice of the headset's permission: REau's screen may never have been open with the headset there. */
    private fun headsetSeen() = HeadsetBook(context.getSharedPreferences(HeadsetBook.PREFS, Context.MODE_PRIVATE)).seen(connected = true)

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

    /** [new] recording, or null (released) if it would not start. */
    private fun start(new: Listening): Listening? {
        new.route.pointAtStart(new)
        runCatching { new.record.startRecording() }
        if (new.record.recordingState == AudioRecord.RECORDSTATE_RECORDING) return new
        log("microphone: the recorder did not start (the microphone busy?)")
        new.record.release()
        return null
    }

    override fun read(into: ShortArray): Int {
        val now = listening ?: return -1
        val n = now.record.read(into, 0, into.size)
        if (n >= 0) now.route.look(now)
        return n
    }

    @Synchronized
    override fun close() {
        val was = listening ?: return
        listening = null
        was.route.close(was) {
            runCatching { was.record.stop() }
            was.record.release()
        }
    }

    private companion object {
        const val CHANNEL = AudioFormat.CHANNEL_IN_MONO
        const val ENCODING = AudioFormat.ENCODING_PCM_16BIT

        /**
         * A second of voice. The looks ([HeadsetRoute.look]) are done on the thread that reads it, and one that opens a link may take some tenths: the
         * voice waits here meanwhile. It delays nothing, for a read comes back as soon as its samples are there.
         */
        const val MIN_CHUNKS = 50

        /** What did not open a headset's link is the phone's: it outlives the connection to Android Auto that this voice is for. */
        val memory = LinkMemory(SystemClock::elapsedRealtime)

        /** No voice was made in this process yet. */
        val first = AtomicBoolean(true)
    }
}
