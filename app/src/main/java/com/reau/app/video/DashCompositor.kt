// Derived from OpenCfMoto (AGPL-3.0): app/src/main/java/dev/zanderp/opencfmoto/AaCompositor.kt, commit 0abbe2a.
// Kept from it: one dedicated GL thread, an input surface that exists before any output, and repeating the last
// picture when Android Auto goes quiet. The OpenGL part is in CompositorGl.kt.
// Changes: the source and destination are free rectangles (FrameFit.Mapping) instead of FILL/FIT/STRETCH with a
// centred crop; frames are drawn at the ticks of the compositor's own clock (the dash's pace) instead of when a
// frame arrives; the time stamped on each frame is the video clock (DashLogic.nextVideoPts), not System.nanoTime();
// with no picture yet it sends black; the phone preview target (since brought back, see setPreview), the touch
// mapping, the mirror-capture path and the
// dependencies on BikeProfileHolder, ScreenMargins, ScreenFit and PowerMode are cut.
package com.reau.app.video

import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.view.Surface
import com.reau.app.aa.AaHighRes
import com.reau.app.dash.DashConfig
import com.reau.app.data.RideDiagnostics
import com.reau.app.stream.DashLogic
import com.reau.app.util.StageClock
import com.reau.app.util.StageStats
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * Puts Android Auto's picture on the dash's 526×300 frame, at the dash's pace.
 *
 * The Android Auto decoder renders into [inputSurface]. At every tick of its own clock the compositor takes the
 * most recent picture and draws the [FrameFit.Mapping]'s source rectangle into its destination rectangle, on
 * black, on the encoder's input surface ([setOutput]). With nothing new from Android Auto it repeats the last
 * picture at the idle interval, so the dash keeps receiving video while Android Auto pauses (it does, for seconds,
 * when its app list opens or a call comes in). Before any picture has arrived it sends black.
 *
 * [inputSurface] exists right after [start], before there is any output: Android Auto can reach steady video
 * first. Arriving pictures are always latched, so the decoder is never held back, whatever the output pace.
 *
 * All GL work ([CompositorGl]) happens on this object's own thread.
 */
// The dash's output, its pace and the phone's preview are each a pair of start/stop calls on the one GL thread.
@Suppress("TooManyFunctions", "LargeClass")
class DashCompositor(private val log: (String) -> Unit) {

    /**
     * The clock: a tick every [activeMs]; a new picture is drawn at the next tick, and with nothing new the last
     * one is repeated every [idleMs]. [clockSlowPercent] is the video clock knob of [DashLogic.nextVideoPts].
     */
    data class Pace(val activeMs: Long, val idleMs: Long, val clockSlowPercent: Int = 0)

    /** Since the last [takeStats]: pictures that arrived, frames drawn from a new picture, frames that repeated
     *  the last one (or black), and the time spent composing all of them. */
    data class Stats(
        val sourceFrames: Int,
        val drawn: Int,
        val repeated: Int,
        val composeNs: Long,
        /** How long each new picture drawn since the last take waited for the tick, in ms ([TickWait]). */
        val tickWaitsMs: List<Double> = emptyList(),
        /** Each frame's compose time (the same time [composeNs] sums), for its worst and 95th percentile. */
        val compose: StageStats = StageStats.EMPTY,
        /** The picture looks ([PictureLook]: the shrunk read-back and the classifier), apart from the compose. */
        val look: StageStats = StageStats.EMPTY,
        /** The latch of each new picture (`updateTexImage`), apart from the compose. */
        val latch: StageStats = StageStats.EMPTY,
        /** The pictures from Android Auto that woke the compositor (`onFrameAvailable`), drawn or not. */
        val wakeups: Int = 0,
        /** The repeats brought to the next tick ([ClosingRepeat]); they count in [repeated] too. */
        val closing: Int = 0,
    )

    private val thread = HandlerThread("dash-compositor").apply { start() }
    private val handler = Handler(thread.looper)
    private val gl = CompositorGl()
    private val contentPreview = ContentPreview(gl, log)

    /**
     * The least time between two frames drawn at once on a new picture while the rider's input is fresh
     * ([com.reau.app.stream.InputBurst]); 0 (the default): off, every picture waits for the tick. Set by the video loop.
     */
    @Volatile var burstGapMs = 0L

    /**
     * The least time between two frames drawn off the tick for the info ring ([redrawSoon]): never closer than a frame of the profile's pace
     * ([com.reau.app.stream.InputBurst.gapMs]), so the ring cannot take the video above it. 0 (the default): only [CompositorMath.RING_REDRAW_GAP_MS]. Set by the video loop.
     */
    @Volatile var frameGapFloorMs = 0L

    /** Whether the first repeat of a still screen goes at the next tick ([ClosingRepeat]). Set by the video loop; false, the clock is the pace's alone. */
    @Volatile var closingPicture = false

    /** The last pace asked for the FPS test card by [setFpsTest], so a poll that asks for the same thing again posts nothing. */
    @Volatile private var askedTestRate = 0

    /** Told what Android Auto's picture looks like ([PictureLook]), about every [com.reau.app.stream.InputBurst.lookEveryMs], on the compositor's thread; null: no look is taken. */
    @Volatile var onLook: ((PictureLook.Kind) -> Unit)? = null
    private var lastLookAtMs = 0L

    // The net's own answer of the last look, and the debug build's log of it (LookAudit): the class and p are not otherwise kept.
    private val lookResult = ScreenNet.Result()
    private val lookAudit = LookAudit()

    /** Who reads each look: the net alone, or Android Auto's side bar and its net ([BarJudge]); switched by the service. */
    val barJudge = BarJudge(log, SystemClock::uptimeMillis)

    /** The net's own class for the look [onLook] is being told of (Spotify or another app, which [PictureLook.Kind] does not say): read inside the listener, on the compositor's thread. */
    val lookedScreen: ScreenNet.Screen get() = lookResult.screen

    // Shut from the start of a projection until its first picture ([awaitNewPicture]): the compositor outlives Android Auto's sessions and would otherwise look at the old picture.
    private val lookGate = LookGate()

    /** Whether the net's class and confidence go to the ride log (the debug build only; a test may set it). */
    @Volatile var auditLooks: Boolean = com.reau.app.BuildConfig.DEBUG

    /** How many pictures the phone's preview has shown, counted from the start (a count the caller differences; it never goes back). */
    val previewFrames: Int get() = previewShown.get()

    /** Whether a screen is showing the preview now (the preview is attached and has not failed). */
    @Volatile var previewActive: Boolean = false
        private set

    /**
     * EGL refused the surface of the last encoder given to [setOutput] or [swapOutputThen]: nothing is drawn for the dash until another one is given. Read by
     * the video loop's poll, which then builds one.
     */
    @Volatile var outputRefused: Boolean = false
        private set

    /** Where the Android Auto decoder renders. Valid after [start]. */
    @Volatile var inputSurface: Surface? = null
        private set

