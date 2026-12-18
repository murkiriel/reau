package com.reau.app.dash.video

import android.media.MediaFormat
import java.util.EnumMap
import java.util.Locale

/**
 * The moments when the picture the dash is given changes all at once, and the encoder answers with a keyframe far bigger than the ones of a steady map (R01, the owner's decision of
 * 06/12/2026). On the rides the keyframes of a steady ride were 5 to 15 kB; the ones of 45 to 73 kB were all at one of these moments. [inStream] says whether the dash already has a
 * running stream when it happens: only then can the picture be brought in little by little, because the dash can decode the frames that follow; where the stream (re)starts, the dash needs a
 * whole picture from nothing, an IDR with its SPS and PPS ([com.reau.app.stream.KeyframeGate] opens only with one), and nothing may replace it.
 */
enum class TransitionKind(val inStream: Boolean, val label: String) {
    /** A stream opens (a new encoder: the first of the projection, or one built again). */
    OPENING(false, "opening"),

    /** The stream starts again for a dash that was lost or quiet (a new loop, or the output let go again on the running encoder). */
    RECONNECTION(false, "reconnection"),

    /** The dash left its analog screen: the video loop is built again. */
    ANALOG_RETURN(false, "analog return"),

    /** Android Auto's picture comes back after a black screen, inside a stream that never stopped. */
    BLACK_SCREEN_RETURN(true, "black screen return"),
}

/** What bounds the keyframe of a [TransitionKind] on a given codec. */
enum class Containment(val label: String) {
    /** The codec's intra refresh: no big keyframe is asked for, the picture is renewed a part at a time over a second or so. Only inside a stream already open. */
    GRADUAL("gradual refresh"),

    /** A floor under the quantiser of the keyframe ([TransitionPolicy.QP_I_MIN_FLOOR]): the codec cannot spend more bits than that on it, whatever the rate control would like. */
    HARD_CAP("hard cap"),

    /** The codec takes neither: only the bitrate's ramp ([KeyframeCap.startRamp]) lowers what the keyframe may be. */
    NONE("none"),
}

/** What the codec says it accepts: its answers to the `intra-refresh` and `qp-bounds` features (false when it says no, cannot say, or the Android is too old). */
data class CodecAccepts(val intraRefresh: Boolean, val qpBounds: Boolean) {
    /** The ride log's words: `qp-bounds=yes intra-refresh=no`. */
    fun text(): String = "qp-bounds=${yesNo(qpBounds)} intra-refresh=${yesNo(intraRefresh)}"

    companion object {
        val NONE = CodecAccepts(intraRefresh = false, qpBounds = false)

        private fun yesNo(on: Boolean) = if (on) "yes" else "no"
    }
}

/** One thing to do to the running codec, decided by [TransitionGuard]; [TransitionPolicy.parameters] turns a list of them into the codec's parameters. */
enum class TransitionAct { QP_FLOOR_ON, QP_FLOOR_OFF, REFRESH_ON, REFRESH_OFF, SYNC_FRAME }

/** The rules that do not depend on a running codec: which containment a kind gets from what the codec accepts, and the parameters that make it. */
object TransitionPolicy {
    /**
     * The quantiser the keyframe may not go under while a transition is being contained (`video-qp-i-min`, API 31, only on a codec that says `qp-bounds`). H.264 quantisers go from 0 to 51; a
     * floor of 30 leaves a keyframe of this picture size a good way under the 50 kB cap on any map seen on the rides, and costs only a softer picture for the keyframes of the window. It is a
     * floor, not a promise of a byte count: the cap that a keyframe is held to is as good as the codec's reading of the floor, which is why the ride log says the size of each such keyframe.
     */
    const val QP_I_MIN_FLOOR = 30

    /**
     * What the floor is put back to when the window ends, when the codec's own default cannot be read ([EncoderKeys.defaultQpIMin] asks its default format first): 10, the lowest quantiser an encoder
     * of this size and rate ever uses in practice (H.264 goes from 0 to 51, and under 10 a picture costs far more bits than the 6 fps / 400 kbps stream can give), so a steady ride's
     * keyframes are as they were whatever the codec's own default is.
     */
    const val QP_I_MIN_RELAXED = 10

