package com.reau.app.dash.video

import com.reau.app.dash.DashConfig
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The regulator of the keyframe's size (the owner's decision of 28/11/2026): the dash decodes H.264 in software on a weak processor, so a big keyframe is the peak of its work
 * and of the traffic it takes, and the suspicion is that it is what stalls its network channel. A keyframe already made cannot be cut (the dash needs all of it), so the cap
 * is REGULATED: after each keyframe the bitrate the encoder is asked for is scaled by a [factor], so the next keyframes come out smaller.
 *
 * - A keyframe over [capBytes] (what goes to the dash: SPS, PPS and the picture): the wanted factor is multiplied by [OVERSHOOT_AIM] x cap / size (aiming a tenth under the cap),
 *   never under [FLOOR] in a passing cut and never under [SUSTAINED_FLOOR] otherwise.
 * - A cut is passing only when the [CALM_KEYFRAMES] keyframes before it brought no frame over its limit (keyframe or P frame) and the factor had a goal over [SUSTAINED_FLOOR], or it is the first after a
 *   restart: it may go down to [FLOOR], as deep as its
 *   frames ask until the next keyframe (the keyframe that closes the change of scene included). Frames over the limit that keep coming never take the factor under [SUSTAINED_FLOOR]. Under it, each keyframe
 *   that is not of a passing cut gives back [RAMP_STEP], whatever its size, up to [SUSTAINED_FLOOR]: no calm is needed to get there.
 * - [CALM_KEYFRAMES] keyframes in a row under [CALM_RATIO] of the cap: the factor climbs [RECOVER_STEP] per keyframe, up to 1.0. A keyframe between that and the cap holds it.
 * - One change of scene is one reduction: it puts out a big P frame and a big keyframe, in either order, or big frames in a row, and cutting for each on top of the other left the next frames with too few
 *   bytes (ride of 27/12/2026). A frame over its limit opens a scene when none of the [CALM_KEYFRAMES] keyframes before it was over the cap; the scene lasts to the next keyframe, and takes in that keyframe
 *   when a P frame opened it. The scene's one reduction is the one its BIGGEST frame asks for: each frame over its limit is sized against the factor in force when the scene began, never against the factor
 *   already cut, and can only deepen the cut. The factor then climbs back by [RAMP_STEP] to what was in force before. A keyframe over the cap after a keyframe over the cap opens no scene, so a phone whose
 *   keyframes are always over it rests at [SUSTAINED_FLOOR].
 * - Hysteresis: the codec is only asked for a new bitrate when the wanted factor is [MIN_CHANGE] away from the one asked last, or when it reaches 1.0 or [FLOOR], or comes back up to [SUSTAINED_FLOOR].
 *   [onKeyframe] says when ([Change]); the factor in force is [factor].
 *
 * - After a frame was held back by [FrameCeiling] the lasting floor does not apply until the scene that made it is over ([HeldFrameRest]): the factor stays at [FLOOR] until [CALM_KEYFRAMES] keyframes
 *   in a row are under [HeldFrameRest.CLEAR_BYTES], then climbs by [RECOVER_STEP] per such keyframe up to [SUSTAINED_FLOOR], where the rules above take over again. A bigger keyframe holds the factor,
 *   one over the big-frame ceiling takes it back to [FLOOR], and a restart ([startRamp]) forgets it all.
 *
 * Off ([enabled] false) the factor is 1.0 and nothing is ever changed: the bitrate is exactly the one asked for, as before. A phone whose keyframes stay under the
 * cap never leaves 1.0. Pure: no codec here; [DashEncoder] feeds it and applies [effective].
 */
class KeyframeCap(val enabled: Boolean = true, val capBytes: Int = CAP_BYTES, private val minChange: Double = MIN_CHANGE) {
    /** One change of the factor to be applied to the codec: the keyframe that caused it and whether it was over the cap (reduction) or the calm that recovers it. */
    class Change(
        val factor: Double, val keyframeBytes: Int, val overCap: Boolean, val capBytes: Int, val ramp: Boolean = false,
        /** The change was made by a frame (of [keyframeBytes]) over the big-frame ceiling ([onOversizeFrame]), not by a keyframe: [capBytes] is then that ceiling. */
        val oversize: Boolean = false,
    ) {
        /** A step back up to [SUSTAINED_FLOOR], whatever the size of the keyframe that gave it. */
        var back = false
            internal set

        /** A step of the rest after a held frame ([HeldFrameRest]). */
        var afterHeld = false
            internal set
    }

