package com.reau.app.dash.video

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import android.os.SystemClock
import android.util.Log
import android.view.Surface
import com.reau.app.dash.BitrateMode
import com.reau.app.dash.DashConfig
import com.reau.app.settings.MediaTekPhone
import com.reau.app.util.CodecErrors
import com.reau.app.util.CodecMetrics
import com.reau.app.util.CodecNames
import com.reau.app.util.CodecReport

/**
 * MediaCodec H.264 encoder for the dash stream:
 *   528 × 304 ([DashConfig.VIDEO_FRAME]; the dash's own 526 × 300 when no encoder takes it), Baseline L4.1, 1-second IDR interval.
 *
 * Cadence/bitrate are DRIVEN BY THE FRAME LOOP, not fixed here (the stream package's pacing). The
 * dash shows a map well at only **3–6 fps / 512 kbps** (the two profiles of [DashConfig]). A map doesn't need video frame rates, and
 * crucially a few fps NEVER overruns the dash decoder — which is the real cause of the blink/stutter seen
 * at 24 fps. So the encoder is configured at the active rate (6 fps hint, 512 kbps, profile A) and the bitrate stays
 * at that ceiling whatever the profile, the picture or the start ramp ([requestBitrate] only sets it once). ([FPS] here is
 * only the encoder's frame-rate HINT; the real rate is the surface feed rate.)
 *
 * History (kept so we don't re-walk it): we'd climbed 4 → 12 → 24 fps and 0.8 → 1.2 Mbps chasing
 * "smoother", but measurement shows the dash deliberately stays LOW. Reverting to that envelope is the fix.
 *
 * Nothing is drawn here. The compositor draws with OpenGL on [inputSurface] and stamps each
 * frame with `eglPresentationTimeANDROID`; that time comes back in the codec's `BufferInfo` and is what [onFrame]
 * gets. A Surface takes one kind of producer, so there is no Canvas path, and no pull mode either:
 * [EncoderOutputPump]'s thread hands over every buffer the moment the codec has it.
 *
 * Why the thread: a frame loop that stops until the frame it has just submitted comes back loses ~17 ms of every
 * frame, and in use the phone topped out near 15.5 fps that way. Whenever the codec happened to fall one frame
 * behind, the wait vanished and the same run reached 22 fps, so the loop's capacity depended on chance.
 *
 * [frame] is the size the encoder is built for, fixed for its whole life: the dash is told a size by the SPS of a stream, so a stream with another
 * size is another encoder (and a clean keyframe), never a change in the middle of one. The compositor composes in that same size, 1:1.
 *
 * @param onFrame  called on the output thread with (annexBBytes, isKeyFrame, ptsMs) for each output buffer, ptsMs
 *   being the presentation time the frame was posted to [inputSurface] with.
 */
