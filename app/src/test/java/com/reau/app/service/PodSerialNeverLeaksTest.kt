package com.reau.app.service

import com.reau.app.data.RideDiagnostics
import com.reau.app.pod.PodBottom
import com.reau.app.pod.PodDistance
import com.reau.app.pod.PodReadings
import com.reau.app.pod.PodRig
import com.reau.app.pod.PodScreen
import com.reau.app.pod.PodUnit
import com.reau.app.util.DiagnosticsExport
import java.io.File
import java.util.zip.ZipFile
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * The pod's serial number is for the rider's screen alone (the owner's request of 11/12/2026): never in the ride log, never in "Compartilhar registros". A whole run with a pod that says a known serial is
 * written through the real log and zipped as the share does (with no masking at all), and the zip is read back; and the source of the app is read for every place that touches the serial.
 */
class PodSerialNeverLeaksTest {
    @get:Rule val tmp = TemporaryFolder()
    private val serial = "ZQ7K4XW9P"
    private lateinit var diag: File

    @Before
    fun setUp() {
        diag = tmp.newFolder("diag")
        RideDiagnostics.testOnlyUseDir(diag, today = { "20261213" })
    }

    @After
    fun tearDown() = RideDiagnostics.testOnlyReset()

    private fun nav() = PodScreen.Nav(0x14, PodDistance(300, PodUnit.METERS), 0, false, 0xFF, PodBottom.None)

    /** A run as the pod mode's sides make it: the session's and the events' lines both go to the ride log under "pod", as [PodSides] does. */
    private fun runWithPodThatSays(serial: String, readings: PodReadings): PodRig {
        val rig = PodRig(paired = false)
        rig.pod.serial = serial
        val events = PodSideEvents({}, com.reau.app.pod.PodPinDesk(), rig.session::submitPin, {}, {}, { RideDiagnostics.log("pod", it.removePrefix("pod: ")) }, rig.clock::read, { rig.session.failure }, readings)
        rig.session.events = events
        events.reset()
        assertTrue(rig.connect(pin = "123456"))
        rig.session.show(nav())
        rig.run(5_000)
        rig.session.setCallRinging(true)
        rig.run(3_000)
        rig.session.setCallRinging(false)
        rig.session.stop()
        rig.run(1_000)
        rig.log.forEach { RideDiagnostics.log("pod", it.removePrefix("pod: ")) }
        RideDiagnostics.log("pod", events.summary(frames = 9).removePrefix("pod: "))
        RideDiagnostics.logAndWait("pod", "end of the run", timeoutMs = 20_000)
        return rig
    }

    private fun zipTexts(zip: File): List<String> = ZipFile(zip).use { zf ->
        zf.entries().asSequence().flatMap { sequenceOf(it.name, zf.getInputStream(it).readBytes().toString(Charsets.UTF_8)) }.toList()
    }

    @Test
    fun `a whole run with a pod that says its serial leaves it out of the log file and out of the shared zip, with no mask at all`() {
        RideDiagnostics.startProcess("app")
        val readings = PodReadings()
        runWithPodThatSays(serial, readings)

        // The run is not empty: the pod's lines are there, and the screen has the serial it came for.
        assertEquals(serial, readings.state.value.serial)
        val log = diag.listFiles()!!.filter { it.isFile }.joinToString("\n") { it.readText() }
        assertTrue(log, "pod: ready" in log && "the pod's version is" in log && "summary: ready" in log)
        assertFalse("the serial is in the log file", serial in log)
        assertFalse("not even that it came", log.lowercase().contains("serial"))

        val out = tmp.newFolder("out")
        val zip = checkNotNull(DiagnosticsExport.export(listOf("" to diag), out, freeBytes = { Long.MAX_VALUE }, extras = DiagnosticsExport.ExportExtras()))
        val texts = zipTexts(zip)
        assertTrue("the zip holds the log", texts.any { "pod: ready" in it })
        assertTrue("the serial is in the shared zip", texts.none { serial in it })
    }

    @Test
    fun `the serial is not in the session's lines, nor is the one a later answer brings`() {
        val readings = PodReadings()
        val rig = runWithPodThatSays(serial, readings)
        assertTrue(rig.log.isNotEmpty())
        assertTrue(rig.log.none { serial in it })
        rig.pod.serial = "$serial-B"
        rig.session.show(nav())
        rig.run(500)
        assertTrue(rig.log.none { serial in it })
    }

    @Test
    fun `the second lock, the export's own path for secrets, hides the serial if a line ever said it, and does not touch a log that does not have it`() {
        RideDiagnostics.startProcess("app")
        RideDiagnostics.logAndWait("pod", "a line that says $serial by mistake", timeoutMs = 20_000)
        val out = tmp.newFolder("out")
        val bare = checkNotNull(DiagnosticsExport.export(listOf("" to diag), out, freeBytes = { Long.MAX_VALUE }, extras = DiagnosticsExport.ExportExtras()))
        assertTrue("without the mask the mistake would show", zipTexts(bare).any { serial in it })
        val masked = checkNotNull(
            DiagnosticsExport.export(listOf("" to diag), out, freeBytes = { Long.MAX_VALUE }, extras = DiagnosticsExport.ExportExtras().withSecrets(listOf("", serial))),
        )
        assertTrue("with the mask it does not", zipTexts(masked).none { serial in it })
        val source = File("src/main/java/com/reau/app/util/DiagnosticsExport.kt").readText()
        assertTrue("the share passes the pod's serial to the mask", "ExportExtras(reportHeader(app), listOf(dashName)).withSecrets(listOf(podSerial))" in source)
        assertTrue(source, "val podSerial = com.reau.app.pod.PodReadings.shared.state.value.serial.orEmpty()" in source)
    }

    @Test
    fun `the code that touches the serial is a short list of files, and none of those lines writes it anywhere`() {
        val root = File("src/main/java/com/reau/app")
        val touch = Regex("""(?i)\b(podSerial|setSerial|onSerial)\b|PodReply\.Serial|\.serial\b|facts\.serial""")
        val sayingIt = Regex("""\$\{?[\w.?!]*[sS]erial""")
        val files = HashMap<String, List<String>>()
        for (file in root.walkTopDown().filter { it.isFile && it.extension == "kt" }) {
            val code = file.readLines().filterNot { it.trimStart().let { l -> l.startsWith("*") || l.startsWith("/**") || l.startsWith("//") } }
            val lines = code.filter { touch.containsMatchIn(it) }
            if (lines.isNotEmpty()) files[file.relativeTo(root).path] = lines
            assertFalse("${file.name}: the serial in a string template", code.any { sayingIt.containsMatchIn(it) })
        }
        assertEquals(
            setOf(
                "pod/PodProtocol.kt", "pod/PodSession.kt", "pod/PodReadings.kt", "service/PodSideEvents.kt", "ui/PodDataGroups.kt", "util/DiagnosticsExport.kt",
                // The book of the motorcycles, encrypted, which tells one Pod from another.
                "service/PodForgetAction.kt", "bikes/BikeRides.kt", "bikes/BikeSteps.kt",
                // The deleting of a motorcycle, which compares it, to forget what that Pod said.
                "bikes/BikeErase.kt",
            ),
            files.keys,
        )
        val writers = Regex("""(?i)\b(log|note|logAndWait|println|print|Log\.\w|Timber|writeText|append|putString|edit)\b""")
        for ((name, lines) in files) for (line in lines) {
            // The one place that builds a text from it is the data class's own toString, which says "hidden".
            if ("override fun toString" in line) continue
            assertFalse("$name writes the serial: $line", writers.containsMatchIn(line))
        }
    }

    @Test
    fun `the serial reply and the facts hide it in any text made of them`() {
        assertEquals("Serial(hidden)", com.reau.app.pod.PodReply.Serial(serial).toString())
        assertFalse(serial in listOf(com.reau.app.pod.PodReply.Serial(serial)).toString())
        val parsed = com.reau.app.pod.PodProtocol.parse(com.reau.app.pod.PodProtocol.seal(byteArrayOf(0x30) + serial.toByteArray()))
        assertEquals(com.reau.app.pod.PodReply.Serial(serial), parsed)
        assertFalse(serial in parsed.toString())
    }

    @Test
    fun `the serial is never in a saved state, a preference or an intent`() {
        val ui = File("src/main/java/com/reau/app/ui/PodDataGroups.kt").readText()
        assertFalse("the dialog's state is a flag, not the serial", Regex("""rememberSaveable[^\n]*serial""", RegexOption.IGNORE_CASE).containsMatchIn(ui))
        for (name in listOf("pod/PodStore.kt", "pod/PodForget.kt", "service/PodSides.kt", "service/PodSideEvents.kt")) {
            val text = File("src/main/java/com/reau/app/$name").readLines().filterNot { it.trimStart().startsWith("*") || it.trimStart().startsWith("//") }
            // PodSideEvents hands it to the readings; the store and the sides never read it.
            if (name != "service/PodSideEvents.kt") assertFalse(name, text.any { Regex("""(?i)serial""").containsMatchIn(it) })
        }
    }

    private fun codeLines(file: File) = file.readLines().filterNot { it.trimStart().let { l -> l.startsWith("*") || l.startsWith("/**") || l.startsWith("//") } }

    private fun mainFiles(): List<Pair<String, List<String>>> {
        val root = File("src/main/java/com/reau/app")
        return root.walkTopDown().filter { it.isFile && it.extension == "kt" }.map { it.relativeTo(root).path to codeLines(it) }.toList()
    }

    @Test
    fun `the pod's facts and readings are used only by the pod's own screens, the activity and the few that wire them, and none of them writes them anywhere`() {
        val uses = Regex("""\b(PodFacts|podFacts|PodReadings)\b""")
        val outside = mainFiles().filter { (name, lines) -> lines.any { uses.containsMatchIn(it) } && !name.startsWith("ui/") && !name.startsWith("pod/") && name != "MainActivity.kt" }
        assertEquals(
            "the screens' route, the sides that hand the readings over, the export's second lock, the forgetting, the book of the motorcycles (encrypted) and what lets the answers of the Pod before go",
            setOf(
                "MainScreens.kt", "service/PodSides.kt", "service/PodSideEvents.kt", "service/PodForgetAction.kt", "util/DiagnosticsExport.kt",
                "bikes/BikeWatch.kt", "bikes/BikeSteps.kt", "bikes/BikeLinks.kt", "bikes/BikeErase.kt",
            ),
            outside.map { it.first }.toSet(),
        )
        val sink = Regex("""(?i)\b(log|note|logAndWait|println|print|Log\.\w|Timber|writeText|append|putString|putExtra|edit)\b""")
        for ((name, lines) in mainFiles()) for (line in lines) {
            if (uses.containsMatchIn(line) && !line.contains("override fun toString") && !line.contains("fun ") && !line.contains("PodSideEvents(") && !line.contains("PodForget.forget(")) assertFalse("$name writes the facts: $line", sink.containsMatchIn(line))
        }
    }

    @Test
    fun `no Intent extra, Bundle, saved state or Parcelable in the app holds the serial, the facts or the readings`() {
        val carrier = Regex("""(?i)putExtra|putString|putParcelable|putSerializable|Bundle|onSaveInstanceState|rememberSaveable|\bSaver\b|Parcelable|Parcelize|Serializable|SavedState|mapSaver|listSaver""")
        val secret = Regex("""(?i)serial|\bPodFacts\b|\bpodFacts\b|\bPodReadings\b""")
        for ((name, lines) in mainFiles()) {
            for (line in lines) {
                // The dash's refusal counter and the card's wallpaper parameters have a "serialized" and a "refusalSerial": not the pod's.
                val clean = line.replace(Regex("""(?i)serializ\w*|refusalSerial|\bserial\b\s*(:|=)\s*(\+\+|Int)""") , "")
                if (carrier.containsMatchIn(clean) && secret.containsMatchIn(clean)) assertFalse("$name: $line", true)
            }
            // What a file saves in onSaveInstanceState (its body, to the closing brace) never names the facts, whatever else the file names.
            val text = lines.joinToString("\n")
            if ("onSaveInstanceState" in text) {
                val body = text.substringAfter("onSaveInstanceState").substringBefore("\n    }\n")
                assertFalse("$name saves the pod's facts: $body", secret.containsMatchIn(body))
            }
            assertFalse("$name is a Parcelize next to the pod's facts", "Parcelize" in text && secret.containsMatchIn(text))
        }
    }

    @Test
    fun `the facts, the readings, the reply and the screen's state are never Parcelable or Serializable`() {
        val types = listOf(
            com.reau.app.pod.PodFacts::class.java, com.reau.app.pod.PodReadings::class.java, com.reau.app.pod.PodReply.Serial::class.java,
            com.reau.app.ui.MainUiState::class.java,
        )
        for (type in types) {
            var c: Class<*>? = type
            while (c != null) {
                for (i in c.interfaces) {
                    assertFalse("${type.simpleName} is ${i.name}", i.name.endsWith("Parcelable") || i.name == "java.io.Serializable")
                }
                c = c.superclass
            }
            assertFalse(type.simpleName, java.io.Serializable::class.java.isAssignableFrom(type))
        }
    }

    @Test
    fun `the export's second lock hides a serial of any length, even one shorter than a name`() {
        assertEquals("a <serial> b", com.reau.app.util.LogMask.hideSecrets("a Q7 b", listOf("Q7")))
        assertEquals("x<serial>y", com.reau.app.util.LogMask.hideSecrets("xZQ7K4XW9Py", listOf(serial)))
        assertEquals("keeps the rest", com.reau.app.util.LogMask.hideSecrets("keeps the rest", listOf("")))
        // The networks' names keep their own rule: a name of fewer than 3 characters is not hidden by the names' path.
        assertEquals("a Q7 b", com.reau.app.util.LogMask.mask("a Q7 b", listOf("Q7")))
        RideDiagnostics.startProcess("app")
        RideDiagnostics.logAndWait("pod", "short serial Q7 in a line", timeoutMs = 20_000)
        val out = tmp.newFolder("out")
        val zip = checkNotNull(
            DiagnosticsExport.export(listOf("" to diag), out, freeBytes = { Long.MAX_VALUE }, extras = DiagnosticsExport.ExportExtras().withSecrets(listOf("Q7"))),
        )
        val texts = zipTexts(zip)
        assertTrue(texts.any { "short serial <serial> in a line" in it })
        assertTrue(texts.none { "Q7" in it })
    }
}
