package com.reau.app.service

import com.reau.app.aa.AaReceiver
import com.reau.app.data.RecordingsSpace
import com.reau.app.settings.REauSettings
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * "Record Android Auto sessions" in the pod mode (the owner's request of 11/12/2026: it did not turn on there because the pod's sides passed no `recording` to the receiver): the same switch, folder
 * and ring as the dash's mode, and the mark's copy. The dash's own way is pinned here too, since the pod's is a copy of it.
 */
class PodSidesRecordingTest {
    private val folder = File("app-files")

    @Test
    fun `the switch off records nothing, and on records the sessions folder of the app's own storage`() {
        assertNull(PodSides.recordingOf(REauSettings(recordSessions = false), folder) { 10L shl 30 })
        val on = PodSides.recordingOf(REauSettings(recordSessions = true), folder) { 10L shl 30 }
        assertNotNull(on)
        assertEquals(File(folder, "sessions"), on!!.dir)
        assertNull("no folder, no recording", PodSides.recordingOf(REauSettings(recordSessions = true), null) { 10L shl 30 })
    }

    @Test
    fun `the ring is the build's, and less when the phone has little room - the dash mode's rule`() {
        val free = listOf(0L, 100L shl 20, RecordingsSpace.RING_FREE_RESERVE_BYTES + (300L shl 20), 10L shl 30)
        for (bytes in free) {
            val ring = PodSides.recordingOf(REauSettings(recordSessions = true), folder) { bytes }!!.maxBytes
            assertEquals("free $bytes", RecordingsSpace.ringBytes(bytes), ring)
        }
        assertTrue(AaReceiver.Recording(File("x")).maxBytes > 0)
    }

    @Test
    fun `the sides pass it to the receiver, from the app's own folder, and keep the mark's copy`() {
        val sides = File("src/main/java/com/reau/app/service/PodSides.kt").readText()
        assertTrue(sides.contains("recording = recordingOf(settings, appContext.filesDir) { runCatching { StatFs(appContext.filesDir.path).availableBytes }.getOrDefault(0L) },"))
        assertTrue(sides.contains("override fun freezeRecording(mark: Int): Boolean = receiver.freezeRecording(mark)"))
        // The same three steps as the dash's setup: the switch, the folder `sessions` of the files dir and the ring by the free bytes.
        val live = File("src/main/java/com/reau/app/service/LiveSides.kt").readText()
        assertTrue(live.contains("val recording = folder?.takeIf { settings.recordSessions }?.let {"))
        assertTrue(live.contains("AaReceiver.Recording(File(it, \"sessions\"), ring)"))
        assertTrue(live.contains("recording = recording,"))
        assertTrue(live.contains("override fun freezeRecording(mark: Int): Boolean = receiver?.freezeRecording(mark) ?: false"))
    }

    @Test
    fun `the session recording's row is both panels', the video's is the dash's`() {
        val debug = File("src/main/java/com/reau/app/ui/SettingsDebug.kt").readText()
        assertTrue(debug.contains("ModeRow(\"record_sessions\", Serves.BOTH) {"))
        assertTrue(debug.contains("ModeRow(\"record_video\", Serves.DASH) {"))
    }
}