    private var wanted = 1.0
    private var calm = 0

    /** A restart's ramp is on ([startRamp]): each keyframe that is not over the cap raises the factor by [RAMP_STEP] up to [rampGoal]. */
    private var ramping = false
    private var rampGoal = 1.0

    /** Keyframes under the cap since the last one over it, counted up to [CALM_KEYFRAMES]: with that many, the next big frame begins a change of scene. */
    private var underCap = CALM_KEYFRAMES

    /** Keyframes since the last frame over its limit, a P frame too, counted up to [CALM_KEYFRAMES]: with that many, the next cut is a passing one, which may go down to [FLOOR]. */
    private var quiet = CALM_KEYFRAMES

    /** No frame over its limit has come out since the stream started or started again. */
    private var fresh = true

    /** The change of scene that is open, up to the next keyframe. */
    private var scene: Scene? = null

    /** On from a held frame until the scene that made it is over. */
    private val rest = HeldFrameRest()

    /**
     * A change of scene: whether a keyframe opened it, where the climb goes back to ([before]), the factor in force when it began ([start]), which its frames are sized against, and whether its cut is a
     * passing one ([passing]), which may go under [SUSTAINED_FLOOR].
     */
    private class Scene(val byKeyframe: Boolean, val before: Double, val start: Double, val passing: Boolean)

    /** The factor the codec was last asked with (1.0 until a change): [effective] is the bitrate asked times it. Read by the loop for the `idrcap=` of the log line. */
    @Volatile var factor = 1.0
        private set

    /**
     * A keyframe of [bytes] (SPS, PPS and the picture, as [sentBytes] counts it) came out. Returns what to ask of the codec when the factor in force must change, else null.
     * Called on the encoder's output thread, one keyframe at a time. It ends the change of scene that was open, and one over the cap may open its own.
     */
    @Synchronized
    fun onKeyframe(bytes: Int): Change? {
        if (!enabled || bytes <= 0) return null
        val over = bytes > capBytes
        // The keyframe over the cap of a scene a big P frame opened is still of that scene.
        // A new scene starts from the factor its frames were made with: what the codec was asked, or less when a smaller cut still waits for [MIN_CHANGE].
        val closing = scene?.takeIf { over && !it.byKeyframe }
        val passing = over && mayCutDeep
        val opens = over && closing == null && underCap >= CALM_KEYFRAMES
        scene = if (opens) Scene(byKeyframe = true, before = goalNow(), start = min(wanted, factor), passing = passing) else null
        underCap = if (over) 0 else min(CALM_KEYFRAMES, underCap + 1)
        quiet = if (over) 0 else min(CALM_KEYFRAMES, quiet + 1)
        if (over) fresh = false
        // A scene whose cut is not passing does not hold the factor under the sustained floor: its keyframe gives a step back like any other.
        if (closing != null && (closing.passing || wanted >= SUSTAINED_FLOOR)) return closeScene(closing, bytes)
        return regulate(bytes, over, passing, climbs = closing != null)
    }

    /** Whether a cut that begins now may go down to [FLOOR]: the first after a restart, or three keyframes after the last big frame with the factor already back over the sustained floor. */
    private val mayCutDeep get() = quiet >= CALM_KEYFRAMES && (fresh || goalNow() > SUSTAINED_FLOOR)

