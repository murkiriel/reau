package com.reau.app.service

import com.reau.app.aa.AaLinkState
import com.reau.app.service.ProjectionEvent.AndroidAutoChanged
import com.reau.app.service.ProjectionEvent.BikeNetworkAvailable
import com.reau.app.service.ProjectionEvent.DashChanged
import com.reau.app.service.ProjectionEvent.Start
import com.reau.app.service.ProjectionEvent.StartCard
import com.reau.app.service.ProjectionEvent.Stop
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/** The machine's decisions carried out: one event at a time, each effect handed to the port that does it. */
class ProjectionControllerTest {
    private val calls = mutableListOf<String>()
    private val log = mutableListOf<String>()
    private val changes = mutableListOf<Projection>()
    private val scheduled = mutableListOf<Pair<Long, () -> Unit>>()

    private open inner class Recording : ProjectionController.Ports {
        var prepareAnswer: String? = null
        override fun prepare(): String? { calls += "prepare"; return prepareAnswer }
        override fun release() { calls += "release" }
        override fun startAndroidAuto() { calls += "startAndroidAuto" }
        override fun stopAndroidAuto() { calls += "stopAndroidAuto" }
        override fun startDash() { calls += "startDash" }
        override fun stopDash() { calls += "stopDash" }
        override fun startVideo() { calls += "startVideo" }
        override fun stopVideo() { calls += "stopVideo" }
        override fun schedule(delayMs: Long, action: () -> Unit): () -> Unit {
            calls += "schedule $delayMs"
            scheduled += delayMs to action
            return { calls += "cancel $delayMs" }
        }
    }

    private fun controller(ports: ProjectionController.Ports = Recording()) =
        ProjectionController(ports, { log += it }, { changes += it })

    @Test
    fun `switching on prepares, then starts Android Auto and the dash together`() {
        // The dash does not wait for Android Auto's session (ProjectionMachineDashAtOnceTest).
        val c = controller()
        c.submit(Start)
        assertEquals(listOf("prepare", "startAndroidAuto", "startDash"), calls)
        assertEquals(Phase.RUNNING, c.state.phase)
        c.submit(AndroidAutoChanged(AaLinkState.ACTIVE))
        assertEquals("the dash is not started a second time", listOf("prepare", "startAndroidAuto", "startDash"), calls)
    }

    @Test
    fun `a preparation that says no gives back what it took and the reason stays`() {
        val ports = Recording().apply { prepareAnswer = "no wake lock" }
        val c = controller(ports)
        c.submit(Start)
        assertEquals(listOf("prepare", "release"), calls)
        assertEquals(Phase.STOPPED, c.state.phase)
        assertEquals("no wake lock", c.state.problem)
    }

    /**
     * Sides whose compositor did not start say so at the preparation
     * (ProjectionService's prepare reads [ProjectionSides.videoReady]); the start ends stopped with that problem and
     * neither side is connected, so the projection can never read as streaming with nothing to stream.
     */
    @Test
    fun `sides with no compositor refuse the start with their reason, and nothing is connected`() {
        val ports = Recording().apply { prepareAnswer = ProjectionSides.COMPOSITOR_NOT_STARTED }
        val c = controller(ports)
        c.submit(Start)
        assertEquals(listOf("prepare", "release"), calls)
        assertEquals(Phase.STOPPED, c.state.phase)
        assertEquals(ProjectionSides.COMPOSITOR_NOT_STARTED, c.state.problem)
        assertEquals(Headline.PROBLEM, c.state.headline)
        assertTrue("never streaming", changes.none { it.streaming })
    }

    @Test
    fun `sides can make video unless they say otherwise`() {
        assertTrue(ProjectionSides.None.videoReady)
        val noCompositor = object : ProjectionSides by ProjectionSides.None {
            override val videoReady: Boolean get() = false
        }
        assertTrue(!noCompositor.videoReady)
    }

    @Test
    fun `a preparation that throws counts as one that said no`() {
        val c = controller(object : Recording() {
            override fun prepare(): String? = throw IllegalStateException("not allowed now")
        })
        c.submit(Start)
        assertEquals(listOf("release"), calls)
        assertEquals("IllegalStateException: not allowed now", c.state.problem)
    }

    @Test
    fun `every change of state is reported once, and nothing when nothing changed`() {
        val c = controller()
        c.submit(Start)
        c.submit(Start)
        c.submit(AndroidAutoChanged(AaLinkState.ACTIVE))
        c.submit(AndroidAutoChanged(AaLinkState.ACTIVE))
        assertEquals(listOf(Phase.PREPARING, Phase.RUNNING, Phase.RUNNING), changes.map { it.phase })
        assertEquals(AaLinkState.ACTIVE, changes.last().androidAuto)
    }

