package com.reau.app.pod

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The association of REau with the Pod ([PodBack], [PodBackAsk]): when the row shows and what it says, which taps open the system's window and which do not, what each end of the window
 * keeps, and that no line of the ride log carries a device. Fakes for the system's service and the memory; the Android side is read from the source.
 */
class PodBackTest {
    private class FakePort(var supported0: Boolean = true, var associated0: Boolean = false) : PodCompanionPort {
        var asked = 0
        var reads = 0
        var abandoned = 0
        var finish: ((PodBackOutcome) -> Unit)? = null
        var opened: (() -> Unit)? = null

        /** The system's run as the real port makes it: what [finish] does skips it, what [run] hears obeys the cancelling. */
        var run: PodAssociationRun<String>? = null
        val shown = mutableListOf<String>()
        var whileReading: (() -> Unit)? = null
        override val supported: Boolean get() = supported0
        override fun associated(): Boolean = associated0.also { reads++; whileReading?.invoke() }
        override fun associate(opened: () -> Unit, done: (PodBackOutcome) -> Unit) {
            asked++
            finish = done
            this.opened = opened
            run = PodAssociationRun({ shown += it }, opened, done)
        }

        override fun abandon() {
            abandoned++
            run?.cancel()
        }
    }

    private class Memory(override var refused: Boolean = false) : PodBackMemory

    private val said = mutableListOf<String>()
    private val port = FakePort()
    private val memory = Memory()
    private var watch: (() -> Unit)? = null
    private var watchDropped = 0
    private val ask = PodBackAsk(port, memory, { said += it }, { ms, step -> assertEquals(60_000L, ms); watch = step; { watchDropped++ } })

    private val ready = PodBackSnapshot(supported = true)

    // ── the row ─────────────────────────────────────────────────────────────────────────────────────────────

    @Test
    fun `the row is offered in the pod mode with a pod kept on a phone that has the service`() {
        assertEquals(PodBackRow.OFFER, PodBack.row(podMode = true, podKept = true, snapshot = ready))
    }

    @Test
    fun `no row in the dash mode, with no pod kept, or on a phone without the service`() {
        assertEquals(PodBackRow.HIDDEN, PodBack.row(podMode = false, podKept = true, snapshot = ready))
        assertEquals(PodBackRow.HIDDEN, PodBack.row(podMode = true, podKept = false, snapshot = ready))
        assertEquals(PodBackRow.HIDDEN, PodBack.row(podMode = true, podKept = true, snapshot = PodBackSnapshot(supported = false, associated = true)))
    }

    @Test
    fun `an association already there is shown as done, whatever else was said`() {
        val done = ready.copy(associated = true, refused = true, notFound = true)
        assertEquals(PodBackRow.DONE, PodBack.row(true, true, done))
    }

    @Test
    fun `a search that found nothing and a refusal are told apart and both offer it again`() {
        assertEquals(PodBackRow.NOT_FOUND, PodBack.row(true, true, ready.copy(notFound = true, refused = true)))
        assertEquals(PodBackRow.RETRY, PodBack.row(true, true, ready.copy(refused = true)))
    }

    // ── the tap ─────────────────────────────────────────────────────────────────────────────────────────────

    @Test
    fun `a tap asks only in the pod mode, on a phone with the service, with no association and no window open`() {
        assertEquals(PodBack.Verdict.ASK, PodBack.verdict(true, ready, busy = false))
        assertEquals(PodBack.Verdict.NOT_POD_MODE, PodBack.verdict(false, ready, busy = false))
        assertEquals(PodBack.Verdict.NOT_SUPPORTED, PodBack.verdict(true, PodBackSnapshot(), busy = false))
        assertEquals(PodBack.Verdict.ALREADY_THERE, PodBack.verdict(true, ready.copy(associated = true), busy = false))
        assertEquals(PodBack.Verdict.BUSY, PodBack.verdict(true, ready, busy = true))
        assertEquals(PodBack.Verdict.RUNNING, PodBack.verdict(true, ready, busy = false, running = true))
        assertEquals("an association there wins over the projection on", PodBack.Verdict.ALREADY_THERE, PodBack.verdict(true, ready.copy(associated = true), busy = false, running = true))
    }

