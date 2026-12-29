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
 * moment after the microphone opens leaves the request accepted and the link shut. Then, and only then (request accepted, not on the headset, that mode), two other ways are
 * tried, one at a time, each undone before the next:
 *
 * 1. REau takes the audio mode for the listening (communication mode, a silent track of that use, the request made again, and once more after [REPEAT_MS]). First because it is
 *    the documented way to be obeyed, needs no further permission, and Android undoes it if the app dies. From Android 17 ([HeadsetAudio.assistantShutsLink]) it goes at once,
 *    for a speech lasts some seconds and that mode shuts even a link under way; before it only after [AFTER_MS], for there the link may still open by itself. An owner the
 *    system favours still wins, seen at [MODE_SETTLE_MS], and it is given back.
 * 2. The headset's voice recognition, never before [AFTER_MS], nor sooner than that after the mode was given back. Second because it needs the nearby devices permission, may
 *    make the headset beep, and from Android 17 a phone may open its link by the same kind of request, which is ignored the same way.
 *
 * Each has [MODE_WAIT_MS] or [WAIT_MS] to take, and [memory] skips the one that keeps failing. Never in mode NORMAL, where the request is obeyed and a second opener would cut
 * a slow link. A ring or a call ends both at once, and so does every way out of the listening.
 *
 * An internet call of another app that begins with the mode in REau's hands is not seen (the mode reads the same) and is not in its way: the headset goes to whoever took the
 * mode last, and what REau gives back at the end is only its own request.
 */