    // Everything below is touched on the GL thread only.
    private var sourceW = 0
    private var sourceH = 0

    // What the next picture latched is drawn by, when the decoder said a picture of another size ([pictureSize]): the picture on the glass keeps its own until then.
    private var contentDue = false
    private var contentNext: CompositorMath.TexWindow? = null
    private var window = CompositorMath.TexWindow(0f, 0f, 1f, 1f)
    // The area the picture is composed in: 528x304, or the dash's own 526x300 frame after the fall back. [start] says it and [setOutput] takes the output's size; the rows of
    // [dest] are counted from the top and become the GL viewport (from the bottom) at each draw, 1:1 on the output.
    private var area = DashConfig.FULL_FRAME
    private var dest = RectPx(0, 0, DashGlass.FRAME_W, DashGlass.FRAME_H)
    private val viewport: RectPx get() = CompositorMath.viewport(dest, area.height)
    private var cover = emptyList<RectPx>()

    // The mapping in use, for the cover rectangles to be made again when the area changes.
    private var fitInUse: FrameFit.Mapping? = null
    private var previewW = 0
    private var previewH = 0

    /** The usable rectangle of the frame the preview shows instead of the whole picture (a full screen with a margin to cut off); null, the whole picture, as always. Only the GL thread reads it. */
    private var previewContent: RectPx? = null
    private var webW = 0
    private var webH = 0
    private var lastWebDrawNs = 0L

    // A picture that is not the dash's only: the rectangle of the frame the web output shows (null: the whole picture, as the dash's mode always did) and the least time between two frames drawn for it (0: none).
    private var webContent: RectPx? = null
    private var webMinGapMs = 0L
    private var webTrailPending = false
    private var pace = Pace(DashLogic.IDLE_MIN_FRAME_MS, DashLogic.IDLE_MIN_FRAME_MS)
    private var hasImage = false
    private var newImage = false
    private var sinceLastFrameMs = 0L
    private var tickSpanMs = 0L
    private var nextTickAtMs = 0L
    private var lastFrameAtMs = 0L
    private var burstPending = false
    private var ptsMs = 0.0
    private var lastStampMs = -1L

    // When the output took its last frame, for [StallClock.pastTheRepeats]; 0 while it has taken none (a new output has nothing to repeat).
    private var handedAtMs = 0L

    // The stamp of that frame: one the output refused moves [lastStampMs] on, but the encoder repeats the one it took.
    private var handedStampMs = 0L
    private var onFrameSubmitted: (Long) -> Unit = {}
    private var postFailing = false

    // When the frame being drawn began, read by [busyMs] from any thread (written by the compositor's).
    private val frameBusy = FrameBusy(SystemClock::uptimeMillis)
    private var overlay = StatsOverlay()
    private var overlayText = StatsOverlay.latest
    private val msClock = MsClockInk.layer(gl, log)
    private var buttonOverlay = ButtonOverlay()
    private var buttonText: ButtonText? = null

    // The FPS test card (GL thread only): its picture is drawn on one bitmap kept for all the frames; [testDelivered] is the count of frames the encoder was really handed since it was
    // switched on (the number on the next card); [fpsTestRate] is the pace it is on at, 0 for off ([setFpsTest]).
    private val testInk = FpsTestCardInk()
    // What the phone's counter reads (debug build): the frame of the card the encoder was handed.
    private val mirror = FpsCardMirror.shared
    private val cardTimes = FpsCardTimes.shared
    private var fpsTestRate = 0
    private var testDelivered = 0L
    private var testWindowFrames = 0
    private var testWindowAtMs = 0L

    /** The words of the "picture stuck" badge on the dash's video, or null for none (Android Auto's picture is alive). */
    private var staleBadge: String? = null

    /** The badge on the video is the "waiting for Android Auto" notice: it goes with the first new picture, on the GL thread, with no wait for the 1/4 s poll. */
    private var badgeLeavesWithPicture = false

    /** What the joystick's legend says on the dash's video now, or null for none. */
    private var legend: com.reau.app.dash.LegendCard? = null

    /** What the volume card says on the dash's video now, or null for none. */
    private var volumeCard: com.reau.app.dash.VolumeNotice? = null

    /** What the call card says on the dash's video now, or null for none. */
    private var callCard: com.reau.app.dash.CallNotice? = null

    /** What the info ring draws on the dash's video now, or null for no ring. */
    private var infoRing: com.reau.app.weather.RingFrame? = null

    private val sourceFrames = AtomicInteger()
    private val drawn = AtomicInteger()
    private val repeated = AtomicInteger()
    private val waitClock = TickWaitClock() // the compositor's own thread only
    private val tickWaits = TickWaitLog()
    private val composeNs = AtomicLong()
    private val wakeups = AtomicInteger()
    private val previewShown = AtomicInteger()
    private val closing = ClosingRepeat() // the compositor's own thread only
    private val closings = AtomicInteger()
    private val composeClock = StageClock()
    private val lookClock = StageClock()
    private val latchClock = StageClock()

    /**
     * Auto) composed in [area] (the stream's picture size: the mappings given later are in its pixels). The mapping starts as the whole frame
     * filling the dome ([FrameFit.fillDome]). Returns false if OpenGL could not be set up; the reason goes to [log].
     */
    fun start(sourceW: Int, sourceH: Int, area: DashConfig.FrameSize = DashConfig.FULL_FRAME): Boolean {
        var ok = false
        onGlThread(wait = true) {
            runCatching {
                gl.start()
                this.sourceW = sourceW
                this.sourceH = sourceH
                this.area = area
                val mapping = FrameFit.fillDome(RectPx(0, 0, sourceW, sourceH), area)
                window = CompositorMath.texWindow(mapping.source, sourceW, sourceH)
                dest = mapping.dest
                // A picture arrived from the decoder: latch it at once (it must never wait for the dash's pace).
                inputSurface = gl.createInput(sourceW, sourceH, handler) {
                    wakeups.incrementAndGet()
                    val latchedAtNs = System.nanoTime()
                    val latched = gl.latch()
                    latchClock.add(System.nanoTime() - latchedAtNs)
                    if (latched) {
                        takeContentDue()
                        hasImage = true
                        newImage = true
                        // A picture of Android Auto's own ends the waiting notice before the frame that carries it is drawn.
                        val kept = CompositorRules.badgeAfterPicture(staleBadge, badgeLeavesWithPicture)
                        if (kept != staleBadge) setStaleBadge(kept)
                        waitClock.arrived(System.nanoTime())
                        lookGate.pictureArrived()
                        takeLook()
                        com.reau.app.stream.InputLatency.pictureArrived()
                        sourceFrames.incrementAndGet()
                        if (gl.hasOutput && com.reau.app.stream.InputBurst.fresh(SystemClock.uptimeMillis())) drawSoon()
                        // No dash yet (no output, no ticks): the phone's preview follows Android Auto's own pictures.
                        if (!gl.hasOutput && gl.hasPreview) drawPreview()
                        // The web viewers' encoder follows Android Auto's own pictures, never the dash's clock.
                        if (gl.hasWeb) drawWeb()
                    }
                }
                ok = true
                handler.postDelayed(lookTick, CompositorMath.LOOK_POLL_MS)
                log("compositor ready: source ${sourceW}x$sourceH, no output yet")
            }.onFailure { log("${RideDiagnostics.ERROR}compositor init failed: $it") }
        }
        return ok
    }