    @Test
    fun `with the projection on the row asks to turn REau off, and the tap opens nothing and says so`() {
        assertEquals(PodBackRow.STOP_FIRST, PodBack.row(true, true, ready, running = true))
        assertEquals(PodBackRow.STOP_FIRST, PodBack.row(true, true, ready.copy(refused = true, notFound = true), running = true))
        assertEquals("what is done stays done", PodBackRow.DONE, PodBack.row(true, true, ready.copy(associated = true), running = true))
        assertEquals("no row at all in the dash mode, running or not", PodBackRow.HIDDEN, PodBack.row(false, true, ready, running = true))
        ask.refresh()
        assertFalse(ask.ask(podMode = true, running = true))
        assertEquals(0, port.asked)
        assertEquals(listOf("association: projection running"), said)
        assertTrue("and once REau is off the tap asks", ask.ask(podMode = true, running = false))
        assertEquals(1, port.asked)
    }

    @Test
    fun `the system's result codes are read as made, refused by the rider, or failed with no refusal kept`() {
        assertEquals(PodBackOutcome.CREATED, PodBack.outcomeOf(-1))
        assertEquals(PodBackOutcome.REFUSED, PodBack.outcomeOf(0))
        for (other in listOf(1, 2, 5, -2, 100)) assertEquals("code $other", PodBackOutcome.FAILED, PodBack.outcomeOf(other))
        ask.refresh()
        ask.ask(true)
        port.finish!!(PodBack.outcomeOf(2))
        assertFalse("a code that is not the rider's refusal is no refusal", memory.refused)
        assertEquals(PodBackRow.NOT_FOUND, PodBack.row(true, true, ask.snapshot.value))
    }

    // ── the watch: no answer in a minute ────────────────────────────────────────────────────────────────────

    @Test
    fun `an answer that never comes frees the tap after the wait and the row goes back to what it was`() {
        ask.refresh()
        ask.ask(true)
        assertNotNull(watch)
        assertFalse("while waiting a second tap opens nothing", ask.ask(true))
        watch!!()
        assertEquals("association: no answer", said.last())
        assertEquals(PodBackRow.OFFER, PodBack.row(true, true, ask.snapshot.value))
        assertFalse(memory.refused)
        assertTrue("the tap is free", ask.ask(true))
        assertEquals(2, port.asked)
    }

    @Test
    fun `the row after the wait is what it was before the tap, a search that found nothing before included`() {
        ask.refresh()
        ask.ask(true)
        port.finish!!(PodBackOutcome.NOT_FOUND)
        ask.ask(true)
        assertFalse("the telling is cleared while the window is open", ask.snapshot.value.notFound)
        watch!!()
        assertTrue(ask.snapshot.value.notFound)
    }

    @Test
    fun `the watch counts only until the window opens, and the open window is waited for with no limit`() {
        ask.refresh()
        ask.ask(true)
        port.run!!.offered("window")
        assertEquals(listOf("window"), port.shown)
        assertEquals("opening the window drops the watch", 1, watchDropped)
        watch!!()
        assertEquals("a watch that fires all the same does nothing", 0, port.abandoned)
        assertTrue(said.isEmpty())
        assertFalse("the tap stays busy while the rider chooses", ask.ask(true))
        assertEquals("association: already asking", said.last())
        port.run!!.answered(-1)
        assertTrue(ask.snapshot.value.associated)
        assertEquals("association: created", said.last())
    }

    @Test
    fun `a search given up is abandoned in the system, and its late offer opens no window`() {
        ask.refresh()
        ask.ask(true)
        watch!!()
        assertEquals(1, port.abandoned)
        port.run!!.offered("ghost")
        assertTrue("no window of a search that was given up", port.shown.isEmpty())
        port.run!!.answered(-1)
        assertTrue("and nothing it says is told", ask.snapshot.value.let { !it.associated && !it.refused })
        assertEquals(listOf("association: no answer"), said)
    }

    @Test
    fun `an answer of a search that was given up is read again, so an association made late shows as allowed`() {
        ask.refresh()
        ask.ask(true)
        val late = port.finish!!
        watch!!()
        port.associated0 = true
        late(PodBackOutcome.CREATED)
        assertEquals(PodBackRow.DONE, PodBack.row(true, true, ask.snapshot.value))
        assertFalse("a late answer is not told as an answer", "association: created" in said)
    }