    /** A ramp of the bitrate that began less than this long ago is not begun again by a return of the picture (R01, M1): a run of focus cycles must not keep the whole stream soft. */
    const val RAMP_QUIET_MS = 10_000L

    /** How long a window of containment lasts, from its start (from the first keyframe, at an opening): the keyframes in it are held, then the codec is let go. */
    const val WINDOW_MS = 2_500L

    /**
     * How long into a gradual window the guard waits for a whole picture before it asks for one keyframe itself (R01, the safety net): the gradual refresh is meant to bring the picture in over
     * about a second, and the dash gets a keyframe of the stream's own rhythm in the meantime; a codec that says it takes the refresh and then ignores it brings nothing of the sort, and the picture would wait
     * for the window's end (2.5 s) and its sync frame. A second is the time the refresh itself is meant to take, so a codec that does what it was asked has had its time, and it is well before the end of the
     * window, so the keyframe still helps. Only when no keyframe went out since the window began ([TransitionGuard.tick]); once per window.
     */
    const val SAFETY_KEYFRAME_MS = 1_000L

    /** The codec's key for the floor under the I-frame's quantiser (`MediaFormat.KEY_VIDEO_QP_I_MIN`, API 31; written out so that the app's minimum API 29 reads it without a lint warning). */
    const val KEY_QP_I_MIN = "video-qp-i-min"

    /**
     * What a [kind] gets from a codec that accepts [accepts]: the gradual refresh only inside a stream already open ([TransitionKind.inStream], and [streamOpen]: the dash was already sent a
     * keyframe of this stream) and where the codec takes it; else the hard cap where the codec takes `qp-bounds`; else none. The openings and the restarts never get the gradual refresh: the
     * dash needs an IDR from nothing there, and so does a picture's return that comes while the stream's own first keyframe has not gone out yet.
     */
    fun containment(kind: TransitionKind, accepts: CodecAccepts, streamOpen: Boolean = true): Containment = when {
        kind.inStream && streamOpen && accepts.intraRefresh -> Containment.GRADUAL
        accepts.qpBounds -> Containment.HARD_CAP
        else -> Containment.NONE
    }

    /** What the floor goes back to for a codec whose own default is [codecDefault] (null: unknown): that default when it is a quantiser under the floor, else [QP_I_MIN_RELAXED]. */
    fun relaxedQp(codecDefault: Int?): Int = codecDefault?.takeIf { it in 0 until QP_I_MIN_FLOOR } ?: QP_I_MIN_RELAXED

    /** What the encoder is configured with at its opening when the containment is the hard cap: the floor, from the very first keyframe. */
    fun floorFormatKeys(): Map<String, Int> = mapOf(KEY_QP_I_MIN to QP_I_MIN_FLOOR)

    /**
     * The codec's live parameters for [acts] and whether the sync frame is among them. [refreshPeriodFrames] is the intra refresh's period in frames (the encoder's rate hint: about a
     * second), 0 turning it off. [relaxedQp] is what the floor goes back to ([QP_I_MIN_RELAXED], or the codec's own default).
     */
    fun parameters(acts: List<TransitionAct>, refreshPeriodFrames: Int, relaxedQp: Int = QP_I_MIN_RELAXED): Pair<Map<String, Int>, Boolean> {
        val map = LinkedHashMap<String, Int>()
        for (act in acts) {
            when (act) {
                TransitionAct.QP_FLOOR_ON -> map[KEY_QP_I_MIN] = QP_I_MIN_FLOOR
                TransitionAct.QP_FLOOR_OFF -> map[KEY_QP_I_MIN] = relaxedQp
                TransitionAct.REFRESH_ON -> map[MediaFormat.KEY_INTRA_REFRESH_PERIOD] = refreshPeriodFrames.coerceAtLeast(1)
                TransitionAct.REFRESH_OFF -> map[MediaFormat.KEY_INTRA_REFRESH_PERIOD] = 0
                TransitionAct.SYNC_FRAME -> Unit
            }
        }
        return map to (TransitionAct.SYNC_FRAME in acts)
    }

