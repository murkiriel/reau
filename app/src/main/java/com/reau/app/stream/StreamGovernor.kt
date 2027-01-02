package com.reau.app.stream

import com.reau.app.dash.DashConfig
import com.reau.app.dash.NavProfileMode
import com.reau.app.util.StageReport
import com.reau.app.util.StageStats
import com.reau.app.util.StageTotals
import com.reau.app.video.DashCompositor
import java.util.Locale

/**
 * The decisions of the video loop, with the clock and every measurement passed in, so they run in a plain JVM
 * test. It applies the stream rules ([DashLogic]) to
 * a source that is Android Auto instead of a map:
 *
 * - **Pace.** The still pace until the dash has confirmed the first frame of the stream; then a tick at the
 *   stream's rate. Which ticks carry a frame is the compositor's business: a new picture, or a repeat every idle
 *   interval. The rate is fixed for the whole stream: the full pace it was started with (`fullFps`, 6 in the app), half of
 *   it in the REDUCED tier; on a light screen (not the navigation's) it is 6 whatever the pace and the tier, or what the heat of the start left of it ([LightScreen]). Nothing raises or lowers it by what a window measured
 *   (the ladder that did, `AutoFpsController`, could not be reached with the fixed ceiling and was cut on 14/11/2026).
 * - **Bitrate.** The ceiling ([bitrateCeilingBps], 512 kbps in the app, raised as needed so the rate keeps [DashLogic.MIN_BITS_PER_FRAME]) is the
 *   bitrate at every moment, set once by [start] and never again (no poll returns an [Action.SetBitrate]): a REDUCED tier, a still picture and the
 *   start ramp change the pace, never the bits (the owner found 200 kbps bad on the dash, and a ceiling that is fixed at 512 has nothing to halve;
 *   plan 32, 20/11/2026). The one exception (0.4.1, 28/11/2026; always given in the app): with [profileBBitrateBps] given, profile B has its own
 *   lighter bitrate, asked for as the pace goes into B and given back as it leaves ([bitrateChange]); with none, everything above holds.
 * - **Keyframes.** Every [keyframeSec] seconds, fixed for the whole stream (1 in the app). Nothing a window measured changes it (the
 *   interval that chose 1 or 2 s by itself, `AutoKeyframeController`, was never reached with the fixed 1 s and was cut on 14/11/2026).
 *   Below the encoder's own pace, and at it once the encoder has let two of its own intervals go by, the loop asks for them by the clock, but never on top of the encoder's own ([DashLogic.paceAskDue], R59): the keyframes a second
 *   stay at the rider's interval whether the codec keeps its interval or not (the window's line says `idr/s=` and who made them).
 * - **Keyframes while still.** One every [DashLogic.IDLE_SYNC_EVERY_MS], when the encoder's own would be further
 *   apart than that.
 * - **The window.** Every [windowMs] one line with the stream's measurements, the bike's speed and
 *   Wi-Fi among it ([LinkWindow]), ending with what the window showed ([windowVerdict]). A window only writes its line:
 *   it never asks for a new encoder. The one rebuild left is the loop's own, for an encoder that failed ([rebuildAction]).
 * - **The navigation profiles** change the pace, never the encoder or the bitrate: the encoder is always built
 *   for the full rate ([encoderFps]) and REDUCED just feeds it fewer frames, at the same bitrate, so a change
 *   of tier costs no rebuild. The last tier is held [NAV_HOLD_MS] when the data it came from goes missing.
 *
 * A window is judged only if the stream ran at its full rate for all of it AND the compositor had a frame for
 * (nearly) every tick: a source slower than the rate says nothing about what the phone or the dash can take.
 */