    /**
     * A new Android Auto projection is about to start: no look is handed on (and none is in flight when this returns) until a picture of its own is
     * latched, so the old picture the compositor still holds is not the new projection's first look ([LookGate]).
     */
    fun awaitNewPicture() = onGlThread(wait = true) { lookGate.awaitPicture() }

    /**
     * Which part of the source goes where on the dash's frame. Refused (false, previous mapping kept) if
     * [FrameFit.problems] finds anything wrong with it for this source size.
     */
    fun setMapping(mapping: FrameFit.Mapping): Boolean {
        var ok = false
        onGlThread(wait = true) {
            val problems = FrameFit.problems(mapping, sourceW, sourceH, area)
            if (problems.isEmpty()) {
                window = CompositorMath.texWindow(mapping.source, sourceW, sourceH)
                dest = mapping.dest
                cover = CompositorMath.coverRects(mapping.cover, area.width, area.height)
                fitInUse = mapping
                ok = true
            } else {
                log("${RideDiagnostics.WARN}compositor mapping refused $problems: $mapping")
            }
        }
        return ok
    }

    /**
     * Android Auto's picture is now [width]×[height] (a new session at another resolution). The mapping in use is
     * kept until the caller gives one for the new size.
     */
    fun setSource(width: Int, height: Int) = onGlThread(wait = true) {
        if (width == sourceW && height == sourceH) return@onGlThread
        sourceW = width
        sourceH = height
        gl.resizeInput(width, height)
        log("compositor: source now ${width}x$height")
    }

    /**
     * The decoder says Android Auto's picture is [width]×[height]. A frame in high resolution ([AaHighRes]) has the 800×480 picture inside it: from the next picture latched on only that part is
     * drawn, shrunk by average. The mappings, the looks, the preview and the web output stay in the 800×480. A frame of 800×480 is drawn as always.
     */
    fun pictureSize(width: Int, height: Int) = onGlThread(wait = false) {
        contentNext = AaHighRes.windowFor(width)
        contentDue = true
        if (contentNext != null) log("compositor: the picture is ${width}x$height, the 800x480 is ${AaHighRes.content} of it, shrunk by average")
    }

    private fun takeContentDue() {
        if (!contentDue) return
        contentDue = false
        gl.content = contentNext
    }

    /** Changes the clock. Takes effect at the next tick. */
    fun setPace(pace: Pace) {
        onGlThread(wait = false) {
            this.pace = CompositorRules.normalized(pace)
        }
    }

    /**
     * Points the compositor at an encoder's input surface, [size] of it (528×304, or the dash's own 526×300 after the fall back: the area everything is composed in, drawn 1:1, nothing
     * scaled; a size other than the one [start] was given takes the area over and the black bands are planned again for it, the
     * fit staying as it was until the caller gives one made for it) and starts the clock; a frame goes out at
     * once. [onFrameSubmitted] is called with each frame's time right before the frame is posted (the encoder's
     * `frameSubmitted`). Returns only when the switch is done: from then on nothing more is drawn on a previous
     * output, so its encoder can be released. The video clock carries on across outputs. A caller's trailing lambda
     * (`setOutput(surface) { pts -> … }`) is the frame callback; to release the encoder that was there, [swapOutputThen].
     */
    fun setOutput(encoderSurface: Surface, size: DashConfig.FrameSize = DashConfig.FULL_FRAME, turn: Long = 0L, onFrameSubmitted: (Long) -> Unit = {}) =
        switchOutput(encoderSurface, size, turn, onFrameSubmitted, after = {})

    /**
     * [setOutput] that also runs [after] on the GL thread right after the previous output is let go, so what it releases (the
     * encoder whose surface this was) is never released while a frame can still be drawn on it. Two functions of their own, with
     * no default for either callback: a trailing lambda written to release the old encoder used to compile, with the one-function
     * form, as the frame callback.
     */
    fun swapOutputThen(
        encoderSurface: Surface, size: DashConfig.FrameSize = DashConfig.FULL_FRAME, turn: Long = 0L, onFrameSubmitted: (Long) -> Unit, after: () -> Unit,
    ) = switchOutput(encoderSurface, size, turn, onFrameSubmitted, after)

    /**
     * Has EGL make the surface of an encoder that is to take the output from one that still runs, with nothing else changed: the output that is there goes on
     * being drawn on, and [swapOutputThen] takes what was made here, so a surface that EGL refuses costs nothing of the picture. False when it is refused, or
     * when the GL thread does not answer in [GL_WAIT_MS]: then [ifNot] (the release of that encoder) runs on the GL thread once nothing of it is left there,
     * however late that is, and is not waited for.
     */
    fun offerOutput(encoderSurface: Surface, ifNot: () -> Unit): Boolean {
        var made = false
        onGlThread(wait = true) {
            made = runCatching { gl.reserveOutput(encoderSurface) }
                .onFailure { log("${RideDiagnostics.WARN}compositor: the next encoder's surface was refused, the output stays as it is: $it") }
                .isSuccess
        }
        // Read once: a GL thread later than the wait may still set it, and the answer must be the one that was acted on.
        val taken = made
        if (!taken) onGlThreadThen(ifNot, wait = false) { gl.dropReserved(encoderSurface) }
        return taken
    }

    /** Whose the output is when two video loops overlap ([OutputTurn]); the compositor's thread only. */
    private val turns = OutputTurn()

    private fun switchOutput(encoderSurface: Surface, size: DashConfig.FrameSize, turn: Long, onFrameSubmitted: (Long) -> Unit, after: () -> Unit) {
        onGlThreadThen(after) {
            runCatching {
                if (!turns.takes(turn)) return@runCatching log("compositor output kept: a later video loop has it")
                dropOutput()
                runCatching { gl.attachOutput(encoderSurface, size) }.onFailure { outputRefused = true }.getOrThrow()
                if (size != area) {
                    area = size
                    fitInUse?.let { cover = CompositorMath.coverRects(it.cover, size.width, size.height) }
                }
                this.onFrameSubmitted = onFrameSubmitted
                postFailing = false
                // Due now: the first tick sends a frame without waiting for the idle interval.
                sinceLastFrameMs = pace.idleMs
                tickSpanMs = 0L
                nextTickAtMs = 0L
                handler.post(tick)
                log(
                    "compositor output set: draw ${viewport.w}x${viewport.h} at (${viewport.x},${viewport.y} from the bottom) " +
                        "of the ${area.width}x${area.height} area, output ${size.width}x${size.height} (1:1), pace $pace",
                )
            }.onFailure { log("${RideDiagnostics.ERROR}compositor setOutput failed: $it") }
            // Made ahead and not taken above: a later loop has the output, and nobody else would let go of it.
            gl.dropReserved(encoderSurface)
        }
    }