@Suppress("TooManyFunctions") // the codec's live parameters and its output, one small function each; splitting them would only scatter the same thing
class DashEncoder(
    private val frame: DashConfig.FrameSize = DashConfig.FULL_FRAME,
    /**
     * The regulator of the keyframe's size: each keyframe that comes out is told to it with the bytes that go to the dash, and the bitrate asked of the codec is
     * what the others asked ([requestBitrate], [prepare]) times its factor. The default is one that is off: the bitrate is exactly what is asked.
     */
    private val keyframeCap: KeyframeCap = KeyframeCap(enabled = false),
    /**
     * The contained transitions of the stream (R01, [TransitionGuard]): shared by every encoder the stream builds, like [keyframeCap]. It is told what the codec accepts when the
     * encoder opens, begins the windows ([beginTransition]) and sees each keyframe go out; the default is one of its own that nothing else reads.
     */
    private val transitions: TransitionGuard = TransitionGuard(),
    private val onFrame: (ByteArray, Boolean, Long) -> Unit,
) {
    companion object {
        // Encoder frame-rate HINT only (actual rate = how fast the loop feeds the surface); the full profile's, from DashConfig.
        const val FPS     = DashConfig.PROFILE_FULL_FPS
        // What prepare() uses when the caller gives no bitrate (the stream always gives the profile's own, and changes it with
        // requestBitrate()): the profile's own, from DashConfig. Far under the old 1.2 Mbps that risked overrunning the dash decoder.
        const val BITRATE = DashConfig.PROFILE_FULL_BPS
        /** Safety net for a compositor that stops: with nothing posted to the input surface for this long, the
         *  codec encodes the last frame again by itself. OpenCfMoto uses the same 900 ms. What keeps the dash fed
         *  when Android Auto pauses is the compositor's own clock, not this. */
        const val REPEAT_AFTER_US = 900_000L

        /** How many ways down a transition may be taken in one go by a codec that refuses what it is asked (gradual, hard cap, none). */
        private const val MAX_FALLS = 2
        private const val MIME = MediaFormat.MIMETYPE_VIDEO_AVC
        private const val TAG = "DashEncoder"

        /** The phone's AVC encoders as the one look at the codec list of the process saw them ([CodecReport.candidates]), for the `codecs:` line of each stream. */
        @Volatile private var candidateReport: String? = null

        /** Realtime encoding at exactly the stream's own rate: priority 0 (realtime), the operating
         *  rate pinned to [fps] so the chip isn't clocked above it, and — Android 11+ — latency 1 so
         *  the encoder hands each frame back instead of holding it. Ride logs at 12 fps:
         *  ~25% of frames left the encoder a loop late, glued to the next one. */
        internal fun lowLatencyKeys(sdkInt: Int, fps: Int): Map<String, Int> = buildMap {
            put(MediaFormat.KEY_PRIORITY, 0)
            put(MediaFormat.KEY_OPERATING_RATE, fps)
            if (sdkInt >= android.os.Build.VERSION_CODES.R) put(MediaFormat.KEY_LATENCY, 1)
        }

        /**
         * The `KEY_BITRATE_MODE` for the rider's [mode], as the encoder offers it: [offered] says whether it offers
         * a mode, null when that cannot be read (then it is asked anyway, and a refusal falls back when the codec is
         * configured). A mode not offered falls to the other one, then to the codec's own default (no key), and
         * [RateMode.label] says so for the log.
         */
        internal fun rateMode(mode: BitrateMode?, offered: (Int) -> Boolean?): RateMode {
            mode ?: return RateMode(null, "default")
            val wanted = constantOf(mode)
            if (offered(wanted) != false) return RateMode(wanted, mode.name)
            val other = BitrateMode.entries.first { it != mode }
            return if (offered(constantOf(other)) != false) {
                RateMode(constantOf(other), "${other.name} (${mode.name} not offered)")
            } else {
                RateMode(null, "default (${mode.name} not offered)")
            }
        }

        /**
         * Whether an output buffer is a frame: it has bytes and is not the SPS/PPS buffer ([MediaCodec.BUFFER_FLAG_CODEC_CONFIG]), which
         * is passed on all the same (the NAL processor needs it) but takes no entry in the statistics and carries the last frame's time.
         */
        internal fun isFrame(hasBuffer: Boolean, size: Int, flags: Int): Boolean =
            hasBuffer && size > 0 && (flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0

        /** Whether the codec says an output buffer is a sync (IDR) frame. */
        internal fun isKeyFrame(flags: Int): Boolean = (flags and MediaCodec.BUFFER_FLAG_KEY_FRAME) != 0

        /**
         * Whether the size of an output buffer is looked at by the keyframe regulator: it is a frame, the codec flags it as a keyframe and it holds an IDR picture, the same test
         * the output's gate makes ([NalProcessor.carriesIdr]), so a flagged slice that is no keyframe does not lower the bitrate.
         */
        internal fun regulates(isFrame: Boolean, flags: Int, data: ByteArray): Boolean = isFrame && isKeyFrame(flags) && NalProcessor.carriesIdr(data)

        /**
         * [sec] for the log line: `2 (every 8 frames at the hint)`. The encoder counts the interval in frames at the rate hint
         * ([fpsHint] × [sec]), so what it is asked for says, with the pace the stream runs at, how long a keyframe interval really is.
         */
        internal fun iFrameIntervalText(sec: Int, fpsHint: Int): String = "$sec (every ${fpsHint * sec} frames at the hint)"

        /** What [prepare] was asked for, which the format is made from. */
        internal class Ask(
            val fpsHint: Int, val bitrateBps: Int, val iFrameIntervalSec: Int,
            /** The size of the picture the encoder is built for. */
            val frame: DashConfig.FrameSize = DashConfig.FULL_FRAME,
        )

        /** One format of the ladder of [startNamed], before it is made: [buildFormat] makes it, and a test can read it without Android. */
        internal class FormatSpec(val lowLatency: Boolean, val bitrateMode: Int?)

        internal fun buildFormat(ask: Ask, spec: FormatSpec): MediaFormat = buildFormat(ask, spec.lowLatency, spec.bitrateMode)

        internal fun buildFormat(ask: Ask, lowLatency: Boolean, rate: Int? = null): MediaFormat =
            MediaFormat.createVideoFormat(MIME, ask.frame.width, ask.frame.height).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT,
                    MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, ask.bitrateBps)
                setInteger(MediaFormat.KEY_FRAME_RATE, ask.fpsHint)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, ask.iFrameIntervalSec)
                setInteger(MediaFormat.KEY_PROFILE, MediaCodecInfo.CodecProfileLevel.AVCProfileBaseline)
                setInteger(MediaFormat.KEY_LEVEL,
                    MediaCodecInfo.CodecProfileLevel.AVCLevel41)
                setLong(MediaFormat.KEY_REPEAT_PREVIOUS_FRAME_AFTER, REPEAT_AFTER_US)
                if (lowLatency) lowLatencyKeys(android.os.Build.VERSION.SDK_INT, ask.fpsHint).forEach { (k, v) -> setInteger(k, v) }
                if (rate != null) setInteger(MediaFormat.KEY_BITRATE_MODE, rate)
            }

        /**
         * One encoder [name] started with the realtime keys; a vendor encoder that rejects those outright must not cost the rider the stream: retry once
         * without them, then once more without the bitrate mode. [start] gets each format as a [FormatSpec] and the line of the log that says what it is.
         */
        internal fun <T> startNamed(
            name: String?, rate: RateMode, detail: String, start: (String?, FormatSpec, String) -> T,
        ): Result<T> = runCatching { start(name, FormatSpec(lowLatency = true, rate.constant), "$detail lowLatency=on") }
            .recoverCatching { e ->
                start(name, FormatSpec(lowLatency = false, rate.constant), "$detail lowLatency=fallback (${e.javaClass.simpleName})")
            }.recoverCatching { e ->
                if (rate.constant == null) throw e
                start(name, FormatSpec(lowLatency = false, null), "$detail lowLatency=fallback bitrateMode=fallback (${e.javaClass.simpleName})")
            }

        private fun constantOf(mode: BitrateMode): Int = when (mode) {
            BitrateMode.CBR -> MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_CBR
            BitrateMode.VBR -> MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_VBR
        }
    }

    /** A `KEY_BITRATE_MODE` value to set (null: none, the codec's default) and how the log names it. */
    data class RateMode(val constant: Int?, val label: String)

    private var codec: MediaCodec? = null
    /** Where the compositor draws: the codec's input surface. Null before [prepare] and after [release]. */
    var inputSurface: Surface? = null
        private set
    @Volatile private var lastPtsMs = 0L
    // Set by [frameHeld] while the output thread is inside [onFrame]: a frame that did not go out is not told to the regulators of what did.
    @Volatile private var held = false
    private val pending = PendingFrames()
    private var outputPump: EncoderOutputPump? = null
    private var codecName: String? = null

    /** The name of the codec in use, once [prepare] has opened one. */
    val openedName: String? get() = codecName

    /**
     * The one codec to try, by name ([EncoderOrder.tries]), for an encoder that is to take the place of one that still runs: it has that place only from
     * [tookOver] on. Null (the first encoder of a stream, or one built for an encoder that failed): the phone's order. Set before [prepare].
     */
    var onlyCodec: String? = null

    // Open, and still without the place of the encoder that runs ([onlyCodec]): the guard stays that one's.
    private var waiting = false

    // Android's software encoders of the phone's list (EncoderOrder.softwareNames), looked up with the order, to tell whether the one that opened is one of them.
    @Volatile private var softwareNames: List<String> = emptyList()

    /**
     * Whether the codec in use is one of Android's software encoders ([prepare] sets it). The video loop reads it when this encoder fails while it runs: a software one that
     * opened and then failed is not asked for again in the same session (review of 26/11/2026, S1).
     */
    @Volatile var softwareInUse = false
        private set

    // What was asked of the rate control and what was sent to the codec (`CBR -> VBR (CBR not offered)`), for the line the codec's output format completes.
    @Volatile private var rateSent = ""
    /** The bitrate the others want (the profile's, [requestBitrate]); what the codec is asked is this times [KeyframeCap.factor] ([applyBitrate]). */
    @Volatile private var baseBps = BITRATE

    /**
     * The kind of the opening this encoder is built for ([TransitionKind.OPENING] unless the loop says the stream is a reconnection or the return from the analog screen); set before [prepare].
     * Whatever the kind, an opening is never gradual: the dash needs a whole keyframe from nothing ([TransitionPolicy.containment]).
     */
    var openingKind: TransitionKind = TransitionKind.OPENING

    /** The intra refresh's period in frames, the encoder's rate hint of [prepare] (about a second of frames). */
    @Volatile private var refreshPeriodFrames = FPS

    /**
     * Set when a codec was configured WITHOUT the floor under the quantiser after it had failed WITH it (the same candidate, tried again with nothing else changed, so the floor was to blame):
     * the next tries of the ladder for that candidate leave it out. Reset for each candidate.
     */
    private var floorRefused = false

    /** The floor was in the format of the codec being started, so a failure may be its fault ([startCodec]). */
    private var floorInFormat = false

    /** What the codec that started last says of the transition features; handed to the guard by [prepare] only when the encoder is really in ([TransitionGuard.opened]). */
    private class OpenInfo(val name: String, val accepts: CodecAccepts, val floor: Boolean, val echoed: Boolean?, val relaxed: Int)

    private var openInfo: OpenInfo? = null

    /** This encoder's token in the guard ([TransitionGuard.opened]): the keyframes of an older encoder, still running while this one is prepared, are not counted as its own. */
    @Volatile private var guardToken = 0

    /** The size of the encoder's last SPS/PPS buffer, which the processor puts before each keyframe (counted in what the dash is sent, [KeyframeCap.sentBytes]). */
    @Volatile private var parameterSetBytes = 0

    /**
     * Whether this encoder tells the ride log what the phone offers and what the codec accepted (`codecs: encoder …`, `encoder accepted: …`,
     * `encoder output format: …`): once for a stream, so the video loop leaves it on for the encoder it starts with and turns it off for the
     * ones it rebuilds. Set before [prepare]. Diagnostics only.
     */
    var reportCodecs = true

    /**
     * Which encoder the rider asked for ([VideoEncoder], 26/11/2026): the phone's own, as always, or Android's software one. Set before [prepare], from the settings
     * the stream was started with, so a change counts from the next stream; a rebuilt encoder keeps it,
     * except after the software one failed in this session (the loop then hands the rebuilt one the phone's own, until that session ends; review of 26/11/2026, C1).
     */
    var preference: VideoEncoder = VideoEncoder.PHONE

    /** [preference] is the default of a MediaTek phone and not the rider's choice: only the line of the encoder in use says it ([EncoderReport.pick]). */
    var preferenceIsMediaTekDefault: Boolean = false

    /** Set on a failed [prepare] — the caller logs this to RideDiagnostics (the on-disk ride log
     * pulled after the fact) since a live logcat isn't available once a rider is out on the road. */
    var lastPrepareError: String? = null
        private set

    /**
     * Bring up the encoder. Returns false (and leaves the encoder unset) if the device has no
     * usable AVC encoder or MediaCodec otherwise rejects this config — e.g. no hardware encoder
     * compatible with Baseline L4.1 + COLOR_FormatSurface, or the codec already claimed by
     * another app (screen recorder, camera app). Never throws.
     *
     * [fpsHint] defaults to [FPS] (today's exact value) — additive
     * (`DashConfig.streamFps`), to test rates other than the proven-stable 4fps envelope this
     * class's own header doc describes at length. Still only a HINT to the codec's own bitrate/
     * rate-control math, same caveat as [FPS] itself always had — the real rate is however often
     * the compositor actually posts frames to [inputSurface].
     *
     * [bitrateBps] defaults to [BITRATE] (today's exact value) — additive as well:
     * the caller passes [com.reau.app.stream.DashLogic.effectiveActiveBitrate],
     * the rider's ceiling raised as needed so [fpsHint] never gets less than
     * [com.reau.app.stream.DashLogic.MIN_BITS_PER_FRAME] per frame.
     *
     * The profile is always Baseline: the dash's decoder rejects Main/High (seen on a real dash;
     * better-dash documents the same), so it isn't a parameter.
     * [iFrameIntervalSec] defaults to `1`; the stream asks for more than the rider's interval when it can run faster than
     * [fpsHint] ([com.reau.app.stream.DashLogic.encoderKeyframeSec]), and the line `encoder:` of the ride log says what was asked. [bitrateMode] null leaves `KEY_BITRATE_MODE` unset (the
     * codec's own default); otherwise [rateMode] sets it, and if the codec refuses to be
     * configured with it, it is tried once more without it (`bitrateMode=fallback` in the log).
     *
     * It also sets `KEY_REPEAT_PREVIOUS_FRAME_AFTER` ([REPEAT_AFTER_US]).
     */
    fun prepare(
        fpsHint: Int = FPS,
        bitrateBps: Int = BITRATE,
        iFrameIntervalSec: Int = 1,
        bitrateMode: BitrateMode? = null,
    ): Boolean {
        baseBps = bitrateBps
        refreshPeriodFrames = fpsHint
        openInfo = null
        waiting = onlyCodec != null
        // A rebuilt encoder goes on from the factor the regulator holds (1.0 for the first one, and always with it off).
        val ask = Ask(fpsHint, keyframeCap.effective(bitrateBps), iFrameIntervalSec, frame)
        // Every AVC encoder that can take the size and Baseline, hardware first (a software fallback runs the CPU hot, which
        // is exactly what this whole project exists to avoid); the system's own pick is the last try. With the rider's experimental
        // choice of Android's software encoder, that one goes first and the rest stay behind it (26/11/2026). An encoder that is to take
        // the place of one that still runs tries that one's codec and no other.
        val pick = encoderNames()
        val names: List<String?> = EncoderOrder.tries(pick.names, onlyCodec)
        val failures = mutableListOf<String>()
        for (name in names) {
            floorRefused = false
            // The software encoder is asked for constant bitrate only when the caller named no mode (a null becomes CBR; a mode the caller named, VBR for one, is kept). The app always
            // says CBR today, and the point of the test is a stream that keeps its ceiling (the comment said "whatever the caller said", which the code never did: review of 26/11/2026, D3).
            val wanted = if (preference == VideoEncoder.SOFTWARE) bitrateMode ?: BitrateMode.CBR else bitrateMode
            val rate = rateMode(wanted) { mode -> modeOffered(name, mode) }
            val detail = "size=${frame.width}x${frame.height} fpsHint=$fpsHint bitrateBps=$bitrateBps profile=baseline " +
                "iFrameIntervalSec=${iFrameIntervalText(iFrameIntervalSec, fpsHint)} repeatAfterUs=$REPEAT_AFTER_US bitrateMode=${rate.label}" +
                if (keyframeCap.enabled) " asked=${ask.bitrateBps} ${keyframeCap.text()}" else ""
            val started = startNamed(name, rate, detail) { n, spec, d ->
                // Set before each try, before the codec starts (the line that tells what it accepted comes from its output thread): the last rung of the ladder sends no
                // mode at all, and the line must say so, not "CBR -> CBR" (review of 26/11/2026, D4).
                rateSent = EncoderReport.rateSentText(wanted?.name, rate, spec.bitrateMode)
                startCodec(n, buildFormat(ask, spec), d)
            }
            started.onSuccess { c ->
                lastPrepareError = null
                codec = c
                softwareInUse = c.name in softwareNames
                // The guard hears of this encoder only now that it is really in: a try of the ladder that failed, or a rebuild that did not come to be, leaves the guard of the encoder it would replace alone.
                openInfo?.let { announceOpening(it) }
                if (reportCodecs) EncoderReport.choice(c, candidateReport, frame)
                if (reportCodecs) EncoderReport.pick(preference, MediaTekPhone.withDefaultNote(pick.note, preferenceIsMediaTekDefault), c, rateSent)
                return true
            }
            val why = started.exceptionOrNull()?.let { CodecErrors.describe(it, name) }
            failures += "${name ?: "OS-default encoder"}: $why"
            if (name != null && name != names.last()) {
                com.reau.app.data.RideDiagnostics.warn("stream", "encoder $name failed ($why), trying the next one")
            }
        }
        lastPrepareError = "tried " + failures.joinToString("; ")
        Log.e(TAG, "prepare() failed: $lastPrepareError")
        return false
    }

    /**
     * The phone's AVC encoders in the order to try them ([EncoderOrder]), with what each one's capabilities say about the
     * stream's size and Baseline, and the rider's [preference] applied. Looked up once per process ([CodecNames]): the phone's own order and Android's
     * software encoders, joined by `#` (the names by `|`), since it keeps one string.
     */
    private fun encoderNames(): EncoderOrder.Pick {
        val joined = CodecNames.pick("dash encoders ${frame.width}x${frame.height} baseline") {
            val candidates = runCatching {
                MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
                    .filter { info -> info.isEncoder && info.supportedTypes.any { it.equals(MIME, true) } }
                    .map { info ->
                        val caps = runCatching { info.getCapabilitiesForType(MIME) }.getOrNull()
                        EncoderOrder.Candidate(
                            name = info.name,
                            hardware = info.isHardwareAccelerated && !info.isSoftwareOnly,
                            sizeSupported = caps?.videoCapabilities?.isSizeSupported(frame.width, frame.height),
                            baselineSupported = caps?.profileLevels?.any { it.profile == MediaCodecInfo.CodecProfileLevel.AVCProfileBaseline },
                        )
                    }
            }.getOrDefault(emptyList())
            candidateReport = CodecReport.candidates(candidates.map { CodecReport.Candidate(it.name, it.hardware, it.sizeSupported, it.baselineSupported) })
            EncoderOrder.names(candidates).joinToString("|") + "#" + EncoderOrder.softwareNames(candidates).joinToString("|")
        }
        val (phone, software) = joined.orEmpty().split('#').let { it.first() to it.getOrElse(1) { "" } }
        val names = { text: String -> text.split('|').filter { it.isNotEmpty() } }
        softwareNames = names(software)
        return EncoderOrder.pick(preference, names(phone), softwareNames)
    }

    /**
     * Starts one codec instance ([startOnce]); at an opening with the hard cap the floor under the keyframe's quantiser is in its format ([TransitionPolicy.floorFormatKeys]), so even the very
     * first keyframe is held. A codec that fails with the floor in is tried again, the same candidate with nothing else changed, without it: only if that works was the floor to blame, and only
     * then the floor is left out of the next tries of the ladder ([floorRefused]) and the log says so. A failure that the floor does not explain is thrown as it came.
     */
    private fun startCodec(name: String?, format: MediaFormat, detail: String): MediaCodec {
        floorInFormat = false
        val first = runCatching { startOnce(name, format, detail, allowFloor = !floorRefused) }
        first.getOrNull()?.let { return it }
        val failure = checkNotNull(first.exceptionOrNull())
        if (!floorInFormat) throw failure
        format.removeKey(TransitionPolicy.KEY_QP_I_MIN)
        val withoutFloor = runCatching { startOnce(name, format, detail, allowFloor = false) }.getOrElse { throw failure }
        floorRefused = true
        val why = CodecErrors.describe(failure, name)
        com.reau.app.data.RideDiagnostics.warn("stream", "the codec took no floor under the keyframe's quantiser ($why): started without it")
        return withoutFloor
    }

    /**
     * Creates, configures and starts one codec instance; releases it again if any step throws. What the codec accepts of the transition features is read here ([EncoderKeys.accepts]) and kept in
     * [openInfo]; the guard is told by [prepare] once the encoder is in.
     */
    private fun startOnce(name: String?, format: MediaFormat, detail: String, allowFloor: Boolean): MediaCodec {
        val c = if (name != null) MediaCodec.createByCodecName(name) else MediaCodec.createEncoderByType(MIME)
        return runCatching {
            codecName = c.name
            Log.i(TAG, "Encoder: ${c.name} $detail")
            com.reau.app.data.RideDiagnostics.log("stream", "encoder: ${c.name} $detail")
            val accepts = EncoderKeys.accepts(c)
            val floor = allowFloor && TransitionPolicy.containment(openingKind, accepts) == Containment.HARD_CAP
            if (floor) TransitionPolicy.floorFormatKeys().forEach { (key, value) -> format.setInteger(key, value) }
            floorInFormat = floor
            c.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            inputSurface = c.createInputSurface()
            c.start()
            val inputFormat = if (reportCodecs) EncoderReport.inputFormat(c) else null
            val echoed = if (floor) EncoderReport.inputFormat(c)?.containsKey(TransitionPolicy.KEY_QP_I_MIN) else null
            openInfo = OpenInfo(c.name, accepts, floor, echoed, TransitionPolicy.relaxedQp(EncoderKeys.defaultQpIMin(c)))
            outputPump = EncoderOutputPump(c, onFormat = { if (reportCodecs) EncoderReport.outputAnnounced(format, inputFormat, it, rateSent) }) { idx, info ->
                emitOutput(c, idx, info)
            }.also { it.start() }
            // After the output is being drained, so the line never delays it: the debug build's line of the codec's vendor keys, none in a release.
            EncoderKeys.report(c, reportCodecs = reportCodecs)
            c
        }.onFailure {
            runCatching { c.release() }
            inputSurface?.release(); inputSurface = null
        }.getOrThrow()
    }

    /**
     * The encoder is in: the guard hears of it, and the ride log says what the codec accepted and what each kind of transition gets from it (every build).
     * One that is open but still waits for its place is not in yet ([tookOver]).
     */
    private fun announceOpening(info: OpenInfo) {
        if (waiting) return
        guardToken = transitions.opened(
            openingKind, if (info.floor) Containment.HARD_CAP else Containment.NONE, info.accepts, info.relaxed, SystemClock.elapsedRealtime(),
        )
        com.reau.app.data.RideDiagnostics.log("stream", TransitionPolicy.sessionLine(info.name, info.accepts, openingKind, info.echoed))
    }

    /**
     * The place of the encoder that was running is this one's ([onlyCodec]), before any frame is drawn on it. Only now does the guard hear of it: one that
     * opened and never got the place left the other's windows and its token as they were.
     */
    fun tookOver() {
        waiting = false
        openInfo?.let { announceOpening(it) }
    }

    /** Whether the encoder [name] offers the bitrate [mode]; null when that cannot be read (no name, no capabilities). */
    private fun modeOffered(name: String?, mode: Int): Boolean? = runCatching {
        val info = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.firstOrNull { it.name == name } ?: return null
        info.getCapabilitiesForType(MIME).encoderCapabilities?.isBitrateModeSupported(mode)
    }.getOrNull()

    /**
     * For the frame loop, once per frame: throws what went wrong on the output
     * thread since the last call (see [EncoderOutputPump.check]); otherwise returns the frames that
     * came out, how many of them left late and the time they spent in the encoder, since then.
     * Only frames announced with [frameSubmitted] are counted.
     */
    internal fun collectOutput(): PendingFrames.Stats {
        outputPump?.check()
        return pending.takeStats()
    }

    /**
     * For the compositor, right before it posts a frame to [inputSurface] (`eglSwapBuffers`): starts the clock
     * that measures how long that frame spends in the encoder ([collectOutput]). Only the statistics need it:
     * the frame's time reaches [onFrame] through the codec either way.
     */
    fun frameSubmitted(ptsMs: Long) {
        pending.submitted(ptsMs, System.nanoTime())
        onSubmitted?.invoke()
    }

    /** Told after each frame was handed to [frameSubmitted] (a mark for the watch over the way out: the compositor is drawing); it only marks. */
    @Volatile var onSubmitted: (() -> Unit)? = null

    /** Hands one output buffer to [onFrame] and releases it; true if it was a real frame
     *  (not the SPS/PPS config buffer). */
    private fun emitOutput(codec: MediaCodec, idx: Int, info: MediaCodec.BufferInfo): Boolean {
        val buf = codec.getOutputBuffer(idx)
        // Pass EVERY buffer through, including CODEC_CONFIG (SPS/PPS) — the NAL processor needs
        // the parameter sets to bundle them with each IDR, otherwise the dash can't initialise its
        // decoder and times out.
        val isFrame = isFrame(buf != null, info.size, info.flags)
        try {
            if (buf != null && info.size > 0) {
                val data = ByteArray(info.size).also { buf.get(it) }
                // The time is the one the frame was posted to the input surface with, as the codec gives it back.
                // The SPS/PPS buffer is no frame: it takes no entry and carries the last frame's time.
                if (isFrame) {
                    lastPtsMs = info.presentationTimeUs / 1000
                    pending.emitted(System.nanoTime(), lastPtsMs)
                } else if ((info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) {
                    parameterSetBytes = data.size
                }
                held = false
                onFrame(data, isKeyFrame(info.flags), lastPtsMs)
                tellRegulators(isFrame, info, data)
            }
        } finally {
            codec.releaseOutputBuffer(idx, false)
        }
        return isFrame
    }

    /** What went out is told to the regulator that reads it; a frame the output held back ([frameHeld]) did not go. */
    private fun tellRegulators(isFrame: Boolean, info: MediaCodec.BufferInfo, data: ByteArray) {
        if (held) return
        if (regulates(isFrame, info.flags, data)) regulateKeyframe(data) else if (isFrame) regulateBigFrame(data.size)
    }

    /**
     * Change the target bitrate live, without rebuilding the encoder. MediaCodec applies
     * PARAMETER_KEY_VIDEO_BITRATE to the running session; no IDR or reconfigure needed. The stream
     * calls it with the governor's SetBitrate: once at the start, with the bitrate the encoder was built for, and at every change between profile A and B while it runs (512/256 kbps);
     * and with the bitrate in force for an encoder that took the place of one that was running ([tookOver]): until it was gone, that one could still change
     * the regulator's factor and tell only its own codec;
     * the keyframe's regulator multiplies what is given ([applyBitrate]). The dead poll-time path was cut on 26/11/2026.
     */
    fun requestBitrate(bps: Int) {
        baseBps = bps
        applyBitrate()
    }

    /**
     * The output held back the frame of [bytes] bytes it was handed, over [limit] ([FrameCeiling]): the bitrate asked of the codec goes down to the floor at once, before the new
     * keyframe is asked for, and climbs back with the ramp. Called from inside [onFrame].
     */
    fun frameHeld(bytes: Int, limit: Int) {
        held = true
        keyframeCap.onOversizeFrame(bytes, limit, held = true)?.let { change ->
            val bps = applyBitrate()
            com.reau.app.data.RideDiagnostics.log("stream", KeyframeCap.changeLine(change, bps))
        }
    }

    /**
     * A keyframe went out (its bytes are in [data]): the regulator says whether the bitrate in force must change, and if so it is asked of the codec at once
     * (the same live parameter as [requestBitrate]; no IDR, no reconfigure) and the change goes to the ride log.
     */
    private fun regulateKeyframe(data: ByteArray) {
        val sent = KeyframeCap.sentBytes(data, parameterSetBytes)
        keyframeCap.onKeyframe(sent)?.let { change ->
            val bps = applyBitrate()
            com.reau.app.data.RideDiagnostics.log("stream", KeyframeCap.changeLine(change, bps))
        }
        // The keyframe of a transition says its size to the log, and the first of an opening starts the window of the floor.
        transitions.keyframe(SystemClock.elapsedRealtime(), sent, guardToken).line?.let { com.reau.app.data.RideDiagnostics.log("stream", it) }
    }

    /**
     * The stream starts again on this running encoder (the dash was quiet and spoke again): the next keyframes are asked small and climb ([KeyframeCap.startRamp]),
     * the bitrate in force is asked of the codec now, and the change goes to the ride log. Nothing when the regulator is off or already that low.
     */
    fun startRamp() {
        // Whoever begins a ramp, a return of the picture waits for it to be long past before it begins another (M1).
        transitions.rampStarted(SystemClock.elapsedRealtime())
        val change = keyframeCap.startRamp() ?: return
        val bps = applyBitrate()
        com.reau.app.data.RideDiagnostics.log("stream", KeyframeCap.changeLine(change, bps))
    }

    /**
     * A frame that is no keyframe for the regulator came out ([size] bytes, the frame as the encoder made it): when it is over the ceiling of the big frames the bitrate asked of the codec dips at once, with no
     * IDR and no reconfigure (the same live parameter as [requestBitrate]), and the change goes to the ride log with the frame's size. Nothing of the frame itself is touched: it has already gone on to the dash.
     */
    private fun regulateBigFrame(size: Int) {
        keyframeCap.onOversizeFrame(size, BigFrames.CEILING_BYTES)?.let { change ->
            val bps = applyBitrate()
            com.reau.app.data.RideDiagnostics.log("stream", KeyframeCap.changeLine(change, bps))
        }
    }

    /**
     * A transition begins on this running encoder ([TransitionKind]; R01): the bitrate's ramp first when [ramp] ([startRamp], so that the keyframe made next is already a small one) and
     * none began in the last [TransitionPolicy.RAMP_QUIET_MS] (a run of returns must not keep the whole stream soft; the log says when it is not begun again), then what
     * [TransitionGuard.begin] decides for this codec goes to it at once (the intra refresh, under the floor under the keyframe's quantiser where both are taken; or the floor alone). A codec that
     * refuses what was asked ([TransitionGuard.fallback]) is taken down one way (gradual, hard cap, none) and the ride log says which way held. Returns the containment in force, for the loop to
     * know whether it must still ask for the keyframe: with [Containment.GRADUAL] it must not. Never throws.
     */
    fun beginTransition(kind: TransitionKind, ramp: Boolean): Containment {
        val now = SystemClock.elapsedRealtime()
        if (ramp) rampForTransition(kind, now)
        var begun = transitions.begin(kind, now)
        com.reau.app.data.RideDiagnostics.log("stream", begun.line)
        var sent = applyActs(begun.acts)
        var falls = 0
        while (!sent && begun.containment != Containment.NONE && falls++ < MAX_FALLS) {
            begun = transitions.fallback(now)
            com.reau.app.data.RideDiagnostics.warn("stream", begun.line)
            sent = applyActs(begun.acts)
        }
        if (sent && begun.containment == Containment.GRADUAL) {
            com.reau.app.data.RideDiagnostics.log("stream", "transition: gradual refresh on, a period of $refreshPeriodFrames frames, taken by the codec")
        }
        return begun.containment
    }

    private fun rampForTransition(kind: TransitionKind, now: Long) {
        if (transitions.rampWanted(now)) {
            startRamp()
        } else {
            com.reau.app.data.RideDiagnostics.log(
                "stream",
                "transition: ${kind.label}, ramp not begun again: one began ${transitions.sinceRampMs(now)} ms ago " +
                    "(under ${TransitionPolicy.RAMP_QUIET_MS} ms)",
            )
        }
    }

    /** Whether the gradual refresh is on now (the loop asks no keyframe in the middle of it). */
    val gradualOn: Boolean get() = transitions.gradualOn

    /** From the loop's poll: the window of a transition that has lasted its time ends, and the codec is let go; a gradual window that has brought no whole picture in a second gets one keyframe asked for. */
    fun transitionTick() {
        val tick = transitions.tick(SystemClock.elapsedRealtime())
        if (tick.acts.isNotEmpty()) letGo(tick.acts)
        tick.line?.let { com.reau.app.data.RideDiagnostics.log("stream", it) }
        // The safety net of a gradual window (R01): no whole picture came in a second, so one keyframe is asked for (the ramp and the floor in force hold its size).
        if (tick.safetyKeyframe) requestSyncFrame()
    }

    /**
     * The end of a window: the floor goes back and the refresh goes off ([acts]). What was asked is not known to have worked, so a failure is tried once more and told to the ride log, and what
     * the codec says of the floor afterwards, if it echoes it, is told too; the sync frame that closes a gradual window is asked apart ([applyActs]), so it is not lost with a bundle that threw.
     */
    private fun letGo(acts: List<TransitionAct>) {
        if (!applyActs(acts)) {
            val again = applyActs(acts.filter { it != TransitionAct.SYNC_FRAME })
            val result = if (again) "taken" else "refused again"
            com.reau.app.data.RideDiagnostics.warn("stream", "transition: the codec refused to be let go, tried again: $result")
        }
        if (TransitionAct.QP_FLOOR_OFF in acts) {
            val echo = EncoderKeys.echoedInt(codec, TransitionPolicy.KEY_QP_I_MIN)
            com.reau.app.data.RideDiagnostics.log(
                "stream", "transition: floor released, asked ${transitions.relaxedQp}, " + (echo?.let { "the codec says $it" } ?: "the codec does not echo it"),
            )
        }
    }

    /**
     * Sends the keys of [acts] to the running codec in one `setParameters`; the sync frame of [acts], if any, is asked apart, whatever happened to the keys. Returns whether the keys went
     * (true with none): a codec that throws is the caller's to take down one way.
     */
    private fun applyActs(acts: List<TransitionAct>): Boolean {
        if (acts.isEmpty()) return true
        val c = codec ?: return false
        val (keys, sync) = TransitionPolicy.parameters(acts, refreshPeriodFrames, transitions.relaxedQp)
        var sent = true
        if (keys.isNotEmpty()) {
            sent = runCatching {
                c.setParameters(android.os.Bundle().apply { keys.forEach { (key, value) -> putInt(key, value) } })
            }.onFailure {
                Log.w(TAG, "transition parameters failed: ${it.message}")
                com.reau.app.data.RideDiagnostics.warn("stream", "transition parameters ${keys.keys} failed: ${it.javaClass.simpleName}: ${it.message}")
            }.isSuccess
        }
        if (sync) requestSyncFrame()
        return sent
    }

    /** Asks the codec for what the others want times the regulator's factor in force; the one place that does, so two threads cannot leave the older value behind. Returns what was asked. */
    @Synchronized
    private fun applyBitrate(): Int {
        val bps = keyframeCap.effective(baseBps)
        setBitrate(bps)
        return bps
    }

    private fun setBitrate(bps: Int) {
        val c = codec ?: return
        runCatching {
            c.setParameters(android.os.Bundle().apply {
                putInt(MediaCodec.PARAMETER_KEY_VIDEO_BITRATE, bps)
            })
        }.onFailure {
            Log.w(TAG, "requestBitrate($bps) failed: ${it.message}")
            com.reau.app.data.RideDiagnostics.warn("stream", "requestBitrate($bps) failed: ${it.javaClass.simpleName}: ${it.message}")
        }
    }

    /**
     * Asks the ALREADY-RUNNING encoder for an extra sync (IDR) frame, without touching fps or
     * bitrate — used while the map is still (`DashLogic.idleSyncNeeded`). Same `setParameters`
     * mechanism [requestBitrate] already uses for a live parameter change; no reconfigure or restart.
     */
    fun requestSyncFrame() {
        val c = codec ?: return
        runCatching {
            c.setParameters(android.os.Bundle().apply {
                putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0)
            })
        }.onFailure {
            Log.w(TAG, "requestSyncFrame() failed: ${it.message}")
            com.reau.app.data.RideDiagnostics.warn("stream", "requestSyncFrame() failed: ${it.javaClass.simpleName}: ${it.message}")
        }
    }

    fun release() {
        // Output thread first, so nothing of this encoder is still being sent once release()
        // returns (the frame loop starts feeding the next encoder right after). The codec goes when that
        // thread is out of it: at once, or from the thread itself if a send kept it past the wait (audit of 20/10/2026).
        val c = codec
        val surface = inputSurface
        val ending = outputPump
        val label = codecName
        codec = null
        inputSurface = null
        outputPump = null
        EncoderOutputPump.releaseThrough(ending) {
            // Once, before the codec goes: the framework's own count of this encoder's life (bounded: a driver that hangs costs 300 ms, not the release).
            if (c != null) CodecMetrics.logBounded("encoder", label, c) { com.reau.app.data.RideDiagnostics.log("stream", it) }
            runCatching { c?.stop() }
            runCatching { c?.release() }
            surface?.release()
        }
    }
}