    /** A keyframe on its own: the rules of the class, over the factor wanted. With [climbs] (it closes a scene a P frame opened) a step back keeps the climb to what was in force before. */
    private fun regulate(bytes: Int, over: Boolean, passing: Boolean, climbs: Boolean): Change? {
        val climbing = ramping && !over
        // Under the sustained floor every keyframe but one of a passing cut gives a step back, over the cap or not.
        val back = !climbing && !passing && wanted < SUSTAINED_FLOOR
        val afterHeld = rest.on
        when {
            afterHeld -> {
                wanted = rest.next(bytes, wanted)
                calm = 0
                ramping = false
            }
            back -> {
                wanted = min(SUSTAINED_FLOOR, wanted + RAMP_STEP)
                calm = 0
                ramping = climbs && wanted < rampGoal
            }
            over -> {
                wanted = max(lowest(passing, wanted), wanted * OVERSHOOT_AIM * capBytes / bytes)
                calm = 0
                ramping = false
            }
            climbing -> {
                wanted = min(rampGoal, wanted + RAMP_STEP)
                calm = 0
                ramping = wanted < rampGoal
            }
            bytes < capBytes * CALM_RATIO -> if (++calm >= CALM_KEYFRAMES) wanted = min(1.0, wanted + RECOVER_STEP)
            else -> calm = 0
        }
        val atEdge = atEdge(wanted, factor)
        if (!atEdge && abs(wanted - factor) < minChange) return null
        factor = wanted
        return Change(factor, bytes, over, capBytes, ramp = climbing || back).also {
            it.back = back
            it.afterHeld = afterHeld
        }
    }

    /** The keyframe over the cap that ends a scene a P frame opened: it deepens the scene's cut if it asks for more, and the climb that frame armed goes on. */
    private fun closeScene(closing: Scene, bytes: Int): Change? {
        deepen(closing, bytes, capBytes)
        calm = 0
        ramping = wanted < rampGoal
        return if (lowered()) Change(factor, bytes, overCap = true, capBytes = capBytes, ramp = ramping) else null
    }

    /** A frame of [bytes] over [limit] in the scene [open]: the cut it asks of the factor the scene began with, taken only if it is deeper than the one in force. */
    private fun deepen(open: Scene, bytes: Int, limit: Int) {
        wanted = min(wanted, max(lowest(open.passing, wanted), open.start * OVERSHOOT_AIM * limit / bytes))
    }

    /** After a cut by a big frame: whether the codec is to be asked ([MIN_CHANGE], or the floor), and then [factor] is the new one. */
    private fun lowered(): Boolean {
        val unchanged = wanted == factor || (abs(wanted - factor) < minChange && wanted != FLOOR)
        if (!unchanged) factor = wanted
        return !unchanged
    }

    /**
     * The stream starts again for a dash that was quiet or lost (ride of 04/12/2026: the first keyframe after the reconnection was about 15 kB, 5 s before the dash
     * went quiet again): the next keyframes are asked at [RAMP_START] of the bitrate and each one that comes out under the cap raises it by [RAMP_STEP], up to the
     * factor that was in force (so a phone whose keyframes needed the cap keeps it). Returns the change to ask of the codec now, or null when nothing changes (off, or
     * already at or under [RAMP_START]).
     */
    @Synchronized
    fun startRamp(): Change? {
        if (!enabled) return null
        // A second restart in the middle of a ramp starts it over but keeps its goal: the factor in force before the first one, not the low one it had climbed to.
        if (!ramping) rampGoal = max(wanted, RAMP_START)
        wanted = min(wanted, RAMP_START)
        calm = 0
        ramping = wanted < rampGoal
        scene = null
        rest.stop()
        // What comes out first after a restart is judged on its own, not by what the stream that stopped brought.
        quiet = CALM_KEYFRAMES
        fresh = true
        if (wanted == factor) return null
        factor = wanted
        return Change(factor, 0, overCap = false, capBytes = capBytes, ramp = true)
    }