internal class VoiceLinkWatch(
    private val audio: HeadsetAudio,
    private val link: VoiceLink,
    private val memory: LinkMemory,
    /** Asks for the headset again ([HeadsetRoute], which lets go what is accepted after the close); false if Android refuses. */
    private val ask: (Headset) -> Boolean,
    private val log: (String) -> Unit,
) {
    // Guarded by this object's lock; no call to Android is made under it.
    private var mode = false
    private var recognition = false
    private var ended = false

    // The reading thread's own; the volatile ones are read by the close too.
    @Volatile private var open: Boolean? = null
    @Volatile private var took = false
    @Volatile private var startedAtMs = 0L
    private var tookBy: String? = null
    private var modeTried = false
    private var askedMore = false
    private var nextTryMs = if (audio.assistantShutsLink) 0L else AFTER_MS
    private var tries = 0
    private var over = false
    private var said: LinkStart? = null

    /** Something of the two other ways is held: the looks go on to the end of the listening. */
    val pending: Boolean get() = synchronized(this) { mode || recognition }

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
        if (open == true && connected != true) {
            log("microphone: the headset link ${if (connected == false) "closed" else "is no longer seen open"} after $since ms")
        }
        open = connected
        // The link is the proof; where it cannot be known, the recording being on the headset is taken for it.
        took = connected ?: onHeadset
        val (byMode, byRecognition) = synchronized(this) { mode to recognition }
        if (took && tookBy == null) sayTook(since, byMode, byRecognition)
        if (now in RING_OR_CALL) {
            over = true
            giveBack(since, "a ring or a call")
        } else if (byMode) {
            followMode(headset, since, now)
        } else if (byRecognition) {
            followRecognition(since, now)
        } else if (accepted && !took && now == MODE_ASSISTANT) {
            another(headset, since)
        }
        return connected
    }

    private fun sayTook(since: Long, byMode: Boolean, byRecognition: Boolean) {
        tookBy = if (byMode) "taking the audio mode" else if (byRecognition) "voice recognition" else "the call request"
        log("microphone: the headset took after $since ms, by $tookBy")
    }

    private fun followRecognition(since: Long, now: Int) {
        // Communication mode that is not REau's: another app's conversation.
        val theirs = now == MODE_COMMUNICATION
        if (!theirs && (took || since - startedAtMs < WAIT_MS)) return
        over = true
        if (!theirs) memory.recognitionEnded(worked = false)
        giveBack(since, if (theirs) "another app's conversation" else "no link")
    }

    private fun followMode(headset: Headset, since: Long, now: Int) {
        val elapsed = since - startedAtMs
        val why = when {
            now == MODE_ASSISTANT && elapsed >= MODE_SETTLE_MS -> "another still owns it"
            !took && elapsed >= MODE_WAIT_MS -> "no link"
            else -> null
        }
        if (why != null) {
            // One that had taken the headset and lost it is not fought for.
            if (tookBy == "taking the audio mode") over = true
            memory.modeEnded(elapsed, worked = false)
            giveBack(since, why)
            nextTryMs = since + AFTER_MS
        } else if (!took && !askedMore && elapsed >= REPEAT_MS) {
            askedMore = true
            val answer = if (ask(headset)) "accepted" else "not accepted"
            log("microphone: no link $elapsed ms after the audio mode was taken, asked for the headset once more, the request was $answer")
        }
    }

    private fun another(headset: Headset, since: Long) {
        val outOfTime = since < nextTryMs || since > HeadsetRoute.WATCH_MS
        if (over || outOfTime || synchronized(this) { ended }) return
        if (modeTried) {
            startRecognition(headset, since)
        } else {
            modeTried = true
            // Whatever comes of the mode, voice recognition waits for its own time.
            nextTryMs = AFTER_MS
            val skipped = memory.noMode
            if (skipped == null) takeMode(headset, since) else log("microphone: the audio mode is not taken this time, $skipped")
        }
    }

    private fun takeMode(headset: Headset, since: Long) {
        log("microphone: mode ASSISTANT_CONVERSATION and the headset not taken after $since ms, taking the audio mode for this listening")
        startedAtMs = since
        val taken = runCatching { audio.takeMode() }
        taken.onFailure { log("microphone: the audio mode could not be taken (${it.javaClass.simpleName})") }
        if (taken.isSuccess && !synchronized(this) { ended.also { if (!it) mode = true } }) {
            ask(headset)
        } else {
            // Half taken, or taken after the close: given back here, and nothing is asked for.
            runCatching { audio.leaveMode() }
            memory.modeEnded(0, worked = if (taken.isSuccess) null else false)
        }
    }

    private fun startRecognition(headset: Headset, since: Long) {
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
                // Started after the close: nothing else will stop it.
                if (synchronized(this) { ended.also { if (!it) recognition = true } }) runCatching { link.stop() }
            }
            LinkStart.NOT_READY -> Unit
            LinkStart.IN_USE, LinkStart.REFUSED -> {
                over = ++tries >= MAX_TRIES
                nextTryMs = since + AFTER_MS
            }
            else -> over = true
        }
    }

    private fun giveBack(since: Long, why: String) {
        val (byMode, byRecognition) = synchronized(this) { (mode to recognition).also { mode = false; recognition = false } }
        if (byMode) {
            runCatching { audio.leaveMode() }
            log("microphone: the audio mode given back after $since ms: $why")
        }
        if (byRecognition) {
            runCatching { link.stop() }
            log("microphone: voice recognition stopped after $since ms: $why")
        }
    }

    /** The listening ends: what is held is given back now, even with a look under way. */
    fun end(since: Long) {
        val (byMode, byRecognition) = synchronized(this) { ended = true; mode to recognition }
        // Without the headset, the listening closed before the way had its time: that tells nothing of it.
        val worked = true.takeIf { took }
        if (byMode) memory.modeEnded(since - startedAtMs, worked)
        if (byRecognition) memory.recognitionEnded(worked)
        giveBack(since, "the listening ended")
    }

    /** Lets the profile go; only when no look is under way. */
    fun dispose() {
        runCatching { link.close() }
    }

    companion object {
        const val AFTER_MS = 800L
        const val MODE_SETTLE_MS = 500L
        const val REPEAT_MS = 1_000L
        const val MODE_WAIT_MS = 2_500L
        const val WAIT_MS = 3_000L
        const val MAX_TRIES = 2

        /** AudioManager.MODE_IN_COMMUNICATION. */
        const val MODE_COMMUNICATION = 3

        /** AudioManager.MODE_ASSISTANT_CONVERSATION. */
        const val MODE_ASSISTANT = 7

        /** MODE_RINGTONE, MODE_IN_CALL and MODE_CALL_SCREENING: the headset is theirs. */
        private val RING_OR_CALL = setOf(1, 2, 4)
    }
}