    @Test
    fun `a refusal that comes late is kept when no newer tap began, and not when one did`() {
        ask.refresh()
        ask.ask(true)
        val late = port.finish!!
        watch!!()
        late(PodBackOutcome.REFUSED)
        assertTrue(memory.refused)
        assertEquals(PodBackRow.RETRY, PodBack.row(true, true, ask.snapshot.value))
        memory.refused = false
        ask.refresh()
        ask.ask(true)
        late(PodBackOutcome.REFUSED)
        assertFalse("the old window's refusal is not the new one's", memory.refused)
        port.finish!!(PodBackOutcome.CREATED)
        assertTrue(ask.snapshot.value.associated)
    }

    @Test
    fun `a read that began before an answer does not undo it`() {
        ask.refresh()
        ask.ask(true)
        port.whileReading = { port.finish!!(PodBackOutcome.CREATED) }
        port.associated0 = false
        ask.refresh()
        assertTrue("the association made while the system was being read stays", ask.snapshot.value.associated)
        assertFalse(ask.snapshot.value.refused)
        port.whileReading = null
        ask.refresh()
        assertFalse("a read with nothing meanwhile is the system's word", ask.snapshot.value.associated)
    }

    // ── one run of the window: the offer once, the end once ─────────────────────────────────────────────────

    private class Run {
        val shown = mutableListOf<String>()
        val ends = mutableListOf<PodBackOutcome>()
        var throwing = false
        var opens = 0
        val run = PodAssociationRun<String>({ if (throwing) throw IllegalStateException("no") else shown += it }, { opens++ }, { ends += it })
    }

    @Test
    fun `the offer is shown once whichever name the system calls it by`() {
        val r = Run()
        r.run.offered("window")
        r.run.offered("window again")
        assertEquals(listOf("window"), r.shown)
        assertTrue(r.ends.isEmpty())
    }

    @Test
    fun `the association made before the result, or the result before it, ends the run once`() {
        val made = Run()
        made.run.offered("w")
        made.run.created()
        made.run.answered(-1)
        made.run.answered(0)
        assertEquals(listOf(PodBackOutcome.CREATED), made.ends)
        assertTrue(made.run.finished)
        val answered = Run()
        answered.run.offered("w")
        answered.run.answered(-1)
        answered.run.created()
        assertEquals(listOf(PodBackOutcome.CREATED), answered.ends)
    }

    @Test
    fun `an offer after the end is not shown, and the nothing found, the failure and the codes end it as they say`() {
        val ended = Run()
        ended.run.nothingFound()
        ended.run.offered("late")
        assertTrue(ended.shown.isEmpty())
        assertEquals(listOf(PodBackOutcome.NOT_FOUND), ended.ends)
        val failed = Run()
        failed.run.failed()
        failed.run.nothingFound()
        assertEquals(listOf(PodBackOutcome.FAILED), failed.ends)
        val closed = Run()
        closed.run.offered("w")
        closed.run.answered(0)
        assertEquals(listOf(PodBackOutcome.REFUSED), closed.ends)
        val odd = Run()
        odd.run.offered("w")
        odd.run.answered(7)
        assertEquals(listOf(PodBackOutcome.FAILED), odd.ends)
    }

    @Test
    fun `a run given up shows nothing more and tells nothing more`() {
        val r = Run()
        r.run.offered("w")
        r.run.cancel()
        r.run.answered(-1)
        r.run.created()
        assertTrue(r.ends.isEmpty())
        val before = Run()
        before.run.cancel()
        before.run.offered("late")
        assertTrue(before.shown.isEmpty())
        assertEquals(0, before.opens)
    }

    @Test
    fun `the open window is told once, after it is shown, and a window that cannot start is not told open`() {
        val r = Run()
        r.run.offered("w")
        r.run.offered("w")
        assertEquals(1, r.opens)
        val failing = Run()
        failing.throwing = true
        failing.run.offered("w")
        assertEquals(0, failing.opens)
    }

    @Test
    fun `a window that cannot be started is a failed attempt, once, and a later offer is not tried again`() {
        val r = Run()
        r.throwing = true
        r.run.offered("w")
        r.run.offered("w2")
        r.run.answered(-1)
        assertEquals(listOf(PodBackOutcome.FAILED), r.ends)
    }

    @Test
    fun `a refusal kept does not stop the rider's tap, it is the rider who asks again`() {
        assertEquals(PodBack.Verdict.ASK, PodBack.verdict(true, ready.copy(refused = true), busy = false))
    }

    @Test
    fun `the dash mode's tap touches nothing of the service`() {
        ask.refresh()
        port.reads = 0
        assertFalse(ask.ask(podMode = false))
        assertEquals(0, port.asked)
        assertEquals(0, port.reads)
        assertTrue(said.isEmpty())
    }

