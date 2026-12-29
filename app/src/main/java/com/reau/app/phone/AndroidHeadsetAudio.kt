package com.reau.app.phone

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build

/** [HeadsetAudio] on [AudioManager]: the communication device on Android 12+, Bluetooth SCO before; the audio mode only between [takeMode] and [leaveMode]. */
internal class AndroidHeadsetAudio(private val context: Context, private val audio: AudioManager) : HeadsetAudio {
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

    private var silence: AudioTrack? = null

    // Android counts a communication mode owner as active only while it plays or records with that use (checked 6 s on, and whenever anyone's playback changes): the
    // recording is voice recognition, so a track of zeros stands for it. setMode to NORMAL withdraws this app's request alone; a process that dies loses it too.
    @Synchronized
    override fun takeMode() {
        audio.mode = AudioManager.MODE_IN_COMMUNICATION
        silence = runCatching { silentTrack() }.getOrNull()
    }

    @Synchronized
    override fun leaveMode() {
        silence?.let { track ->
            runCatching { track.stop() }
            track.release()
        }
        silence = null
        audio.mode = AudioManager.MODE_NORMAL
    }

    /** Half a second of zeros, looped. */
    private fun silentTrack(): AudioTrack {
        val zeros = ShortArray(SILENCE_RATE / 2)
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build(),
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(SILENCE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .build(),
            )
            .setTransferMode(AudioTrack.MODE_STATIC)
            .setBufferSizeInBytes(zeros.size * 2)
            .build()
        track.write(zeros, 0, zeros.size)
        track.setLoopPoints(0, zeros.size, -1)
        track.play()
        return track
    }

    override fun voiceLink(): VoiceLink = AndroidVoiceLink(context)

    private companion object {
        const val SILENCE_RATE = 16_000
    }
}