    /**
     * A frame of [bytes] that is not a keyframe the regulator reads (a P frame, [BigFrames]) came out over [ceilingBytes]: the bitrate asked of the codec dips by the same rule as for a keyframe over the cap
     * (a tenth under what would have fitted, never under [FLOOR] in a passing cut and [SUSTAINED_FLOOR] otherwise) and then climbs back by [RAMP_STEP] with each keyframe that is not over the cap, to the factor that was in force before: the dip is short, and
     * the factor the cap's own regulation had reached is never lost by it. A ramp already climbing keeps its goal. Returns the change to ask of the codec, or null when nothing changes (off, not over the
     * ceiling, already at the floor, or no deeper than the cut its change of scene already has). In a scene the frame is sized against the factor the scene began with, and in one a keyframe opened it also
     * arms the quick climb back to what was before. With [held] the frame was kept back and not sent: the cut goes straight to [FLOOR]. Called on the encoder's output thread, like [onKeyframe].
     */
    @Synchronized
    fun onOversizeFrame(bytes: Int, ceilingBytes: Int, held: Boolean = false): Change? {
        if (!enabled || bytes <= ceilingBytes) return null
        val open = scene
        rest.bigFrame(bytes)
        if (held) {
            rest.start()
            // The frame did not go out ([FrameCeiling]): a passing cut straight to the floor, whatever the scene, climbing back slowly ([HeldFrameRest]).
            rampGoal = open?.before ?: goalNow()
            wanted = FLOOR
            scene = null
            underCap = 0
        } else if (open == null) {
            val passing = mayCutDeep
            if (underCap >= CALM_KEYFRAMES) scene = Scene(byKeyframe = false, before = goalNow(), start = min(wanted, factor), passing = passing)
            rampGoal = goalNow()
            wanted = max(lowest(passing, wanted), wanted * OVERSHOOT_AIM * ceilingBytes / bytes)
        } else {
            if (open.byKeyframe) rampGoal = open.before
            deepen(open, bytes, ceilingBytes)
        }
        calm = 0
        quiet = 0
        fresh = false
        ramping = wanted < rampGoal
        return if (lowered()) Change(factor, bytes, overCap = false, capBytes = ceilingBytes, ramp = ramping, oversize = true) else null
    }

    /** Where a dip that begins now climbs back to: the goal of the ramp that is on, else the factor wanted. */
    private fun goalNow(): Double = if (ramping) rampGoal else max(wanted, RAMP_START)

    /** The bitrate to ask the codec for when the others want [baseBps]: theirs times the factor in force; theirs exactly when off or at 1.0. */
    fun effective(baseBps: Int): Int = if (factor == 1.0) baseBps else max(1, (baseBps * factor).roundToInt())

    /** The factor in force as the ride log writes it: `idrcap=0.82`. */
    fun text(): String = String.format(java.util.Locale.US, "idrcap=%.2f", factor)