    /** The machine gets the clock's time, and each retry says its wait in the ride log. */
    @Test
    fun `the clock reaches the machine and every retry is logged with its wait`() {
        var now = 0L
        val c = ProjectionController(Recording(), { log += it }, { changes += it }, clock = { now })
        c.submit(Start)
        c.submit(AndroidAutoChanged(AaLinkState.ACTIVE))
        c.submit(DashChanged(DashLink.DROPPED))
        assertEquals("schedule 2000", calls.last())
        assertTrue("logged: $log", log.contains("projection: the dash is tried again in 2s"))
        scheduled.removeAt(0).second()
        now = 6 * 60_000L
        c.submit(DashChanged(DashLink.DROPPED))
        assertEquals("gone six minutes: once a minute", "schedule 60000", calls.last())
        assertTrue("logged: $log", log.contains("projection: the dash is tried again in 60s"))
    }

    @Test
    fun `a retry asked for by the machine is scheduled and, when due, connects the dash again`() {
        val c = controller()
        // The dash waits for Android Auto's session (ProjectionMachineAaFirstTest).
        c.submit(Start)
        c.submit(AndroidAutoChanged(AaLinkState.ACTIVE))
        c.submit(DashChanged(DashLink.DROPPED))
        assertEquals("schedule 2000", calls.last())

        calls.clear()
        scheduled.single().second()
        assertEquals(listOf("startDash"), calls)
        assertEquals(DashLink.CONNECTING, c.state.dash)
    }

    /** Twenty minutes without the dash: the retry that falls due stops everything, tells the rider and says so in the ride log. */
    @Test
    fun `a retry due after twenty minutes without the dash stops the projection and tells the rider`() {
        var now = 0L
        val c = ProjectionController(Recording(), { log += it }, { changes += it }, clock = { now }, onNoDashStop = { minutes -> calls += "noDashStopped $minutes" })
        c.submit(Start)
        c.submit(AndroidAutoChanged(AaLinkState.ACTIVE))
        c.submit(DashChanged(DashLink.DROPPED))
        calls.clear()
        log.clear()
        now = ProjectionMachine.NO_DASH_STOP_MS
        scheduled.last().second()
        assertEquals(listOf("noDashStopped 20", "stopAndroidAuto", "stopDash", "release"), calls)
        assertTrue(log.toString(), log.any { it.contains("no dash for 20 min, stopping by itself") })
        assertEquals(Phase.STOPPED, c.state.phase)
        assertEquals(false, c.state.stopping) // StopDone came after the effects
    }

    /** The rider's limit is read when the retry falls due: 5 minutes stop at 5, and "no limit" (0) never does. */
    @Test
    fun `the limit comes from the settings when a retry falls due`() {
        var now = 0L
        var limitMs = 5 * 60_000L
        val c = ProjectionController(Recording(), { log += it }, { changes += it }, clock = { now }, onNoDashStop = { minutes -> calls += "noDashStopped $minutes" }, noDashStopMs = { limitMs })
        c.submit(Start)
        c.submit(AndroidAutoChanged(AaLinkState.ACTIVE))
        c.submit(DashChanged(DashLink.DROPPED))
        calls.clear()
        now = 6 * 60_000L
        limitMs = 0L // switched to "no limit" before the retry came due
        scheduled.last().second()
        assertTrue("stopped with no limit: $calls", "noDashStopped 0" !in calls && "startDash" in calls)
        assertEquals(Phase.RUNNING, c.state.phase)

        calls.clear()
        c.submit(DashChanged(DashLink.DROPPED))
        now = 12 * 60_000L
        limitMs = 5 * 60_000L
        scheduled.last().second()
        assertEquals(listOf("noDashStopped 5", "stopAndroidAuto", "stopDash", "release"), calls.filterNot { it.startsWith("cancel") || it.startsWith("schedule") })
    }