@Suppress("TooManyFunctions", "LongParameterList") // one small function per case; the parameters are the knobs of one stream
internal class StreamGovernor(
    /** The pace of the full profile, for the whole stream: the rider's ceiling, already under what the phone's heat allowed at the start. */
    fullFps: Int,
    private val clockSlowPercent: Int = 0,
    private val windowMs: Long = WINDOW_MS,
    private val bitrateCeilingBps: Int = DashConfig.MAX_STREAM_BITRATE_BPS,
    /** The keyframe interval, in seconds, for the whole stream. 0 (a stored "automatic", which is no more) or less is read as [DEFAULT_KEYFRAME_SEC]. */
    keyframeSec: Int = DashConfig.KEYFRAME_INTERVAL_AUTO,
    /** The pace on a light screen of Android Auto ([LightScreen]); 0: off, the pace is always the profile's. Never above the full pace of the app ([DashConfig.PROFILE_FULL_FPS]); it may be above the stream's ([fullFps]). Already under what the heat allowed at the start, as [fullFps] is. */
    private val lightScreenFps: Int = 0,
    /**
     * Profile B's own bitrate ("Vídeo mais leve no perfil B", 0.4.1: [DashConfig.STRONG_REDUCED_BPS]): while the stream is at B's pace the encoder is asked for this,
     * and for [activeBitrateBps] again when it leaves B. Null (a test that does not give it): B keeps A's bitrate and no poll asks for one, as before.
     */
    private val profileBBitrateBps: Int? = null,
    /**
     * Profile B's own pace (the rider's [com.reau.app.settings.VideoPace]: 4 fps against A's 6 in REau's pace, which is not the half of it): B runs at this while it is under A's, else (null, or A lowered
     * by the heat to this or less) at the exact half of A as always.
     */
    private val reducedFpsOverride: Int? = null,
    /** Whether the route's profiles move the pace. False for a wallpaper with a moving picture marked: one profile, A's, for the whole stream. */
    private val navProfiles: Boolean = true,
) {
    /** What happened since the previous poll ([dashAcks] is the dash's running total). */
    data class Poll(
        val nowMs: Long,
        val compositor: DashCompositor.Stats,
        val framesOut: Int,
        val bytesOut: Long,
        /** The keyframes of this poll: how many, the biggest one's bytes and RTP packets. */
        val keyframes: Int = 0,
        val keyBytesMax: Int = 0,
        val keyPacketsMax: Int = 0,
        val lateFrames: Int,
        val encodeNs: Long,
        val dashAcks: Long,
        val firstFrameConfirmed: Boolean,
        val thermalOk: Boolean = true,
        /** The bike's speed and Wi-Fi at this poll, for the window's line. */
        val link: LinkSample? = null,
        /** The navigation profiles' input: the distance to the next maneuver and the route's speed, read every poll. */
        val navSample: NavSample? = null,
        /** Android Auto's screen in front is a light one (its app menu). */
        val lightScreen: Boolean = false,
        /** Each frame's time in the encoder in this poll (the same time [encodeNs] sums), for the window's worst and 95th percentile. */
        val encode: StageStats = StageStats.EMPTY,
        /**
         * The debug build's FPS test card: the pace it forces on the stream (the rider's choice already under the heat's ceiling, [ThermalCeiling]) and the
         * choice itself, or null with the card off. Read live every poll, like [link].
         */
        val fpsTest: Int? = null,
        val fpsTestAsked: Int? = null,
        /** The factor the keyframe's size regulator ([com.reau.app.dash.video.KeyframeCap]) holds the bitrate at, for `idrcap=` at the end of the window's line; null with it off (no field). */
        val keyframeCapFactor: Double? = null,
        /** The longest `rtpSocket.send` of the video since the previous poll, in ns ([com.reau.app.dash.RtpSendTime]); 0: none measured. For `send_max=` of the window's line. */
        val sendMaxNs: Long = 0L,
        /** The longest write of the video recording since the previous poll, in ns; null: the stream is not being recorded. For `rec_max=`. */
        val recordMaxNs: Long? = null,
        /** How long the way out of the video stood still at this poll, in ms ([OutputWatch.takeStalledMs]); 0 while it flows. For `out_stall=`. */
        val outStalledMs: Long = 0L,
    )

    /**
     * The navigation profiles' live input, read every poll like [Poll.link]: each data field is trusted only when its
     * own switch ([maneuverProfileEnabled]/[speedProfileEnabled]) is on; both data fields are null at exactly the
     * same time — no active route — since [NavSpeed] only has a reading when `distanceToManeuverMeters` does too.
     */
    data class NavSample(
        val maneuverProfileEnabled: Boolean,
        val speedProfileEnabled: Boolean,
        val distanceToManeuverMeters: Int?,
        val speedKmh: Double?,
        /** Only matters with both switches on and disagreeing — see [NavProfileMode]. */
        val mode: NavProfileMode = NavProfileMode.OTIMISTA,
    )

    sealed interface Action {
        data class SetPace(val pace: DashCompositor.Pace) : Action
        data class SetBitrate(val bps: Int) : Action
        data class RequestSync(val reason: String) : Action

        /** Replace the encoder: its rate hint and keyframe interval are fixed when it is prepared. */
        data class Rebuild(
            val fps: Int,
            val keyframeSec: Int,
            val bitrateBps: Int,
            /** What the encoder is asked for as its own interval, in seconds ([StreamGovernor.encoderKeyframeSec]); the rider's [keyframeSec] when the pace never goes above the encoder's. */
            val encoderKeyframeSec: Int = keyframeSec,
        ) : Action
        data class Log(val line: String) : Action

        /** What the last second measured, for the stats text on the dash's video (every second). */
        data class Stats(val sentFps: Double, val kbps: Double) : Action
    }

    /** One measurement window. */
    private class Window(val startMs: Long, val ackStart: Long) {
        var frames = 0
        var bytes = 0L
        var source = 0
        var drawn = 0
        var repeated = 0
        var composeNs = 0L
        val tickWaits = ArrayList<Double>()
        var encodeNs = 0L
        var late = 0
        var keyframes = 0
        var encoderKeyframes = 0
        var askedKeyframes = 0
        var keyGapMaxMs = 0L
        var keyBytesMax = 0
        var keyPacketsMax = 0
        var sendMaxNs = 0L
        var recordMaxNs: Long? = null
        var outStalledMs = 0L
        var allFull = true
        var thermalOk = true
        var wakeups = 0
        var closing = 0
        val compose = StageTotals()
        val encode = StageTotals()
        val look = StageTotals()
        val latch = StageTotals()
        val link = LinkWindow()

        fun add(p: Poll, full: Boolean, k: PollKeyframes) {
            frames += p.framesOut
            bytes += p.bytesOut
            source += p.compositor.sourceFrames
            drawn += p.compositor.drawn
            repeated += p.compositor.repeated
            composeNs += p.compositor.composeNs
            tickWaits += p.compositor.tickWaitsMs
            encodeNs += p.encodeNs
            late += p.lateFrames
            keyframes += p.keyframes
            encoderKeyframes += k.encoder
            askedKeyframes += k.asked
            keyGapMaxMs = maxOf(keyGapMaxMs, k.gapMs)
            keyBytesMax = maxOf(keyBytesMax, p.keyBytesMax)
            keyPacketsMax = maxOf(keyPacketsMax, p.keyPacketsMax)
            sendMaxNs = maxOf(sendMaxNs, p.sendMaxNs)
            p.recordMaxNs?.let { recordMaxNs = maxOf(recordMaxNs ?: 0L, it) }
            outStalledMs = maxOf(outStalledMs, p.outStalledMs)
            allFull = allFull && full
            thermalOk = thermalOk && p.thermalOk
            wakeups += p.compositor.wakeups
            closing += p.compositor.closing
            compose.add(p.compositor.compose)
            look.add(p.compositor.look)
            latch.add(p.compositor.latch)
            encode.add(p.encode)
            link.add(p.link)
        }
    }

    /** The full pace on an even step, like every rate. */
    private val fullFps = DashConfig.snapStreamFps(fullFps)
    private val maneuverProfile = ManeuverProfile()
    private val speedProfile = SpeedProfile()
    private var navTier: QualityTier? = null
    private val lightScreen = LightScreen()
    private var lightOn = false

    // The last verdict a profile gave and when, held while its data is missing (NAV_HOLD_MS).
    private var heldTier: QualityTier? = null
    private var heldAtMs = 0L

    // When the tier last changed from one tier to the other (NAV_DWELL_MS keeps it that long); none yet at the start.
    private var tierChangedAtMs = Long.MIN_VALUE / 2

    /** A profile is switched on: with none, the tier held for missing data is let go at once. */
    private var navProfilesOn = false

    private var dashAckSeen = false

    // What each pace really cost in bits ([PaceBitrateLog]); its line goes to the log every 5 minutes and at the end ([paceSummary]).
    private val paceLog = PaceBitrateLog()

    /** What the stream is at now, for [PaceBitrateLog]: the light screens, profile B, or profile A. */
    private fun paceKind(): PaceBitrateLog.Kind = when {
        testFps != null -> PaceBitrateLog.Kind.TEST
        lightOn -> PaceBitrateLog.Kind.LIGHT
        navTier == QualityTier.REDUCED -> PaceBitrateLog.Kind.B
        else -> PaceBitrateLog.Kind.A
    }

    /** The pace the stream is at now, in one word (A, B, light or test): the profile the log of the recovery tool says. */
    val paceLabel: String get() = paceKind().label

    /** The log's line of the end of the stream: the average bitrate of each pace over the whole stream; null while none has any time. */
    fun paceSummary(): String? = paceLog.line()

    /**
     * The same line every 5 minutes of stream: [nowMs] is the loop's clock, the one of [Poll.nowMs]; null until the interval is over. It is not an
     * [Action] on purpose: the golden traces of the governor (GovernadorOuroTest) are of its actions, and a line about the log itself does not belong in them.
     */
    fun periodicPaceSummary(nowMs: Long): String? = paceLog.periodicLine(nowMs)

    /** Both profiles as the stream starts, for the "video loop start" line: pace and bitrate of A and of B (the pace's own B, A's bitrate or its own lighter one). */
    val profilesText: String
        get() = if (!navProfiles) "one profile $fullFps fps / ${activeBitrateBps / 1000} kbps"
        else "profile A $fullFps fps / ${activeBitrateBps / 1000} kbps, B ${profileBFps(fullFps)} fps / ${profileBBps / 1000} kbps" +
            if (profileBBitrateBps != null) " (lighter B)" else ""

    /** The bitrate of profile B: its own lighter one ([profileBBitrateBps]), else A's. */
    private val profileBBps: Int get() = profileBBitrateBps ?: activeBitrateBps

    /** The bitrate the stream should be at now: profile B's while the pace is B's ([paceKind]), else the active one. */
    private fun wantedBitrateBps(): Int = if (paceKind() == PaceBitrateLog.Kind.B) profileBBps else activeBitrateBps

    /**
     * A [Action.SetBitrate] when the pace moved into or out of profile B and B has its own bitrate ([profileBBitrateBps]); with none, never (B keeps A's bitrate, as before).
     * Not before [start] has set the first one. A line in the log says the bitrate now in force.
     */
    private fun bitrateChange(): List<Action> {
        if (profileBBitrateBps == null || bitrateBps == 0) return emptyList()
        val wanted = wantedBitrateBps()
        if (wanted == bitrateBps) return emptyList()
        val before = bitrateBps
        bitrateBps = wanted
        val which = if (paceKind() == PaceBitrateLog.Kind.B) "profile B, lighter" else "profile ${paceKind().label}"
        return listOf(Action.Log("bitrate ${before / 1000} -> ${wanted / 1000} kbps ($which)"), Action.SetBitrate(wanted))
    }

    /**
     * The pace of the stream now: the FPS test card's when it is on ([testFps]: it is above the profiles, the light screens and so, in the compositor, the rest, to
     * measure the dash at the pace chosen), else the profile's, or on a light screen the light screens' ([LightScreen]).
     */
    val fps: Int get() = testFps ?: if (lightOn) LightScreen.fps(lightScreenFps) else profileFps

    /** The pace the debug build's FPS test card forces, null while it is off; set by [useTestRate] (the loop at the start, every poll after). */
    var testFps: Int? = null
        private set

    /** The pace of the profile (the navigation tier, or the full pace with none), without the light-screen pace: what the heat is judged against. */
    val profileFps: Int get() = navTier?.let(::tierFps) ?: fullFps

    /** The keyframe interval of the stream, in seconds: the one it was started with, never changed. */
    val keyframeSec: Int = keyframeSec.takeIf { it > 0 } ?: DEFAULT_KEYFRAME_SEC

    /**
     * The rate the encoder is built for (its frame-rate hint, and so the bits each frame gets): always the full pace.
     * REDUCED only feeds it fewer frames ([fps]), so a frame keeps its bits and a change of tier needs no new encoder.
     */
    val encoderFps: Int get() = fullFps

    /**
     * The fastest pace the stream can have on this encoder: the light screens' ([lightScreenFps], 6) when it is above the encoder's rate hint
     * ([encoderFps], 6 unless a hot phone lowered it), else the hint itself. The encoder's keyframe interval is counted in frames at the hint,
     * so it is made longer than the rider's seconds at this pace ([encoderKeyframeSec]) and the loop asks for the keyframes by the clock. The FPS test card's pace
     * counts too, so a test above the encoder's rate keeps the keyframe at 1 s ([onPoll] asks for a new encoder when the interval to ask for changes).
     */
    val gopFps: Int get() = maxOf(if (lightScreenFps > 0) maxOf(encoderFps, lightScreenFps) else encoderFps, testFps ?: 0)

    /** The `KEY_I_FRAME_INTERVAL` for the encoder, in seconds: [keyframeSec] made longer for [gopFps] ([DashLogic.encoderKeyframeSec]). */
    val encoderKeyframeSec: Int get() = DashLogic.encoderKeyframeSec(keyframeSec, gopFps, encoderFps)

    /** The bitrate the encoder is built for and the stream runs at: the ceiling, raised as needed so the pace keeps its bits per frame ([DashLogic.effectiveActiveBitrate]). */
    val activeBitrateBps: Int get() = DashLogic.effectiveActiveBitrate(bitrateCeilingBps, encoderFps)

    /**
     * FULL is the full pace, never above what the dash has already shown it can hold. REDUCED is B's pace ([profileBFps]): the pace of the rider's choice when it is under A's (4 of 6 in REau's, 2 of 4 in the Original's),
     * else half of A, allowed down to [NAV_MIN_FPS] (2, REau's idle pace too, `DashEncoder.kt`'s idle pace), below [DashConfig.MIN_STREAM_FPS] on purpose: that floor is about the full pace, not this deliberate, bounded
     * reduction. Without an own pace of B (the plain settings of the tests) or with A lowered by the heat to B's, B is the EXACT half of A, odd or not (4/2 on a hot phone), from the same floor.
     */
    private fun tierFps(tier: QualityTier): Int = when (tier) {
        QualityTier.FULL -> fullFps
        QualityTier.REDUCED -> profileBFps(fullFps)
    }

    private fun profileBFps(full: Int): Int =
        reducedFpsOverride?.takeIf { it < full }?.coerceAtLeast(NAV_MIN_FPS) ?: (full / 2).coerceAtLeast(NAV_MIN_FPS)

    private var pace: DashCompositor.Pace? = null

    // The keyframe interval the running encoder was asked for ([encoderKeyframeSec] at its start or rebuild): when the test card changes what it should be, the encoder is rebuilt.
    private var builtKeyframeSec = 0
    private var bitrateBps = 0
    private var lastPictureAtMs: Long? = null
    private var lastSyncAtMs = 0L

    // R59: the keyframes the encoder gives out by itself, told from the ones that answer a request: a request is waited for ([askOutstanding], asked at [askedAtMs]) and the next keyframe
    // answers it (for the window's line); a keyframe that comes with none waited for is the encoder's own ([lastKeyOwn]). The pace's request counts from the last keyframe that came
    // out, of either kind and whoever it answers ([lastKeyMs], the poll that saw it; [DashLogic.paceAskDue], B3); it is also what the longest gap between two of them in the window's
    // line is read from (`keygap_max=`).
    private var lastKeyOwn = false
    private var lastKeyMs = -1L
    @Volatile private var askOutstanding = false // also read by [askInMs], on the encoder's output thread
    private var askedAtMs = 0L

    // The pace's keyframes are asked for by the loop now, with the picture moving ([DashLogic.paceSyncNeeded]): only then does [onClock] ask.
    private var clockAsks = false

    // The frames sent since the last keyframe or request, for an encoder that does not keep its interval ([DashLogic.keyframeOverdue]); -1 until the stream's first keyframe has come.
    private var framesSinceKey = -1

    // An encoder that let two of its intervals go by, in this stream: from then on it is asked for a keyframe by the clock, on any Android (the owner's decision of 01/01/2027; seen on 10 and 11), until it
    // makes one of its own again.
    private var ownKeyframesMissed = false
    private var window: Window? = null

    // The stats text's own second: updated every second, not every 5 s window.
    private var statsStartMs = -1L
    private var statsFrames = 0
    private var statsBytes = 0L
    private val syncReasons = LinkedHashMap<String, Int>()

    /**
     * The encoder to build when the running one failed: the rate it is built for and the bitrate
     * that is applied now. It used to be built for the pace's fps and the full bitrate, so a stream that was still (or in the
     * reduced profile) came back at the full bitrate with the pace unchanged, and nothing set it right (audit of 20/10/2026).
     */
    fun rebuildAction(): Action.Rebuild =
        Action.Rebuild(encoderFps, keyframeSec, bitrateBps.takeIf { it > 0 } ?: activeBitrateBps, encoderKeyframeSec)

    /** A stream to the dash begins: the still pace, the still bitrate, and a keyframe. */
    fun start(nowMs: Long): List<Action> {
        pace = null
        bitrateBps = 0
        builtKeyframeSec = encoderKeyframeSec
        framesSinceKey = -1
        ownKeyframesMissed = false
        paceLog.start(nowMs)
        lastPictureAtMs = null
        window = null
        statsStartMs = -1L
        return paceChange(firstFrameConfirmed = false) + startBitrate() + sync("stream start", nowMs)
    }

    /** A keyframe was asked for by someone else (a stream restart): it counts in the window's line. */
    fun syncRequested(reason: String, nowMs: Long) {
        sync(reason, nowMs)
    }

    fun onPoll(p: Poll): List<Action> {
        // The frames and bytes of this poll were sent at the pace in force before it changes anything.
        paceLog.add(paceKind(), fps, p.framesOut, p.bytesOut, p.nowMs)
        if (p.compositor.drawn > 0) lastPictureAtMs = p.nowMs
        val testChange = useTestRate(p.fpsTest, p.fpsTestAsked)
        val lightChange = updateLight(p)
        val moving = lastPictureAtMs?.let { p.nowMs - it < MOTION_HOLD_MS } ?: false
        val full = DashLogic.fullRate(moving, p.firstFrameConfirmed)
        val tierChange = updateNavOverride(p.navSample, p.nowMs)
        val actions = mutableListOf<Action>()
        tierChange?.let { actions += it }
        lightChange?.let { actions += it }
        testChange?.let { actions += it }
        actions += encoderIntervalChange()
        actions += paceChange(p.firstFrameConfirmed)
        // Profile B's own bitrate (0.4.1): asked for as the pace goes into B and given back as it leaves.
        actions += bitrateChange()
        // A tier change, a light screen and a profile switched on or off move the pace only: what the
        // encoder is built for ([encoderFps]) never moves, so no poll asks for a new encoder here.
        val keyframes = tellKeyframes(p)
        countSinceKey(p)
        actions += idleSync(full, p.nowMs)
        // After the pace's and the still picture's own requests: each starts the count again, so this one never comes on top of theirs.
        actions += overdueSync(p.nowMs)
        actions += account(p, full, keyframes)
        actions += statsSecond(p)
        return actions
    }

    /**
     * The frames and bytes sent in the last second: one [Action.Stats] when a second has gone by since the previous one.
     * The first poll only starts counting (what it carries came before).
     */
    private fun statsSecond(p: Poll): List<Action> {
        if (statsStartMs < 0) {
            statsStartMs = p.nowMs
            statsFrames = 0
            statsBytes = 0L
            return emptyList()
        }
        statsFrames += p.framesOut
        statsBytes += p.bytesOut
        val elapsedMs = p.nowMs - statsStartMs
        if (elapsedMs < STATS_MS) return emptyList()
        val stats = Action.Stats(DashLogic.computeActualFps(statsFrames, elapsedMs), statsBytes * 8.0 / elapsedMs)
        statsStartMs = p.nowMs
        statsFrames = 0
        statsBytes = 0L
        return listOf(stats)
    }

    /**
     * The navigation profiles, read live every poll, nothing baked in at construction (same pattern as [Poll.link]). A
     * profile with no data this poll (the route's speed or distance missing for a moment) keeps its last verdict for
     * [NAV_HOLD_MS] instead of falling back to the full pace at once: that fall-back, and the way back, caused
     * most of the encoder rebuilds measured in use. A log line when the tier changes (null: no override).
     */
    private fun updateNavOverride(sample: NavSample?, nowMs: Long): Action? {
        if (!navProfiles) return null
        navProfilesOn = sample != null && (sample.maneuverProfileEnabled || sample.speedProfileEnabled)
        val before = navTier
        val verdict = combineNavTier(sample)
        if (verdict != null) {
            heldTier = verdict
            heldAtMs = nowMs
        } else if (!navProfilesOn || nowMs - heldAtMs >= NAV_HOLD_MS) {
            heldTier = null
        }
        navTier = afterDwell(before, verdict ?: heldTier, nowMs)
        if (navTier == before) return null
        val why = if (verdict == null) "no data for ${NAV_HOLD_MS / 1000} s" else "data"
        return Action.Log("nav profile: ${before ?: "none"} -> ${navTier ?: "none"} ($why), pace $fps fps, encoder $encoderFps fps")
    }

    /**
     * A change from one tier to the other waits until the tier has been kept [NAV_DWELL_MS]; the first verdict, a return from
     * no data and the fall to no data are not changes of that kind and are never delayed. A tier taken from no tier starts
     * the count too (without it, a FULL taken from no tier was seen turning REDUCED 6 s later).
     */
    private fun afterDwell(before: QualityTier?, wanted: QualityTier?, nowMs: Long): QualityTier? {
        if (before == null && wanted != null) tierChangedAtMs = nowMs
        return when {
            before == null || wanted == null || wanted == before -> wanted
            nowMs - tierChangedAtMs < NAV_DWELL_MS -> before
            else -> {
                tierChangedAtMs = nowMs
                wanted
            }
        }
    }

    /** No switch enabled (or no active route) is null — no tier, the full pace stands. With
     *  one switch enabled and data, its own verdict stands. With both and disagreeing, [NavSample.mode] decides:
     *  OTIMISTA takes whichever says FULL, PESSIMISTA whichever says REDUCED. */
    private fun combineNavTier(sample: NavSample?): QualityTier? {
        if (sample == null) return null
        val maneuverTier = if (sample.maneuverProfileEnabled) maneuverProfile.onSample(sample.distanceToManeuverMeters) else null
        val speedTier = if (sample.speedProfileEnabled) speedProfile.onSample(sample.speedKmh) else null
        val tiers = listOfNotNull(maneuverTier, speedTier)
        val wins = if (sample.mode == NavProfileMode.OTIMISTA) QualityTier.FULL else QualityTier.REDUCED
        val loses = if (wins == QualityTier.FULL) QualityTier.REDUCED else QualityTier.FULL
        return when {
            tiers.isEmpty() -> null
            tiers.any { it == wins } -> wins
            else -> loses
        }
    }

    /**
     * The FPS test card's pace ([fps], null with the card off) for the stream from now on, with what the rider [asked] (the heat may have taken some of it): above the profiles, the
     * light screens and the input burst. A log line when it changes, which says when the heat lowered it. Nothing else of the stream moves: the bitrate ceiling and the picture are fixed.
     */
    fun useTestRate(fps: Int?, asked: Int?): Action? {
        if (fps == testFps) return null
        val before = this.fps
        testFps = fps
        val line = if (fps == null) {
            "fps test card: off, pace back to the profile's ${this.fps} fps (was $before)"
        } else {
            "fps test card: pace $fps fps (was $before)" + if (asked != null && asked != fps) ", $asked asked, lowered by the heat" else ""
        }
        return Action.Log(line)
    }

    /** A new encoder when the keyframe interval it was built for is not the one to ask for now ([gopFps] moved with the test card); the loop rebuilds it as it does a failed one. */
    private fun encoderIntervalChange(): List<Action> {
        if (builtKeyframeSec == 0 || encoderKeyframeSec == builtKeyframeSec) return emptyList()
        builtKeyframeSec = encoderKeyframeSec
        return listOf(rebuildAction())
    }

    /** Whether the light-screen pace is on after this poll; a line in the log when it changes. */
    private fun updateLight(p: Poll): Action? {
        if (lightScreenFps <= 0) return null
        val was = lightOn
        // With the first frame confirmed only: before the dash has shown it takes the picture the pace is the profile's. The reduced
        // profile (far from a maneuver, or fast) does not hold it back: it is where the rider's menu was a 2 fps picture (21/10/2026).
        val light = p.lightScreen && p.firstFrameConfirmed
        lightOn = lightScreen.update(light, p.nowMs)
        if (lightOn == was) return null
        val said = if (lightOn) "up to $fps fps (the app menu or an app of Android Auto)" else "back to the profile's $fps fps"
        return Action.Log("light screen: pace $said")
    }

    private fun paceChange(firstFrameConfirmed: Boolean): List<Action> {
        val (activeMs, idleMs) = DashLogic.frameIntervalsMsForFps(fps)
        // The start ramp: the still pace (half of the full one) until the dash has shown the first frame of the stream, then the profile's pace.
        val wanted = DashCompositor.Pace(if (firstFrameConfirmed) activeMs else idleMs, idleMs, clockSlowPercent)
        if (wanted == pace) return emptyList()
        pace = wanted
        return listOf(Action.SetPace(wanted))
    }

    /**
     * The bitrate is the ceiling at every moment (see the class comment): the one [Action.SetBitrate] of the stream, made by [start]. [onPoll] has none: [activeBitrateBps]
     * is made of [bitrateCeilingBps], [encoderFps] ([fullFps]) and a constant, all fixed when the governor is made, so after [start] it can never differ from [bitrateBps]
     * (the guard that asked every poll whether it did never fired in any ride log of 25/11/2026, on the 6 fps CBR phone or on the 4 fps MediaTek VBR pilots, and was cut
     * on 26/11/2026, plan 35 step G). The encoder is already built for this bitrate ([VideoLoop]), so the action only repeats it and writes `bitrate=` in the log.
     */
    private fun startBitrate(): Action.SetBitrate {
        bitrateBps = activeBitrateBps
        return Action.SetBitrate(bitrateBps)
    }

    /**
     * While the stream runs full the count does not run: the first request comes a whole interval after it stops. The
     * encoder places a keyframe every [encoderFps] × keyframeSec frames, so at a pace below its rate (REDUCED) they
     * would come further apart than the rider's interval: one is asked for at the interval itself.
     */
    private fun idleSync(full: Boolean, nowMs: Long): List<Action> {
        if (full) return paceSync(nowMs)
        clockAsks = false
        val idleMs = DashLogic.frameIntervalsMsForFps(fps).second
        val due = DashLogic.idleSyncNeeded(encoderFps, encoderKeyframeSec, idleMs) && nowMs - lastSyncAtMs >= DashLogic.IDLE_SYNC_EVERY_MS
        return if (due) sync("idle", nowMs) else emptyList()
    }

    /**
     * At the encoder's own rate the encoder's own keyframes do; below it, or with its interval lengthened for a faster pace
     * ([gopFps], see [DashLogic.paceSyncNeeded]), one at the rider's interval, by the clock whatever the pace (6 fps on a light screen
     * came to a keyframe every 0.67 s, 1.49 a second, when only the encoder's count of 4 frames made them). The request counts from the last keyframe of
     * either kind ([DashLogic.paceAskDue]): a codec that makes its own at the pace is not asked for a second one (R59). One that missed its own ([ownKeyframesMissed])
     * is asked also where the encoder's own would do, there [DashLogic.MISSED_ASK_LEAD_MS] early, so the answer comes at about the interval.
     */
    private fun paceSync(nowMs: Long): List<Action> {
        val needed = DashLogic.paceSyncNeeded(fps, encoderFps, gopFps)
        clockAsks = needed
        if (!needed && !ownKeyframesMissed) {
            lastSyncAtMs = nowMs
            return emptyList()
        }
        val interval = keyframeSec * 1000L - if (needed) 0L else DashLogic.MISSED_ASK_LEAD_MS
        // In the encoder's own place the request is an overdue one, which waits out a gradual refresh ([DashLogic.syncWaits]).
        val reason = if (needed) "pace" else DashLogic.OVERDUE
        return if (DashLogic.paceAskDue(nowMs, lastSyncAtMs, lastKeyMs, lastKeyOwn, interval)) sync(reason, nowMs) else emptyList()
    }

    /**
     * Asked as a keyframe starts to go out, on the encoder's output thread: in how many ms [onClock] is due ([DashLogic.keyframeAskDelayMs]). Null for one that no request is waited for: the
     * encoder's own, after which the poll's clock waits as before ([DashLogic.paceAskDue], R59).
     */
    fun askInMs(): Long? =
        if (askOutstanding) DashLogic.keyframeAskDelayMs(keyframeSec * 1000L, DashLogic.frameIntervalsMsForFps(fps).first) else null

    /**
     * The pace's request timed from the keyframe that went out ([askInMs]): the poll sees a keyframe up to 250 ms late and asks up to 250 ms after the interval, which was one every 1.25 or
     * 1.5 s at 4 fps (rides of 01/01/2027). The poll's own request stays, and is what asks an encoder that gave none.
     */
    fun onClock(nowMs: Long): List<Action> = if (clockAsks && !askOutstanding) sync("pace", nowMs) else emptyList()

    /** The keyframes of a poll by who made them: [encoder] by itself, [asked] because a request was waited for. */
    private class PollKeyframes(val encoder: Int, val asked: Int, val gapMs: Long = 0L)

    /**
     * Tells the keyframes that came out in this poll (R59): the first one answers the request that is waited for, if there is one (and it is not older than
     * [DashLogic.ASK_ANSWER_MS]); every other one, or one with no request waited for, is the encoder's own. Whichever it is, [lastKeyMs] is this poll: the pace's clock counts from the
     * keyframe that came out, so one of the encoder's own that comes before the answer (and is told as its answer) does not leave the clock at the request (B3).
     */
    private fun tellKeyframes(p: Poll): PollKeyframes {
        if (askOutstanding && p.nowMs - askedAtMs > DashLogic.ASK_ANSWER_MS) askOutstanding = false
        if (p.keyframes <= 0) return PollKeyframes(0, 0)
        val asked = if (askOutstanding) 1 else 0
        askOutstanding = false
        val own = p.keyframes - asked
        lastKeyOwn = own > 0
        // One that comes with none asked for is an encoder that does keep its interval after all: asked by the clock, it would make two.
        if (lastKeyOwn) ownKeyframesMissed = false
        val gap = if (lastKeyMs >= 0) p.nowMs - lastKeyMs else 0L
        lastKeyMs = p.nowMs
        return PollKeyframes(own, asked, gap)
    }

    private fun countSinceKey(p: Poll) {
        if (p.keyframes > 0) framesSinceKey = 0 else if (framesSinceKey >= 0) framesSinceKey += p.framesOut
    }

    /**
     * A keyframe asked of an encoder that let two of its intervals go by with none ([DashLogic.keyframeOverdue]), and from then on, while the picture is still, of one that is a frame from letting one go by: the
     * answer is the next frame, so the keyframe comes where the encoder's own would.
     */
    private fun overdueSync(nowMs: Long): List<Action> {
        val missesAgain = ownKeyframesMissed && framesSinceKey >= encoderFps * encoderKeyframeSec - 1
        if (!missesAgain && !DashLogic.keyframeOverdue(framesSinceKey, encoderFps, encoderKeyframeSec)) return emptyList()
        ownKeyframesMissed = true
        return sync(DashLogic.OVERDUE, nowMs)
    }

    private fun sync(reason: String, nowMs: Long): List<Action> {
        lastSyncAtMs = nowMs
        if (framesSinceKey > 0) framesSinceKey = 0
        askOutstanding = true
        askedAtMs = nowMs
        syncReasons[reason] = (syncReasons[reason] ?: 0) + 1
        return listOf(Action.RequestSync(reason))
    }

    /** Adds this poll to the window; the window opens with the first frames that come out, which are not counted. */
    private fun account(p: Poll, full: Boolean, keyframes: PollKeyframes): List<Action> {
        val w = window
        if (w == null) {
            if (p.framesOut > 0) window = Window(p.nowMs, p.dashAcks)
            return emptyList()
        }
        w.add(p, full, keyframes)
        val elapsedMs = p.nowMs - w.startMs
        return if (elapsedMs < windowMs) {
            emptyList()
        } else {
            window = Window(p.nowMs, p.dashAcks)
            closeWindow(w, elapsedMs, p)
        }
    }

    /**
     * `dash=…` for the window's line, once the dash has acknowledged a frame in this stream (on a real dash it
     * almost never did, and a column of `dash=0.0` says nothing); empty until then.
     */
    private fun dashPart(decodedFps: Double, acksInWindow: Long): String {
        if (acksInWindow > 0) dashAckSeen = true
        return if (dashAckSeen) String.format(Locale.US, " dash=%.1f", decodedFps) else ""
    }

    private fun closeWindow(w: Window, elapsedMs: Long, p: Poll): List<Action> {
        val target = fps
        val sentFps = DashLogic.computeActualFps(w.frames, elapsedMs)
        val composedFps = DashLogic.computeActualFps(w.drawn + w.repeated, elapsedMs)
        val decodedFps = DashLogic.computeActualFps((p.dashAcks - w.ackStart).toInt(), elapsedMs)
        val kbps = w.bytes * 8.0 / elapsedMs
        val judged = w.allFull && composedFps >= target * DELIVERY_RATIO
        val perFrame = { ns: Long, frames: Int -> if (frames > 0) ns / 1e6 / frames else 0.0 }
        val line = String.format(
            Locale.US,
            "video fps target=%d sent=%.1f (%dframes/%.1fs) composed=%.1f%s kbps=%.0f set=%dk frame=%dB " +
                "source=%d drawn=%d repeated=%d compose=%.1fms encode=%.1fms late=%d tickwait=%s full=%s thermal=%s %s kf=%ds " +
                "idr=%d(max %dB/%dpkt) sync=%s auto=%dfps [%s]",
            target, sentFps, w.frames, elapsedMs / 1000.0, composedFps, dashPart(decodedFps, p.dashAcks - w.ackStart), kbps, bitrateBps / 1000,
            if (w.frames > 0) w.bytes / w.frames else 0L,
            w.source, w.drawn, w.repeated, perFrame(w.composeNs, w.drawn + w.repeated), perFrame(w.encodeNs, w.frames), w.late,
            com.reau.app.video.TickWait.text(w.tickWaits), judged, if (w.thermalOk) "OK" else "HOT", w.link.text(), keyframeSec,
            w.keyframes, w.keyBytesMax, w.keyPacketsMax, syncSummary(), fullFps, windowVerdict(judged, target, sentFps, kbps, w.thermalOk, activeBitrateBps),
        ) + StageReport.text(w.compose.stats(), w.encode.stats(), w.look.stats(), w.latch.stats(), w.wakeups, elapsedMs) +
            // R59: the keyframes a second and who made them, and the longest gap between two keyframes that the window saw (the one still open when it closed counts too), to check on the dash
            // that the rate is the rider's interval and no more and what the worst second looked like. (`idrcap=` stays the last field.)
            String.format(Locale.US, " idr/s=%.2f[encoder:%d,asked:%d]", w.keyframes * 1000.0 / elapsedMs, w.encoderKeyframes, w.askedKeyframes) +
            " keygap_max=${maxOf(w.keyGapMaxMs, if (lastKeyMs >= 0) p.nowMs - lastKeyMs else 0L)}" +
            // What the way out measured (14/12/2026), each field only when there was something: the longest send to the socket, the longest write of the recording (only while recording) and the longest time nothing came
            // out while the compositor drew (only when it stood still).
            (if (w.sendMaxNs > 0L) String.format(Locale.US, " send_max=%.1fms", w.sendMaxNs / NS_PER_MS_D) else "") +
            (w.recordMaxNs?.let { String.format(Locale.US, " rec_max=%.1fms", it / NS_PER_MS_D) } ?: "") +
            (if (w.outStalledMs > 0L) String.format(Locale.US, " out_stall=%.1fs", w.outStalledMs / MS_PER_S_D) else "") +
            (if (w.closing > 0) " closing=${w.closing}" else "") +
            (p.keyframeCapFactor?.let { String.format(Locale.US, " idrcap=%.2f", it) } ?: "")
        // The line is all a window gives: nothing it measured moves the pace or the keyframe interval, so it asks for no new encoder.
        return listOf(Action.Log(line))
    }

    /** "2[stream start:1,idle:1]", or "0"; the counts start again. */
    private fun syncSummary(): String {
        if (syncReasons.isEmpty()) return "0"
        val text = "${syncReasons.values.sum()}[${syncReasons.entries.joinToString(",") { "${it.key}:${it.value}" }}]"
        syncReasons.clear()
        return text
    }

    companion object {
        /** One line, and one judgement, every 5 s. */
        const val WINDOW_MS = 5_000L

        /** The least of the pace a window must have composed to be judged (`full=`), and sent not to be short. */
        const val DELIVERY_RATIO = 0.95

        /**
         * Headroom over the bitrate ceiling in force ([activeBitrateBps]: 512 kbps in the app) before a window counts as over budget: the encoder's 5 s
         * average wobbles a few percent around its target.
         */
        const val BITRATE_TOLERANCE = 1.10

        /** The keyframe interval when none is given (0): 1 s, what the stream started at when it chose the interval by itself. */
        const val DEFAULT_KEYFRAME_SEC = 1

        /**
         * The text in brackets that ends the window's line, after `auto=Nfps` (N is the stream's full pace): what this
         * window alone showed, with no memory of the windows before it.
         *
         * - `not judged`: the window is not a full one, exactly when the line says `full=false` ([judged] false): the
         *   picture was still, the dash had not confirmed the first frame, or the compositor made less than
         *   [DELIVERY_RATIO] of [target].
         * - `short: sent 3.1`: a full window where fewer frames went out than [DELIVERY_RATIO] of [target]; with
         *   `kbps N` when the encoder put out more than [BITRATE_TOLERANCE] of the bitrate ceiling in force ([ceilingBps]) and `thermal` when the
         *   phone was hot, each alone or together (`short: sent 3.1, kbps 1200, thermal`).
         * - `ok`: a full window with none of the three.
         *
         * [target] is the `target=` of the same line: the pace when the window closed, not the pace the window ran at.
         * A window the pace changed in is therefore read against the pace it ended at. Going up (2 to 4, 4 to 6) it
         * composed less than the new pace and is `not judged`, never a false `short`; going down (4 to 2, 6 to 4) it
         * sent more than the new pace asks and is `ok`. `short` always means the encoder gave out fewer frames than the
         * compositor made in that same window.
         */
        internal fun windowVerdict(judged: Boolean, target: Int, sentFps: Double, kbps: Double, thermalOk: Boolean, ceilingBps: Int): String {
            if (!judged) return "not judged"
            val delivered = sentFps >= target * DELIVERY_RATIO
            // Against the ceiling the stream really runs at (512 kbps), not the 1024 kbps the settings once allowed: 600 kbps is 50 % over, not ok.
            val withinBitrate = kbps <= ceilingBps / KILO * BITRATE_TOLERANCE
            val why = buildList {
                if (!delivered) add(String.format(Locale.US, "sent %.1f", sentFps))
                if (!withinBitrate) add(String.format(Locale.US, "kbps %.0f", kbps))
                if (!thermalOk) add("thermal")
            }
            return if (why.isEmpty()) "ok" else "short: ${why.joinToString(", ")}"
        }

        private const val KILO = 1000.0
        private const val NS_PER_MS_D = 1_000_000.0
        private const val MS_PER_S_D = 1000.0

        /** The stats text on the dash's video is made again every second. */
        const val STATS_MS = 1_000L

        /** How long after the last new picture the stream still counts as moving. */
        const val MOTION_HOLD_MS = 1_500L

        /** The navigation profiles' own floor for the REDUCED tier, a cruise rate the dash shows well, below
         *  [DashConfig.MIN_STREAM_FPS] on purpose: see [tierFps]. */
        const val NAV_MIN_FPS = 2

        /**
         * How long a profile keeps its last verdict once the data behind it is gone (7 s, after the
         * route's speed has been stale for [NavSpeed.STALE_MS], 3 s: 10 s in all).
         */
        const val NAV_HOLD_MS = 7_000L

        /**
         * The least a tier is kept once it was changed to, before the other may be taken. The speed the profile
         * reads is worked out from the distance to the next maneuver and was measured wobbling across its
         * 55-65 km/h band 12 times in 11 min (at worst every 3 s).
         */
        const val NAV_DWELL_MS = 10_000L
    }
}
