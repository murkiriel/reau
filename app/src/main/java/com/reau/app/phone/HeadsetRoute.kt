package com.reau.app.phone

import android.media.AudioDeviceInfo
import java.util.concurrent.atomic.AtomicInteger

/** A headset the voice can ask for. Below Android 12 there is no device to name, only the link: [address] null. */
internal data class Headset(val type: Int, val address: String?)

/** An input of the phone; [id] tells one that came later from one already pointed at, [device] is Android's own object. */
internal data class HeadsetInput(val type: Int, val address: String, val id: Int, val device: Any? = null)

/** Android's audio service, as far as the headset goes ([AndroidHeadsetAudio]). */
internal interface HeadsetAudio {
    /** Below Android 12: the headset link is asked for, not a device. */
    val legacy: Boolean

    /** The headset with a microphone that is connected, or null. */
    fun headset(): Headset?

    /** Below Android 12: whether the link may be asked for outside a call. */
    fun linkAvailable(): Boolean

    /** Asks for [headset] (null: the link alone, below Android 12); false if Android refuses. */
    fun request(headset: Headset?): Boolean

    fun release()

    fun inputs(): List<HeadsetInput>

    fun mode(): Int

    /** From Android 17 an assistant's mode shuts the link a request is opening, and keeps it shut: waiting for it is only time lost. */
    val assistantShutsLink: Boolean

    /** Whether Android has the call's audio on the hands-free headset now, which it says only of one whose link is open. */
    fun callOnHeadset(): Boolean

    /** REau as the owner of the audio mode, in communication mode with a silent track of that use, until [leaveMode]. */
    fun takeMode()

    /** Gives back what [takeMode] took, once for each: with the last, the mode is the others' again. */
    fun leaveMode()

    /** A new hands-free profile for one listening. */
    fun voiceLink(): VoiceLink
}

/** The live recording, as far as its route goes. */
internal interface VoiceRecording {
    /** The kind of the microphone it records from; null when Android does not say. */
    fun routedType(): Int?

    /** Points it at [input] without stopping it, or at none (Android chooses again); false if Android will not. */
    fun prefer(input: HeadsetInput?): Boolean
}

/**
 * The headset's microphone for one listening: asked for when it opens, watched between the reads, let go when it closes.
 *
 * Asking is only asking: the link takes a moment to come up, and the request may be refused, or accepted and ignored. For [WATCH_MS], every [EVERY_MS], the watch looks which
 * microphone the recording really gets and whether the link is open ([VoiceLinkWatch], which may open it a second way); a request that was refused is made once more after
 * [AGAIN_MS]. The live recorder is pointed at the headset's input only while the link is proven open (a shut link may be silent), and only if it is still elsewhere a look
 * later (Android moves it by itself, and pointing makes Android start the recording over); it is pointed at none again as soon as that proof is gone. Without proof, or below
 * Android 12, it is never pointed and Android routes it as it will, the phone's own microphone at worst. The recorder is never stopped, restarted or swapped here, and the
 * headset is never let go before the close: the voice runs from the start without a gap.
 *
 * A BLE headset has no such link: it opens with the recording. Android takes a voice recognition recording to it only when pointed, so one that accepted is pointed at before
 * the recording starts ([pointAtStart]), as the voice always did.
 *
 * [close] may come from another thread than the reads. Its lock only guards flags: no call to Android is made under it, and it never waits for a look; a look that is under
 * way releases the recorder and the profile itself when it ends, and a request accepted after the close is let go. [holds] counts the listenings that hold the headset.
 *
 * The audio mode is touched only by [VoiceLinkWatch], when an assistant's mode keeps the request from being obeyed, and given back on every way out.
 *
 * With no headset nothing is watched and the lines are the ones the voice always wrote. Only kinds and numbers reach the log.
 */
