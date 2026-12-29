package com.reau.app.phone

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
}

/** The live recording, as far as its route goes. */
internal interface VoiceRecording {
    /** The kind of the microphone it records from; null when Android does not say. */
    fun routedType(): Int?

    /** Points it at [input] without stopping it; false if Android will not. */
    fun prefer(input: HeadsetInput): Boolean
}

/**
 * The headset's microphone for one listening: asked for when it opens, watched between the reads, let go when it closes.
 *
 * Asking is only asking: the link takes a moment to come up and the request may be refused or ignored. For [WATCH_MS], every [EVERY_MS], the watch looks which microphone the
 * recording really gets; while it is not the headset's, the live recorder is pointed at the headset's input as soon as there is one, and a request that was refused is made once
 * more after [AGAIN_MS]. The recorder is pointed only at an accepted headset (a link that was not opened could be silent), and never below Android 12, where the link alone is
 * asked for and the watch only says what took. The recorder is never stopped, restarted or swapped, and the headset is never let go before the close: the voice runs from the start without a gap.
 *
 * [close] may come from another thread than the reads. Its lock only guards flags: no call to Android is made under it, and it never waits for a look; a look that is under
 * way releases the recorder itself when it ends, and a request accepted after the close is let go. [holds] counts the listenings that hold the headset.
 *
 * With no headset nothing is watched and the lines are the ones the voice always wrote. Only kinds and numbers reach the log.
 */
internal class HeadsetRoute(
    private val audio: HeadsetAudio,
    private val holds: AtomicInteger,
    private val clockMs: () -> Long,
    private val log: (String) -> Unit,
) {
    private var headset: Headset? = null
    private var accepted = false
    private var askedAtMs = 0L
    private var held = false
    private var opened = false

    // Guarded by this object's lock.
    private var closed = false
    private var looking = false
    private var releaseLater: (() -> Unit)? = null

    // The reading thread's own, but for the close's last look, which only comes when no look is under way.
    private var lookedAtMs: Long? = null
    private var askedAgain = false
    private var pointedId: Int? = null
    @Volatile private var routed: Int? = null
    private var took = false
    private var unsaidSaid = false

    /** Asks for the headset; the kind of the one Android 12+ accepted, else null. */
    fun ask(): Int? = runCatching {
        if (!audio.legacy) {
            val found = audio.headset()
            askedAtMs = clockMs()
            if (found != null) {
                headset = found
                accepted = audio.request(found)
                if (accepted) hold()
            }
            found?.type?.takeIf { accepted }
        } else {
            if (audio.linkAvailable()) {
                askedAtMs = clockMs()
                audio.request(null)
                hold()
                // The link is asked for with or without a headset (as before); only with one there is something to watch.
                headset = runCatching { audio.headset() }.getOrNull()
                accepted = headset != null
            }
            null
        }
    }.onFailure { log("microphone: the headset could not be chosen ($it), the phone's own microphone goes") }.getOrNull()

    /** Before the recording starts: pointed at the headset's input, if it is already there. */
    fun pointAtStart(recording: VoiceRecording) = point(recording)

    /** The recording is up: what was asked, or with no headset the line that was always said. */
    fun opened(headsetType: Int?) {
        opened = true
        val wanted = headset
        if (wanted == null) {
            log(CallAudioRoute.microphoneLine(headsetType))
        } else {
            val answer = if (accepted) "accepted" else "not accepted"
            log("microphone: asked for a Bluetooth headset (${CallAudioRoute.deviceName(wanted.type)}), the request was $answer; $mode")
        }
    }

    /** One look, after a read: cheap, spaced, and over after [WATCH_MS]. */
    fun look(recording: VoiceRecording) {
        val wanted = headset ?: return
        val now = clockMs()
        synchronized(this) {
            val last = lookedAtMs
            if (closed || now - askedAtMs > WATCH_MS) return
            if (last != null && now - last < EVERY_MS) return
            lookedAtMs = now
            looking = true
        }
        try {
            val on = note(recording)
            if (!accepted && !askedAgain && now - askedAtMs >= AGAIN_MS) askAgain(wanted)
            if (on != null && !isHeadset(on) && !synchronized(this) { closed }) point(recording)
        } finally {
            val late = synchronized(this) {
                looking = false
                releaseLater.also { releaseLater = null }
            }
            late?.invoke()
        }
    }

    /** The listening ends (or never began): [releaseRecorder] now, or by the look that is under way; then the headset is let go. */
    fun close(recording: VoiceRecording?, releaseRecorder: () -> Unit) {
        val busy = synchronized(this) {
            closed = true
            if (looking) releaseLater = releaseRecorder
            looking
        }
        if (opened && headset != null) {
            if (!busy && recording != null) note(recording)
            val on = routed?.let { CallAudioRoute.deviceName(it) } ?: "a microphone that was not said"
            val never = if (took) "" else ", the headset never took"
            log("microphone: closed after $since ms, recording on $on$never; $mode")
        }
        if (!busy) releaseRecorder()
        if (!synchronized(this) { held.also { held = false } }) return
        val heldMs = since
        if (holds.decrementAndGet() == 0) runCatching { audio.release() }
        // The measuring line comes after the link is let go, and can never keep it held.
        runCatching { log(CallAudioRoute.headsetHeldLine(heldMs)) }
    }

    private fun hold() = synchronized(this) {
        if (!closed && !held) {
            held = true
            holds.incrementAndGet()
        }
    }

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

    /** The second request, only for one that was refused or threw. */
    private fun askAgain(wanted: Headset) {
        askedAgain = true
        val answer = runCatching { audio.request(wanted) }.getOrDefault(false)
        log("microphone: asked for the headset again after $since ms, the request was ${if (answer) "accepted" else "not accepted"}")
        if (!answer) return
        accepted = true
        hold()
        // Accepted after the close: nothing else will let it go.
        if (synchronized(this) { closed } && holds.get() == 0) runCatching { audio.release() }
    }

    private fun point(recording: VoiceRecording) {
        val wanted = headset ?: return
        if (!accepted || audio.legacy) return
        runCatching {
            val inputs = audio.inputs()
            val input = pickInput(inputs, wanted)
            val fresh = input?.takeIf { it.id != pointedId }
            if (fresh != null && recording.prefer(fresh)) {
                pointedId = fresh.id
                if (opened) log("microphone: the recorder pointed at the headset's input after $since ms")
            }
        }
    }

    private val since: Long get() = clockMs() - askedAtMs

    /** REau never sets the audio mode: any but NORMAL is another's. */
    private val mode: String get() = runCatching {
        val now = audio.mode()
        "audio mode ${CallAudioRoute.modeName(now)}" + if (now == 0) "" else ", set by another"
    }.getOrDefault("audio mode not said")

    private fun isHeadset(type: Int): Boolean = HelmetMic.present(listOf(type))

    companion object {
        const val WATCH_MS = 8_000L
        const val EVERY_MS = 250L
        const val AGAIN_MS = 2_000L

        /**
         * The input to point the recorder at: the one with the headset's kind and address; else the only Bluetooth headset microphone there is (the two sides of one headset
         * need not carry the same address, or any). With none, or several and no match, null: Android chooses.
         */
        fun pickInput(inputs: List<HeadsetInput>, headset: Headset): HeadsetInput? =
            inputs.firstOrNull { it.type == headset.type && it.address == headset.address }
                ?: inputs.filter { HelmetMic.present(listOf(it.type)) }.singleOrNull()
    }
}