    /**
     * The ride log's line for a codec that opened ([accepts] is what it said; [openingKind] the kind of its opening; [floorEchoed] whether its input format echoes the floor, null when none was
     * asked): what each kind gets, so a log says what a phone accepted without a guess. `transition containment: c2.x.avc.encoder accepts qp-bounds=yes intra-refresh=no; black screen return: hard cap, opening, reconnection, analog return: hard cap (floor echoed: no)`.
     */
    fun sessionLine(codec: String, accepts: CodecAccepts, openingKind: TransitionKind, floorEchoed: Boolean?): String {
        val inStream = containment(TransitionKind.BLACK_SCREEN_RETURN, accepts)
        val restarts = containment(TransitionKind.OPENING, accepts)
        val echo = floorEchoed?.let { " (floor echoed by the codec: ${if (it) "yes" else "no"})" } ?: ""
        // With both features the refresh runs under the floor, so the periodic keyframe inside its window is held too (R01, M2).
        val withFloor = if (inStream == Containment.GRADUAL && accepts.qpBounds) " under the floor" else ""
        return "transition containment: $codec accepts ${accepts.text()}; " +
            "${TransitionKind.BLACK_SCREEN_RETURN.label}: ${inStream.label}$withFloor; " +
            "opening, reconnection, analog return: ${restarts.label}$echo; opening kind: ${openingKind.label}"
    }
}

/**
 * The state of the contained transitions of one stream (R01): which window is open, what it asks of the codec when it opens and closes, and the record of the keyframes the transitions
 * produced, for the ride log. Pure: no codec and no clock of its own ([DashEncoder] and the video loop apply what it says, with the times they give it).
 *
 * The rules, in short:
 * - A kind that is [TransitionKind.inStream] and a codec that takes the intra refresh: the refresh is turned on and NO keyframe is asked for ([Begin.askSync] false); the picture
 *   comes in over the window, and at its end the refresh is turned off and one sync frame is asked (a clean point of a settled picture, small), so the 1 s rhythm of keyframes goes on.
 *   Where the codec also takes `qp-bounds`, the floor goes up with the refresh, so the periodic keyframe that may come inside the window is held by the floor and not only by the ramp.
 *   The safety net: a codec may say it takes the refresh and then ignore it, so a second into the window ([TransitionPolicy.SAFETY_KEYFRAME_MS]), if no keyframe of the stream went out since it began,
 *   one keyframe is asked for ([Tick.safetyKeyframe]), once per window; a keyframe out inside that second (the stream's own rhythm under the refresh) asks for nothing. In a release ([safetyAsks] off) the
 *   keyframe is not asked, only the ride log says that it would have been.
 * - Otherwise, with `qp-bounds`: the floor goes up for the window, and the keyframe is asked for as before (inside a stream). At an opening the floor is already in the format
 *   ([TransitionPolicy.floorFormatKeys]) and the window starts at the first keyframe, so it never ends before the first picture exists.
 * - Otherwise nothing is asked of the codec (the ramp of the bitrate is the video loop's and the encoder's).
 * - Another [begin] in the middle of a window ends the old one's effect first, so a restart (which needs a whole keyframe) never finds the refresh on.
 * - A codec that refuses what a [begin] asked ([fallback]) is not asked that again in this stream, and the transition goes on the next way down (gradual, hard cap, none) with its keyframe asked for.
 * - The keyframes and the windows belong to the encoder that was [opened] last: what an older encoder (still running while a new one is prepared) says is ignored.
 */