    /**
     * Stops the clock and lets go of the output surface. Returns when nothing more will be drawn on it, or after
     * [GL_WAIT_MS] if the GL thread does not answer; [after] runs on the GL thread right after the output is let go, whenever
     * that is, so what it releases (the encoder whose surface this was) is never released while a frame can still be drawn on it.
     * With the [turn] of a video loop, an output that a later loop has already taken stays ([OutputTurn]): [after] runs all the same.
     */
    fun clearOutput(turn: Long? = null, after: () -> Unit = {}) {
        onGlThreadThen(after) {
            runCatching {
                if (!turns.leaves(turn)) return@runCatching
                dropOutput()
                mirror.clear()
            }
        }
    }

    /**
     * Also shows Android Auto's whole picture on the phone, on [surface] ([width]×[height]): the screen "Tela do
     * Android Auto". Drawn after each of the dash's frames is out, without waiting for
     * the phone's vsync; with no dash connected yet, at each new picture from Android Auto. A preview that fails is
     * switched off and the dash goes on.
     */
    fun setPreview(surface: Surface, width: Int, height: Int) = onGlThread(wait = false) {
        try {
            gl.attachPreview(surface)
            previewW = width
            previewH = height
            previewActive = true
            contentPreview.newSurface()
            log("compositor: phone preview on, ${width}x$height")
            if (!gl.hasOutput && hasImage) drawPreview() // no dash ticking: show the picture already there
        } catch (e: IllegalStateException) {
            previewActive = false
            log("compositor: phone preview refused: ${e.message}")
        } catch (e: IllegalArgumentException) {
            // A surface released before it got here (the screen closed at once): EGL refuses it this way.
            previewActive = false
            log("compositor: phone preview refused: ${e.message}")
        }
    }

    /**
     * The preview shows only [content], a rectangle of the frame's pixels (what Android Auto's margin left), centred and as big as fits; null, the whole picture again. Only the screen
     * that shows a cut calls it: the dash's mode never does. A picture already shown is drawn again at once.
     */
    fun setPreviewContent(content: RectPx?) = onGlThread(wait = false) {
        previewContent = content
        if (gl.hasPreview && hasImage) drawPreview()
    }

    fun clearPreview() = onGlThread(wait = false) {
        if (gl.hasPreview) log("compositor: phone preview off")
        previewActive = false
        gl.detachPreview()
    }

    /**
     * Also draws Android Auto's whole picture (or the rectangle [setWebContent] gave) on [surface], the input of the web viewers' encoder, [width]×[height], at each
     * new picture, and with a [minGapMs] (0, the dash's, is none) never closer than that: a picture that comes sooner is drawn when the time is up, so the last one is never lost. A surface that fails is
     * switched off and the dash goes on. Returns when the switch is done.
     */
    fun setWebOutput(surface: Surface, width: Int, height: Int, minGapMs: Long = 0L) = onGlThread(wait = true) {
        try {
            gl.attachWeb(surface)
            webW = width
            webH = height
            webMinGapMs = minGapMs
            handler.removeCallbacks(webTrail)
            webTrailPending = false
            log("compositor: web output on, ${width}x$height")
            if (hasImage) drawWeb()
            handler.removeCallbacks(webIdle)
            handler.postDelayed(webIdle, WEB_IDLE_MS)
        } catch (e: IllegalStateException) {
            log("${RideDiagnostics.WARN}compositor: web output refused: ${e.message}")
        } catch (e: IllegalArgumentException) {
            log("${RideDiagnostics.WARN}compositor: web output refused: ${e.message}")
        }
    }

    /** Stops drawing on the web output; returns when nothing more will be drawn on it, so its encoder can be released. */
    fun clearWebOutput() = onGlThread(wait = true) {
        handler.removeCallbacks(webIdle)
        handler.removeCallbacks(webTrail)
        webTrailPending = false
        if (gl.hasWeb) log("compositor: web output off")
        gl.detachWeb()
    }

    /**
     * The web output shows only [content], a rectangle of the frame's pixels (the usable rectangle of an upright or landscape frame); null, the whole picture again, as the dash's mode always did. A picture already
     * there is drawn again at once.
     */
    fun setWebContent(content: RectPx?) = onGlThread(wait = false) {
        webContent = content
        if (gl.hasWeb && hasImage) drawWeb()
    }

    /**
     * The stats text on the dash's video: on or off and where, taken at the next
     * frame. Off, nothing is drawn and the text's picture is let go.
     */
    fun setOverlay(overlay: StatsOverlay) = onGlThread(wait = false) {
        this.overlay = overlay
        rebuildOverlay()
        msClock.set(overlay.clock)?.let(log)
    }

    /** What the text says now (the stream's measured rate and bitrate); a new picture of it only while it is on. */
    fun setOverlayText(text: StatsText) = onGlThread(wait = false) {
        if (text == overlayText) return@onGlThread
        overlayText = text
        if (overlay.on) rebuildOverlay()
    }

    /** The last-button text on the dash's video: on or off and where, taken at the next frame. Off, nothing is drawn and the picture is let go. */
    fun setButtonOverlay(overlay: ButtonOverlay) = onGlThread(wait = false) {
        buttonOverlay = overlay
        rebuildButton()
        redrawSoon()
    }

    /** The button the dash sent last ([ButtonOverlay.textFor]); it stays until the next one. Drawn again at once, as a press is rare and the video may be at the idle pace. */
    fun setButtonText(text: ButtonText?) = onGlThread(wait = false) {
        if (text == buttonText) return@onGlThread
        buttonText = text
        if (buttonOverlay.on) {
            rebuildButton()
            redrawSoon()
        }
    }

    /**
     * Shows the badge saying [text] on the dash's video from the next frame (the "picture stuck" one, or the "waiting for Android Auto"
     * notice); null takes it off. With [leavesWithPicture] it also goes by itself the moment the next picture of Android Auto is latched.
     */
    fun setStaleBadge(text: String?, leavesWithPicture: Boolean = false) = onGlThread(wait = false) {
        badgeLeavesWithPicture = text != null && leavesWithPicture
        if (text == staleBadge) return@onGlThread
        staleBadge = text
        runCatching {
            if (text == null) {
                gl.setBadge(null)
            } else {
                val picture = StaleBadgeInk.render(text)
                gl.setBadge(picture)
                picture.recycle()
            }
        }.onFailure { log("compositor: the picture-stuck badge failed and is off: $it") }
    }

