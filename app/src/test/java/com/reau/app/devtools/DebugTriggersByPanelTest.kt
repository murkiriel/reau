package com.reau.app.devtools

import com.reau.app.R
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The debug tools by panel (the owner's decision of 11/12/2026): in the dash mode every button it always had, in the pod mode no button that is only the dash's ("dash stuck", "dash gone, projection stopped", the
 * dash arrows' test). "Simulate failures" stays in both: its two failures are Android Auto's. The pod's own tests came on 13/12/2026: the Pod's four cases in "Test the warnings" and in "Simulate failures", and the Pod's arrow test in the place of the dash's.
 */
class DebugTriggersByPanelTest {
    private val code = File("src/debug/java/com/reau/app/devtools/DebugTriggers.kt").readText()

    @Test
    fun `the dash mode has the four warnings it always had, in order`() {
        assertEquals(listOf("debug_fire_dash_stuck", "debug_fire_phone_hot", "debug_fire_no_dash", "debug_alert_channel"), DebugTriggers.warningTags(pod = false))
    }

    @Test
    fun `the pod mode has the Pod's four cases, the phone hot warning and the alerts channel, and not the dash's two`() {
        assertEquals(
            listOf("debug_fire_pod_lost", "debug_fire_pod_pin_refused", "debug_fire_pod_pin_timeout", "debug_fire_pod_not_found", "debug_fire_phone_hot", "debug_alert_channel"),
            DebugTriggers.warningTags(pod = true),
        )
    }

    @Test
    fun `the failures are Android Auto's two in both modes, and the Pod's four only in the pod mode`() {
        assertEquals(listOf("debug_fault_decoder", "debug_fault_focus"), DebugTriggers.faultTags(pod = false))
        assertEquals(
            listOf("debug_fault_decoder", "debug_fault_focus", "debug_fault_pod_lost", "debug_fault_pod_pin_refused", "debug_fault_pod_pin_timeout", "debug_fault_pod_not_found"),
            DebugTriggers.faultTags(pod = true),
        )
        assertEquals(
            listOf("PIN_REFUSED", "PIN_TIMEOUT", "NOT_FOUND", "LOST").sorted(),
            DebugTriggers.PodCase.entries.map { it.fault.name }.sorted(),
        )
    }

    @Test
    fun `the dash arrows' test is the dash's and the Pod's arrow test is the Pod's`() {
        assertTrue(DebugTriggers.arrowTestShown(pod = false))
        assertFalse(DebugTriggers.arrowTestShown(pod = true))
        assertTrue(code.contains("if (arrowTestShown(pod)) { { ArrowTestRow() } } else null,"))
        assertFalse(DebugTriggers.podArrowTestShown(pod = false))
        assertTrue(DebugTriggers.podArrowTestShown(pod = true))
        assertTrue(code.contains("if (podArrowTestShown(pod)) { { PodArrowTestRow() } } else null,"))
    }

    @Test
    fun `the rows are built from the lists, every button of a list is wired to its notice, and the faults have no mode`() {
        for (tag in DebugTriggers.warningTags(pod = false)) assertTrue(tag, code.contains("\"$tag\""))
        assertTrue(code.contains("val buttons = warningTags(pod).map { tag ->"))
        assertTrue(code.contains("val buttons = faultTags(pod).map { tag ->"))
        assertTrue(code.contains("\"debug_fire_dash_stuck\" -> button(R.string.debug_warn_dash_stuck, tag) { fire(context, \"dash stuck\") }"))
        assertTrue(code.contains("\"debug_fire_phone_hot\" -> button(R.string.debug_warn_phone_hot, tag) { fire(context, \"phone hot\") }"))
        assertTrue(code.contains("\"debug_fire_no_dash\" -> button(R.string.debug_warn_no_dash, tag) { fire(context, \"no dash stop\") }"))
        // The failures are Android Auto's: both buttons are drawn whatever the mode (the Pod's four are added by their own list, only in the pod mode).
        assertTrue(code.contains("\"debug_fault_decoder\" -> button(R.string.debug_fault_decoder, tag) { arm(Fault.DECODER_STALL) }"))
        assertTrue(code.contains("\"debug_fault_focus\" -> button(R.string.debug_fault_keyframe, tag) { arm(Fault.FOCUS_CYCLE) }"))
        assertTrue(code.contains("if (pod) PodCase.entries.map { \"debug_fault_\${it.tag}\" } else emptyList()"))
    }

    @Test
    fun `the Pod's cases post the app's own alert, and the lost one says its phrase`() {
        assertTrue(code.contains("ProjectionNotification.showAlert(context, ID_POD_CASE, case.title, case.text)"))
        assertTrue(code.contains("if (case == PodCase.LOST) RiderVoice.speak(VoiceCue.POD_LOST)"))
        // The words are the ones the screen and the notification already use for each state (no new text of the app in the debug tool).
        assertEquals(
            listOf("pod lost", "pod pin refused", "pod pin timeout", "pod not found"),
            DebugTriggers.PodCase.entries.map { it.fireName },
        )
        assertEquals(
            listOf(R.string.notif_text_pod_lost, R.string.sub_pod_pin_refused, R.string.sub_pod_pin_timeout, R.string.sub_pod_not_found),
            DebugTriggers.PodCase.entries.map { it.text },
        )
        assertEquals(R.string.notif_title_pod_lost, DebugTriggers.PodCase.LOST.title)
        assertEquals(R.string.notif_title_pod_gave_up, DebugTriggers.PodCase.NOT_FOUND.title)
        // Every case has its own button in the warnings and in the failures, with its tag.
        assertEquals(DebugTriggers.PodCase.entries.size, DebugTriggers.PodCase.entries.map { it.tag }.toSet().size)
    }

    @Test
    fun `the release build's rows take the mode too and draw none`() {
        val release = File("src/release/java/com/reau/app/devtools/DebugTriggers.kt").readText()
        assertTrue(release.contains("fun rows(@Suppress(\"UNUSED_PARAMETER\") pod: Boolean = false): List<@Composable () -> Unit> = emptyList()"))
    }
}
