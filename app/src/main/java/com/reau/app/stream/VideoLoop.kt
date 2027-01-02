package com.reau.app.stream

import android.os.SystemClock
import com.reau.app.data.RideDiagnostics
import com.reau.app.dash.BitrateMode
import com.reau.app.dash.CloserState
import com.reau.app.dash.PictureCloser
import com.reau.app.dash.DashConfig
import com.reau.app.dash.DashHeard
import com.reau.app.dash.DashTrial
import com.reau.app.dash.video.RtpContinuity
import com.reau.app.dash.video.RtpNumbers
import com.reau.app.dash.RtpSendTime
import com.reau.app.dash.video.BigFrames
import com.reau.app.dash.video.DashEncoder
import com.reau.app.dash.video.FrameCeiling
import com.reau.app.dash.video.VideoEncoder
import com.reau.app.dash.video.KeyframeCap
import com.reau.app.dash.video.TransitionGuard
import com.reau.app.dash.video.TransitionKind
import com.reau.app.settings.REauSettings
import com.reau.app.settings.VideoPace
import com.reau.app.util.CodecErrors
import com.reau.app.util.MonotonicClock
import com.reau.app.util.StageStats
import com.reau.app.video.DashCompositor
import com.reau.app.video.FpsCardMirror
import com.reau.app.video.FpsCardTimes
import com.reau.app.video.Reading
import com.reau.app.video.StatsFeed
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

/**
 * The video stream to the dash, from the compositor's output to RTP packets:
 *
 *     compositor ──▶ DashEncoder ──▶ RtpOutput (keyframe gate, NAL processing, RTP) ──▶ [Dash.sendRtp]
 *
 * It owns the encoder and the output and nothing else: the compositor (and the Android Auto decoder feeding it)
 * lives on while streams to the dash come and go. Every decision — pace, bitrate, keyframe requests, when to
 * rebuild the encoder, the line logged every 5 s — is [StreamGovernor]'s; this class only measures and does what
 * it is told, four times a second.
 *
 * A stream always opens with a keyframe carrying SPS and PPS: [start] builds a fresh encoder and a fresh
 * [RtpOutput], which lets nothing through before a keyframe. [restartStream] asks the running encoder for one and
 * holds the output until it comes.
 *
 * A hot phone streams under a lower ceiling ([ThermalCeiling]): [thermalStatus] (PowerManager's) is read at
 * the start and at every poll. At the app's ceiling of 6 or below the start sets the pace of the whole stream and nothing lowers it afterwards:
 * the heat of the start also sets the pace of the light screens (by the steps of [ThermalCeiling] over 6, [LightScreen]), as it does profile A's; from 'moderate' on the heat puts out the burst after a touch, and a window whose profile ran above what
 * the status allows says `thermal=HOT`.
 * Each change of status is logged.
 *
 * [link] is read at every poll for the 5 s line: the bike's speed and Wi-Fi.
 */