    /**
     * Shows the joystick's legend ([card]) in the middle of the dash's video from the next frame; null takes it off. Drawn once into a texture
     * (here, on the GL thread), so a frame costs one more quad; the same card again does nothing, and a change is drawn at once ([redrawSoon]),
     * as a tap is rare and the video may be at the idle pace.
     */
    fun setLegend(card: com.reau.app.dash.LegendCard?) = onGlThread(wait = false) {
        if (card == legend) return@onGlThread
        legend = card
        runCatching {
            if (card == null) {
                gl.setLegend(null)
            } else {
                val picture = LegendInk.render(card)
                gl.setLegend(picture)
                picture.recycle()
            }
        }.onFailure {
            legend = null
            gl.setLegend(null)
            log("compositor: the joystick legend failed and is off: $it")
        }
        redrawSoon()
    }

    /**
     * Shows the volume card ([notice]) at the top of the dash's video from the next frame; null takes it off. Drawn once into a texture (here, on the GL
     * thread) when the volume changes, so a frame costs one more quad; the same notice again does nothing, and a change is drawn at once ([redrawSoon]),
     * as a volume step is rare and the video may be at the idle pace, or the map still: a card must come and go with no new picture from Android Auto.
     */
    fun setVolumeCard(notice: com.reau.app.dash.VolumeNotice?) = onGlThread(wait = false) {
        if (notice == volumeCard) return@onGlThread
        volumeCard = notice
        runCatching {
            if (notice == null) {
                gl.setVolumeCard(null)
            } else {
                val picture = VolumeCardInk.render(notice)
                gl.setVolumeCard(picture)
                picture.recycle()
            }
        }.onFailure {
            volumeCard = null
            gl.setVolumeCard(null)
            log("compositor: the volume card failed and is off: $it")
        }
        redrawSoon()
    }

    /**
     * Shows the call card ([notice]) at the top of the dash's video from the next frame; null takes it off. Drawn once into a texture (here, on the GL thread) when the call
     * changes and once a second on a call (the time), so a frame costs one more quad; the same notice again does nothing, and a change is drawn at once ([redrawSoon]): the map
     * may be still or the video at the idle pace, and a call must show with no new picture from Android Auto. While the volume card shows this one is not drawn ([OverlayRules]).
     */
    fun setCallCard(notice: com.reau.app.dash.CallNotice?) = onGlThread(wait = false) {
        if (notice == callCard) return@onGlThread
        callCard = notice
        runCatching {
            if (notice == null) {
                gl.setCallCard(null)
            } else {
                val picture = CallCardInk.render(notice)
                gl.setCallCard(picture)
                picture.recycle()
            }
        }.onFailure {
            callCard = null
            gl.setCallCard(null)
            log("compositor: the call card failed and is off: $it")
        }
        redrawSoon()
    }

    /** Lays the info ring in the place of the dash's manoeuvre bubble ([inPlace]) or on the right; drawn again at once. */
    fun setInfoRingPlace(inPlace: Boolean) = onGlThread(wait = false) {
        if (gl.ringInPlace == inPlace) return@onGlThread
        gl.ringInPlace = inPlace
        redrawSoon()
    }

    /** Shows the info ring ([frame]) on the right of the dash's video from the next frame; null takes it off. The same frame again does nothing. */
    fun setInfoRing(frame: com.reau.app.weather.RingFrame?) = onGlThread(wait = false) {
        if (frame == infoRing) return@onGlThread
        infoRing = frame
        runCatching {
            if (frame == null) {
                gl.setRing(null)
            } else {
                val picture = InfoRingInk.render(frame)
                gl.setRing(picture)
                picture.recycle()
            }
        }.onFailure {
            infoRing = null
            gl.setRing(null)
            log("compositor: the info ring failed and is off: $it")
        }
        redrawSoon()
    }

    private fun rebuildButton() {
        runCatching {
            val text = buttonText
            if (!buttonOverlay.on || text == null) {
                gl.setButton(null)
            } else {
                val picture = ButtonOverlayInk.render(text, buttonOverlay.size)
                gl.setButton(picture)
                picture.recycle()
            }
        }.onFailure { log("compositor: the button text failed and is off: $it") }
    }

    private fun rebuildOverlay() {
        runCatching {
            if (!overlay.on) {
                gl.setOverlay(null)
            } else {
                val picture = StatsOverlayInk.render(overlayText, overlay.size)
                gl.setOverlay(picture)
                picture.recycle()
            }
        }.onFailure { log("compositor: the stats text failed and is off: $it") }
    }

    /** Totals since the previous call, then starts counting again. */
    fun takeStats(): Stats =
        Stats(
            sourceFrames.getAndSet(0), drawn.getAndSet(0), repeated.getAndSet(0), composeNs.getAndSet(0), tickWaits.take(),
            composeClock.take(), lookClock.take(), latchClock.take(), wakeups.getAndSet(0), closings.getAndSet(0),
        )

    fun release() {
        onGlThread(wait = true) {
            handler.removeCallbacks(lookTick)
            runCatching { dropOutput() }
            inputSurface = null
            gl.release()
        }
        thread.quitSafely()
    }

    /**
     * Runs [block] on the GL thread and then [after], on the same thread, in that order, and waits for them up to [GL_WAIT_MS].
     * Giving up the wait does not give up the order: a GL thread stuck for longer than that (audit of 20/10/2026) used to let the
     * caller go on and release the encoder while the surface was still in use (EGL errors, a native crash). With the thread gone
     * (the looper quit) nothing can draw any more, and [after] runs on the caller. Without [wait] the order is the same and the
     * caller goes on at once.
     */
    private fun onGlThreadThen(after: () -> Unit, wait: Boolean = true, block: () -> Unit) {
        val done = CountDownLatch(1)
        val posted = handler.post {
            try {
                block()
            } finally {
                runCatching(after).onFailure { log("${RideDiagnostics.ERROR}compositor: the step after the output failed: $it") }
                done.countDown()
            }
        }
        if (!posted) {
            runCatching(after)
            return
        }
        if (wait && !done.await(GL_WAIT_MS, TimeUnit.MILLISECONDS)) {
            log("${RideDiagnostics.WARN}compositor: the GL thread did not answer in $GL_WAIT_MS ms; what follows runs on it when it does")
        }
    }

    /** Runs [block] on the GL thread; with [wait], returns when it has run (or the thread is gone). */
    private fun onGlThread(wait: Boolean, block: () -> Unit) {
        if (Thread.currentThread() === thread) {
            block()
            return
        }
        val done = CountDownLatch(1)
        val posted = handler.post {
            try {
                block()
            } finally {
                done.countDown()
            }
        }
        if (wait && posted) done.await(GL_WAIT_MS, TimeUnit.MILLISECONDS)
    }

    private fun dropOutput() {
        handler.removeCallbacks(tick)
        cancelOffTick()
        gl.detachOutput()
        closing.frameOut(newPicture = false)
        outputRefused = false
        onFrameSubmitted = {}
        handedAtMs = 0L
    }

