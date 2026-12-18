package com.reau.app.debug

import android.content.pm.PackageManager
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.core.content.ContextCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.reau.app.pod.AndroidPodTransport
import com.reau.app.pod.PodPermissions
import com.reau.app.pod.PodStore
import com.reau.app.pod.PodTransport
import com.reau.app.data.KeystoreBackedPrefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The pod's lab screen on the phone, with no radio: a transport that only counts what the buttons ask. Switch off, the screen says so and has no button; on, the buttons are there and each one
 * reaches the transport. The real transport is only built (and asked for a scan) when the Bluetooth permission is NOT granted, to see that it says no instead of crashing: with the permission
 * granted the test is skipped, so it never starts a scan.
 */
@RunWith(AndroidJUnit4::class)
class PodLabScreenTest {
    @get:Rule val compose = createComposeRule()

    private class CountingTransport : PodTransport {
        override var listener: PodTransport.Listener? = null
        override val hasKnownPod = false
        val calls = ArrayList<String>()
        override fun startScan() { calls += "scan" }
        override fun stopScan() { calls += "stop" }
        override fun connect() { calls += "connect" }
        override fun write(frame: ByteArray): Boolean { calls += "write"; return true }
        override fun disconnect() { calls += "disconnect" }
    }

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val transport = CountingTransport()
    private val store = PodStore(context.getSharedPreferences("pod_lab_test", 0))
    private val model = PodLabModel(transport, store)

    @Test
    fun withTheSwitchOffTheScreenSaysSoAndHasNoButton() {
        compose.setContent { PodLabScreen(model, PodLabEnvironment(false, emptyList(), false) {}) {} }
        compose.onNodeWithTag("pod_lab_off").assertIsDisplayed()
        assertTrue(compose.onAllNodesWithTagCount("pod_lab_scan") == 0)
    }

    @Test
    fun withTheSwitchOnTheButtonsReachTheTransport() {
        compose.setContent { PodLabScreen(model, PodLabEnvironment(true, emptyList(), false) {}) {} }
        for (tag in listOf("pod_lab_scan", "pod_lab_connect", "pod_lab_send_ping", "pod_lab_send_test", "pod_lab_disconnect")) {
            compose.onNodeWithTag(tag).performScrollTo().performClick()
        }
        assertEquals(listOf("scan", "connect", "write", "write", "stop", "disconnect"), transport.calls)
    }

    @Test
    fun aMissingPermissionShowsItsButton() {
        var asked = 0
        compose.setContent { PodLabScreen(model, PodLabEnvironment(true, listOf(PodPermissions.SCAN), true) { asked++ }) {} }
        compose.onNodeWithTag("pod_lab_location").assertIsDisplayed()
        compose.onNodeWithTag("pod_lab_allow").performScrollTo().performClick()
        assertEquals(1, asked)
    }

    @Test
    fun theRealTransportWithoutThePermissionSaysNoAndDoesNotCrash() {
        assumeTrue(
            "the permission is granted: a scan would be real",
            PodPermissions.missing(android.os.Build.VERSION.SDK_INT) { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }.isNotEmpty(),
        )
        val notes = ArrayList<String>()
        val link = AndroidPodTransport(context, PodStore(KeystoreBackedPrefs.open(context, "pod_lab_test_keystore")), note = { notes += it })
        link.startScan()
        link.connect()
        assertFalse(link.write(ByteArray(20)))
        link.disconnect()
        // The calls are posted to the main thread: what they said is read after the thread has done them, not while it still may.
        InstrumentationRegistry.getInstrumentation().runOnMainSync {}
        assertTrue(notes.toString(), notes.any { "permission is missing" in it })
    }

    private fun androidx.compose.ui.test.junit4.ComposeContentTestRule.onAllNodesWithTagCount(tag: String): Int =
        onAllNodes(androidx.compose.ui.test.hasTestTag(tag)).fetchSemanticsNodes().size
}
