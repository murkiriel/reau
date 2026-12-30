package com.reau.app.phone

/** What asking for the headset's link by voice recognition came to; [why] goes to the log. */
internal enum class LinkStart(val why: String) {
    STARTED("started"),
    NOT_READY("the hands-free profile is not up yet"),
    NO_PERMISSION("the nearby devices permission is not granted"),
    NO_HEADSET("no headset on the hands-free profile"),
    SEVERAL("several headsets and none told apart"),
    UNSUPPORTED("the headset has no voice recognition"),
    IN_USE("the headset link is already in use"),
    REFUSED("the phone refused"),
}

/**
 * One listening's hands-free profile ([AndroidVoiceLink]): the best proof that the headset link is open, and a way to open it, its voice recognition. No call waits for the
 * profile to come up, and every method may be called from any thread.
 */
internal interface VoiceLink {
    /** Whether [headset]'s audio link is open; null when that cannot be known. */
    fun connected(headset: Headset): Boolean?

    fun start(headset: Headset): LinkStart

    /** Ends what [start] started; nothing if it started nothing. */
    fun stop()

    fun close()
}

/**
 * Watches the link of one listening. Android obeys a request for the headset only from the app that owns the audio mode: an assistant that takes mode [MODE_ASSISTANT] a
 * moment after the microphone opens leaves the request accepted and the link shut. Then, and only then (request accepted, not on the headset, that mode), the headset's voice
 * recognition is started, which does not go through the owner of the mode. It needs the nearby devices permission (without it the log says so), may make the headset beep, and
 * a phone may open its link by the same kind of request as the first one, which is ignored the same way.
 *
 * From Android 17 ([HeadsetAudio.assistantShutsLink]) it is started as soon as the assistant has the mode, for a speech lasts some seconds and that mode shuts even a link
 * under way; before it only after [AFTER_MS], for there the link may still open by itself. A profile not up yet is asked at every read ([waitingForProfile]); a refused or busy one
 * (the link of the listening before may still be coming down) is asked again after [RETRY_MS], [MAX_TRIES] times in all. It has [WAIT_MS] to take, and [memory] skips it when it keeps failing. Never in
 * mode NORMAL, where the request is obeyed and a second opener would cut a slow link. A ring or a call ends it at once, and so do a link lost after it had opened and every way
 * out of the listening. Each look goes by what is so now, not by what changed.
 *
 * REau never touches the audio mode: taking it closed Gemini's listening each time it was tried (29/12/2026, Android 17).
 */