    @Test
    fun `a tap in the pod mode opens the window once, and a second tap while it is open does not open another`() {
        ask.refresh()
        assertTrue(ask.ask(podMode = true))
        assertFalse(ask.ask(podMode = true))
        assertEquals(1, port.asked)
        assertEquals(listOf("association: already asking"), said)
    }

    // ── what each end keeps ─────────────────────────────────────────────────────────────────────────────────

    @Test
    fun `the association made is shown at once, the refusal is cleared and the line says created`() {
        memory.refused = true
        ask.refresh()
        ask.ask(true)
        port.finish!!(PodBackOutcome.CREATED)
        assertTrue(ask.snapshot.value.associated)
        assertFalse(memory.refused)
        assertFalse("the refusal of before is no more in what the screen holds", ask.snapshot.value.refused)
        assertEquals(PodBackRow.DONE, PodBack.row(true, true, ask.snapshot.value))
        assertEquals(listOf("association: created"), said)
        // And it is never asked again once it is there.
        assertFalse(ask.ask(true))
        assertEquals(1, port.asked)
        assertEquals("association: already there", said.last())
    }

    @Test
    fun `a refusal is kept for the next time and shows the offer again, and the next tap asks again`() {
        ask.refresh()
        ask.ask(true)
        port.finish!!(PodBackOutcome.REFUSED)
        assertTrue(memory.refused)
        assertEquals(PodBackRow.RETRY, PodBack.row(true, true, ask.snapshot.value))
        assertEquals(listOf("association: refused"), said)
        assertTrue("a screen opened later reads the refusal from the memory", PodBackAsk(port, memory, {}).also { it.refresh() }.snapshot.value.refused)
        assertTrue(ask.ask(true))
        assertEquals(2, port.asked)
    }

    @Test
    fun `a search that found nothing is no refusal and is told, and a new tap clears the telling`() {
        ask.refresh()
        ask.ask(true)
        port.finish!!(PodBackOutcome.NOT_FOUND)
        assertEquals("an end before the window opened drops the watch", 1, watchDropped)
        assertFalse(memory.refused)
        assertEquals(PodBackRow.NOT_FOUND, PodBack.row(true, true, ask.snapshot.value))
        ask.ask(true)
        assertFalse(ask.snapshot.value.notFound)
        port.finish!!(PodBackOutcome.FAILED)
        assertFalse(memory.refused)
        assertEquals(listOf("association: no pod found", "association: failed"), said)
    }

    @Test
    fun `a phone without the service is never asked and says so`() {
        port.supported0 = false
        ask.refresh()
        assertFalse(ask.snapshot.value.supported)
        assertFalse(ask.ask(true))
        assertEquals(0, port.asked)
        assertEquals(listOf("association: not supported"), said)
        // An association it cannot have is not read at all.
        assertEquals(0, port.reads)
    }

    @Test
    fun `an association that was there before is found by the refresh and nothing is asked`() {
        port.associated0 = true
        ask.refresh()
        assertEquals(PodBackRow.DONE, PodBack.row(true, true, ask.snapshot.value))
        assertFalse(ask.ask(true))
        assertEquals(0, port.asked)
        assertEquals(listOf("association: already there"), said)
    }

    @Test
    fun `the window can be asked again after it ended`() {
        ask.refresh()
        ask.ask(true)
        port.finish!!(PodBackOutcome.NOT_FOUND)
        assertTrue(ask.ask(true))
        assertEquals(2, port.asked)
    }

    @Test
    fun `no line of the log has a device in it`() {
        val all = PodBackOutcome.entries.map { PodBack.line(it) } + PodBack.Verdict.entries.mapNotNull { PodBack.line(it) }
        assertEquals(all.toSet().size, all.size)
        for (line in all) {
            assertTrue(line, line.startsWith("association: "))
            assertFalse(line, Regex("[0-9A-Fa-f]{2}(:[0-9A-Fa-f]{2}){5}").containsMatchIn(line) || "RE_DISP" in line)
        }
        assertNull(PodBack.line(PodBack.Verdict.ASK))
        assertNull(PodBack.line(PodBack.Verdict.NOT_POD_MODE))
    }

    // ── the Android side, from the source ───────────────────────────────────────────────────────────────────

    private val android = File("src/main/java/com/reau/app/pod/AndroidPodCompanion.kt").readText()