    companion object {
        /**
         * The cap, in bytes of a keyframe that goes to the dash (16 kB: the owner's decision of 25/12/2026, in every build and with no switch; it was 50 kB from 28/11/2026). This cap holds no keyframe
         * back and asks for none again (only [FrameCeiling], far over it, does), so one the codec cannot bring under it only leaves the factor at [SUSTAINED_FLOOR].
         */
        const val CAP_BYTES = 16_000

        /** The factor never goes under this: the picture would be worth nothing under 40 % of the bitrate the rider's profile asks for. */
        const val FLOOR = 0.4

        /**
         * The lowest a lasting cut may take the factor (the owner's decision of 28/12/2026): the cap never leaves the video, for more than a passing cut, under the bitrate of the published 0.5.0,
         * 400 kbps in profile A and 200 in profile B. It is the share [DashConfig.PROFILE_FULL_BPS] is of today's [DashConfig.STRONG_FULL_BPS] (400/512, the same as 200/256): 0.78125.
         */
        const val SUSTAINED_FLOOR = DashConfig.PROFILE_FULL_BPS.toDouble() / DashConfig.STRONG_FULL_BPS

        /** A reduction aims a tenth under the cap, so the next keyframe, with the wobble of the encoder, is not over it again. */
        const val OVERSHOOT_AIM = 0.9

        /** A keyframe under this share of the cap is a calm one. */
        const val CALM_RATIO = 0.75

        /** Calm keyframes in a row before the factor starts to recover (1 s apart: 3 s of calm). */
        const val CALM_KEYFRAMES = 3

        /** What the factor recovers at each calm keyframe after that. */
        const val RECOVER_STEP = 0.05

        /** A restart's keyframes begin at this share of the bitrate ([startRamp]): the same as the floor, a keyframe about 40 % of the size. */
        const val RAMP_START = 0.4

        /** And each keyframe after it, 1 s apart, gives back this much: from the start to the full bitrate in 3 s. */
        const val RAMP_STEP = 0.2

        /** The codec is not asked again for a change of the factor smaller than this (except at 1.0 or the floor). */
        const val MIN_CHANGE = 0.03

        /** The lowest a cut may take the factor: [FLOOR] for a passing one, else [SUSTAINED_FLOOR] (or what is wanted already, when a passing cut has it under that: no cut raises it). */
        private fun lowest(passing: Boolean, wanted: Double): Double = if (passing) FLOOR else min(wanted, SUSTAINED_FLOOR)

        /** Whether the step to [wanted] from the [factor] asked last is told to the codec whatever its size: at 1.0, at [FLOOR], and on the way back up to [SUSTAINED_FLOOR]. */
        private fun atEdge(wanted: Double, factor: Double): Boolean =
            factor != wanted && (wanted == 1.0 || wanted == FLOOR || (factor < SUSTAINED_FLOOR && wanted >= SUSTAINED_FLOOR))

        /** The ride log's line for a [change] that asks the codec for [bps]: a keyframe over the cap, or the calm that gives the bitrate back. */
        fun changeLine(change: Change, bps: Int): String {
            val cause = if (change.afterHeld) {
                "IDR of ${change.keyframeBytes} B, after a held frame"
            } else if (change.oversize) {
                "frame of ${change.keyframeBytes} B over the ${change.capBytes} B big-frame ceiling, the bitrate dips and climbs back"
            } else if (change.back) {
                "IDR of ${change.keyframeBytes} B, a step back up to the lasting floor"
            } else if (change.overCap) {
                "IDR of ${change.keyframeBytes} B over the ${change.capBytes} B cap"
            } else if (change.ramp) {
                if (change.keyframeBytes > 0) "IDR of ${change.keyframeBytes} B, restart ramp climbing" else "stream restart, the first keyframes start small"
            } else {
                "IDR of ${change.keyframeBytes} B, calm, giving the bitrate back"
            }
            return String.format(java.util.Locale.US, "keyframe cap: %s -> bitrate %d kbps (idrcap=%.2f)", cause, bps / 1000, change.factor)
        }

        private const val NAL_SPS = 7
        private const val NAL_PPS = 8

        /**
         * What the dash is sent for the keyframe of the encoder's output buffer [idr]: the picture's own bytes plus the parameter sets the processor puts before it
         * ([NalProcessor]), [parameterSetBytes] being the size of the encoder's SPS/PPS buffer; an encoder that puts the parameter sets in front of the keyframe itself
         * already counts them.
         */
        fun sentBytes(idr: ByteArray, parameterSetBytes: Int): Int =
            if (firstNalType(idr).let { it == NAL_SPS || it == NAL_PPS }) idr.size else idr.size + parameterSetBytes

        /** Type of the NAL unit after the first start code (00 00 01 or 00 00 00 01), or -1. */
        private fun firstNalType(annexB: ByteArray): Int {
            var i = 0
            while (i < annexB.size && annexB[i].toInt() == 0) i++
            val startCode = i >= 2 && i + 1 < annexB.size && annexB[i].toInt() == 1
            return if (startCode) annexB[i + 1].toInt() and 0x1F else -1
        }
    }
}

/**
 * What [KeyframeCap] does between a frame held back by [FrameCeiling] and the end of the scene that made it: the bitrate stays down while the keyframes are big, and climbs slowly once they are well under
 * the ceiling, so the same scene does not bring the big frame back a second later. Pure; [KeyframeCap] calls it under its own lock.
 */
internal class HeldFrameRest {
    var on = false
        private set

    // Keyframes in a row under [CLEAR_BYTES].
    private var clear = 0

    fun start() {
        on = true
        clear = 0
    }

    fun stop() {
        on = false
    }

    /** A frame of [bytes] that is no keyframe of the regulator's came out over its ceiling, or was held. */
    fun bigFrame(bytes: Int) {
        if (bytes > CLEAR_BYTES) clear = 0
    }

    /** The factor after a keyframe of [bytes] that went out with [wanted] in force; it ends the rest on reaching the lasting floor. */
    fun next(bytes: Int, wanted: Double): Double {
        if (bytes > CLEAR_BYTES) {
            clear = 0
            return if (bytes > FrameCeiling.LIMIT_BYTES) KeyframeCap.FLOOR else wanted
        }
        clear = minOf(clear + 1, KeyframeCap.CALM_KEYFRAMES)
        if (clear < KeyframeCap.CALM_KEYFRAMES) return wanted
        val next = minOf(KeyframeCap.SUSTAINED_FLOOR, wanted + KeyframeCap.RECOVER_STEP)
        on = next < KeyframeCap.SUSTAINED_FLOOR
        return next
    }

    companion object {
        /** A keyframe up to this is well under the ceiling. */
        const val CLEAR_BYTES = 40_000
    }
}