// The parameters are the fields of what it builds (wire format / the data it carries); one small function per case.
@Suppress("LongParameterList", "TooManyFunctions")
internal class VideoLoop(
    private val compositor: DashCompositor,
    private val dash: Dash,
    // A var: a stream whose picture no encoder takes starts again at the full frame ([startAtFullFrame]).
    private var settings: Settings = Settings(),
    private val thermalStatus: () -> Int = { THERMAL_UNKNOWN },
    private val log: (String) -> Unit = { RideDiagnostics.log("stream", it) },
    private val link: () -> LinkSample? = { null },
    /** The navigation profiles' input: maneuver distance and route speed, read every poll (same pattern as [link]). */
    private val navSample: () -> StreamGovernor.NavSample? = { null },
    /** Whether Android Auto's screen in front is a light one (its app menu), read every poll. */
    private val lightScreen: () -> Boolean = { false },
    /** The stats text on the dash's video: told when the stream starts and stops, and its numbers each second. */
    private val stats: StatsFeed? = null,
    /**
     * The pace the debug build's FPS test card asks for ([REauSettings.fpsTestRate]), or null with the card off, read every poll: while it is on the stream runs at this pace,
     * above the profiles, the light screens and the input burst, under the heat's ceiling only ([ThermalCeiling]).
     */
    private val fpsTest: () -> Int? = { null },
    /** Told at the moment each keyframe goes out to the dash (the quick keyframe when the video focus comes back, [FocusReturnKeyframe]); the default says nothing. */
    private val onKeyframeOut: () -> Unit = {},
    /** This loop's number among the projection's, the later the higher: the compositor's output is the latest one's ([com.reau.app.video.OutputTurn]). */
    private val turn: Long = 0L,
    /** The packet after each picture: asked for each one, with the rider's pace and the one in force. */
    private val closer: PictureCloser = PictureCloser.shared,
) {
    /** What the loop needs of the dash session. */
    interface Dash {
        fun sendRtp(packet: ByteArray)

        /** What a new stream's packets are numbered from: with [carryOn], those of the stream before on the same link, if there was one. */
        fun rtpStart(carryOn: Boolean): RtpContinuity.Start = RtpContinuity.Start(RtpNumbers(), continued = false)

        /** A packet of a big frame ([BigFrames]): to leave [extraGapNs] later than the pacer's gap after the packet before it; the default sends it as any other. */
        fun sendRtp(packet: ByteArray, extraGapNs: Long) = sendRtp(packet)

        /** A keyframe of [bytes] bytes went out in [packets] RTP packets (only for the dash session's record of what it sent last). */
        fun keyframeSent(bytes: Int, packets: Int) = Unit

        /** A frame of [bytes] bytes went out in [packets] RTP packets, the longest gap between two of them [maxGapNs] (for the fine tail of the ride log). */
        fun frameSent(bytes: Int, packets: Int, key: Boolean, maxGapNs: Long) = Unit

        /** A keyframe starts to go out (the dash session keeps its routine sends away from the burst). */
        fun keyframeStarting() = Unit

        /** Whether the dash has confirmed decoding a frame of the current stream. */
        val firstFrameConfirmed: Boolean

        /** Frames the dash has acknowledged decoding, ever. */
        val decodedFrameCount: Long
    }

    /**
     * [ceilingFps] is the pace of the full profile, the one the stream runs at for all of it (the reduced profile is half
     * of it; the name is the setting's, from when a rate climbed up to it). [clockSlowPercent] is the video clock knob. [bitrateBps], [bitrateMode] and
     * [keyframeSec] (0: read as 1 s by the governor) are the rider's; their defaults here are what the stream had before.
     *
     * Optional recording: with [recordFrames] above zero and a [recordDir], the first [recordFrames] units of every
     * stream are also written to a file there ([H264Recorder]); with [recordRolling] the stream goes on in further parts, to its end.
     */
    data class Settings(
        val ceilingFps: Int = DEFAULT_CEILING_FPS,
        val clockSlowPercent: Int = 0,
        val bitrateBps: Int = DashConfig.MAX_STREAM_BITRATE_BPS,
        val bitrateMode: BitrateMode? = null,
        /** Which encoder makes the video ([REauSettings.videoEncoder]: a setting of the rider's since 03/12/2026, in "Phone compatibility"; it began as an experimental test on 26/11/2026): the phone's own unless the rider asked for Android's software one. */
        val videoEncoder: VideoEncoder = VideoEncoder.PHONE,
        /** [videoEncoder] is the default of a MediaTek phone, not the rider's choice ([REauSettings.videoEncoderMediaTekDefault]): only the ride log's line of the encoder in use says it. */
        val videoEncoderMediaTekDefault: Boolean = false,
        val keyframeSec: Int = DashConfig.KEYFRAME_INTERVAL_AUTO,
        val windowMs: Long = StreamGovernor.WINDOW_MS,
        val recordFrames: Int = 0,
        val recordDir: File? = null,
        val recordRolling: Boolean = false,
        /** The pace on a light screen of Android Auto ([LightScreen]); 0: off. */
        val lightScreenFps: Int = 0,
        /** The size the encoder is built for ([com.reau.app.settings.REauSettings.frameSize]): fixed for the whole stream, so another size is another stream. */
        val frame: DashConfig.FrameSize = DashConfig.FULL_FRAME,
        /**
         * The regulator of the keyframe's size ([KeyframeCap]), always on in the app ([withRider]); off (a test), the encoder gets exactly the bitrate it is asked for.
         * It stays a field, not a fixed `true` in [start]: it is the one place the tests read that every stream the app builds has the cap ([withRider]), and nothing in the app
         * ever sets it to false.
         */
        val keyframeCap: Boolean = true,
        /**
         * Profile B's own bitrate ([DashConfig.STRONG_REDUCED_BPS], always in the app, [withRider]); null (what the plain `Settings()` of the tests has): B keeps A's
         * bitrate, which is what a stream built with no rider's settings (the plain `Settings()`) gets. It stays nullable because [StreamGovernor]'s `profileBBitrateBps`
         * is, and what the plain `Settings()` hands the loop is that null.
         */
        val profileBBps: Int? = null,
        /**
         * The stream is a new one for a dash that was already shown a picture in this projection (a reconnection): its keyframes start small and climb
         * ([KeyframeCap.startRamp]), where the first stream of a projection starts at the full bitrate.
         */
        val rampKeyframes: Boolean = false,
        /**
         * The stream is the one the video loop is built again for when the dash leaves its analog screen (R01): like a reconnection it opens with small keyframes that climb, and its opening
         * is contained ([TransitionKind.ANALOG_RETURN]). The first stream of a projection and a loop built again for a change of pace are neither.
         */
        val analogReturn: Boolean = false,
        /**
         * Profile B's own pace, the one of the rider's [com.reau.app.settings.VideoPace] (4 fps against A's 6 in REau's pace, not its half; 2 against 4 in the Original one); null (what the plain `Settings()` of the tests have): B is the exact half of A. See [StreamGovernor].
         */
        val profileBFps: Int? = null,
        /** A wallpaper with a moving picture marked: one profile for the whole stream ([forMovingWallpaper]). */
        val movingWallpaper: Boolean = false,
        /** The rider's pace: only the Original one has a packet after each picture ([PictureCloser]). */
        val videoPace: VideoPace = VideoPace.REAU,
        /** The picture is Android Auto's, not the wallpaper's ([withoutAndroidAuto]). */
        val androidAuto: Boolean = true,
    ) {
        /**
         * These settings while the wallpaper has a moving picture marked ([moving]): [DashConfig.PROFILE_FULL_FPS] frames a second in either video pace and whatever the movement's own, at profile A's
         * bitrate ([DashConfig.STRONG_FULL_BPS]) and the app's keyframe cap, with no profile B. With none, the very same settings: a still wallpaper's stream is not touched.
         */
        fun forMovingWallpaper(moving: Boolean): Settings = if (!moving) {
            this
        } else {
            copy(
                ceilingFps = DashConfig.PROFILE_FULL_FPS, bitrateBps = DashConfig.STRONG_FULL_BPS, profileBBps = DashConfig.STRONG_FULL_BPS,
                movingWallpaper = true,
            )
        }

        /**
         * These settings for a projection with no Android Auto (the wallpaper): [DashConfig.PROFILE_FULL_FPS] frames a second in either video pace, a still picture or a moving one (the owner's decision: the
         * wallpaper is always 6). It has no light screen, so the light screens' pace is the stream's own and asks nothing of the encoder's keyframe interval ([StreamGovernor.gopFps]); the loop is not told of any
         * screen either.
         */
        fun withoutAndroidAuto(): Settings =
            copy(ceilingFps = DashConfig.PROFILE_FULL_FPS, lightScreenFps = DashConfig.PROFILE_FULL_FPS, androidAuto = false)

        /** The kind of the opening of this stream ([TransitionKind]): a reconnection, the return from the analog screen, or a plain opening. */
        val openingKind: TransitionKind
            get() = when {
                rampKeyframes -> TransitionKind.RECONNECTION
                analogReturn -> TransitionKind.ANALOG_RETURN
                else -> TransitionKind.OPENING
            }

        /**
         * These settings with what the rider's own settings decide of the stream: the rate ceiling and clock, the bitrate, its mode and keyframe
         * interval and the light-screen pace. What a projection starts with and what a new stream takes up, the same. The encoder is the one in force
         * ([REauSettings.videoEncoder]: the rider's choice, the phone's own by default); this file asks nothing of the kind of build itself.
         */
        fun withRider(rider: REauSettings): Settings = rider.videoProfiles().let { profiles -> copy(
            ceilingFps = rider.fpsCeiling,
            clockSlowPercent = rider.clockSlowPercent,
            bitrateBps = rider.streamBitrateBps,
            bitrateMode = rider.bitrateMode,
            videoEncoder = rider.videoEncoder,
            videoEncoderMediaTekDefault = rider.videoEncoderMediaTekDefault,
            keyframeSec = rider.keyframeSec,
            lightScreenFps = REauSettings.lightScreenFps(rider.videoPace),
            videoPace = rider.videoPace,
            frame = rider.frameSize,
            // Fixed since 01/12/2026 (the owner validated both on the rides of 28 to 30/11): the keyframe's cap and profile B's own bitrate, with no switch.
            keyframeCap = true,
            // A's and B's numbers come from the profiles of the rider's pace (the frames a second); the bitrates are fixed.
            profileBBps = profiles.reducedBps,
            profileBFps = profiles.reducedFps,
        ) }

        /**
         * These settings at the dash's own 526x300 frame, for when no encoder of the phone takes the picture that was chosen: the same pace and the same
         * bitrate ceiling, only the picture changes, so the dash is never left without an image. A stream already at that frame is returned as it is.
         */
        fun atFullFrame(): Settings = if (frame == DashConfig.FULL_FRAME) this else copy(frame = DashConfig.FULL_FRAME)
    }

    /** This loop is the one built for the dash's return from its analog screen ([Settings.analogReturn]); said before [start], by whoever builds it. */
    fun returningFromAnalog() {
        settings = settings.copy(analogReturn = true)
    }

    /** The full pace the running stream has, under what the heat allows; null when it does not run. */
    val fullPaceFps: Int get() = ThermalCeiling.capFor(lastThermal, settings.ceilingFps)

    /** The picture the stream runs in: [Settings.frame], or the dash's 526x300 after the fall back ([startAtFullFrame]), which the owner of the loop reads to compose in it too. */
    val frame: DashConfig.FrameSize get() = settings.frame

    private var encoder: DashEncoder? = null
    private var output: RtpOutput? = null
    private var numbers: RtpNumbers? = null
    private var recorder: H264Recorder? = null
    private var governor: StreamGovernor? = null
    private var poller: ScheduledExecutorService? = null

    // The watch over the way out of this stream and the thread that looks (see [OutputWatch]): it only writes to the log.
    @Volatile private var watch: OutputWatch? = null
    private var watcher: ScheduledExecutorService? = null
    private var outputFailing = false
    private var failedPolls = 0
    private var lastThermal = 0
    // The status the stream started at: what the heat took off the pace then stays for the whole stream.
    private var startThermal = 0
    private var lastWithheldAskMs: Long? = null
    // The software encoder built anew for frames far over the ceiling.
    private val ceilingRestart = CeilingRestart(log)

    // The last seconds of the stream (profile, pace, bitrate, keyframes), for the line of the recovery tool ([videoState]).
    private val trail = VideoStateTrail()

    // One regulator for the whole stream, shared by every encoder it builds (a rebuilt one goes on from the factor the first learned); made by [start] from the setting.
    private var keyframeCap = KeyframeCap(enabled = false)

    // What is being tried on the dash in this stream, read once by [start]: a switch moved while it runs counts from the next stream.
    private var trials = VideoTrials()
    private var fullPictures = FullPictureTally()
    private var secondKeyframe = SecondKeyframe(on = false)

    // The contained transitions of the stream (R01), one for all its encoders like the regulator: the windows of the floor and of the gradual refresh and the record of the keyframes they made.
    private var transitions = TransitionGuard()

    // The kind of the opening of the next encoder built: the stream's own ([Settings.openingKind]) for the first one, a plain opening for the ones built again.
    private var nextOpeningKind = TransitionKind.OPENING

    // Set by [start] for the encoder it builds, taken by [buildEncoder]: the rebuilt ones do not tell the ride log what the phone offers again.
    private var reportCodecsOfNextEncoder = false

    val isRunning: Boolean get() = synchronized(this) { governor != null }

    /** The running stream's output, for a test to hand it what an encoder would. */
    internal val outputForTest: RtpOutput? get() = synchronized(this) { output }

    /** Builds the encoder and starts streaming. False (nothing started) if the encoder could not be prepared. */
    @Synchronized
    fun start(): Boolean {
        if (governor != null) return true
        keyframeCap = KeyframeCap(settings.keyframeCap)
        takeTrials()
        transitions = TransitionGuard()
        nextOpeningKind = settings.openingKind
        // Every stream opens with small keyframes that climb: the big keyframes of the rides came at the moments the whole picture changes at once. A reconnection and the return from the analog screen say it in the log as restarts, the others as openings.
        if (settings.rampKeyframes) rampTheKeyframes()
        else if (settings.analogReturn) rampTheKeyframes()
        else rampTheOpening()
        val status = thermalAtStart()
        val ceiling = ThermalCeiling.capFor(status, settings.ceilingFps)
        if (thermalCapped(ceiling, settings.ceilingFps)) logThermal(status)
        val g = governorFor(settings, status)
        // The test card's pace from the first frame (it also sets the keyframe interval the encoder is built for), and the card itself on the compositor.
        val asked = runCatching { fpsTest() }.getOrNull()
        val testRate = testRateFor(asked, status)
        g.useTestRate(testRate, asked)?.let { apply(listOf(it)) }
        val rec = recordInto(settings.recordDir, settings.recordFrames)?.let {
            H264Recorder(it, settings.recordFrames, H264Recorder.nameFor(System.currentTimeMillis()), settings.recordRolling, log)
        }
        val w = newWatch().also { watch = it }
        val rtp = dash.rtpStart(trials.videoNumbers).also { numbers = it.numbers }
        val out = RtpOutput(
            tap = rec?.let { r -> { nal, key, ptsMs -> timedRecord(w, r, nal, key, ptsMs) } },
            onKeyframe = ::keyframeWentOut,
            onKeyframeStart = { keyframeStarting(g) },
            onFrame = dash::frameSent,
            log = log,
            sendSpaced = spacedSender(g),
            rtp = rtp,
            closePictures = { closer.wantsPacket(settings.videoPace, g.fps) },
            ceiling = FrameCeiling(),
            onHeld = { from, bytes -> (from as? DashEncoder)?.frameHeld(bytes, FrameCeiling.LIMIT_BYTES) },
            onPictureSent = { stampMs -> FpsCardTimes.shared.sent(stampMs)?.let(log) },
            sendRtp = { packet ->
                dash.sendRtp(packet)
                packetOut(g)
            },
        )
        reportCodecsOfNextEncoder = true
        val fresh = buildEncoder(out, g.encoderFps, g.activeBitrateBps, g.encoderKeyframeSec) ?: return startAtFullFrame(rec)
        out.switchTo(fresh)
        forgetFailures()
        output = out
        recorder = rec
        encoder = fresh
        governor = g
        logStart(g, ceiling, rtp)
        stats?.panelStarted(turn)
        stats?.stream(settings.bitrateMode, g.keyframeSec, fixed = true, turn = turn)
        apply(g.start(SystemClock.elapsedRealtime()))
        com.reau.app.data.ProjectionSummary.current.streaming(on = true, SystemClock.elapsedRealtime(), owner = this)
        compositor.setFpsTest(testRate ?: 0)
        compositor.frameGapFloorMs = InputBurst.gapMs(g.encoderFps)
        compositor.closingPicture = closingPictureNow(settings, trials, startThermal, status)
        compositor.setOutput(checkNotNull(fresh.inputSurface), settings.frame, onFrameSubmitted = fresh::frameSubmitted, turn = turn)
        startThreads(w)
        return true
    }

    /** The thermal status a stream starts at, kept as the last one seen and as the start's. */
    private fun thermalAtStart(): Int = thermalStatus().also {
        lastThermal = it
        startThermal = it
    }

    /** The watch over the way out of this stream ([OutputWatch]): it writes to the ride log and tells the projection's summary the time the output stood still. */
    private fun newWatch() = OutputWatch(
        clockMs = MonotonicClock::nowMs,
        panelHeardAgoMs = ::panelHeardAgoMs,
        write = log,
        stalledEnded = { com.reau.app.data.ProjectionSummary.current.outputStalled(it) },
    )

    /**
     * The poll, and the thread that looks over the way out: a thread of its own that waits for nothing of the stream (the poll can be held by the stream's lock, and the threads of the output and of the compositor
     * are what is looked at).
     */
    private fun startThreads(w: OutputWatch) {
        poller = Executors.newSingleThreadScheduledExecutor { Thread(it, "video-loop") }.also {
            it.scheduleWithFixedDelay(::poll, POLL_MS, POLL_MS, TimeUnit.MILLISECONDS)
        }
        watcher = Executors.newSingleThreadScheduledExecutor { Thread(it, "video-output-watch").apply { isDaemon = true } }.also {
            it.scheduleWithFixedDelay({ runCatching { w.tick() } }, OutputWatch.TICK_MS, OutputWatch.TICK_MS, TimeUnit.MILLISECONDS)
        }
    }

    /** This poll's measures of the way out ([RtpSendTime], the recording's writes and the watch's time stood still): read at the poll and told to the governor for the window's line. */
    private fun StreamGovernor.Poll.withOutputMeasured(): StreamGovernor.Poll = copy(
        sendMaxNs = RtpSendTime.takeMaxNs(),
        recordMaxNs = watch?.takeRecordMaxNs()?.takeIf { recorder != null },
        outStalledMs = watch?.takeStalledMs(MonotonicClock.nowMs()) ?: 0L,
    )

    /** A write of the recording, timed for `rec_max=` (the longest of a window); the recorder writes what it was handed, as always. */
    private fun timedRecord(w: OutputWatch, r: H264Recorder, nal: ByteArray, key: Boolean, ptsMs: Long) {
        val startNs = System.nanoTime()
        try {
            r.write(nal, key, ptsMs)
        } finally {
            w.noteRecord(System.nanoTime() - startNs)
        }
    }

    /** How long ago the dash was last heard, or null when it never was or its Wi-Fi is lost: only a dash that is alive makes a stopped output the stream's own. */
    private fun panelHeardAgoMs(): Long? {
        val now = MonotonicClock.nowMs()
        return if (DashHeard.wifiLostAgoMs(now) != null) null else DashHeard.agoMs(now)
    }

    /** A stream that starts has no failure behind it. */
    private fun forgetFailures() {
        outputFailing = false
        failedPolls = 0
        lastWithheldAskMs = null
    }

    /** What is being tried on the dash in the stream about to start, read once, with what each try keeps for it. */
    private fun takeTrials() {
        trials = VideoTrials.now()
        fullPictures = FullPictureTally()
        secondKeyframe = SecondKeyframe(trials.secondKeyframe)
    }

    /** What the ride log says of a stream that starts: its line, what is done about big frames and what is being tried on the dash. */
    private fun logStart(g: StreamGovernor, ceiling: Int, rtp: RtpContinuity.Start) {
        log(startLine(g, ceiling))
        log(containLine())
        log(trials.startLine(rtp))
        log("picture closer: ${CloserState.of(settings.videoPace, g.fps, closer.switchedOff).words}")
    }

    /** The ride log's line of the stream's start: the pace, the profiles, the picture, the bitrate, the keyframe, and (R01) the kind of the opening. */
    private fun startLine(g: StreamGovernor, ceiling: Int): String =
        "video loop start: ${g.fps} fps (ceiling $ceiling, ${g.profilesText}), " +
            "${videoChoiceText(settings.ceilingFps, settings.bitrateBps, settings.frame)}, keyframe ${g.keyframeSec}s fixed" +
            " (encoder asked ${DashEncoder.iFrameIntervalText(g.encoderKeyframeSec, g.encoderFps)}, pace up to ${g.gopFps} fps)" +
            ", ${g.activeBitrateBps / 1000} kbps (${settings.bitrateBps / 1000} chosen) ${settings.bitrateMode ?: "default"}, " +
            "clock ${settings.clockSlowPercent}% slow, " +
            "opening kind: ${settings.openingKind.label}"

    /** The packets of a big frame ask the pacer for their extra gap ([BigFrames]). */
    private fun spacedSender(g: StreamGovernor): (ByteArray, Long) -> Unit = { packet, extraGapNs ->
        dash.sendRtp(packet, extraGapNs)
        packetOut(g)
    }

    /** A packet went to the dash: cheap when no touch is being followed (a flag), the line of a touch is written when its first packet goes out. */
    private fun packetOut(g: StreamGovernor) = InputLatency.packetSent({ g.fps }, { com.reau.app.aa.AaScreens.watch.screen.value.name })

    /** The ride log's line of each stream's start about the big frames: what is done about them, so a log says it without a look at the code. */
    private fun containLine(): String =
        "big frames: containment on (the opening starts small and climbs; " +
            "a P frame over ${BigFrames.CEILING_BYTES} B lowers the bitrate for a few seconds; " +
            "a frame over ${BigFrames.CEILING_BYTES} B, key or not, has its packets up to ${BigFrames.EXTRA_GAP_NS / NS_PER_US} us further apart, " +
            "the whole frame sent in ${BigFrames.MAX_SEND_NS / NS_PER_MS} ms at the most)"

    /**
     * No encoder of the phone could be prepared. With a picture other than the dash's own 526x300 that may be the picture's fault (a size no encoder
     * takes), so the stream starts again at 526x300 with the same pace and the same ceiling ([Settings.atFullFrame]), with a WARN line that says so; the dash
     * must not be left without an image. At 526x300 already there is nothing more to try: false, as before.
     */
    private fun startAtFullFrame(recorder: H264Recorder?): Boolean {
        val requested = settings
        val fallback = requested.atFullFrame()
        if (fallback == requested) return false
        recorder?.close(early = true)
        settings = fallback
        log(fallbackLine(requested.frame, requested.ceilingFps, requested.bitrateBps))
        return start()
    }

    /**
     * The dash is (again) at the start of a stream on the running encoder: nothing more goes out until a keyframe,
     * and one is asked for now. [reason] goes to the log.
     */
    @Synchronized
    fun restartStream(reason: String) {
        val g = governor ?: return
        output?.holdUntilKeyframe()
        // A restart needs a whole keyframe from nothing (the gate opens only with one): never the gradual refresh, and one that is on is turned off before the keyframe is asked for; the
        // floor under its quantiser goes up where the codec takes it (the ramp is [resumeAfterSilence]'s and the loop start's).
        encoder?.beginTransition(TransitionKind.RECONNECTION, ramp = false)
        encoder?.requestSyncFrame()
        g.syncRequested(reason, SystemClock.elapsedRealtime())
        log("stream restart ($reason): keyframe requested, output held until it comes")
    }

    // The next keyframe's request, timed from the one going out: one at a time, a newer keyframe takes its place.
    private var timedAsk: ScheduledFuture<*>? = null

    /** A keyframe starts to go out: the dash session is told, and the next request is timed from it ([StreamGovernor.askInMs]). On the output thread: it takes no lock of the loop's. */
    private fun keyframeStarting(g: StreamGovernor) {
        dash.keyframeStarting()
        timedAsk?.cancel(false)
        // A poller that is shutting down takes no task: the stream is ending.
        timedAsk = g.askInMs()?.let { inMs -> runCatching { poller?.schedule({ askByTheClock(g) }, inMs, TimeUnit.MILLISECONDS) }.getOrNull() }
    }

    private fun askByTheClock(g: StreamGovernor) = synchronized(this) {
        if (governor === g) runCatching { apply(g.onClock(SystemClock.elapsedRealtime())) }.onFailure { log("video loop keyframe clock failed: $it") }
    }

    /** A keyframe of [bytes] bytes went out in [packets] RTP packets: the dash session keeps its record, and the owner is told the moment ([onKeyframeOut]). */
    private fun keyframeWentOut(bytes: Int, packets: Int) {
        dash.keyframeSent(bytes, packets)
        onKeyframeOut()
        secondKeyframe.keyframeOut()
        fullPictures.add(bytes, SystemClock.elapsedRealtime())?.let { log("$it, ${keyframeCap.text()}, picture closers so far ${output?.picturesClosed ?: 0}") }
    }

    /** The stream is a restart: its first keyframes are asked small and climb ([KeyframeCap.startRamp]); the ride log says so. */
    private fun rampTheKeyframes() {
        // The stream's own ramp counts for the next return of the picture too (M1): the analog return's focus-back, a moment after, does not begin it again.
        transitions.rampStarted(SystemClock.elapsedRealtime())
        keyframeCap.startRamp()?.let { log("stream restart: the keyframes start at ${(it.factor * 100).roundToInt()} % of the bitrate and climb") }
    }

    /** The stream is an opening: its first keyframes are asked small and climb ([KeyframeCap.startRamp]), as for a reconnection, but the line of the ride log is its own (it is no restart). */
    private fun rampTheOpening() {
        transitions.rampStarted(SystemClock.elapsedRealtime())
        keyframeCap.startRamp()?.let {
            log("stream opening: the keyframes start at ${(it.factor * 100).roundToInt()} % of the bitrate and climb")
        }
    }

    /**
     * The dash is quiet ([com.reau.app.dash.SilenceHold]): the video stops going out, whole frames, and stays stopped, whatever keyframe the encoder makes by itself, until
     * [resumeAfterSilence]. The output's gate is closed at once, before anything else, so no frame that refers to one the dash did not get can follow.
     *
     * The hold belongs to the output of THIS loop: a loop built again while it lasts (a change of pace, the navigation opened again, the analog screen left) has a new output, which is not
     * held ([RtpOutput] starts each stream with `suspended` false) and so does not hold the video in that rare window. That is safe: its gate starts closed, so what goes out first is its
     * keyframe, a stream of its own; and a session that fell while the video was held is redone with a new loop and a clean [com.reau.app.dash.SilenceHold] ([DashSession.startStreaming]).
     */
    @Synchronized
    fun holdVideo() {
        output?.suspend()
    }

    /**
     * The dash spoke again after a silence in which the video was held: the next keyframes are asked small and climb ([DashEncoder.startRamp], first, so that the keyframe made
     * next is already a small one), the output is heard again with its gate still closed, and a keyframe is asked ([restartStream]): the first frame to go out is that keyframe.
     * Returns how many frames were dropped while held.
     */
    @Synchronized
    fun resumeAfterSilence(reason: String): Int {
        encoder?.startRamp()
        val dropped = output?.resume() ?: 0
        restartStream(reason)
        return dropped
    }

    /**
     * Android Auto's picture comes back after a black screen, inside this stream (the video focus came back, [FocusReturnKeyframe]): the transition begins at once, before the keyframe that
     * [requestKeyframe] asks for 400 ms later (R01). The next keyframes are asked small and climb, and the codec is told what it accepts: the gradual refresh (then no keyframe is asked for at all),
     * or the floor under the keyframe's quantiser. False when no stream runs.
     */
    @Synchronized
    fun beginBlackScreenReturn(): Boolean {
        val running = encoder ?: return false
        running.beginTransition(TransitionKind.BLACK_SCREEN_RETURN, ramp = true)
        return true
    }

    /**
     * A keyframe is asked of the running encoder, with the stream going on (no hold of the output, unlike [restartStream]): the quick keyframe when the video focus
     * comes back ([FocusReturnKeyframe]). False when no stream runs.
     */
    @Synchronized
    fun requestKeyframe(reason: String): Boolean {
        val g = governor ?: return false
        val running = encoder ?: return false
        if (running.gradualOn) {
            // The picture is coming in a part at a time (R01): a keyframe now would be the big one that this avoids; the window ends with one small sync frame.
            log("keyframe not requested ($reason): the gradual refresh is bringing the picture in")
            return true
        }
        running.requestSyncFrame()
        g.syncRequested(reason, SystemClock.elapsedRealtime())
        log("keyframe requested ($reason)")
        return true
    }

    /** How the video was in the last seconds, for the ride log's line of the recovery tool (a debug build's). */
    @Synchronized
    fun videoState(): String = trail.text(SystemClock.elapsedRealtime())

    @Synchronized
    fun stop() {
        val ending = governor ?: return
        governor = null
        // The watch first: the reads below of the output may wait for a send that is stuck, and the episode must be closed and told before them.
        watcher?.shutdownNow()
        watcher = null
        watch?.close()
        watch = null
        // What each pace cost in bits over the whole stream, before the loop's own stop line.
        ending.paceSummary()?.let(log)
        // What the frames looked like over the whole stream (the keyframes, the slices, the worst second; 26/11/2026).
        output?.shapeLine()?.let(log)
        // What the transitions of the stream made of its keyframes (R01), against the cap.
        transitions.summary()?.let(log)
        fullPictures.total()?.let { log("$it, ${keyframeCap.text()} at the end") }
        output?.picturesClosed?.takeIf { it > 0 }?.let { log("picture closers sent: $it") }
        // What the big frames made of it (R01, 11/12/2026).
        output?.bigFramesLine()?.let(log)
        com.reau.app.data.ProjectionSummary.current.streaming(on = false, SystemClock.elapsedRealtime(), owner = this)
        poller?.shutdownNow()
        poller = null
        // A loop that stops late takes away neither the numbers nor the card of a later one.
        val latest = stats?.panelStopped(turn) != false
        // The encoder is released on the GL thread, after the output is let go: never while a frame can still be drawn on its surface.
        val stopping = encoder
        encoder = null
        compositor.clearOutput(turn) { stopping?.release() }
        if (latest) compositor.setFpsTest(0)
        recorder?.close()
        recorder = null
        val gaps = output?.frameNumGaps()?.let { ", $it" } ?: "" // the debug build's count of gaps in the frame numbering
        val held = output?.heldBack ?: 0
        val withheld = output?.idrWithheld ?: 0
        log("video loop stop ($held frames held back before a keyframe, $withheld keyframes withheld for lack of SPS/PPS$gaps)")
        numbers?.let { log("rtp numbers at the stop: next sequence ${it.nextSeq}") }
        numbers = null
        output = null
    }

    /** The poll, with its start and end marked outside the loop's lock: the watch tells when it waits for it ([OutputWatch]). */
    private fun poll() {
        val w = watch
        w?.pollStarted()
        pollLocked()
        w?.pollEnded()
    }

    private fun pollLocked() = synchronized(this) {
        val g = governor ?: return@synchronized
        val out = output ?: return@synchronized
        runCatching {
            // A window of a contained transition that has lasted its time ends here (R01): the codec is let go, a quarter of a second at the latest after it.
            runCatching { encoder?.transitionTick() }
            val encoded = runCatching { encoder?.collectOutput() }
            encoded.exceptionOrNull()?.let { if (!outputFailing) log("${RideDiagnostics.WARN}encoder output failing: ${CodecErrors.describe(it)}") }
            outputFailing = encoded.isFailure
            // A codec that failed stays failed (the output thread is gone), and the poll only logged it once: the dash
            // kept the last picture and the app said "streaming". A few seconds of it, and a new encoder takes over. The same when EGL refused
            // the surface of the last one ([DashCompositor.outputRefused]): nothing is drawn on it, so nothing would ever come out.
            failedPolls = failedPollsAfter(failedPolls, encoded.isFailure || compositor.outputRefused)
            if (rebuildDue(failedPolls)) {
                failedPolls = 0
                log("${RideDiagnostics.WARN}encoder failed for ${REBUILD_AFTER_FAILED_POLLS * POLL_MS} ms: rebuilding it")
                // A surface that was refused says nothing against the codec.
                if (encoded.isFailure) stopAskingForSoftware()
                rebuild(g.rebuildAction())
            }
            val timed = encoded.getOrNull()
            val counts = out.takeCounts()
            askAgainForWithheldKeyframe(out, g, SystemClock.elapsedRealtime())
            com.reau.app.data.ProjectionSummary.current.frames(counts.frames, SystemClock.elapsedRealtime())
            val status = thermalStatus()
            noteThermal(status)
            // The test card's pace for this poll: the rider's choice under the heat's ceiling. With it on there is no burst after a touch: the frames go out at the pace.
            val asked = runCatching { fpsTest() }.getOrNull()
            val testRate = testRateFor(asked, status)
            compositor.burstGapMs = if (testRate != null) 0L else burstGap(status, g.encoderFps)
            compositor.frameGapFloorMs = InputBurst.gapMs(g.encoderFps)
            compositor.closingPicture = closingPictureNow(settings, trials, startThermal, status)
            val polledAtMs = SystemClock.elapsedRealtime()
            trail.add(polledAtMs, g.paceLabel, counts.frames, counts.bytes, counts.keyBytesMax)
            apply(
                g.onPoll(
                    StreamGovernor.Poll(
                        nowMs = polledAtMs,
                        compositor = compositor.takeStats(),
                        framesOut = counts.frames,
                        bytesOut = counts.bytes,
                        keyframes = counts.keyframes,
                        keyBytesMax = counts.keyBytesMax,
                        keyPacketsMax = counts.keyPacketsMax,
                        lateFrames = timed?.late ?: 0,
                        encodeNs = timed?.latencySumNs ?: 0L,
                        dashAcks = dash.decodedFrameCount,
                        firstFrameConfirmed = dash.firstFrameConfirmed,
                        // With the profile over the hot ceiling the window's line says thermal=HOT.
                        thermalOk = ThermalCeiling.allows(status, g.profileFps, settings.ceilingFps),
                        link = runCatching { link() }.getOrNull(),
                        navSample = runCatching { navSample() }.getOrNull(),
                        // The heat is not asked here: the light screens' pace took its status at the start ([governorFor]), as profile A's did.
                        lightScreen = lightScreenOn(settings.lightScreenFps, lightScreen),
                        encode = timed?.latency ?: StageStats.EMPTY,
                        fpsTest = testRate,
                        fpsTestAsked = asked,
                        keyframeCapFactor = keyframeCap.takeIf { it.enabled }?.factor,
                    ).withOutputMeasured(),
                ),
            )
            // The compositor labels the card with the pace in force, which the governor has just decided.
            compositor.setFpsTest(if (g.testFps != null) g.fps else 0)
            // What each pace cost in bits, every 5 minutes of stream (and once more at the end, in [stop]).
            g.periodicPaceSummary(polledAtMs)?.let(log)
        }.onFailure { log("video loop poll failed: $it") }
    }

    /**
     * A keyframe the output withheld (no SPS/PPS before it) leaves the dash without a picture until the encoder's next one: ask for it now,
     * at most once per [DashLogic.WITHHELD_ASK_EVERY_MS]. The flag is taken at every poll, asked for or not, so one withheld keyframe never
     * waits in it for a later poll to pass as a new one. The second keyframe of a stream's start ([askForSecondKeyframe]) is looked at here too.
     */
    private fun askAgainForWithheldKeyframe(out: RtpOutput, g: StreamGovernor, nowMs: Long) {
        askForSecondKeyframe(g, nowMs)
        askForSmallerKeyframe(out, g, nowMs)
        if (!out.takeKeyframeWanted() || !DashLogic.withheldAskDue(nowMs, lastWithheldAskMs)) return
        lastWithheldAskMs = nowMs
        encoder?.requestSyncFrame()
        g.syncRequested("withheld", nowMs)
        log("keyframe withheld for lack of SPS/PPS: a new one asked for")
    }

    /** A frame over the ceiling was dropped ([FrameCeiling]): a smaller keyframe is asked for at once, and again while none comes, as nothing goes out until it does. */
    private fun askForSmallerKeyframe(out: RtpOutput, g: StreamGovernor, nowMs: Long) {
        if (restartForBigFrames(out, g, nowMs)) return
        if (!out.takeSmallerKeyframeWanted()) return
        val running = encoder ?: return
        // A whole picture is needed, as for a restart: a gradual refresh that is on is turned off before the keyframe is asked for.
        if (running.gradualOn) running.beginTransition(TransitionKind.RECONNECTION, ramp = false)
        running.requestSyncFrame()
        g.syncRequested("ceiling", nowMs)
    }

    /**
     * A software encoder that goes on making frames far over the ceiling is built anew ([CeilingRestart]), here on the poll's thread. True when the new one
     * took over: it opens with a keyframe of its own, whatever its size, and nothing is asked of the old one. False when nothing was due, or when it failed
     * and the old one goes on: the smaller keyframe is asked of that one then, in this same poll.
     */
    private fun restartForBigFrames(out: RtpOutput, g: StreamGovernor, nowMs: Long): Boolean {
        val running = encoder ?: return false
        val done = ceilingRestart.poll(out, running.openedName, running.softwareInUse, nowMs) { ceilingSteps(out, g.rebuildAction()) }
        if (done) g.syncRequested("ceiling", nowMs)
        return done
    }

    /** What [CeilingRestart] asks of the codec and of the compositor; the encoder is built for what [wanted] says, as after a failure. */
    private fun ceilingSteps(out: RtpOutput, wanted: StreamGovernor.Action.Rebuild): CeilingRestart.Steps<DashEncoder> =
        object : CeilingRestart.Steps<DashEncoder> {
            override fun open(name: String) = buildEncoder(out, wanted.fps, wanted.bitrateBps, wanted.encoderKeyframeSec, only = name)

            override fun offer(fresh: DashEncoder) = compositor.offerOutput(checkNotNull(fresh.inputSurface)) { fresh.release() }

            override fun swap(fresh: DashEncoder) {
                fresh.tookOver()
                swapTo(fresh, wanted)
            }

            override fun askBitrate(fresh: DashEncoder) = fresh.requestBitrate(wanted.bitrateBps)
        }

    /** The one extra keyframe of a stream's start ([SecondKeyframe]); not while the gradual refresh is bringing the picture in, where a keyframe would be the big one it avoids. */
    private fun askForSecondKeyframe(g: StreamGovernor, nowMs: Long) {
        val running = encoder ?: return
        if (!secondKeyframe.take() || running.gradualOn) return
        running.requestSyncFrame()
        g.syncRequested("second", nowMs)
        log("second keyframe of the stream asked for")
    }

    /** The pace the test card forces now: what the rider [asked] (null: the card is off) under what the phone's heat allows ([ThermalCeiling.capFor]); null with the card off. */
    private fun testRateFor(asked: Int?, thermalStatus: Int): Int? = asked?.let { testRateUnderHeat(it, thermalStatus) }

    /**
     * The compositor draws a new picture at once while the rider's input is fresh ([InputBurst]) ([REauSettings.lightScreenFps]), a phone cooler
     * than 'moderate' and the dash showing pictures; 0: off. Never closer than a frame of the profile's pace ([profileFps], profile A in force).
     */
    private fun burstGap(thermalStatus: Int, profileFps: Int): Long =
        burstGapFor(settings.lightScreenFps, thermalStatus, dash.firstFrameConfirmed, profileFps)

    private fun apply(actions: List<StreamGovernor.Action>) {
        for (action in actions) {
            when (action) {
                is StreamGovernor.Action.SetPace -> {
                    compositor.setPace(action.pace)
                    log("pace: a tick every ${action.pace.activeMs} ms, a repeat every ${action.pace.idleMs} ms")
                }
                is StreamGovernor.Action.SetBitrate -> {
                    encoder?.requestBitrate(action.bps)
                    log("bitrate=${action.bps}")
                }
                is StreamGovernor.Action.RequestSync -> syncFor(action.reason)
                is StreamGovernor.Action.Rebuild -> rebuild(action)
                is StreamGovernor.Action.Log -> log(action.line)
                is StreamGovernor.Action.Stats -> stats?.panel(Reading(action.sentFps, action.kbps))
            }
        }
    }

    private fun syncFor(reason: String) {
        val running = encoder ?: return
        if (!DashLogic.syncWaits(reason, running.gradualOn)) running.requestSyncFrame()
    }

    /** The new encoder is prepared while the old one runs, so a failed prepare costs nothing but the change. */
    private fun rebuild(wanted: StreamGovernor.Action.Rebuild) {
        val out = output ?: return
        val fresh = buildEncoder(out, wanted.fps, wanted.bitrateBps, wanted.encoderKeyframeSec)
        if (fresh == null) {
            log("${RideDiagnostics.WARN}encoder rebuild failed, keeping the running one")
            return
        }
        out.switchTo(fresh)
        swapTo(fresh, wanted)
    }

    /** [fresh], which the output hears already, is the stream's encoder from here on: the compositor draws on it and the old one is released. */
    private fun swapTo(fresh: DashEncoder, wanted: StreamGovernor.Action.Rebuild) {
        val old = encoder
        encoder = fresh
        // The old encoder goes on the GL thread, after the new surface is attached and the old one let go (see clearOutput).
        compositor.swapOutputThen(checkNotNull(fresh.inputSurface), settings.frame, onFrameSubmitted = fresh::frameSubmitted, turn = turn) { old?.release() }
        stats?.stream(settings.bitrateMode, wanted.keyframeSec, fixed = true, turn = turn)
        log(
            "encoder rebuilt: ${wanted.fps} fps, keyframe ${wanted.keyframeSec}s (encoder asked " +
                "${DashEncoder.iFrameIntervalText(wanted.encoderKeyframeSec, wanted.fps)}), ${wanted.bitrateBps / 1000} kbps",
        )
    }

    /**
     * The encoder that just failed while it ran: if it was Android's software one the rider asked for, the rebuild (and any later one of this session) takes the phone's
     * own instead of the one that failed, which would otherwise be asked for again every few seconds until the rider turned the option off (review of 26/11/2026, S1).
     * The change belongs to this loop only: the rider's choice stays in [LiveSides]' video settings, so every new stream (a new loop: the next dash session, or the
     * rider changing the pace, the rate or the keyframe interval) asks for the software encoder again, and if it fails again it is dropped again (review of 26/11/2026, C3).
     */
    private fun stopAskingForSoftware() {
        val next = encoderAfterFailure(settings.videoEncoder, encoder?.softwareInUse == true)
        if (next == settings.videoEncoder) return
        settings = settings.copy(videoEncoder = next, videoEncoderMediaTekDefault = false)
        log("${RideDiagnostics.WARN}software encoder failed: the phone's own from now on")
    }

    /** Each change of the thermal status goes to the ride log. */
    private fun noteThermal(status: Int) {
        if (status != lastThermal) {
            lastThermal = status
            logThermal(status)
        }
    }

    private fun logThermal(status: Int) =
        log("thermal ${ThermalCeiling.nameOf(status)}: ceiling ${ThermalCeiling.capFor(status, settings.ceilingFps)} of ${settings.ceilingFps}")

    /**
     * An encoder whose output thread hands every buffer to [out]; [encoderKeyframeSec] is its own keyframe interval (the rider's, or longer:
     * [DashLogic.encoderKeyframeSec]). With [only], the codec of that name or none ([DashEncoder.onlyCodec]).
     */
    private fun buildEncoder(out: RtpOutput, fps: Int, bitrateBps: Int, encoderKeyframeSec: Int, only: String? = null): DashEncoder? {
        lateinit var created: DashEncoder
        val w = watch
        created = DashEncoder(settings.frame, keyframeCap, transitions) { data, isKey, ptsMs ->
            w?.emitStarted()
            try {
                out.onEncoded(created, data, isKey, ptsMs)
            } finally {
                w?.emitEnded()
            }
        }
        // The first encoder of the stream opens as the stream does (a reconnection, the return from the analog screen); one built again for a failed encoder is a plain opening.
        // The compositor's frames are marked for the watch as they are submitted to the encoder.
        created.onSubmitted = w?.let { it::drawn }
        created.openingKind = nextOpeningKind
        nextOpeningKind = TransitionKind.OPENING
        // What the phone offers and what the codec accepted go to the ride log once for a stream: the first encoder tells it, a rebuilt one does not.
        created.reportCodecs = reportCodecsOfNextEncoder
        reportCodecsOfNextEncoder = false
        // The rider's experimental choice of the encoder (26/11/2026), taken when the stream starts; a rebuilt encoder keeps it,
        // except after the software one failed in this session (stopAskingForSoftware): then the phone's own, until the session ends (review of 26/11/2026, C1).
        created.preference = settings.videoEncoder
        created.onlyCodec = only
        created.preferenceIsMediaTekDefault = settings.videoEncoderMediaTekDefault
        if (created.prepare(fps, bitrateBps, encoderKeyframeSec, settings.bitrateMode)) return created
        log("${RideDiagnostics.ERROR}encoder prepare failed: ${created.lastPrepareError}")
        return null
    }

    companion object {
        /**
         * The video as the "video loop start" line says it: pace, ceiling, picture and the load in macroblocks a second ([DashConfig.loadMbPerSec]), which
         * stays in the log although nothing in the settings shows it any more.
         */
        internal fun videoChoiceText(fps: Int, bitrateBps: Int, frame: DashConfig.FrameSize): String {
            val load = DashConfig.loadMbPerSec(fps, frame)
            return "fixed video $fps fps / ${bitrateBps / 1000} kbps cap / ${frame.width}x${frame.height} (load $load MB/s)"
        }

        /** The encoder to ask for after [asked] failed while it ran: the software one is not asked for again ([softwareRan]: it was the one in use), the phone's own is kept. */
        internal fun encoderAfterFailure(asked: VideoEncoder, softwareRan: Boolean): VideoEncoder =
            if (asked == VideoEncoder.SOFTWARE && softwareRan) VideoEncoder.PHONE else asked

        /** The WARN line of the fall back to the dash's own frame, with the pace and ceiling that are kept. */
        internal fun fallbackLine(frame: DashConfig.FrameSize, fps: Int, bitrateBps: Int): String =
            "${RideDiagnostics.WARN}no encoder took the ${frame.width}x${frame.height} picture: " +
                "back to ${DashConfig.FULL_FRAME.width}x${DashConfig.FULL_FRAME.height} " +
                "at the same $fps fps and ${bitrateBps / 1000} kbps cap"

        /** The full pace of a stream made without the rider's settings (the tests; the app's own comes from [Settings.withRider], [DashConfig.PROFILE_FULL_FPS]). */
        internal const val DEFAULT_CEILING_FPS = 16

        /** The stream's rate is held under the ceiling the phone's heat allows: [ceiling] is under the rate the rider [wanted]. */
        internal fun thermalCapped(ceiling: Int, wanted: Int): Boolean = ceiling < DashConfig.snapStreamFps(wanted)

        /** The folder the first frames of the stream are recorded into: only when a folder is given and some frames are asked for. */
        internal fun recordInto(dir: File?, frames: Int): File? = dir?.takeIf { frames > 0 }

        /** The polls in a row with the encoder's output failing, after this poll: a poll that went well starts the count over. */
        internal fun failedPollsAfter(failedBefore: Int, failedNow: Boolean): Int = if (failedNow) failedBefore + 1 else 0

        /** Whether the encoder has failed for long enough to be rebuilt. */
        internal fun rebuildDue(failedPolls: Int): Boolean = failedPolls >= REBUILD_AFTER_FAILED_POLLS

        /**
         * The governor of a stream made with [settings] that starts at the thermal [status]: the heat lowers the ceiling and the light screens' pace here, once, so a screen that is not the navigation's is
         * never under profile A. A light screens' pace of 0 (off) stays 0: [ThermalCeiling.capFor] would raise it to the least pace.
         */
        internal fun governorFor(settings: Settings, status: Int): StreamGovernor {
            return StreamGovernor(
                ThermalCeiling.capFor(status, settings.ceilingFps),
                settings.clockSlowPercent, settings.windowMs, settings.bitrateBps, settings.keyframeSec,
                lightScreenFps = if (settings.lightScreenFps > 0) ThermalCeiling.capFor(status, settings.lightScreenFps) else 0,
                profileBBitrateBps = settings.profileBBps, reducedFpsOverride = settings.profileBFps,
                navProfiles = !settings.movingWallpaper,
            )
        }

        /**
         * The gap the compositor draws a new picture at once with while the rider's input is fresh ([InputBurst]): only with the faster
         * pace set, a phone cooler than 'moderate' and the dash showing pictures; 0: off. It is [InputBurst.gapMs] of the profile's pace
         * ([profileFps]): the burst brings the next frame forward and never takes the video above the pace in force.
         */
        internal fun burstGapFor(lightScreenFps: Int, thermalStatus: Int, firstFrameConfirmed: Boolean, profileFps: Int): Long =
            if (lightScreenFps > 0 && thermalStatus < THERMAL_MODERATE && firstFrameConfirmed) InputBurst.gapMs(profileFps) else 0L

        /** Whether the pace of a light screen applies now: it is set and the screen says light. */
        internal fun lightScreenOn(lightScreenFps: Int, lightScreenNow: () -> Boolean): Boolean =
            lightScreenFps > 0 && runCatching { lightScreenNow() }.getOrDefault(false)

        /**
         * Whether the compositor brings the first repeat of a still screen forward ([DashTrial.CLOSING_PICTURE]): with the trial on, Android Auto's picture on the dash, and no
         * pace of the stream lowered by the heat, neither at its start ([startStatus]) nor [now].
         */
        internal fun closingPictureNow(settings: Settings, trials: VideoTrials, startStatus: Int, now: Int): Boolean {
            val wanted = maxOf(settings.ceilingFps, settings.lightScreenFps)
            return trials.closingPicture && settings.androidAuto &&
                listOf(startStatus, now).none { thermalCapped(ThermalCeiling.capFor(it, wanted), wanted) }
        }

        /** The test card's pace [asked] brought under the heat's ceiling: the same steps as the stream's own ([ThermalCeiling.capFor]), never above what was asked. */
        internal fun testRateUnderHeat(asked: Int, thermalStatus: Int): Int = ThermalCeiling.capFor(thermalStatus, asked)

        private const val POLL_MS = 250L
        private const val NS_PER_US = 1_000L
        private const val NS_PER_MS = 1_000_000L

        /** Polls in a row with the encoder's output failing before it is rebuilt (8 × 250 ms = 2 s). */
        private const val REBUILD_AFTER_FAILED_POLLS = 8

        /** No thermal status known: counts as cool. */
        const val THERMAL_UNKNOWN = -1
        private const val THERMAL_MODERATE = 2
    }
}
