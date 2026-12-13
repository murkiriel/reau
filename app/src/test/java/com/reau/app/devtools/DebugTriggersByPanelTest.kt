package com.reau.app.devtools

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The debug tools by panel (the owner's decision of 11/12/2026): in the dash mode every button it always had, in the pod mode no button that is only the dash's ("dash stuck", "dash gone, projection stopped", the
 * dash arrows' test). "Simulate failures" stays in both: its two failures are Android Auto's. The pod's own tests ("Test the Pod's arrows", the pod's warnings) are not here yet.
 */
class DebugTriggersByPanelTest {
    private val code = File("src/debug/java/com/reau/app/devtools/DebugTriggers.kt").readText()

    @Test
    fun `the dash mode has the four warnings it always had, in order`() {
        assertEquals(listOf("debug_fire_dash_stuck", "debug_fire_phone_hot", "debug_fire_no_dash", "debug_alert_channel"), DebugTriggers.warningTags(pod = false))
    }

    @Test
    fun `the pod mode keeps the phone hot warning and the alerts channel, and not the dash's two`() {
        assertEquals(listOf("debug_fire_phone_hot", "debug_alert_channel"), DebugTriggers.warningTags(pod = true))
    }

    @Test
    fun `the dash arrows' test is the dash's`() {
        assertTrue(DebugTriggers.arrowTestShown(pod = false))
        assertFalse(DebugTriggers.arrowTestShown(pod = true))
        assertTrue(code.contains("if (arrowTestShown(pod)) { { ArrowTestRow() } } else null,"))
    }

    @Test
    fun `the rows are built from the lists, every button of a list is wired to its notice, and the faults have no mode`() {
        for (tag in DebugTriggers.warningTags(pod = false)) assertTrue(tag, code.contains("\"$tag\""))
        assertTrue(code.contains("val buttons = warningTags(pod).map { tag ->"))
        assertTrue(code.contains("\"debug_fire_dash_stuck\" -> button(R.string.debug_warn_dash_stuck, tag) { fire(context, \"dash stuck\") }"))
        assertTrue(code.contains("\"debug_fire_phone_hot\" -> button(R.string.debug_warn_phone_hot, tag) { fire(context, \"phone hot\") }"))
        assertTrue(code.contains("\"debug_fire_no_dash\" -> button(R.string.debug_warn_no_dash, tag) { fire(context, \"no dash stop\") }"))
        // The failures are Android Auto's: both buttons are drawn whatever the mode.
        val faults = code.substringAfter("stringResource(R.string.debug_fault_title)").substringBefore("tag = \"debug_fault\"")
        assertTrue(faults.contains("debug_fault_decoder") && faults.contains("debug_fault_focus"))
        assertFalse(faults.contains("pod"))
    }

    @Test
    fun `the release build's rows take the mode too and draw none`() {
        val release = File("src/release/java/com/reau/app/devtools/DebugTriggers.kt").readText()
        assertTrue(release.contains("fun rows(@Suppress(\"UNUSED_PARAMETER\") pod: Boolean = false): List<@Composable () -> Unit> = emptyList()"))
    }
}