    /** A Wi-Fi that comes and goes, or a radio switched off and on, cuts every wait, so that no retry ever falls due: the return itself looks at the rider's limit. */
    @Test
    fun `a Wi-Fi that keeps coming back is held to the rider's limit too, and what its returns are worth is in the log`() {
        val network = Triple(listOf(BikeNetworkAvailable), "the bike's Wi-Fi came back", "the bike's Wi-Fi is back or the dash was seen")
        val phone = "the phone's Wi-Fi is on again"
        val radio = Triple(listOf(ProjectionEvent.WifiRadio(false), ProjectionEvent.WifiRadio(true)), phone, phone)
        for ((back, came, cut) in listOf(network, radio)) for ((limitMs, tap) in listOf(5 * 60_000L to false, 5 * 60_000L to true, 0L to false)) {
            var now = 0L
            val said = mutableListOf<Pair<Long, String>>()
            val ports = object : Recording() {
                override fun dashTapPending() = tap
            }
            val c = ProjectionController(ports, { said += now / 1_000 to it }, clock = { now }, noDashStopMs = { limitMs })
            c.submit(Start)
            c.submit(DashChanged(DashLink.DROPPED))
            while (c.state.phase == Phase.RUNNING && now < 30 * 60_000L) {
                now += 20_000L
                back.forEach(c::submit)
                c.submit(DashChanged(DashLink.DROPPED))
            }
            fun saidAt(text: String) = said.filter { text in it.second }.map { it.first }
            val stops = limitMs > 0L && !tap
            assertEquals("no limit is none, nor is there one with only the rider's tap missing", stops, c.state.phase == Phase.STOPPED)
            // The third return is told again at 120 s, and there the dash goes for the last time the limit counts from: the later return, at 400 s, does not move the stop.
            assertEquals(if (stops) 420_000L else 30 * 60_000L, now)
            val began = "projection: $came with no dash up yet"
            val (over, stop) = "in this absence): the waits between tries start over" to "the time to stop by itself"
            assertEquals(listOf(20L, 60L, 100L), (1..3).flatMap { saidAt("$began ($it $over, as does $stop") })
            assertEquals(listOf(400L), saidAt("$began (4 $over, $stop does not"))
            assertEquals("nothing else is said of them", if (stops) 4 else 8, saidAt("start over").size)
            val tries = (20L..(if (stops) 400L else 1_800L) step 20L).toList()
            assertEquals("a try for each return, and none for the one that stops it", tries, saidAt("projection: $cut: the dash is tried now, not when the wait ends"))
            assertEquals("and nothing of another cause", tries, saidAt("the dash is tried now"))
        }
    }

    /** As with the returns: a dash seen at every scan, with no link made, cuts each wait, and no retry would ever fall due to look at the limit. */
    @Test
    fun `a dash seen again and again with no link is held to the rider's own limit, with the longest wait over it`() {
        for ((minutes, tap) in listOf(5 to false, 20 to false, 5 to true, 0 to false)) {
            calls.clear()
            var now = 0L
            val said = mutableListOf<Pair<Long, String>>()
            val ports = object : Recording() {
                override fun dashTapPending() = tap
            }
            val c = ProjectionController(
                ports, { said += now to it }, clock = { now }, onNoDashStop = { calls += "noDashStopped $it" }, noDashStopMs = { minutes * 60_000L },
            )
            c.submit(Start)
            c.submit(DashChanged(DashLink.DROPPED))
            while (c.state.phase == Phase.RUNNING && now < 60 * 60_000L) {
                now += 1_500L
                c.submit(ProjectionEvent.DashSighted)
                c.submit(DashChanged(DashLink.DROPPED))
            }
            val stops = minutes > 0 && !tap
            assertEquals(if (stops) (minutes + 1) * 60_000L else 60 * 60_000L, now)
            assertEquals(if (stops) listOf("noDashStopped $minutes") else emptyList<String>(), calls.filter { it.startsWith("noDash") })
            val tried = said.filter { it.second == "projection: the bike's Wi-Fi is back or the dash was seen: the dash is tried now, not when the wait ends" }
            assertEquals("each sighting but the one that stops it", now - if (stops) 1_500L else 0L, tried.last().first)
        }
    }

    @Test
    fun `there is no limit while only the rider's tap is missing, and a link that cannot tell keeps it`() {
        var now = 0L
        var tap: () -> Boolean = { true }
        val ports = object : Recording() {
            override fun dashTapPending() = tap()
        }
        val c = ProjectionController(ports, { log += it }, { changes += it }, clock = { now })
        c.submit(Start)
        c.submit(DashChanged(DashLink.DROPPED))
        now = 2 * ProjectionMachine.NO_DASH_STOP_MS
        scheduled.last().second()
        assertEquals(Phase.RUNNING, c.state.phase)
        assertEquals("tried again as at any other time", DashLink.CONNECTING, c.state.dash)

        c.submit(DashChanged(DashLink.DROPPED))
        tap = { error("no answer") }
        scheduled.last().second()
        assertEquals(Phase.STOPPED, c.state.phase)
    }

