package com.reau.app.backup

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class BackupFormatTest {
    @Test
    fun `values come back as they went, and nothing else is read`() {
        val values = mapOf("a" to true, "b" to false, "c" to -7, "d" to "Serra & lua\n100% 🏍️ =;", "e" to "")
        assertEquals(values, BackupText.read(BackupText.write(values)))
        assertEquals(mapOf("x" to 1), BackupText.read("i x 1\ni y 99999999999\nb z yes\nz w 1\n\ni\ni v 1 2\ns t ${"a".repeat(9_000)}\n"))
        assertEquals("so many lines and no more", 2_000, BackupText.read((1..5_000).joinToString("\n") { "i k$it 1" }).size)
    }

    @Test
    fun `the manifest comes back, and one of later with more in it is read`() {
        val said = BackupManifest("0.6.0", dev = true, madeAtMs = 1_800_000_000_000, entries = listOf("settings.txt", "trips.zip"))
        assertEquals(said, BackupManifest.read(said.text()))
        assertEquals(said, BackupManifest.read(said.text() + "colour blue\n"))
        assertEquals(BackupManifest("", false, 0, emptyList()), BackupManifest.read("reau-backup 1"))
        assertEquals(BackupProblem.NEWER, assertThrows(BackupFailure::class.java) { BackupManifest.read(said.text().replaceFirst(" 1", " 2")) }.problem)
        for (none in listOf("", "reau-backup", "reau-backup 0", "reau-backup x", "other 1", " reau-backup 1")) {
            assertEquals(none, BackupProblem.NOT_A_BACKUP, assertThrows(BackupFailure::class.java) { BackupManifest.read(none) }.problem)
        }
    }

    @Test
    fun `a name is never a path of its own`() {
        val folder = File("/folder")
        assertEquals(File("/folder/settings.txt"), BackupNames.placeOf("settings.txt", folder))
        assertEquals(File("/folder/pictures/u12/original.jpg"), BackupNames.placeOf("pictures/u12/original.jpg", folder))
        val bad = listOf(
            "../settings.txt", "/settings.txt", "a/settings.txt", "going", "chosen", "before/settings.txt", "bikes.theirs", "pictures.here", "pictures.twins",
            "pictures/../original.jpg", "pictures/u1/../original.jpg", "pictures/u1/frame.png", "pictures/U1/original.jpg", "pictures/u1/original.jpg/",
            "pictures//original.jpg", "pictures/u1/original.jpg\n", "pictures\\u1\\original.jpg", "backup.txt", "",
        )
        for (name in bad) assertNull(name, BackupNames.placeOf(name, folder))
    }
}