    private val tick = object : Runnable {
        override fun run() {
            if (!gl.hasOutput) return
            sinceLastFrameMs += tickSpanMs
            if (!newImage && fpsTestRate == 0 && closing.due(closingPicture, pace)) return closeTick()
            when (CompositorRules.tickAction(newImage, fpsTestRate > 0, sinceLastFrameMs, pace)) {
                TickAction.DRAW -> emitFrame(repeat = false)
                TickAction.REPEAT -> emitFrame(repeat = true)
                TickAction.WAIT -> Unit
            }
            // An absolute grid, so a slow tick does not push every later one; re-anchored if it fell a whole
            // interval behind, so there is never a burst to catch up.
            val now = SystemClock.uptimeMillis()
            tickSpanMs = pace.activeMs
            nextTickAtMs = CompositorRules.nextTickAt(nextTickAtMs, tickSpanMs, now)
            handler.postAtTime(this, nextTickAtMs)
        }
    }

    /**
     * The last picture again, a tick after it ([ClosingRepeat]). A whole interval after the frame before it, waiting for what is left of it (the tick's own time counts from
     * before that frame was drawn), and the grid starts again from this one, so the next frame is a whole interval away too. [tickSpanMs] is what the video clock counts at
     * the next tick: the real time from here to it, the wait and the draw included.
     */
    private fun closeTick() {
        val now = SystemClock.uptimeMillis()
        val left = CompositorMath.redrawWaitMs(lastFrameAtMs, now, pace.activeMs)
        if (left > 0L) {
            nextTickAtMs = now + left
            tickSpanMs = left
        } else {
            emitFrame(repeat = true)
            closing.sentEarly()
            closings.incrementAndGet()
            nextTickAtMs = lastFrameAtMs + pace.activeMs
            tickSpanMs = nextTickAtMs - now
        }
        handler.postAtTime(tick, nextTickAtMs)
    }

    /**
     * A new picture arrived while the rider's input is fresh: drawn at once (at least the burst gap after the last frame), and the tick
     * grid re-anchored on it, so the video clock keeps the real time between frames and the next tick is a whole interval away.
     */
    private fun drawSoon() {
        if (fpsTestRate > 0) return // the test card goes out at the ticks only
        val wait = CompositorMath.burstWaitMs(newImage, lastFrameAtMs, SystemClock.uptimeMillis(), burstGapMs) ?: return
        if (burstPending) return
        burstPending = true
        handler.postDelayed(burstDraw, wait)
    }

    /**
     * The info ring changed (it came or went): the picture drawn again at once, with no wait for the next tick, which at the idle pace is up
     * to a quarter of a second away: the dash's own maneuver ring changes the moment the dash gets its card, and this one rides on the video.
     */
    private fun redrawSoon() {
        if (!gl.hasOutput || burstPending || fpsTestRate > 0) return
        burstPending = true
        val gapMs = maxOf(CompositorMath.RING_REDRAW_GAP_MS, frameGapFloorMs)
        handler.postDelayed(ringDraw, CompositorMath.redrawWaitMs(lastFrameAtMs, SystemClock.uptimeMillis(), gapMs))
    }

    /**
     * A frame went out, so any draw off the tick still waiting for its turn (the ring's, the burst's) is moot: the frame has just drawn everything
     * as it is now. Left standing it would come a moment after the tick that fell on the same instant, the same picture a second time, and each
     * redraw would be a frame over the pace (the call card's time, once a second, took the video to 7 fps at the 6 fps pace: ride of 23/11/2026).
     */
    private fun cancelOffTick() {
        handler.removeCallbacks(ringDraw)
        handler.removeCallbacks(burstDraw)
        burstPending = false
    }

    private val ringDraw: Runnable = object : Runnable {
        override fun run() {
            burstPending = false
            if (!gl.hasOutput) return
            if (waitedForGap(this, maxOf(CompositorMath.RING_REDRAW_GAP_MS, frameGapFloorMs))) return
            drawOffTick(repeat = !newImage)
        }
    }

    private val burstDraw: Runnable = object : Runnable {
        override fun run() {
            burstPending = false
            if (!gl.hasOutput || !newImage) return
            if (waitedForGap(this, burstGapMs)) return
            drawOffTick(repeat = false)
        }
    }

    /**
     * Whatever came between the ask and now, a frame off the tick is never closer to the last frame than the pace allows: if it would be, [draw]
     * is posted again for what is left of the [gapMs] and true is returned (nothing is drawn now). Right after the repeat of [ClosingRepeat] the gap is a whole tick.
     */
    private fun waitedForGap(draw: Runnable, gapMs: Long): Boolean {
        val wait = CompositorMath.redrawWaitMs(lastFrameAtMs, SystemClock.uptimeMillis(), maxOf(gapMs, closing.floorMs(pace)))
        if (wait <= 0L) return false
        burstPending = true
        handler.postDelayed(draw, wait)
        return true
    }

    /** A frame off the tick, now: the clock of the ticks starts again from it, a whole interval away. */
    private fun drawOffTick(repeat: Boolean) {
        val now = SystemClock.uptimeMillis()
        handler.removeCallbacks(tick)
        sinceLastFrameMs = now - lastFrameAtMs
        emitFrame(repeat)
        tickSpanMs = pace.activeMs
        nextTickAtMs = now + tickSpanMs
        handler.postAtTime(tick, nextTickAtMs)
    }

    /**
     * The look on the clock too, not only on a new picture: a screen that stands still (the app menu) sends next to no pictures, and the
     * screen needs three looks of it in a row to be sure ([com.reau.app.aa.PictureGate]); with a look only per new picture the screen stayed on
     * the map for as long as the menu stood still (25/10/2026). Same pace limit as the looks on a new picture.
     */
    private val lookTick = object : Runnable {
        override fun run() {
            takeLook()
            handler.postDelayed(this, CompositorMath.lookPollMs(onLook != null, hasImage))
        }
    }

    /** The picture just latched, shrunk and read, once every [com.reau.app.stream.InputBurst.lookEveryMs] while somebody listens ([onLook]). */
    private fun takeLook() {
        val listener = onLook ?: return
        if (!hasImage || !lookGate.open) return
        val now = SystemClock.uptimeMillis()
        if (!CompositorRules.lookDue(now, lastLookAtMs, com.reau.app.stream.InputBurst.lookEveryMs(com.reau.app.stream.InputBurst.lookQuick(now)))) return
        lastLookAtMs = now
        // What a look costs, counted apart from the compose: the read-back of the shrunk picture and the classifier, not the listener.
        val startNs = System.nanoTime()
        val pixels = runCatching { gl.look() }.getOrNull()
        val kind = pixels?.let { barJudge.look(it, sourceW, sourceH, lookResult) }
        lookClock.add(System.nanoTime() - startNs)
        // Debug build only: the net's class and p when the picture changes or the net is not sure, to audit what the offline replica cannot reproduce.
        if (kind != null && auditLooks) lookAudit.line(kind, lookResult.confidence, now, PictureLook.bestKind(lookResult), barJudge.reader.label)?.let(log)
        listener(kind ?: return)
    }