    /**
     * A ride log: `the dash is tried again in 60s` at 22:05:05, `bike network available` at 22:05:12, and the
     * dash only tried at 22:06:05, when the minute ended.
     */
    @Test
    fun `the bike's Wi-Fi coming back cuts the wait, and the dash is tried at once, not when the minute ends`() {
        var now = 0L
        val c = ProjectionController(Recording(), { log += it }, { changes += it }, clock = { now })
        c.submit(Start)
        c.submit(AndroidAutoChanged(AaLinkState.ACTIVE))
        c.submit(DashChanged(DashLink.DROPPED))
        scheduled.removeAt(0).second()
        now = 6 * 60_000L
        c.submit(DashChanged(DashLink.DROPPED))
        assertEquals("schedule 60000", calls.last())
        val minute = scheduled.single().second

        calls.clear()
        now += 7_000L
        c.submit(BikeNetworkAvailable)
        assertEquals("the minute is called off and the dash is started now", listOf("cancel 60000", "startDash"), calls)
        assertEquals(DashLink.CONNECTING, c.state.dash)
        assertTrue("logged: $log", log.any { "Wi-Fi is back" in it })

        // Were the called-off minute to run all the same, it finds the dash being tried and does nothing.
        calls.clear()
        minute()
        assertTrue("got $calls", calls.isEmpty())
        assertEquals(DashLink.CONNECTING, c.state.dash)

        // The try fails: the waits start over from 2 s.
        c.submit(DashChanged(DashLink.DROPPED))
        assertEquals("schedule 2000", calls.last())
    }

    @Test
    fun `a minute called off that runs all the same does not cut the wait of a later drop`() {
        var now = 0L
        val c = ProjectionController(Recording(), { log += it }, { changes += it }, clock = { now })
        c.submit(Start)
        c.submit(AndroidAutoChanged(AaLinkState.ACTIVE))
        c.submit(DashChanged(DashLink.DROPPED))
        val first = scheduled.single().second
        c.submit(BikeNetworkAvailable)
        c.submit(DashChanged(DashLink.DROPPED)) // the early try failed: a new wait is armed
        calls.clear()
        first()
        assertTrue("the old wait is dead: $calls", calls.isEmpty())
        assertEquals(DashLink.DROPPED, c.state.dash)
        scheduled.last().second()
        assertEquals(listOf("startDash"), calls)
    }

    @Test
    fun `the bike's Wi-Fi with no retry waiting does nothing`() {
        val c = controller()
        c.submit(Start)
        c.submit(AndroidAutoChanged(AaLinkState.ACTIVE))
        calls.clear()
        c.submit(BikeNetworkAvailable) // the dash is being connected
        assertTrue("got $calls", calls.isEmpty())
        c.submit(DashChanged(DashLink.READY))
        c.submit(BikeNetworkAvailable)
        assertTrue("got $calls", calls.none { it == "startDash" || it.startsWith("cancel") })
    }

    @Test
    fun `a dash in the scan and refusing is tried again at most every 10 s, one gone keeps the machine's pace`() {
        assertEquals(10_000L, ProjectionController.retryWait(30_000L, dashVisible = true))
        assertEquals(10_000L, ProjectionController.retryWait(16_000L, dashVisible = true))
        assertEquals("the short waits stay", 4_000L, ProjectionController.retryWait(4_000L, dashVisible = true))
        assertEquals("not in the scan: as the machine says", 30_000L, ProjectionController.retryWait(30_000L, dashVisible = false))
        assertEquals("the slow minute of a long absence stays", 60_000L, ProjectionController.retryWait(60_000L, dashVisible = true))
    }

    @Test
    fun `the retry is cut in the schedule and in the log when the ports say the dash is there and refusing`() {
        val ports = object : Recording() {
            override fun dashVisible() = true
        }
        val c = controller(ports)
        c.submit(Start)
        c.submit(AndroidAutoChanged(AaLinkState.ACTIVE))
        repeat(4) { // 2, 4, 8, 16 s: the fifth is the one the cap cuts
            c.submit(DashChanged(DashLink.DROPPED))
            scheduled.lastOrNull()?.second?.invoke()
        }
        c.submit(DashChanged(DashLink.DROPPED))
        assertEquals("schedule 10000", calls.last())
        assertTrue("logged: $log", log.contains("projection: the dash is tried again in 10s (it is in the scan, refusing)"))
    }

    @Test
    fun `switching off stops what was started and releases`() {
        val c = controller()
        c.submit(Start)
        c.submit(DashChanged(DashLink.READY))
        calls.clear()
        c.submit(Stop)
        assertEquals(listOf("stopVideo", "stopAndroidAuto", "stopDash", "release"), calls)
        assertEquals(Projection(), c.state)
    }

