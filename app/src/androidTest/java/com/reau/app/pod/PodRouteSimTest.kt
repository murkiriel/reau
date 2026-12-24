package com.reau.app.pod

import android.graphics.Bitmap
import android.graphics.ImageFormat
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.reau.app.aa.AaConfig
import com.reau.app.aa.AaLinkState
import com.reau.app.aa.AaReceiver
import com.reau.app.aa.Channel
import com.reau.app.aa.FakeAndroidAutoPeer
import com.reau.app.aa.FakeNavigation
import com.reau.app.aa.NavGuidance
import com.reau.app.aa.proto.NavigationStatus
import com.reau.app.aa.proto.NavigationStatus.NavigationManeuver.NavigationType
import java.io.File
import java.net.ServerSocket
import java.time.LocalTime
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * A lab, not a gate: plays a ROUTE (a trace of the navigation messages Android Auto sends, in real time) through the receiver and the pod's own pipeline, and writes down what the pod
 * would be shown. Nothing here is in the app: it is the debug build's tests.
 *
 *     adb -s <serial> shell am instrument -w -e simpodTrace rotaA -e class com.reau.app.pod.PodRouteSimTest com.reau.app.dev.test/com.reau.app.KeepAppStateRunner
 *
 * What is REAL: the fake Android Auto ([FakeAndroidAutoPeer]) speaks the real protocol (TLS, channels, the navigation messages as protobuf) to the real [AaReceiver], whose parser makes the
 * [NavGuidance]; the guidance goes through [PodDrive], [PodNavAdapter], [PodSession], [PodWriter] and [PodProtocol] exactly as the pod mode's sides do (PodSides is not used: it builds the
 * Bluetooth transport itself). What is FAKE: the other end of the protocol (a trace, not Android Auto), and the pod ([FakePodTransport], in this process; no radio), which keeps every frame the
 * session wrote. For each `mark` line of the trace the pod's last navigation frame is drawn ([PodMostrador]) into the app's external files dir (`simpod/<trace>/`), and every frame the pod got
 * goes to `frames.csv`.
 *
 * Trace file (one line each, tab separated): `<t_ms> status ACTIVE|INACTIVE|REROUTING`, `<t_ms> state <NavigationType> <exit> <road>`, `<t_ms> pos <step_m> <step_s> <dest_m> <arrival_s> <eta>` (-1 for none),
 * `<t_ms> mark <label>`. The name is an asset (`simpod/<name>.trace` of this test's APK) or, with `simpodTrace=file:<name>`, `<external files dir>/simpod/<name>.trace`.
 */
@RunWith(AndroidJUnit4::class)
class PodRouteSimTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val arguments = InstrumentationRegistry.getArguments()

    private val podThread = HandlerThread("pod-sim").apply { start() }
    private val handler = Handler(podThread.looper)
    private val clock = VirtualClock()
    private val pod = FakePodTransport(clock).apply { pairedWith = true; hasKnownPod = true }
    private val sessionLog = CopyOnWriteArrayList<String>()
    private val session = PodSession(pod, clock::read, { LocalTime.now() }, paired = true, clockFormat = { PodClockFormat.H24 }, log = { sessionLog += "${clock.nowMs} $it" })
    private val options = PodOptionsSource(
        drivingSide = { com.reau.app.dash.nav.DrivingSide.RIGHT_HAND }, night = { false }, is24Hour = { true }, imperial = { false }, noNetwork = { false }, battery = { null },
    )
    private val drive = PodDrive(session, PodNavAdapter(clock::read, { LocalTime.now() }, options::now), clock::read)
    private val guidances = CopyOnWriteArrayList<Pair<Long, NavGuidance>>()

    private val reader = ImageReader.newInstance(800, 480, ImageFormat.YUV_420_888, 2)
    private val port = ServerSocket(0).use { it.localPort }
    private val states = CopyOnWriteArrayList<AaLinkState>()
    private val peers = mutableListOf<FakeAndroidAutoPeer>()
    private var receiver: AaReceiver? = null

    @Volatile private var running = true
    private val frames = CopyOnWriteArrayList<String>()
    private var framesSeen = 0
    private var t0 = 0L

    @After
    fun tearDown() {
        running = false
        receiver?.stop()
        peers.forEach { it.close() }
        reader.close()
        podThread.quitSafely()
    }

    private fun sinceStart(): Long = SystemClock.elapsedRealtime() - t0

    /** The pod's side: the virtual clock follows the real one; the fake pod, the drive (the adapter's holds and the session's timers) and the fake pod again, as [PodRig.run] does. */
    private val loop = object : Runnable {
        override fun run() {
            if (!running) return
            clock.nowMs = SystemClock.elapsedRealtime()
            pod.step()
            val wait = drive.tick()
            pod.step()
            recordFrames()
            handler.postDelayed(this, wait.coerceAtMost(LOOP_MS))
        }
    }

    /** Every navigation frame the pod got since the last look, in order, with the time since the start of the trace. */
    private fun recordFrames() {
        val all = pod.received
        while (framesSeen < all.size) {
            val rx = all[framesSeen++]
            if (rx.opcode != PodProtocol.OP_NAV) continue
            val v = PodFrameView.of(rx.bytes)
            frames += "${rx.atMs - t0}\t${rx.hex}\ticon=0x%02X dist=%s band=%d next=0x%02X bottom=%s".format(
                v?.icon ?: 0, v?.distanceText.orEmpty().ifEmpty { "-" }, v?.band ?: 0, v?.next ?: 0, v?.bottomText.orEmpty().ifEmpty { "-" },
            )
        }
    }

    private fun onPod(block: () -> Unit) {
        val done = CountDownLatch(1)
        handler.post { block(); done.countDown() }
        check(done.await(5, TimeUnit.SECONDS)) { "the pod's thread did not answer" }
    }

    private fun traceText(name: String): String =
        if (name.startsWith("file:")) File(context.getExternalFilesDir(null), "simpod/${name.removePrefix("file:")}.trace").readText()
        else instrumentation.context.assets.open("simpod/$name.trace").bufferedReader().use { it.readText() }

    private class Event(val atMs: Long, val kind: String, val args: List<String>)

    private fun events(text: String): List<Event> = text.lines().filter { it.isNotBlank() && !it.startsWith("#") }.map { line ->
        val parts = line.split('\t')
        Event(parts[0].toLong(), parts[1], parts.drop(2))
    }.sortedBy { it.atMs }

    private fun send(message: Pair<Int, ByteArray>) = peers.first().send(Channel.ID_NAV, message.first, message.second)

    /**
     * Waits for [untilMs] (the real clock), answering the receiver's pings meanwhile as Android Auto does: the receiver gives up a session that is silent for 15 s, and a trace may be quiet for longer
     * (a log with a gap in it, a parked bike).
     */
    private fun waitUntil(untilMs: Long) {
        while (true) {
            val wait = untilMs - SystemClock.elapsedRealtime()
            if (wait <= 0) return
            Thread.sleep(wait.coerceAtMost(KEEPALIVE_MS))
            if (untilMs - SystemClock.elapsedRealtime() > 0) {
                val pong = com.reau.app.aa.proto.Control.PingResponse.newBuilder().setTimestamp(System.nanoTime()).build()
                peers.first().send(Channel.ID_CTR, com.reau.app.aa.proto.Control.ControlMsgType.MESSAGE_PING_RESPONSE_VALUE, pong.toByteArray())
            }
        }
    }

    private fun position(stepM: Int, stepS: Int, destM: Int, arrivalS: Long, eta: String): Pair<Int, ByteArray> {
        // As Android Auto sends it: a zero comes with no meters, only the "0" it shows (22/12/2026).
        fun distance(m: Int) = NavigationStatus.NavigationDistance.newBuilder().apply {
            if (m > 0) setMeters(m) else setDisplayValue("0").setDisplayUnits(NavigationStatus.NavigationDistance.DistanceUnits.METERS)
        }.buildPartial()
        val step = NavigationStatus.NavigationStepDistance.newBuilder()
        if (stepM >= 0) step.setDistance(distance(stepM))
        if (stepS >= 0) step.setTimeToStepSeconds(stepS.toLong())
        val position = NavigationStatus.NavigationCurrentPosition.newBuilder().setStepDistance(step.buildPartial())
        if (destM >= 0) {
            val destination = NavigationStatus.NavigationDestinationDistance.newBuilder().setDistance(distance(destM))
            if (arrivalS >= 0) destination.setTimeToArrivalSeconds(arrivalS)
            if (eta != "-") destination.setEstimatedTimeAtArrival(eta)
            position.addDestinationDistances(destination.buildPartial())
        }
        return NavigationStatus.MsgType.INSTRUMENT_CLUSTER_NAVIGATION_CURRENT_POSITION_VALUE to position.buildPartial().toByteArray()
    }

    private fun play(e: Event, out: File, marks: MutableList<Pair<Long, String>>) {
        when (e.kind) {
            "status" -> send(
                when (e.args[0]) {
                    "REROUTING" -> FakeNavigation.rerouting()
                    else -> FakeNavigation.status(e.args[0] == "ACTIVE")
                },
            )
            "state" -> send(FakeNavigation.state(NavigationType.valueOf(e.args[0]), road = e.args.getOrElse(2) { "" }, exit = e.args[1].toInt().takeIf { it > 0 }))
            "pos" -> send(position(e.args[0].toInt(), e.args[1].toInt(), e.args[2].toInt(), e.args[3].toLong(), e.args[4]))
            "mark" -> {
                marks += e.atMs to e.args[0]
                Log.i(TAG, "MARK ${e.args[0]} at ${sinceStart()} ms")
                // The frame shown a moment after the message: the session writes it at once, and the next ones keep it going.
                handler.postDelayed({ capture(out, e.args[0], e.atMs) }, SETTLE_MS)
            }
            else -> error("unknown trace line: ${e.kind}")
        }
    }

    /**
     * On the pod's thread: the navigation frame the pod had at the time of the mark (the last one written up to [LOOK_MS] after it; the pod's clock when it had none for [FRESH_MS]) as a picture and a
     * line in marks.csv. It is looked up after the fact, so that a later message does not change what the mark shows.
     */
    private fun capture(out: File, label: String, atMs: Long) {
        recordFrames()
        val cutoff = t0 + atMs + LOOK_MS
        val last = pod.received.lastOrNull { it.opcode == PodProtocol.OP_NAV && it.atMs <= cutoff }
        val frame = last?.bytes?.takeIf { cutoff - last.atMs <= FRESH_MS + LOOK_MS }
        val bmp = PodMostrador.render(frame, "%s   (t=%.1f s)".format(label, atMs / MS_PER_S))
        File(out, "mostrador-%s.png".format(label)).outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, PNG_QUALITY, it) }
        File(out, "marks.csv").appendText("$atMs\t$label\t${frame?.joinToString(" ") { "%02X".format(it) } ?: "clock"}\n")
    }

    @Test
    fun playTheTrace() {
        val name = arguments.getString("simpodTrace")
        assumeTrue("a lab: run it with -e simpodTrace <name>", name != null)
        // The folder of this name is emptied first, so the name is only a name.
        require(Regex("(file:)?[A-Za-z0-9_-]+").matches(name!!)) { "not the name of a trace: $name" }
        val out = File(context.getExternalFilesDir(null), "simpod/${name.removePrefix("file:")}").apply { deleteRecursively(); mkdirs() }
        val events = events(traceText(name))

        // The pod: ready as a paired one is, before the route starts.
        onPod { session.start() }
        handler.post(loop)
        t0 = SystemClock.elapsedRealtime()
        val readyBy = SystemClock.elapsedRealtime() + READY_WAIT_MS
        while (session.state != PodState.READY && SystemClock.elapsedRealtime() < readyBy) Thread.sleep(POLL_MS)
        assertEquals("the pod is ready ($sessionLog)", PodState.READY, session.state)

        // The Android Auto side: the real receiver and a fake peer on a free port; the guidance goes to the drive on the pod's thread, as PodSides does.
        AaReceiver(
            context, AaConfig(navigation = true), reader.surface, { states += it },
            AaReceiver.Options(
                port, AaReceiver.Timing(redialMs = 200, afterDropMs = 100),
                onNavigation = { g ->
                    guidances += SystemClock.elapsedRealtime() - t0 to g
                    handler.post { drive.onGuidance(g) }
                },
                onDistanceSettled = { handler.post { drive.onDistanceSettled() } },
                wake = {},
            ),
        ).also { receiver = it }.start()
        peers += FakeAndroidAutoPeer(listenOn = port)
        val up = SystemClock.elapsedRealtime() + AA_WAIT_MS
        while (states.lastOrNull() != AaLinkState.ACTIVE && SystemClock.elapsedRealtime() < up) Thread.sleep(POLL_MS)
        assertEquals("the session with the fake Android Auto is up: $states", AaLinkState.ACTIVE, states.lastOrNull())
        check(peers.first().awaitHandshake()) { "no handshake" }

        // The route, in real time.
        val marks = ArrayList<Pair<Long, String>>()
        t0 = SystemClock.elapsedRealtime()
        Log.i(TAG, "START $name at ${System.currentTimeMillis()}")
        for (e in events) {
            waitUntil(t0 + e.atMs)
            play(e, out, marks)
        }
        Thread.sleep(SETTLE_MS * 2)
        onPod { recordFrames() }
        Log.i(TAG, "END $name, ${frames.size} navigation frames")
        File(out, "frames.csv").writeText("t_ms\tframe\tdecoded\n" + frames.joinToString("\n") + "\n")
        File(out, "guidance.csv").writeText(
            "t_ms\tactive\trerouting\ttype\texit\tstep_m\tremaining_m\tarrival_s\teta\n" + guidances.joinToString("\n") { (t, g) ->
                "$t\t${g.active}\t${g.rerouting}\t${g.maneuverType}\t${g.roundaboutExitNumber}\t${g.distanceToManeuverMeters}\t${g.distanceRemainingMeters}\t${g.timeToArrivalSeconds}\t${g.estimatedTimeAtArrival}"
            } + "\n",
        )
        File(out, "session.log").writeText(sessionLog.joinToString("\n") + "\n")
        assertEquals("every mark has its picture", marks.size, File(out, "marks.csv").takeIf { it.exists() }?.readLines().orEmpty().size)
    }

    private companion object {
        const val TAG = "SIMPOD"
        const val LOOP_MS = 20L
        const val SETTLE_MS = 1_500L
        const val FRESH_MS = 2_000L
        const val LOOK_MS = 400L
        const val KEEPALIVE_MS = 4_000L
        const val READY_WAIT_MS = 20_000L
        const val AA_WAIT_MS = 20_000L
        const val POLL_MS = 20L
        const val MS_PER_S = 1_000.0
        const val PNG_QUALITY = 100
    }
}