    /**
     * How long the compositor has been inside the frame it is drawing now, in ms; 0 when it is between frames. A thread stuck in
     * `eglSwapBuffers` (the encoder gives back no buffer) shows here, and the decoder that draws into this compositor, which then
     * gives nothing out, is not itself at fault ([com.reau.app.aa.DecoderStallWatch.restartDue]). Readable from any thread.
     */
    fun busyMs(): Long = frameBusy.busyMs()

    /** Draws the latched picture (or black) on the output and posts it with the next time of the video clock. */
    private fun emitFrame(repeat: Boolean) {
        frameBusy.track { drawAndPost(repeat) }
    }

    /**
     * The FPS test card on at [rate] frames a second, or off (0). Set by the video loop (it follows the rider's switch, the pace chosen and the heat's ceiling). While it is on every tick of the
     * clock draws a NEW frame, the numbered card ([FpsTestCard]) instead of Android Auto's picture, whether Android Auto sent a picture or not, and nothing is drawn outside the ticks (no burst,
     * no redraw for the ring or the legend), so the frames go out at the pace and no other. The two texts of the debug settings and the millisecond clock stay over the card. Taken on the GL thread; going on starts the
     * count again at 0, and each switch is a line in the log.
     */
    fun setFpsTest(rate: Int) {
        val wanted = rate.coerceAtLeast(0)
        if (wanted == askedTestRate) return
        askedTestRate = wanted
        onGlThread(wait = false) { applyTestRate(wanted) }
    }

    private fun applyTestRate(rate: Int) {
        val wasOn = fpsTestRate > 0
        fpsTestRate = rate
        if ((rate > 0) == wasOn) return
        mirror.clear()
        cardTimes.restartTimes()?.let(log)
        if (rate > 0) {
            testDelivered = 0L
            testWindowFrames = 0
            testWindowAtMs = SystemClock.uptimeMillis()
            log(FpsTestCard.switchLine(on = true, fps = rate, delivered = 0L))
        } else {
            testInk.release()
            gl.setTestCard(null)
            log(FpsTestCard.switchLine(on = false, fps = 0, delivered = testDelivered))
        }
    }

    /** A frame of the card went to the encoder: it counts, and every [FpsTestCard.SUMMARY_EVERY_MS] the log says how many were delivered. */
    private fun countTestFrame(rate: Int) {
        testDelivered++
        testWindowFrames++
        val now = SystemClock.uptimeMillis()
        val elapsed = now - testWindowAtMs
        if (elapsed < FpsTestCard.SUMMARY_EVERY_MS) return
        log(FpsTestCard.summaryLine(testWindowFrames, elapsed, testDelivered, rate))
        testWindowFrames = 0
        testWindowAtMs = now
    }

    /** Tells once that the output surface refused a frame, and keeps whether it is refusing now. */
    private fun noteOutputRefusal(posted: Boolean) {
        if (CompositorRules.refusalToTell(posted, postFailing)) log("${RideDiagnostics.WARN}compositor: the output surface refused a frame (encoder gone?)")
        postFailing = !posted
    }

    /** A frame was drawn: a new picture also ends the wait of the tick and the latency of the rider's touch; a repeat only counts. */
    private fun countFrame(repeat: Boolean) {
        if (!repeat) {
            waitClock.drawn(System.nanoTime())?.let { tickWaits.add(it) }
            com.reau.app.stream.InputLatency.pictureDrawn()
        }
        (if (repeat) repeated else drawn).incrementAndGet()
    }

    /** What goes over the picture, in this order: the info ring, then the legend, the volume card and the call card as [OverlayRules] says, and the stuck-picture badge on top. */
    private fun drawNotices() {
        if (infoRing != null) gl.drawRing()
        val notices = OverlayRules.drawn(volume = volumeCard != null, call = callCard != null, legend = legend != null)
        if (notices.legend) gl.drawLegend()
        if (notices.volume) gl.drawVolumeCard()
        if (notices.call) gl.drawCallCard()
        if (staleBadge != null) gl.drawBadge()
    }

    private fun drawAndPost(repeat: Boolean) {
        val startNs = System.nanoTime()
        val testRate = fpsTestRate
        // The number on this frame's card: what the phone's counter is told if the encoder takes it.
        val testFrame = testDelivered
        if (testRate > 0) {
            // Only the card (black, then the card), then the two texts the rider switched on over it; the ring, the legend and the badge are not on a test card.
            gl.draw(null, viewport)
            gl.setTestCard(testInk.draw(FpsTestCard.cells(testFrame, testRate), area.width, area.height))
            gl.drawTestCard()
            if (overlay.on) gl.drawOverlay(overlay.x, overlay.y)
            if (buttonOverlay.on) gl.drawButton(buttonOverlay.x, buttonOverlay.y)
        } else {
            gl.draw(window.takeIf { hasImage }, viewport)
            gl.fillBlack(cover)
            if (overlay.on) gl.drawOverlay(overlay.x, overlay.y)
            if (buttonOverlay.on) gl.drawButton(buttonOverlay.x, buttonOverlay.y)
            drawNotices()
        }
        // Over everything, on the dash's output only, stamped as late as possible before the frame is posted.
        msClock.draw()

        val counted = CompositorRules.advance(lastStampMs, ptsMs, sinceLastFrameMs, pace.clockSlowPercent)
        val gapMs = SystemClock.uptimeMillis() - handedAtMs
        val clock = if (handedAtMs == 0L) counted else StallClock.pastTheRepeats(counted, handedStampMs, sinceLastFrameMs, gapMs)
        ptsMs = clock.ptsMs
        val stampMs = clock.stampMs
        onFrameSubmitted(stampMs)
        if (testRate > 0) cardTimes.handing(testFrame, stampMs)
        val posted = gl.post(stampMs)
        if (posted) {
            handedAtMs = SystemClock.uptimeMillis()
            handedStampMs = stampMs
        }
        noteOutputRefusal(posted)
        if (testRate > 0 && posted) {
            mirror.publish(testFrame, testRate)
            countTestFrame(testRate)
        }
        if (gl.hasPreview && hasImage) drawPreview()

        lastStampMs = stampMs
        lastFrameAtMs = SystemClock.uptimeMillis()
        sinceLastFrameMs = 0L
        newImage = false
        closing.frameOut(newPicture = !repeat && testRate == 0)
        countFrame(repeat)
        // This frame drew everything as it is: a draw off the tick still waiting would only be a frame over the pace.
        cancelOffTick()
        val composedNs = System.nanoTime() - startNs
        composeNs.addAndGet(composedNs)
        composeClock.add(composedNs)
    }

    /**
     * While the web output is on and Android Auto draws nothing new, the last picture is drawn again every [WEB_IDLE_MS], so the
     * encoder keeps giving the browsers a few tiny frames a second (with none, a still map left them waiting for seconds).
     */
    private val webIdle = object : Runnable {
        override fun run() {
            if (!gl.hasWeb) return
            if (CompositorRules.webDue(hasImage, System.nanoTime(), lastWebDrawNs, WEB_IDLE_MS * NS_PER_MS)) drawWeb()
            handler.postDelayed(this, WEB_IDLE_MS)
        }
    }