    @Test
    fun `the request is one device that offers the pod's service, the same filter as the scan, with no profile and no self-managed`() {
        assertTrue("ScanFilter.Builder().setServiceUuid(ParcelUuid(PodGatt.SERVICE_UUID)).build()" in android)
        assertTrue(".setSingleDevice(true)" in android)
        assertTrue("BluetoothLeDeviceFilter.Builder().setScanFilter(scan).build()" in android)
        assertFalse("a profile needs a role and a permission", "setDeviceProfile" in android || "DEVICE_PROFILE" in android)
        assertFalse("self-managed needs a special permission", "setSelfManaged" in android)
    }

    @Test
    fun `Android 13 and later use the call with an executor and the earlier ones the call with a handler`() {
        assertTrue("if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {" in android)
        assertTrue("manager.associate(PodCompanionCheck.request(), context.mainExecutor, Callback33(mine))" in android)
        assertTrue("manager.associate(PodCompanionCheck.request(), Callback(mine), Handler(Looper.getMainLooper()))" in android)
        assertTrue("manager.myAssociations.isNotEmpty()" in android)
        assertTrue("manager.associations.isNotEmpty()" in android)
    }

    @Test
    fun `the Android side never writes a device, an address or a name`() {
        val code = android.lines().filterNot { it.trim().startsWith("*") || it.trim().startsWith("/**") || it.trim().startsWith("//") }.joinToString("\n")
        for (word in listOf("RideDiagnostics", "Log.", "println", "macAddress", "getName", ".name", "address", "deviceMacAddress")) assertFalse(word, word in code)
    }

    @Test
    fun `the pod's mode alone reads the service, the dash's screen and the main one never do`() {
        val follow = File("src/main/java/com/reau/app/ui/PodFactsFollow.kt").readText()
        assertTrue("if (podMode) withContext(Dispatchers.IO) { runCatching { back.refresh() } }" in follow)
        assertTrue("return PodBack.row(podMode, podKept, snapshot, running)" in follow)
        val activity = File("src/main/java/com/reau/app/MainActivity.kt").readText()
        assertTrue("onAllowPodBack = podBackHost::allow," in activity)
        assertTrue("ask.ask(PodLook.podSide(projection, settings.load().tripperPodInUse()), running = projection.phase != Phase.STOPPED)" in File("src/main/java/com/reau/app/ui/PodBackHost.kt").readText())
        // The only users of the service besides the pod's screen are the pod's own side and the deleting of its motorcycle.
        val users = File("src/main/java/com/reau/app").walkTopDown().filter { it.extension == "kt" && "PodCompanionCheck" in it.readText() }.map { it.name }.toSet()
        assertEquals(setOf("AndroidPodCompanion.kt", "PodSides.kt", "PodCompanionLeave.kt"), users)
        val sides = File("src/main/java/com/reau/app/service/PodSides.kt").readText()
        assertTrue("association = { runCatching { com.reau.app.pod.PodCompanionCheck.associated(appContext) }.getOrNull() }," in sides)
        for (name in listOf("DashSession.kt", "LiveSides.kt", "ProjectionService.kt")) {
            val dash = File("src/main/java/com/reau/app").walkTopDown().firstOrNull { it.name == name }
            if (dash != null) assertFalse(name, "PodBack" in dash.readText() || "Companion" in dash.readText())
        }
    }

    @Test
    fun `the system's callbacks go to the run, and a result with no search waiting for it is said so`() {
        assertTrue("override fun onFailure(error: CharSequence?) = run.nothingFound()" in android)
        assertTrue("override fun onAssociationCreated(associationInfo: AssociationInfo) = run.created()" in android)
        assertTrue("override fun onAssociationPending(intentSender: IntentSender) = run.offered(intentSender)" in android)
        assertTrue("override fun onDeviceFound(chooserLauncher: IntentSender) = run.offered(chooserLauncher)" in android)
        assertTrue("when the system gives no service nothing is asked", "if (manager == null) return done(PodBackOutcome.FAILED)" in android)
        assertTrue("a service the phone does not announce is none", "hasSystemFeature(PackageManager.FEATURE_COMPANION_DEVICE_SETUP)" in android)
        assertTrue("val waiting = run?.takeUnless { it.finished } ?: return false" in android)
        assertTrue("a new search gives the old one up", "run?.cancel()\n        val mine = PodAssociationRun(launch, opened, done)" in android)
        assertTrue("override fun abandon() {\n        run?.cancel()" in android)
        val host = File("src/main/java/com/reau/app/ui/PodBackHost.kt").readText()
        assertTrue("if (!companion.chooserAnswered(resultCode)) scope.launch(Dispatchers.IO) { runCatching { ask.refresh() } }" in host)
        assertTrue("{ answered(it.resultCode) }" in host)
        assertTrue("the watch goes with the activity", "override fun onDestroy(owner: LifecycleOwner) = handler.removeCallbacksAndMessages(null)" in host)
        assertTrue("an answer of a search given up is read again off the main thread", "scope.launch(Dispatchers.IO) { runCatching { step() } }" in host)
    }