internal class VoiceLinkWatch(
    private val audio: HeadsetAudio,
    private val link: VoiceLink,
    private val memory: LinkMemory,
    private val log: (String) -> Unit,
) {
    // Guarded by this object's lock; no call to Android is made under it.
    private var recognition = false
    private var ended = false

    // The reading thread's own; the volatile ones are read by the close too.
    @Volatile private var open: Boolean? = null
    @Volatile private var took = false
    @Volatile private var startedAtMs = 0L
    private var tookBy: String? = null
    @Volatile private var recognitionWorked = false
    private var nextTryMs = if (audio.assistantShutsLink) 0L else AFTER_MS
    private var tries = 0
    private var over = false
    private var said: LinkStart? = null
    private var lookedSince = 0L

    /** Voice recognition is on: the looks go on to the end of the listening. */
    val pending: Boolean get() = synchronized(this) { recognition }

    /** The profile was not up yet: the next look is not to wait its turn, for the first [HURRY_MS]. */
    val waitingForProfile: Boolean get() = !over && said == LinkStart.NOT_READY && lookedSince < HURRY_MS

    /** How the link ended up, for the listening's last line. */
    val summary: String
        get() = tookBy?.let { "the headset took by $it" } ?: if (open == null) "the link is not known" else "the link never opened"

    /**
     * One look, [since] ms after the headset was asked for, with the audio [now] in a mode and the recording [onHeadset] or not; whether the link is open, null when that
     * cannot be known.
     */
    fun look(headset: Headset, accepted: Boolean, since: Long, now: Int, onHeadset: Boolean): Boolean? {
        // Where the profile cannot be asked, Android having the call's audio on the headset says that the link is open; its not being there says nothing.
        val connected = runCatching { link.connected(headset) }.getOrNull() ?: true.takeIf { runCatching { audio.callOnHeadset() }.getOrDefault(false) }
        lookedSince = since
        note(connected, since)
        // The link is the proof; where it cannot be known, the recording being on the headset is taken for it.
        took = connected ?: onHeadset
        val byRecognition = pending
        // Said again when voice recognition opens a link that the call request had opened and the assistant shut: the closing line goes by the last.
        val opensIt = byRecognition && !recognitionWorked
        if (took && (tookBy == null || opensIt)) sayTook(since, byRecognition)
        if (took && byRecognition) recognitionWorked = true
        if (now in RING_OR_CALL) {
            over = true
            giveBack(since, "a ring or a call")
        } else if (byRecognition) {
            followRecognition(since, now)
        } else if (accepted && !took && now == MODE_ASSISTANT) {
            startRecognition(headset, since)
        }
        return connected
    }

    private fun note(connected: Boolean?, since: Long) {
        if (open == true && connected != true) {
            log("microphone: the headset link ${if (connected == false) "closed" else "is no longer seen open"} after $since ms")
        }
        open = connected
    }

    private fun sayTook(since: Long, byRecognition: Boolean) {
        tookBy = if (byRecognition) "voice recognition" else "the call request"
        log("microphone: the headset took after $since ms, by $tookBy")
    }

    private fun followRecognition(since: Long, now: Int) {
        // Communication mode is another app's conversation.
        val theirs = now == MODE_COMMUNICATION
        // One that had opened the link and lost it is over at once; one that has not has its time.
        val awaited = !recognitionWorked && since - startedAtMs < WAIT_MS
        if (!theirs && (took || awaited)) return
        over = true
        // A link lost (the headset went, or its button) is no failure, but for one that did not stay.
        val heldMs = since - startedAtMs
        if (!theirs) memory.recognitionEnded(heldMs, worked = recognitionWorked && heldMs >= LinkMemory.AT_ONCE_MS)
        giveBack(since, if (theirs) "another app's conversation" else if (recognitionWorked) "the link closed" else "no link")
    }

    private fun startRecognition(headset: Headset, since: Long) {
        val outOfTime = since < nextTryMs || since > HeadsetRoute.WATCH_MS
        if (over || outOfTime || synchronized(this) { ended }) return
        val skipped = memory.noRecognition
        if (skipped != null) {
            over = true
            log("microphone: voice recognition is not started this time, $skipped")
            return
        }
        val answer = runCatching { link.start(headset) }.getOrDefault(LinkStart.REFUSED)
        if (answer != said) {
            said = answer
            log("microphone: voice recognition at $since ms: ${answer.why}")
        }
        when (answer) {
            LinkStart.STARTED -> {
                startedAtMs = since
                recognitionWorked = false
                // Started after the close: nothing else will stop it.
                if (synchronized(this) { ended.also { if (!it) recognition = true } }) {
                    runCatching { link.stop() }
                    memory.recognitionEnded(0, worked = null)
                }
            }
            LinkStart.NOT_READY -> Unit
            LinkStart.IN_USE, LinkStart.REFUSED -> {
                over = ++tries >= MAX_TRIES
                nextTryMs = since + RETRY_MS
            }
            else -> over = true
        }
    }

    private fun giveBack(since: Long, why: String) {
        if (!synchronized(this) { recognition.also { recognition = false } }) return
        runCatching { link.stop() }
        log("microphone: voice recognition stopped after $since ms: $why")
    }

    /** The listening ends: voice recognition is stopped now, even with a look under way. */
    fun end(since: Long) {
        val byRecognition = synchronized(this) { ended = true; recognition }
        // Never on the headset, the listening closed before the link had its time: that tells nothing of it.
        if (byRecognition) memory.recognitionEnded(since - startedAtMs, true.takeIf { recognitionWorked })
        giveBack(since, "the listening ended")
    }

    /** Lets the profile go; only when no look is under way. */
    fun dispose() {
        runCatching { link.close() }
    }

    companion object {
        const val AFTER_MS = 800L
        const val WAIT_MS = 3_000L
        const val RETRY_MS = 250L
        const val MAX_TRIES = 6
        const val HURRY_MS = 1_500L

        /** AudioManager.MODE_IN_COMMUNICATION. */
        const val MODE_COMMUNICATION = 3

        /** AudioManager.MODE_ASSISTANT_CONVERSATION. */
        const val MODE_ASSISTANT = 7

        /** MODE_RINGTONE, MODE_IN_CALL and MODE_CALL_SCREENING: the headset is theirs. */
        private val RING_OR_CALL = setOf(1, 2, 4)
    }
}