    /** The frame the web output was waiting for its time ([webMinGapMs]): the latest picture is drawn now. */
    private val webTrail = Runnable {
        webTrailPending = false
        if (gl.hasWeb && hasImage) drawWeb()
    }

    /** The web viewers' frame; a failure switches it off, never the dash. */
    private fun drawWeb() {
        val waitMs = CompositorRules.webWaitMs(System.nanoTime(), lastWebDrawNs, webMinGapMs)
        if (waitMs > 0) {
            if (!webTrailPending) {
                webTrailPending = true
                handler.postDelayed(webTrail, waitMs)
            }
            return
        }
        lastWebDrawNs = System.nanoTime()
        val window = CompositorMath.webWindow(sourceW, sourceH, webContent)
        val shown = runCatching { gl.drawWeb(webW, webH, lastWebDrawNs, window) }
        if (shown.getOrDefault(false)) return
        runCatching { gl.detachWeb() }
        val why = shown.exceptionOrNull()?.message ?: "surface gone"
        log("${RideDiagnostics.WARN}compositor: the web output failed and was switched off; the dash goes on ($why)")
    }

    /** The phone's preview, after the dash's frame; a failure switches the preview off, never the dash. */
    private fun drawPreview() {
        val shown = runCatching {
            val content = previewContent
            if (content == null) {
                // The dash's preview: the code of before, to the letter (nothing is asked of the surface).
                val draw = CompositorMath.previewDraw(sourceW, sourceH, previewW, previewH, previewContent)
                gl.drawPreview(previewW, previewH, draw.viewport, draw.window)
            } else {
                contentPreview.draw(sourceW to sourceH, previewW to previewH, content)
            }
        }
        if (shown.getOrDefault(false)) {
            previewShown.incrementAndGet()
            return
        }
        previewActive = false
        runCatching { gl.detachPreview() }
        val error = shown.exceptionOrNull()
        // No exception: the screen was left and its surface went away a frame before the screen's own clear arrived. Not a failure.
        if (error == null) return log("compositor: the phone preview surface is gone (screen left); the preview is off, the dash goes on")
        log("${RideDiagnostics.WARN}compositor: the phone preview failed and was switched off; the dash goes on (${error.message})")
    }

    private companion object {
        const val GL_WAIT_MS = 2_000L
        const val WEB_IDLE_MS = 100L
        const val NS_PER_MS = 1_000_000L
    }
}

/** What the compositor decides about its clock and its frames, kept away from OpenGL and the handler so a plain JVM test can run it. */
internal object CompositorRules {
    /** How long a frame begun at [startedAtMs] has been running at [nowMs]: 0 when none is (0 is "between frames") or the clock went back. */
    fun busyMs(startedAtMs: Long, nowMs: Long): Long = if (startedAtMs == 0L) 0L else (nowMs - startedAtMs).coerceAtLeast(0L)

    /**
     * What a tick of the clock does. With the FPS test card on ([testCard]) every tick is a new frame, the card changing at each one, whether Android Auto sent a
     * picture or not: never a repeat at the idle interval and never a wait, so the frames go out at the pace of the clock and not at Android Auto's.
     */
    fun tickAction(newImage: Boolean, testCard: Boolean, sinceLastFrameMs: Long, pace: DashCompositor.Pace): TickAction =
        CompositorMath.decide(newImage || testCard, sinceLastFrameMs, pace.activeMs, pace.idleMs)

    /** A pace as the clock can use it: a tick of at least a millisecond, and a repeat never sooner than the tick. */
    fun normalized(pace: DashCompositor.Pace): DashCompositor.Pace =
        pace.copy(activeMs = pace.activeMs.coerceAtLeast(1), idleMs = pace.idleMs.coerceAtLeast(pace.activeMs))

    /**
     * The next tick on an absolute grid, so a slow tick does not push every later one; re-anchored on [nowMs] when the grid was never set
     * ([nextTickAtMs] 0) or fell a whole interval behind, so there is never a burst to catch up.
     */
    fun nextTickAt(nextTickAtMs: Long, tickSpanMs: Long, nowMs: Long): Long =
        if (nextTickAtMs == 0L || nextTickAtMs + tickSpanMs <= nowMs) nowMs + tickSpanMs else nextTickAtMs + tickSpanMs

    /** The time of a frame ([stampMs], strictly after the last) and where the video clock stands after it ([ptsMs]). */
    class VideoClock(val ptsMs: Double, val stampMs: Long)

    /**
     * The video clock for the frame about to go out: it moves on by [sinceLastFrameMs] (less [clockSlowPercent]) from the second frame
     * on; the frame's stamp is whole milliseconds and always after the last one ([lastStampMs], negative before the first), and the
     * clock never stays behind the stamp.
     */
    fun advance(lastStampMs: Long, ptsMs: Double, sinceLastFrameMs: Long, clockSlowPercent: Int): VideoClock {
        var pts = ptsMs
        if (lastStampMs >= 0) pts = DashLogic.nextVideoPts(pts, sinceLastFrameMs, clockSlowPercent)
        val stamp = CompositorMath.stamp(lastStampMs, pts)
        if (stamp > pts) pts = stamp.toDouble()
        return VideoClock(pts, stamp)
    }

    /** A refused frame is told once: only the first of a run of refusals goes to the log. */
    fun refusalToTell(posted: Boolean, alreadyFailing: Boolean): Boolean = !posted && !alreadyFailing

    /** While the web output is on and nothing new comes, the last picture is drawn again every [everyNs]. */
    fun webDue(hasImage: Boolean, nowNs: Long, lastDrawNs: Long, everyNs: Long): Boolean = hasImage && nowNs - lastDrawNs >= everyNs

    /**
     * How long, in whole milliseconds, a picture for the web output must still wait at [nowNs] so that two are never closer than [minGapMs]: 0 with no limit ([minGapMs] 0, the dash's mode) or when the
     * time is up or nothing was drawn yet ([lastDrawNs] 0); never more than [minGapMs] (a clock that went back does not hold the picture).
     */
    fun webWaitMs(nowNs: Long, lastDrawNs: Long, minGapMs: Long): Long {
        if (minGapMs <= 0L || lastDrawNs <= 0L) return 0L
        val leftNs = minGapMs * NS_PER_MS_RULE - (nowNs - lastDrawNs)
        return if (leftNs <= 0L) 0L else ((leftNs + NS_PER_MS_RULE - 1) / NS_PER_MS_RULE).coerceAtMost(minGapMs)
    }

    private const val NS_PER_MS_RULE = 1_000_000L

    /** The badge [text] after a new picture is latched: the waiting notice ([leavesWithPicture]) is gone, any other badge stays. */
    fun badgeAfterPicture(text: String?, leavesWithPicture: Boolean): String? = if (leavesWithPicture) null else text

    /** The look at the picture is taken at most once every [everyMs]. */
    fun lookDue(nowMs: Long, lastLookMs: Long, everyMs: Long): Boolean = nowMs - lastLookMs >= everyMs
}