    @Test
    fun `the row is drawn only when it is not hidden, its button asks, and the page hands it the pod mode and the kept pod`() {
        val groups = File("src/main/java/com/reau/app/ui/PodDataGroups.kt").readText()
        assertTrue("if (back == PodBackRow.HIDDEN) null else ({ PodBackRowView(back, onAllowBack) })," in groups)
        assertTrue("enabled = row != PodBackRow.STOP_FIRST, onClick = onAllow)" in groups)
        assertTrue("if (row == PodBackRow.DONE) {" in groups)
        val screens = File("src/main/java/com/reau/app/MainScreens.kt").readText()
        assertTrue("podBack = live.state().let { podBackOf(live.activity, it) }," in screens)
        val fn = screens.substring(screens.indexOf("private fun podBackOf("))
        assertTrue("in the dash mode nothing is touched", fn.indexOf("return com.reau.app.pod.PodBackRow.HIDDEN") in 0 until fn.indexOf("podBackHost.ask"))
        assertTrue("if (!com.reau.app.ui.PodLook.podSide(state.projection, state.podInUse)) return com.reau.app.pod.PodBackRow.HIDDEN" in fn)
        assertTrue("activity.podBackHost.ask, true, state.podFacts.saved, state.projection.phase != com.reau.app.service.Phase.STOPPED)" in fn)
    }

    @Test
    fun `the manifest declares the feature as not required and asks for no permission for it`() {
        val manifest = File("src/main/AndroidManifest.xml").readText()
        assertTrue("""<uses-feature android:name="android.software.companion_device_setup" android:required="false" />""" in manifest)
        assertFalse("REQUEST_COMPANION" in manifest || "COMPANION_RUN_IN_BACKGROUND" in manifest)
    }

    @Test
    fun `the strings of the row are in the four languages`() {
        val names = listOf("pod_back_title", "pod_back_offer_sub", "pod_back_allow", "pod_back_try_again", "pod_back_retry_sub", "pod_back_not_found_sub", "pod_back_done", "pod_back_stop_first_sub", "pod_back_done_sub")
        for (dir in listOf("values", "values-pt", "values-es", "values-hi", "values-it", "values-th", "values-de", "values-fr", "values-in", "values-ko")) {
            val xml = File("src/main/res/$dir/strings.xml").readText()
            for (name in names) assertNotNull("$dir: $name", Regex("""<string name="$name">[^<]+</string>""").find(xml))
            val offer = Regex("""<string name="pod_back_offer_sub">([^<]+)</string>""").find(xml)!!.groupValues[1]
            assertTrue("$dir: two short sentences at most: $offer", offer.count { it == '.' || it == '।' } <= 2 && offer.length <= 140)
        }
        // The button's own name in each language (not Portuguese's), and Back as the rest of the app says it.
        val en = File("src/main/res/values/strings.xml").readText()
        val es = File("src/main/res/values-es/strings.xml").readText()
        val hi = File("src/main/res/values-hi/strings.xml").readText()
        for (xml in listOf(en, es, hi)) assertFalse("Ligar" in Regex("""<string name="pod_back_[a-z_]+">([^<]+)</string>""").findAll(xml).joinToString { it.value })
        assertTrue("Turn on" in Regex("""<string name="pod_back_offer_sub">([^<]+)</string>""").find(en)!!.value)
        assertTrue("Encender" in Regex("""<string name="pod_back_offer_sub">([^<]+)</string>""").find(es)!!.value)
        assertTrue("चालू करें" in Regex("""<string name="pod_back_offer_sub">([^<]+)</string>""").find(hi)!!.value)
        assertFalse("Back" in Regex("""<string name="pod_back_[a-z_]+">([^<]+)</string>""").findAll(hi).joinToString { it.value })
    }
}
