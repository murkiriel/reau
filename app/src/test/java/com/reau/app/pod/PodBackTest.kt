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
        var finish: ((PodBackOutcome) -> Unit)? = null
        override val supported: Boolean get() = supported0
        override fun associated(): Boolean = associated0.also { reads++ }
        override fun associate(done: (PodBackOutcome) -> Unit) {
            asked++
            finish = done
        }
    }

    private class Memory(override var refused: Boolean = false) : PodBackMemory

    private val said = mutableListOf<String>()
    private val port = FakePort()
    private val memory = Memory()
    private val ask = PodBackAsk(port, memory) { said += it }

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
        assertTrue("a screen opened later reads the refusal from the memory", PodBackAsk(port, memory) {}.also { it.refresh() }.snapshot.value.refused)
        assertTrue(ask.ask(true))
        assertEquals(2, port.asked)
    }

    @Test
    fun `a search that found nothing is no refusal and is told, and a new tap clears the telling`() {
        ask.refresh()
        ask.ask(true)
        port.finish!!(PodBackOutcome.NOT_FOUND)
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
        assertTrue("manager.associate(PodCompanionCheck.request(), context.mainExecutor, Callback33())" in android)
        assertTrue("manager.associate(PodCompanionCheck.request(), Callback(), Handler(Looper.getMainLooper()))" in android)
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
        val activity = File("src/main/java/com/reau/app/MainActivity.kt").readText()
        assertTrue("onAllowPodBack = podBackHost::allow," in activity)
        assertTrue("ask.ask(settings.load().tripperPodInUse())" in File("src/main/java/com/reau/app/ui/PodBackHost.kt").readText())
        // The only user of the service besides the pod's screen is the pod's own side.
        val users = File("src/main/java/com/reau/app").walkTopDown().filter { it.extension == "kt" && "PodCompanionCheck" in it.readText() }.map { it.name }.toSet()
        assertEquals(setOf("AndroidPodCompanion.kt", "PodSides.kt"), users)
        val sides = File("src/main/java/com/reau/app/service/PodSides.kt").readText()
        assertTrue("association = { runCatching { com.reau.app.pod.PodCompanionCheck.associated(appContext) }.getOrNull() }," in sides)
        for (name in listOf("DashSession.kt", "LiveSides.kt", "ProjectionService.kt")) {
            val dash = File("src/main/java/com/reau/app").walkTopDown().firstOrNull { it.name == name }
            if (dash != null) assertFalse(name, "PodBack" in dash.readText() || "Companion" in dash.readText())
        }
    }

    @Test
    fun `how the window ended is read as made when the rider confirmed, refused when it was closed, and a search with nothing is not found`() {
        assertTrue("fun chooserAnswered(resultCode: Int) = finish(if (resultCode == Activity.RESULT_OK) PodBackOutcome.CREATED else PodBackOutcome.REFUSED)" in android)
        assertTrue("override fun onFailure(error: CharSequence?) = finish(PodBackOutcome.NOT_FOUND)" in android)
        assertTrue("override fun onAssociationCreated(associationInfo: AssociationInfo) = finish(PodBackOutcome.CREATED)" in android)
        assertTrue("the window is started once whichever name the system calls", "if (launched) return" in android)
        assertTrue("launched = false\n        try {" in android)
        assertTrue("when the system gives no service nothing is asked", "if (manager == null) return done(PodBackOutcome.FAILED)" in android)
        assertTrue("a service the phone does not announce is none", "hasSystemFeature(PackageManager.FEATURE_COMPANION_DEVICE_SETUP)" in android)
    }

    @Test
    fun `the row is drawn only when it is not hidden, its button asks, and the page hands it the pod mode and the kept pod`() {
        val groups = File("src/main/java/com/reau/app/ui/PodDataGroups.kt").readText()
        assertTrue("if (back == PodBackRow.HIDDEN) null else ({ PodBackRowView(back, onAllowBack) })," in groups)
        assertTrue("RowAction(label, \"pod_back_allow\", onClick = onAllow)" in groups)
        assertTrue("if (row == PodBackRow.DONE) {" in groups)
        val screens = File("src/main/java/com/reau/app/MainScreens.kt").readText()
        assertTrue(
            "podBack = live.state().let { podBackOf(live.activity, it) }," in screens,
        )
        assertTrue(
            "com.reau.app.ui.rememberPodBack(activity.podBackHost.ask, com.reau.app.ui.PodLook.podSide(state.projection, state.podInUse), state.podFacts.saved)" in screens,
        )
    }

    @Test
    fun `the manifest declares the feature as not required and asks for no permission for it`() {
        val manifest = File("src/main/AndroidManifest.xml").readText()
        assertTrue("""<uses-feature android:name="android.software.companion_device_setup" android:required="false" />""" in manifest)
        assertFalse("REQUEST_COMPANION" in manifest || "COMPANION_RUN_IN_BACKGROUND" in manifest)
    }

    @Test
    fun `the strings of the row are in the four languages`() {
        val names = listOf("pod_back_title", "pod_back_offer_sub", "pod_back_allow", "pod_back_try_again", "pod_back_retry_sub", "pod_back_not_found_sub", "pod_back_done", "pod_back_done_sub")
        for (dir in listOf("values", "values-pt", "values-es", "values-hi")) {
            val xml = File("src/main/res/$dir/strings.xml").readText()
            for (name in names) assertNotNull("$dir: $name", Regex("""<string name="$name">[^<]+</string>""").find(xml))
        }
    }
}
