package com.reau.app.phone

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build

/**
 * Something of the phone's that two listenings may hold at once, for a moment (one that closes late, and the next): [take] is done for each, [giveBack] only by the last.
 */
internal class SharedHold(private val take: () -> Unit, private val giveBack: () -> Unit) {
    private var holders = 0

    // Counted before it is taken: one that throws half way is given back like the others.
    @Synchronized
    fun hold() {
        holders++
        take()
    }

    @Synchronized
    fun letGo() {
        if (holders > 0 && --holders == 0) giveBack()
    }
}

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

    // 17, which has no name in this SDK yet.
    override val assistantShutsLink: Boolean get() = Build.VERSION.SDK_INT >= 37

    // Android names the hands-free headset here only with its link open or, where the audio service itself opens it, once the call's audio (this recording's too) goes there.
    override fun callOnHeadset(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && audio.communicationDevice?.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO

    private var silence: AudioTrack? = null

    // Android counts a communication mode owner as active only while it plays or records with that use (checked 6 s on, and whenever anyone's playback changes): the
    // recording is voice recognition, so a track of zeros stands for it. setMode to NORMAL withdraws this app's request alone; a process that dies loses it too.
    private val ownMode = SharedHold(
        take = {
            audio.mode = AudioManager.MODE_IN_COMMUNICATION
            if (silence == null) silence = runCatching { silentTrack() }.getOrNull()
        },
        giveBack = {
            silence?.let { track ->
                runCatching { track.stop() }
                runCatching { track.release() }
            }
            silence = null
            audio.mode = AudioManager.MODE_NORMAL
        },
    )

    override fun takeMode() = ownMode.hold()

    override fun leaveMode() = ownMode.letGo()

    override fun voiceLink(): VoiceLink = AndroidVoiceLink(context)

    private companion object {
        const val SILENCE_RATE = 16_000

        /** Half a second of zeros, looped. */
        fun silentTrack(): AudioTrack {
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
            return runCatching {
                track.write(zeros, 0, zeros.size)
                track.setLoopPoints(0, zeros.size, -1)
                track.play()
                track
            }.onFailure { track.release() }.getOrThrow()
        }
    }
}