    @Test
    fun `a port that fails is logged and the rest of the step still happens`() {
        val c = controller(object : Recording() {
            override fun startAndroidAuto() = throw IllegalStateException("receiver broken")
        })
        // The dash waits for Android Auto's session; the card mode still starts both in one step.
        c.submit(StartCard)
        assertEquals("the dash side is started all the same", listOf("prepare", "startDash"), calls)
        assertTrue("got $log", log.any { "StartAndroidAuto" in it && "receiver broken" in it })
        assertEquals(Phase.RUNNING, c.state.phase)
    }

    /** Audit of 20/10/2026: an exception that was not a RuntimeException left `draining` set and nothing was ever taken again. */
    @Test
    fun `a port that throws something other than a RuntimeException still lets the rider's Desligar through`() {
        for (failure in listOf<() -> Nothing>(
            { throw java.io.IOException("socket gone") },
            { throw java.util.concurrent.TimeoutException("too slow") },
            { throw IllegalStateException("broken") },
        )) {
            calls.clear(); log.clear()
            val c = controller(object : Recording() {
                override fun startAndroidAuto() = failure()
            })
            c.submit(Start)
            assertEquals(Phase.RUNNING, c.state.phase)
            c.submit(Stop)
            assertEquals("the stop was carried out", Phase.STOPPED, c.state.phase)
            assertTrue("got $calls", "stopAndroidAuto" in calls && "release" in calls)
            assertTrue("got $log", log.any { "StartAndroidAuto failed" in it })
        }
    }

    @Test
    fun `an Error no port is asked to contain gets out, but does not freeze the controller for good`() {
        var fail = true
        val c = controller(object : Recording() {
            override fun startAndroidAuto() { if (fail) throw NoSuchMethodError("gone in this build") }
        })
        val thrown = runCatching { c.submit(Start) }.exceptionOrNull()
        assertTrue("got $thrown", thrown is NoSuchMethodError)
        fail = false
        // A later event is still taken: the Desligar of a rider whose start went wrong.
        c.submit(Stop)
        assertEquals(Phase.STOPPED, c.state.phase)
    }

    @Test
    fun `a preparation that throws a checked exception counts as one that said no`() {
        val c = controller(object : Recording() {
            override fun prepare(): String? = throw java.io.IOException("no wake lock")
        })
        c.submit(Start)
        assertEquals(Phase.STOPPED, c.state.phase)
        assertTrue("got ${c.state.problem}", c.state.problem?.contains("no wake lock") == true)
    }

    @Test
    fun `an event sent from inside a port waits for the step that is running`() {
        lateinit var c: ProjectionController
        c = controller(object : Recording() {
            override fun startAndroidAuto() {
                super.startAndroidAuto()
                // What the receiver does: it reports its state from inside start().
                c.submit(AndroidAutoChanged(AaLinkState.ACTIVE))
                calls += "after submit"
            }
        })
        // The dash waits for Android Auto's session (ProjectionMachineAaFirstTest).
        c.submit(Start)
        assertEquals(listOf("prepare", "startAndroidAuto", "after submit", "startDash"), calls)
        assertEquals(AaLinkState.ACTIVE, c.state.androidAuto)
    }

    @Test
    fun `events from other threads are taken one at a time, never two ports at once`() {
        val inside = AtomicInteger()
        val most = AtomicInteger()
        val entered = CountDownLatch(1)
        val letGo = CountDownLatch(1)
        val ports = object : Recording() {
            override fun startDash() = busy { entered.countDown(); letGo.await(5, TimeUnit.SECONDS) }
            override fun startVideo() = busy { calls += "startVideo" }
            override fun stopVideo() = busy { calls += "stopVideo" }
            fun busy(work: () -> Unit) {
                most.accumulateAndGet(inside.incrementAndGet(), ::maxOf)
                try { work() } finally { inside.decrementAndGet() }
            }
        }
        val c = controller(ports)
        // The card mode still starts the dash in the starting step.
        val first = thread { c.submit(StartCard) }
        assertTrue(entered.await(5, TimeUnit.SECONDS))

        // While the first thread is inside startDash, another reports the dash ready, then gone, then ready.
        val second = thread {
            c.submit(DashChanged(DashLink.READY))
            c.submit(DashChanged(DashLink.CONNECTING))
            c.submit(DashChanged(DashLink.READY))
        }
        second.join(5_000)
        assertEquals("the second thread only queued its events", DashLink.CONNECTING, c.state.dash)
        letGo.countDown()
        first.join(5_000)

        assertEquals(1, most.get())
        assertEquals(DashLink.READY, c.state.dash)
        assertEquals(listOf("startVideo", "stopVideo", "startVideo"), calls.filter { "Video" in it })
    }
}