internal class HeadsetRoute(
    private val audio: HeadsetAudio,
    private val holds: AtomicInteger,
    private val memory: LinkMemory,
    private val clockMs: () -> Long,
    private val log: (String) -> Unit,
) {
    private var headset: Headset? = null
    private var accepted = false
    private var askedAtMs = 0L
    private var held = false
    private var opened = false
    private var link: VoiceLinkWatch? = null

    // Guarded by this object's lock.
    private var closed = false
    private var looking = false
    private var releaseLater: (() -> Unit)? = null

    // The reading thread's own, but for the close's last look, which only comes when no look is under way.
    private var lookedAtMs: Long? = null
    private var askedAgain = false
    @Volatile private var pointedId: Int? = null
    @Volatile private var routed: Int? = null
    private var openBefore = false
    private var took = false
    private var unsaidSaid = false

    /** Asks for the headset; the kind of the one Android 12+ accepted, else null. */
    fun ask(): Int? = runCatching {
        if (!audio.legacy) {
            val found = audio.headset()
            askedAtMs = clockMs()
            if (found != null) {
                headset = found
                accepted = request(found)
                // Only the hands-free link has a profile to watch it by.
                if (found.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO) {
                    link = runCatching { VoiceLinkWatch(audio, audio.voiceLink(), memory, ::asked, log) }.getOrNull()
                }
            }
            found?.type?.takeIf { accepted }
        } else {
            if (audio.linkAvailable()) {
                askedAtMs = clockMs()
                request(null)
                // The link is asked for with or without a headset (as before); only with one there is something to watch.
                headset = runCatching { audio.headset() }.getOrNull()
                accepted = headset != null
            }
            null
        }
    }.onFailure { log("microphone: the headset could not be chosen ($it), the phone's own microphone goes") }.getOrNull()

    /** Before the recording starts, where it costs nothing: only a BLE headset that accepted. */
    fun pointAtStart(recording: VoiceRecording) {
        if (ble) point(recording)
    }

    /** The recording is up: what was asked, or with no headset the line that was always said. */
    fun opened(headsetType: Int?) {
        opened = true
        val wanted = headset
        if (wanted == null) {
            log(CallAudioRoute.microphoneLine(headsetType))
        } else {
            log("microphone: asked for a Bluetooth headset (${CallAudioRoute.deviceName(wanted.type)}), the request was $answer; $mode")
        }
    }

    /** One look, after a read: cheap, spaced, and over after [WATCH_MS]. */
    fun look(recording: VoiceRecording) {
        val wanted = headset ?: return
        val now = clockMs()
        // Past the watch, only a recorder pointed at the link, or a link still awaited, is looked after.
        val after = pointedId != null || link?.pending == true
        synchronized(this) {
            val last = lookedAtMs
            if (closed || (now - askedAtMs > WATCH_MS && !after)) return
            if (last != null && now - last < EVERY_MS) return
            lookedAtMs = now
            looking = true
        }
        try {
            follow(recording, wanted)
        } finally {
            val late = synchronized(this) {
                looking = false
                releaseLater.also { releaseLater = null }
            }
            late?.invoke()
        }
    }

    /** What one look does: where it records, the second request, the link, and where the recorder points. */
    private fun follow(recording: VoiceRecording, wanted: Headset) {
        val onHeadset = note(recording)?.let { isHeadset(it) }
        if (!accepted && !askedAgain && since >= AGAIN_MS) {
            askedAgain = true
            accepted = asked(wanted)
            log("microphone: asked for the headset again after $since ms, the request was $answer")
        }
        val open = if (ble) true else link?.look(wanted, accepted, since, runCatching { audio.mode() }.getOrDefault(0), onHeadset == true)
        if (!synchronized(this) { closed }) {
            if (open == true && openBefore && onHeadset == false) point(recording)
            if (open != true && pointedId != null && runCatching { recording.prefer(null) }.getOrDefault(false)) {
                pointedId = null
                log("microphone: the link is ${if (open == false) "shut" else "no longer seen open"}, the recorder is no longer pointed, after $since ms")
            }
        }
        openBefore = open == true
    }

    /** The listening ends (or never began): [releaseRecorder] now, or by the look that is under way; then the headset is let go. */
    fun close(recording: VoiceRecording?, releaseRecorder: () -> Unit) {
        val busy = synchronized(this) {
            closed = true
            if (looking) {
                releaseLater = {
                    releaseRecorder()
                    link?.dispose()
                }
            }
            looking
        }
        if (opened && headset != null) {
            if (!busy && recording != null) note(recording)
            val on = routed?.let { CallAudioRoute.deviceName(it) } ?: "a microphone that was not said"
            val never = if (took) "" else ", the headset never took"
            val how = link?.let { "; ${it.summary}" }.orEmpty()
            log("microphone: closed after $since ms, recording on $on$never$how; $mode")
        }
        // Voice recognition first, the headset's request after it.
        link?.end(since)
        if (!busy) {
            releaseRecorder()
            link?.dispose()
        }
        if (!synchronized(this) { held.also { held = false } }) return
        val heldMs = since
        if (holds.decrementAndGet() == 0) runCatching { audio.release() }
        // The measuring line comes after the link is let go, and can never keep it held.
        runCatching { log(CallAudioRoute.headsetHeldLine(heldMs)) }
    }

    /** Asks for [wanted] and, if Android accepts, holds it to the close. */
    private fun request(wanted: Headset?): Boolean {
        val answer = audio.request(wanted)
        if (answer) {
            val late = synchronized(this) {
                if (!closed && !held) {
                    held = true
                    holds.incrementAndGet()
                }
                closed
            }
            // Accepted after the close: nothing else will let it go.
            if (late && holds.get() == 0) runCatching { audio.release() }
        }
        return answer
    }

    /** The same from a look, which no exception may leave: the second request, and the ones of the link's watch. */
    private fun asked(wanted: Headset): Boolean = runCatching { request(wanted) }.getOrDefault(false)

    /** Where it records now, said when it takes the headset, when it moves and, once, when Android does not say. */
    private fun note(recording: VoiceRecording): Int? {
        val on = runCatching { recording.routedType() }.getOrNull()
        val before = routed
        if (on == null) {
            if (!unsaidSaid) log("microphone: where it records is not said, after $since ms")
            unsaidSaid = true
        } else if (on != before) {
            routed = on
            if (!took && isHeadset(on)) {
                log("microphone: listening on a Bluetooth headset (${CallAudioRoute.deviceName(on)}) after $since ms")
            } else if (before != null) {
                log("microphone: the recording moved from ${CallAudioRoute.deviceName(before)} to ${CallAudioRoute.deviceName(on)} after $since ms")
            }
            if (isHeadset(on)) took = true
        }
        return on
    }

    private fun point(recording: VoiceRecording) {
        val wanted = headset ?: return
        runCatching {
            val inputs = audio.inputs()
            val input = pickInput(inputs, wanted)
            val fresh = input?.takeIf { it.id != pointedId }
            if (fresh != null && recording.prefer(fresh)) {
                pointedId = fresh.id
                log("microphone: the recorder pointed at the headset's input after $since ms")
            }
        }
    }

    private val since: Long get() = clockMs() - askedAtMs

    private val answer: String get() = if (accepted) "accepted" else "not accepted"

    /** An accepted headset of the other kind there is: BLE. */
    private val ble: Boolean get() = accepted && headset?.type != AudioDeviceInfo.TYPE_BLUETOOTH_SCO

    /** Communication mode may be REau's own, taken for a listening; the lines of the watch say when. */
    private val mode: String get() = runCatching {
        val now = audio.mode()
        "audio mode ${CallAudioRoute.modeName(now)}" + if (now == 0) "" else ", not NORMAL"
    }.getOrDefault("audio mode not said")

    companion object {
        const val WATCH_MS = 8_000L
        const val EVERY_MS = 250L
        const val AGAIN_MS = 2_000L

        private fun isHeadset(type: Int): Boolean = HelmetMic.present(listOf(type))

        /**
         * The input to point the recorder at: the one with the headset's kind and address; else the only Bluetooth headset microphone there is (the two sides of one headset
         * need not carry the same address, or any). With none, or several and no match, null: Android chooses.
         */
        fun pickInput(inputs: List<HeadsetInput>, headset: Headset): HeadsetInput? =
            inputs.firstOrNull { it.type == headset.type && it.address == headset.address }
                ?: inputs.filter { HelmetMic.present(listOf(it.type)) }.singleOrNull()
    }
}
