package com.reau.app.settings

import com.reau.app.dash.DashPairing
import com.reau.app.data.KeystoreBackedPrefsTest.FakePrefs
import com.reau.app.pod.PodStore
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The two pairings stay saved at the same time (the owner's request of 11/12/2026: he has two motorcycles and alternates): changing the panel's type, asking the question, answering it, forgetting one panel
 * or pairing the other never writes, removes or resets what is kept of the other. The dash's name, password and Wi-Fi join are in [DashPairing], the Pod's address and PIN in [PodStore], the type in the settings:
 * three files, and nothing that changes one touches the others.
 */
class PanelPairingsKeptTest {
    private fun address(last: Int) = listOf(0xA0, 0xB0, 0xC0, 0xD0, 0xE0, last).joinToString(":") { "%02X".format(it) }
    private val podAddress = address(1)
    private val dashFile = FakePrefs()
    private val podFile = FakePrefs()
    private val settingsFile = FakePrefs()
    private val questionFile = FakePrefs()
    private val dashPairing = DashPairing(dashFile).apply {
        ssid = "RE_TEST_000000"
        password = "secret-pass"
        joinedSsid = "RE_TEST_000000"
    }
    private val podStore = PodStore(podFile).apply {
        remember(podAddress)
        markPaired()
    }

    private fun snapshot(prefs: FakePrefs) = LinkedHashMap(prefs.map)

    @Test
    fun `going back and forth between the two types, many times, leaves both pairings as they were`() {
        val dashBefore = snapshot(dashFile)
        val podBefore = snapshot(podFile)
        val question = PanelQuestionStore(questionFile)
        question.look(PanelChoice.Install(false, false, false), debugBuild = true)
        repeat(3) {
            for (type in listOf(PanelType.POD, PanelType.DASH)) {
                val store = SettingsStore(settingsFile)
                store.save(PanelChoice.withType(store.load(), type))
                question.answered()
                assertEquals(type, PanelChoice.typeOf(SettingsStore(settingsFile).load()))
                assertEquals("after $type, the dash's file", dashBefore, snapshot(dashFile))
                assertEquals("after $type, the Pod's file", podBefore, snapshot(podFile))
            }
        }
        assertEquals("RE_TEST_000000", dashPairing.ssid)
        assertEquals("secret-pass", dashPairing.password)
        assertEquals("RE_TEST_000000", dashPairing.joinedSsid)
        assertEquals(podAddress, podStore.address)
        assertTrue("the Pod still took the PIN: the next connection resumes, it does not ask again", podStore.paired)
    }

    @Test
    fun `a save of the settings writes none of the keys of either pairing, and the pairings write none of the settings'`() {
        SettingsStore(settingsFile).save(PanelChoice.withType(REauSettings(), PanelType.POD))
        val settingsKeys = settingsFile.map.keys
        val pairingKeys = dashFile.map.keys + podFile.map.keys
        assertTrue(pairingKeys.toString(), pairingKeys.isNotEmpty())
        assertTrue("the settings hold no pairing key: ${settingsKeys.intersect(pairingKeys)}", settingsKeys.intersect(pairingKeys).isEmpty())
        assertTrue("the question's file holds only the question", PanelQuestionStore(questionFile).run { answered(); questionFile.map.keys } == setOf("question"))
        assertFalse(settingsKeys.any { it.contains("ssid") || it.contains("address") || it.contains("pod_link") })
    }

    @Test
    fun `forgetting the dash does not forget the Pod, and forgetting the Pod does not forget the dash`() {
        val podBefore = snapshot(podFile)
        dashPairing.forget()
        assertEquals("", dashPairing.ssid)
        assertEquals(podBefore, snapshot(podFile))
        assertEquals(podAddress, podStore.address)
        assertTrue(podStore.paired)

        dashPairing.ssid = "RE_TEST_000000"
        val dashBefore = snapshot(dashFile)
        podStore.forget()
        assertEquals(null, podStore.address)
        assertEquals(dashBefore, snapshot(dashFile))
        assertEquals("RE_TEST_000000", dashPairing.ssid)
    }

    @Test
    fun `pairing a Pod, or finding another one, leaves the dash's pairing alone`() {
        val dashBefore = snapshot(dashFile)
        podStore.remember(address(2))
        podStore.markPaired()
        assertEquals(dashBefore, snapshot(dashFile))
        assertEquals("RE_TEST_000000", dashPairing.ssid)
    }

    @Test
    fun `the three files are different files, and the ones that hold pairings are not the settings' nor the question's`() {
        val pod = File("src/main/java/com/reau/app/pod/PodStore.kt").readText()
        val dash = File("src/main/java/com/reau/app/dash/DashPairing.kt").readText()
        assertTrue("private const val FILE = \"pod_link\"" in pod)
        assertTrue("private const val FILE = \"dash_pairing\"" in dash)
        assertEquals("every file has a name of its own", 5, setOf("pod_link", "dash_pairing", SettingsStore.FILE, PanelQuestionStore.FILE, HomeCardsStore.FILE).size)
    }

    @Test
    fun `no code but the rider's own Esquecer, the Pod's lab and the stores themselves calls forget on a pairing`() {
        val roots = listOf(File("src/main/java/com/reau/app"), File("src/debug/java/com/reau/app"))
        val sources = roots.flatMap { root -> root.walkTopDown().filter { it.isFile && it.extension == "kt" }.map { it.name to it.readText() }.toList() }
        fun code(text: String) = text.lines().filterNot { it.trimStart().let { l -> l.startsWith("*") || l.startsWith("//") || l.startsWith("/*") } }.joinToString("\n")
        // Any file that holds one of the two stores (it names the type) is looked at by the receiver of each forget(): only these are known. A new caller on anything else fails here.
        val holders = sources.filter { (name, text) -> name != "PodStore.kt" && name != "DashPairing.kt" && Regex("""\b(PodStore|DashPairing)\b""").containsMatchIn(code(text)) }
        val receivers = holders.associate { (name, text) -> name to Regex("""(\w+)\.forget\(\)""").findAll(code(text)).map { it.groupValues[1] }.toList().sorted() }.filterValues { it.isNotEmpty() }
        // MainActivity: the rider's own Esquecer (forgetDash). PodForget: the rider's own "Esquecer o Pod" (the store it is given, with nothing of the dash). The lab: its own button. LiveSides: three clocks of the dash's video that have nothing to do with the pairing.
        assertEquals(receivers.toString(), mapOf("MainActivity.kt" to listOf("pairingStore"), "PodLabModel.kt" to listOf("store"), "LiveSides.kt" to listOf("clock", "focusReturn", "marks"), "PodForget.kt" to listOf("store")).toSortedMap(), receivers.toSortedMap())
        // And by the receiver's name, whatever the file says of types: a call on a pairing or on a pod's store, or on an opened store.
        val byName = sources.filter { (name, text) -> name != "PodStore.kt" && name != "DashPairing.kt" && Regex("""(?i)\b(pairing\w*|pod\w*)\.forget\(\)|(?:PodStore|DashPairing)\.open\([^)]*\)\.forget\(\)""").containsMatchIn(code(text)) }.map { it.first }.sorted()
        assertEquals(byName.toString(), listOf("MainActivity.kt"), byName)
        // The two that may call it on a pairing: once each.
        for ((name, text) in sources.filter { it.first in setOf("MainActivity.kt", "PodLabModel.kt") }) {
            assertEquals(name, 1, Regex("""(?:pairingStore|store)\.forget\(\)""").findAll(code(text)).count())
        }
        val activity = sources.first { it.first == "MainActivity.kt" }.second
        assertTrue("MainActivity's call is inside forgetDash", activity.substringAfter("private fun forgetDash(").substringBefore("\n}\n").contains("pairingStore.forget()"))
        val lab = sources.first { it.first == "PodLabModel.kt" }.second
        assertTrue("the lab's call is the model's own forget", lab.substringAfter("fun forget(").substringBefore("\n    }\n").contains("store.forget()"))
        // The code of the choice itself (the decisions, the question's store, the selector) holds no pairing: it cannot touch one.
        for (name in listOf("PanelChoice.kt", "PanelTypeUi.kt", "PanelAsk.kt")) {
            val c = code(sources.first { it.first == name }.second)
            assertFalse("$name touches a pairing's removal", Regex("""PodStore\.|PodStore\(|\.forget\(\)|dash_pairing|pod_link""").containsMatchIn(c))
        }
    }
}
