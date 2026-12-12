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
    fun `no code outside the two stores removes a key of a pairing, and only the rider's Esquecer removes the dash's`() {
        val main = File("src/main/java/com/reau/app")
        val sources = main.walkTopDown().filter { it.isFile && it.extension == "kt" }.map { it.relativeTo(main).path to it.readText() }.toList()
        // The Pod's forget() has no caller at all in this phase (the screen "Esquecer o Pod" comes with the full-screen package); the dash's has one: the rider's own "Esquecer".
        val podForgets = sources.filter { (path, text) -> path != "pod/PodStore.kt" && Regex("""[pP]odStore[^\n]*\.forget\(\)|store\.forget\(\)""").containsMatchIn(text) }.map { it.first }
        assertEquals(podForgets.toString(), emptyList<String>(), podForgets.filter { it.startsWith("settings/") || it.startsWith("ui/") || it.startsWith("service/") })
        val dashForgets = sources.filter { (path, text) -> path != "dash/DashPairing.kt" && Regex("""pairingStore\.forget\(\)|DashPairing\.open\([^)]*\)\.forget\(\)""").containsMatchIn(text) }.map { it.first }
        assertEquals(listOf("MainActivity.kt"), dashForgets)
        assertTrue("and that one is the rider's own forgetting", "private fun forgetDash(" in sources.first { it.first == "MainActivity.kt" }.second)
        // The code of the choice itself (the decisions, the question's store, the selector) holds no pairing: it cannot touch one.
        for (path in listOf("settings/PanelChoice.kt", "ui/PanelTypeUi.kt")) {
            val code = sources.first { it.first == path }.second.lines().filterNot { it.trimStart().let { l -> l.startsWith("*") || l.startsWith("//") || l.startsWith("/*") } }.joinToString("\n")
            assertFalse("$path touches a pairing", Regex("""PodStore\.|PodStore\(|DashPairing\.open|\.forget\(\)|dash_pairing|pod_link""").containsMatchIn(code))
        }
    }
}
