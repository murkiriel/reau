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

    /** What the floor is put back to when the window ends: the usual lowest quantiser a codec uses, so a steady ride's keyframes are as they were. */
    const val QP_I_MIN_RELAXED = 10

    /** How long a window of containment lasts, from its start (from the first keyframe, at an opening): the keyframes in it are held, then the codec is let go. */
    const val WINDOW_MS = 2_500L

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

    /** What the encoder is configured with at its opening when the containment is the hard cap: the floor, from the very first keyframe. */
    fun floorFormatKeys(): Map<String, Int> = mapOf(KEY_QP_I_MIN to QP_I_MIN_FLOOR)

    /**
     * The codec's live parameters for [acts] and whether the sync frame is among them. [refreshPeriodFrames] is the intra refresh's period in frames (the encoder's rate hint: about a
     * second), 0 turning it off.
     */
    fun parameters(acts: List<TransitionAct>, refreshPeriodFrames: Int): Pair<Map<String, Int>, Boolean> {
        val map = LinkedHashMap<String, Int>()
        for (act in acts) {
            when (act) {
                TransitionAct.QP_FLOOR_ON -> map[KEY_QP_I_MIN] = QP_I_MIN_FLOOR
                TransitionAct.QP_FLOOR_OFF -> map[KEY_QP_I_MIN] = QP_I_MIN_RELAXED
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
        return "transition containment: $codec accepts ${accepts.text()}; " +
            "${TransitionKind.BLACK_SCREEN_RETURN.label}: ${inStream.label}; " +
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
 * - Otherwise, with `qp-bounds`: the floor goes up for the window, and the keyframe is asked for as before (inside a stream). At an opening the floor is already in the format
 *   ([TransitionPolicy.floorFormatKeys]) and the window starts at the first keyframe, so it never ends before the first picture exists.
 * - Otherwise nothing is asked of the codec (the ramp of the bitrate is the video loop's and the encoder's).
 * - Another [begin] in the middle of a window ends the old one's effect first, so a restart (which needs a whole keyframe) never finds the refresh on.
 */
class TransitionGuard(private val capBytes: Int = KeyframeCap.CAP_BYTES) {
    /** What the codec in use accepts, set by the encoder when it opens (a rebuilt encoder sets it again). */
    @Volatile var accepts: CodecAccepts = CodecAccepts.NONE

    /** What [begin] decided: the containment, what to do to the codec now, and whether the keyframe is still to be asked for by the caller. */
    class Begin(val containment: Containment, val acts: List<TransitionAct>, val askSync: Boolean, val line: String)

    /** What [tick] decided: what to do to the codec and the line for the log, if any. */
    class Tick(val acts: List<TransitionAct>, val line: String?)

    /** The keyframe of a transition seen by [keyframe]: the line for the log (the first keyframe after a transition began, with its size). */
    class Seen(val line: String?)

    private class Pending(val kind: TransitionKind, val containment: Containment, val sinceMs: Long)

    /** The stream's first keyframe went out (the dash's gate is open): only then can a picture's return be gradual. False from an opening and from a restart until its keyframe. */
    private var streamOpen = false

    private var active: Containment? = null
    private var activeKind: TransitionKind? = null

    /** When the window of [active] started; null at an opening until its first keyframe. */
    private var windowStartMs: Long? = null
    private var pending: Pending? = null
    private val counts = EnumMap<TransitionKind, Int>(TransitionKind::class.java)
    private var largestKeyframe = 0
    private var overCap = 0
    private var seenKeyframes = 0

    /** Whether the gradual refresh is on now: a keyframe asked for in the middle of it would only bring the big one back. */
    val gradualOn: Boolean @Synchronized get() = active == Containment.GRADUAL

    /**
     * The encoder opened ([kind]: an opening, a reconnection or an analog return, the kind of the loop that built it). [containment] is what was put in its format: with the hard cap the floor
     * is already on, and the window starts at the first keyframe ([keyframe]).
     */
    @Synchronized
    fun opened(kind: TransitionKind, containment: Containment, nowMs: Long) {
        count(kind)
        streamOpen = false
        active = containment.takeIf { it == Containment.HARD_CAP }
        activeKind = kind.takeIf { active != null }
        windowStartMs = null
        pending = Pending(kind, containment, nowMs)
    }

    /**
     * A transition begins on the running encoder (the picture changes under a stream that goes on, or the output restarts on it). Says what to do to the codec now and whether the
     * caller still asks for the keyframe: not with the gradual refresh, which is the point of it.
     */
    @Synchronized
    fun begin(kind: TransitionKind, nowMs: Long): Begin {
        val wanted = TransitionPolicy.containment(kind, accepts, streamOpen)
        if (!kind.inStream) streamOpen = false
        val acts = ArrayList<TransitionAct>()
        val before = active
        if (before != null && before != wanted) acts += undo(before)
        if (wanted != before) acts += doing(wanted)
        active = wanted.takeIf { it != Containment.NONE }
        activeKind = kind.takeIf { active != null }
        windowStartMs = nowMs
        pending = Pending(kind, wanted, nowMs)
        count(kind)
        val askSync = kind.inStream && wanted != Containment.GRADUAL
        val gradualNote = if (wanted == Containment.GRADUAL) " (no keyframe asked for, the picture comes in over ${TransitionPolicy.WINDOW_MS} ms)" else ""
        val line = "transition: ${kind.label}, ${wanted.label}$gradualNote"
        return Begin(wanted, acts, askSync, line)
    }

    /**
     * A keyframe of [bytes] (as sent to the dash) went out at [nowMs]. The first one after a transition began is the one the log tells, with how it compares to the cap; at an opening it also
     * starts the window of the floor.
     */
    @Synchronized
    fun keyframe(nowMs: Long, bytes: Int): Seen {
        streamOpen = true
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
        if (nowMs - started < TransitionPolicy.WINDOW_MS) return Tick(emptyList(), null)
        val kind = activeKind
        active = null
        activeKind = null
        windowStartMs = null
        val acts = undo(mode) + if (mode == Containment.GRADUAL) listOf(TransitionAct.SYNC_FRAME) else emptyList()
        return Tick(acts, "transition window over: ${kind?.label ?: "?"}, ${mode.label}, the codec is let go after ${nowMs - started} ms")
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

    private fun doing(c: Containment): List<TransitionAct> = when (c) {
        Containment.GRADUAL -> listOf(TransitionAct.REFRESH_ON)
        Containment.HARD_CAP -> listOf(TransitionAct.QP_FLOOR_ON)
        Containment.NONE -> emptyList()
    }

    private fun undo(c: Containment): List<TransitionAct> = when (c) {
        Containment.GRADUAL -> listOf(TransitionAct.REFRESH_OFF)
        Containment.HARD_CAP -> listOf(TransitionAct.QP_FLOOR_OFF)
        Containment.NONE -> emptyList()
    }
}