@Suppress("TooManyFunctions") // one small question or answer each (the windows, the ramp, the record); splitting them would scatter one state
class TransitionGuard(
    private val capBytes: Int = KeyframeCap.CAP_BYTES,
    /**
     * Whether the safety net asks for its keyframe (R01, the owner's decision of 18/12/2026: the test build first). The test build asks; the release only writes to the ride log that it would have,
     * once per window, and touches nothing of the video.
     */
    private val safetyAsks: Boolean = com.reau.app.BuildConfig.DEBUG,
) {
    /** What the codec in use accepts, set by [opened] (a rebuilt encoder sets it again). */
    @Volatile var accepts: CodecAccepts = CodecAccepts.NONE
        private set

    /** What the floor goes back to for the codec in use ([opened]): its own default when it could be read, else [TransitionPolicy.QP_I_MIN_RELAXED]. */
    @Volatile var relaxedQp: Int = TransitionPolicy.QP_I_MIN_RELAXED
        private set

    /** What [begin] decided: the containment, what to do to the codec now, and whether the keyframe is still to be asked for by the caller. */
    class Begin(val containment: Containment, val acts: List<TransitionAct>, val askSync: Boolean, val line: String)

    /**
     * What [tick] decided: what to do to the codec and the line for the log, if any. [safetyKeyframe]: a gradual window has run [TransitionPolicy.SAFETY_KEYFRAME_MS] with no keyframe out, so the
     * caller asks the codec for one (the line says so).
     */
    class Tick(val acts: List<TransitionAct>, val line: String?, val safetyKeyframe: Boolean = false)

    /** The keyframe of a transition seen by [keyframe]: the line for the log (the first keyframe after a transition began, with its size). */
    class Seen(val line: String?)

    private class Pending(val kind: TransitionKind, val containment: Containment, val sinceMs: Long)

    /** The stream's first keyframe went out (the dash's gate is open): only then can a picture's return be gradual. False from an opening and from a restart until its keyframe. */
    private var streamOpen = false

    private var active: Containment? = null
    private var activeKind: TransitionKind? = null
    private var lastKind = TransitionKind.OPENING

    /** What is up on the codec now: the intra refresh and the floor under the keyframe's quantiser. */
    private var refreshOn = false
    private var floorOn = false

    /** The codec refused the refresh, or the floor, when asked live: not asked again in this stream (until another encoder is [opened]). */
    private var refreshRefused = false
    private var floorRefusedLive = false

    /** The encoder whose keyframes and windows count: the last [opened]. */
    private var owner = 0

    /** When the window of [active] started; null at an opening until its first keyframe. */
    private var windowStartMs: Long? = null
    private var pending: Pending? = null

    /** The safety keyframe of the gradual window: nothing left to decide once it was asked for, or the window is not gradual; and whether any keyframe went out since the window began. One per window. */
    private var safetyDone = true
    private var keyframeInWindow = false
    private var lastRampMs: Long? = null
    private val counts = EnumMap<TransitionKind, Int>(TransitionKind::class.java)
    private var largestKeyframe = 0
    private var overCap = 0
    private var seenKeyframes = 0

    /** Whether the gradual refresh is on now: a keyframe asked for in the middle of it would only bring the big one back. */
    val gradualOn: Boolean @Synchronized get() = active == Containment.GRADUAL

    /** What the codec in use may be asked, after what it refused live. */
    private fun usable() = CodecAccepts(accepts.intraRefresh && !refreshRefused, accepts.qpBounds && !floorRefusedLive)

    /**
     * An encoder opened, for real (its prepare succeeded; one that failed, or a try of the ladder that did not start, never calls this, so the state of the encoder it replaces is not touched).
     * [kind] is the kind of the loop that built it (an opening, a reconnection or an analog return); [containment] what was put in its format (with the hard cap the floor is already on, and the
     * window starts at the first keyframe, [keyframe]); [codecAccepts] what the codec says it accepts; [relaxed] what the floor goes back to. Returns the encoder's token for [keyframe].
     */
    @Synchronized
    fun opened(kind: TransitionKind, containment: Containment, codecAccepts: CodecAccepts, relaxed: Int, nowMs: Long): Int {
        count(kind)
        accepts = codecAccepts
        relaxedQp = relaxed
        refreshRefused = false
        floorRefusedLive = false
        streamOpen = false
        refreshOn = false
        floorOn = containment == Containment.HARD_CAP
        active = containment.takeIf { it == Containment.HARD_CAP }
        activeKind = kind.takeIf { active != null }
        lastKind = kind
        windowStartMs = null
        safetyDone = true
        keyframeInWindow = false
        pending = Pending(kind, containment, nowMs)
        owner++
        return owner
    }

    /** Whether a return of the picture may begin a ramp of the bitrate now: none began in the last [TransitionPolicy.RAMP_QUIET_MS] (M1). */
    @Synchronized
    fun rampWanted(nowMs: Long): Boolean = lastRampMs?.let { nowMs - it >= TransitionPolicy.RAMP_QUIET_MS } ?: true

    /** How long ago the last ramp began, for the log (null: none yet). */
    @Synchronized
    fun sinceRampMs(nowMs: Long): Long? = lastRampMs?.let { nowMs - it }

    /** A ramp of the bitrate began at [nowMs], whoever began it (a return of the picture, a restart, the stream's own start): the next return of the picture waits for it to be long past. */
    @Synchronized
    fun rampStarted(nowMs: Long) {
        lastRampMs = nowMs
    }

    /**
     * A transition begins on the running encoder (the picture changes under a stream that goes on, or the output restarts on it). Says what to do to the codec now and whether the
     * caller still asks for the keyframe: not with the gradual refresh, which is the point of it.
     */
    @Synchronized
    fun begin(kind: TransitionKind, nowMs: Long): Begin {
        val wanted = TransitionPolicy.containment(kind, usable(), streamOpen)
        if (!kind.inStream) streamOpen = false
        val acts = moveTo(wanted)
        activeKind = kind.takeIf { active != null }
        lastKind = kind
        windowStartMs = nowMs
        safetyDone = wanted != Containment.GRADUAL
        keyframeInWindow = false
        pending = Pending(kind, wanted, nowMs)
        count(kind)
        val askSync = kind.inStream && wanted != Containment.GRADUAL
        val gradualNote = if (wanted == Containment.GRADUAL) " (no keyframe asked for, the picture comes in over ${TransitionPolicy.WINDOW_MS} ms)" else ""
        val line = "transition: ${kind.label}, ${wanted.label}$gradualNote"
        return Begin(wanted, acts, askSync, line)
    }

    /**
     * The codec refused what the last [begin] asked of it (its `setParameters` threw): nothing of it is taken as in force, the refused feature is not asked again in this stream, and the transition
     * goes on the next way down: from the gradual refresh to the hard cap where the codec takes it, from that to none. The keyframe is asked for ([Begin.askSync]) whenever the kind is in the
     * stream, which the gradual way had not done.
     */
    @Synchronized
    fun fallback(nowMs: Long): Begin {
        val from = active ?: Containment.NONE
        if (from == Containment.GRADUAL) refreshRefused = true else floorRefusedLive = true
        refreshOn = false
        floorOn = false
        val wanted = TransitionPolicy.containment(lastKind, usable(), streamOpen)
        val acts = moveTo(wanted)
        activeKind = lastKind.takeIf { active != null }
        windowStartMs = nowMs
        safetyDone = true
        pending = Pending(lastKind, wanted, nowMs)
        val line = "transition: ${lastKind.label}, ${from.label} refused by the codec, ${wanted.label} instead"
        return Begin(wanted, acts, lastKind.inStream, line)
    }

    /**
     * A keyframe of [bytes] (as sent to the dash) went out at [nowMs] from the encoder [from] (its token from [opened]; the default is the one in use). The first one after a transition began is
     * the one the log tells, with how it compares to the cap; at an opening it also starts the window of the floor.
     */
    @Synchronized
    fun keyframe(nowMs: Long, bytes: Int, from: Int = owner): Seen {
        if (from != owner) return Seen(null)
        streamOpen = true
        keyframeInWindow = true
        if (active != null && windowStartMs == null) windowStartMs = nowMs
        val p = pending ?: return Seen(null)
        pending = null
        seenKeyframes++
        largestKeyframe = maxOf(largestKeyframe, bytes)
        if (bytes > capBytes) overCap++
        val line = "transition keyframe: ${p.kind.label}, ${p.containment.label}: $bytes B (cap $capBytes B)" + if (bytes > capBytes) ", OVER the cap" else ""
        return Seen(line)
    }

    /** The window has lasted [TransitionPolicy.WINDOW_MS]: the codec is let go (the floor back, the refresh off with one sync frame). Called from the loop's poll; nothing while no window is open. */
    @Synchronized
    fun tick(nowMs: Long): Tick {
        val mode = active ?: return Tick(emptyList(), null)
        val started = windowStartMs ?: return Tick(emptyList(), null)
        if (nowMs - started < TransitionPolicy.WINDOW_MS) return safetyTick(nowMs, started)
        val kind = activeKind
        val wasRefreshing = refreshOn
        val acts = ArrayList<TransitionAct>()
        if (refreshOn) acts += TransitionAct.REFRESH_OFF
        if (floorOn) acts += TransitionAct.QP_FLOOR_OFF
        if (wasRefreshing) acts += TransitionAct.SYNC_FRAME
        refreshOn = false
        floorOn = false
        active = null
        activeKind = null
        windowStartMs = null
        safetyDone = true
        return Tick(acts, "transition window over: ${kind?.label ?: "?"}, ${mode.label}, the codec is let go after ${nowMs - started} ms")
    }

    /**
     * The safety net of the gradual window (R01): [TransitionPolicy.SAFETY_KEYFRAME_MS] after it began, with the window still open and no keyframe of the stream gone out since, the refresh has brought
     * no whole picture that the guard can see, and one keyframe is asked for ([Tick.safetyKeyframe], test build); the codec keeps the refresh on, and the ramp and the floor in force are what hold that keyframe.
     * A keyframe out (the stream's own rhythm goes on under the refresh) is a whole picture: nothing is asked. Once per window, whatever the answer. Where [safetyAsks] is off (a release) nothing is asked either:
     * only the line of the log says it would have been, so the video is untouched.
     */
    private fun safetyTick(nowMs: Long, started: Long): Tick {
        val due = !safetyDone && nowMs - started >= TransitionPolicy.SAFETY_KEYFRAME_MS
        if (due) safetyDone = true
        if (!due || keyframeInWindow) return Tick(emptyList(), null)
        val seen = "transition: gradual refresh brought no whole picture in ${TransitionPolicy.SAFETY_KEYFRAME_MS} ms, safety keyframe"
        return Tick(emptyList(), "$seen ${if (safetyAsks) "asked" else "would be asked (debug build only)"}", safetyKeyframe = safetyAsks)
    }

    /**
     * The record of the stream's transitions for its last line of the log: how many of each kind and how big the keyframes they made, against the cap. Null when none was seen.
     */
    @Synchronized
    fun summary(): String? {
        if (counts.isEmpty()) return null
        val kinds = TransitionKind.entries.joinToString(", ") { "${it.label} ${counts[it] ?: 0}" }
        return String.format(
            Locale.US, "transitions: %s; keyframes of the transitions seen %d, largest %d B, over the %d B cap %d",
            kinds, seenKeyframes, largestKeyframe, capBytes, overCap,
        )
    }

    private fun count(kind: TransitionKind) {
        counts[kind] = (counts[kind] ?: 0) + 1
    }

    /** The acts that take the codec from what is up now to what [wanted] needs, and the state as it will be. The refresh runs under the floor where the codec takes both (M2). */
    private fun moveTo(wanted: Containment): List<TransitionAct> {
        val refresh = wanted == Containment.GRADUAL
        val floor = wanted == Containment.HARD_CAP || (refresh && usable().qpBounds)
        val acts = ArrayList<TransitionAct>()
        if (refresh != refreshOn) acts += if (refresh) TransitionAct.REFRESH_ON else TransitionAct.REFRESH_OFF
        if (floor != floorOn) acts += if (floor) TransitionAct.QP_FLOOR_ON else TransitionAct.QP_FLOOR_OFF
        refreshOn = refresh
        floorOn = floor
        active = wanted.takeIf { it != Containment.NONE }
        return acts
    }
}
