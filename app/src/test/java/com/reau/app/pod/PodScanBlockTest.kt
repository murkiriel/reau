package com.reau.app.pod

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The ride log of a scan that cannot start (17/12/2026): on a clean install of the Dev build with the Pod chosen, the log said every 30 s "the Bluetooth permission is missing" and then "Bluetooth is off or not
 * there", as if the Bluetooth were off. The permission and the Bluetooth are two causes, each told once, and apart.
 */
class PodScanBlockTest {
    @Test
    fun `the permission missing is its own cause, whatever the Bluetooth`() {
        assertEquals(PodGatt.ScanBlock.PERMISSION, PodGatt.scanBlock(permitted = false, bluetoothOn = true))
        assertEquals("with the Bluetooth off too, the permission comes first and the log does not say off", PodGatt.ScanBlock.PERMISSION, PodGatt.scanBlock(permitted = false, bluetoothOn = false))
        assertEquals(PodGatt.ScanBlock.BLUETOOTH, PodGatt.scanBlock(permitted = true, bluetoothOn = false))
        assertNull(PodGatt.scanBlock(permitted = true, bluetoothOn = true))
    }

    @Test
    fun `each cause has its own line, and the permission's does not say the Bluetooth is off`() {
        val permission = PodGatt.scanBlockLine(PodGatt.ScanBlock.PERMISSION)
        val bluetooth = PodGatt.scanBlockLine(PodGatt.ScanBlock.BLUETOOTH)
        assertTrue(permission, "permission is missing" in permission)
        assertFalse(permission, "off" in permission.lowercase() || "not there" in permission)
        assertEquals("scan: Bluetooth is off or not there", bluetooth)
        assertFalse(bluetooth, "permission" in bluetooth)
        assertNotEquals(permission, bluetooth)
    }

    @Test
    fun `the same cause is told once however many scans come, a new cause is told, and a scan that started clears it`() {
        val note = PodGatt.ScanBlockNote()
        val said = mutableListOf<String>()
        fun scan(block: PodGatt.ScanBlock) = note.line(block)?.let(said::add)
        repeat(5) { scan(PodGatt.ScanBlock.PERMISSION) }
        assertEquals(listOf(PodGatt.scanBlockLine(PodGatt.ScanBlock.PERMISSION)), said)
        scan(PodGatt.ScanBlock.BLUETOOTH)
        repeat(3) { scan(PodGatt.ScanBlock.BLUETOOTH) }
        assertEquals("one line for each cause, in the order they came", listOf(PodGatt.ScanBlock.PERMISSION, PodGatt.ScanBlock.BLUETOOTH).map(PodGatt::scanBlockLine), said)
        scan(PodGatt.ScanBlock.PERMISSION)
        assertEquals("the cause came back after another: news again", 3, said.size)
        note.started()
        scan(PodGatt.ScanBlock.PERMISSION)
        assertEquals("a scan started in between: the same cause is news again", 4, said.size)
    }

    @Test
    fun `the transport decides by PodGatt, tells each cause once, and never writes the two lines in a row`() {
        val source = File("src/main/java/com/reau/app/pod/AndroidPodTransport.kt").readText()
        val start = source.substringAfter("private fun doStartScan(quiet: Boolean = false) {").substringBefore("foundTold = false")
        assertTrue(start, "val block = PodGatt.scanBlock(allowed(), adapter?.isEnabled == true)" in start)
        assertTrue(start, "blockNote.line(block)?.let(::say)" in start)
        assertFalse("the old line that said Bluetooth for every cause", "say(\"scan: Bluetooth is off or not there\")" in source)
        assertTrue("a scan that started clears the note", "scanCallback = callback\n            blockNote.started()\n" in source)
        assertTrue("and is told, but for the light one, which comes again every 30 s for as long as the pod is away", "if (!quiet) say(\"scan: started\")" in source)
        assertTrue("the start of a run says it no more, the first scan does", "missing: the pod will not be found" !in File("src/main/java/com/reau/app/service/PodSides.kt").readText())
    }
}
