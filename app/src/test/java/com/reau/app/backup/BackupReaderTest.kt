package com.reau.app.backup

import com.reau.app.trips.TripCopy
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** A file that is not a backup, or is one that somebody spoiled: it is refused for what it is, and nothing of the phone changes. */
class BackupReaderTest {
    @get:Rule val folder = TemporaryFolder()
    private val from by lazy { BackupRig(File(folder.root, "from")) }
    private val phone by lazy { BackupRig(File(folder.root, "phone")) }
    private lateinit var good: ByteArray
    private val parts get() = unzipped(good)

    @Before
    fun setUp() {
        from.save { it.copy(density = 200) }
        from.picture("picture one")
        from.ride(90)
        good = from.export()
        phone.save { it }
        phone.picture("picture mine")
    }

    /** Refused for [why], with all as it was and nothing of the file left. */
    private fun refused(why: BackupProblem, bytes: ByteArray) {
        val before = phone.all() to phone.prefs.map.toMap()
        assertEquals(why, phone.refusal(bytes))
        assertEquals(before, phone.all() to phone.prefs.map.toMap())
        assertFalse("nothing of it stays", phone.staging.exists())
    }

    private fun with(vararg files: Pair<String, ByteArray>) = zipped(parts + files)

    @Test
    fun `the good one is taken`() {
        assertEquals(null, phone.refusal(good))
        assertEquals("the manifest first and the trips last", "backup.txt" to "trips.zip", parts.keys.first() to parts.keys.last())
    }

    @Test
    fun `another kind of file`() {
        refused(BackupProblem.NOT_A_BACKUP, ByteArray(0))
        refused(BackupProblem.NOT_A_BACKUP, "a letter".toByteArray())
        refused(BackupProblem.NOT_A_BACKUP, zipped(mapOf("photo.jpg" to ByteArray(9))))
        refused(BackupProblem.NOT_A_BACKUP, zipped(mapOf("backup.txt" to "something else".toByteArray())))
        val named = linkedMapOf("other.txt" to parts.getValue("backup.txt")) + (parts - "backup.txt")
        refused(BackupProblem.NOT_A_BACKUP, zipped(named))
        refused(BackupProblem.NOT_A_BACKUP, ByteArrayOutputStream().also { TripCopy(from.store).write(it) }.toByteArray())
    }

    @Test
    fun `a film picked by mistake is not read to its end`() {
        var read = 0L
        val film = object : java.io.InputStream() {
            override fun read(): Int = if (read > 5_000_000) -1 else 7.also { read++ }
            override fun read(some: ByteArray, at: Int, size: Int): Int = if (read > 5_000_000) -1 else size.also { read += size }
        }
        assertEquals(BackupProblem.NOT_A_BACKUP, phone.problemOf { phone.desk().take({ film }) })
        assertTrue("$read", read < 100_000)
    }

    @Test
    fun `one that cannot be opened`() {
        assertEquals(BackupProblem.NOT_OPENED, phone.problemOf { phone.desk().take({ null }) })
        assertEquals(BackupProblem.NOT_OPENED, phone.problemOf { phone.desk().take({ throw SecurityException() }) })
    }

    @Test
    fun `one of a later format is said to be that`() {
        val said = parts.getValue("backup.txt").decodeToString()
        refused(BackupProblem.NEWER, with("backup.txt" to said.replaceFirst("reau-backup 1", "reau-backup 2").toByteArray()))
    }

    @Test
    fun `one cut short, wherever it is`() {
        for (size in listOf(good.size / 3, good.size / 2, good.size - 800)) refused(BackupProblem.BROKEN, good.copyOf(size))
        refused(BackupProblem.BROKEN, zipped(parts - "settings.txt"))
        refused(BackupProblem.BROKEN, with("trips.zip" to "PK nothing".toByteArray()))
        refused(BackupProblem.BROKEN, with("trips.zip" to parts.getValue("trips.zip").let { it.copyOf(it.size - 1) }))
    }

    @Test
    fun `two files of one name`() {
        val latin = Charsets.ISO_8859_1
        val twin = with("settings.txs" to "i density 220\n".toByteArray()).toString(latin).replace("settings.txs", "settings.txt")
        refused(BackupProblem.BROKEN, twin.toByteArray(latin))
    }

    @Test
    fun `names that point elsewhere write nothing`() {
        val names = listOf("../evil", "../../evil", "/evil", "pictures/../evil", "pictures/u1/../../../evil", "in/evil", "evil/") +
            listOf("going", "../going", "../chosen", "../before/settings.txt", "before/settings.txt")
        val before = phone.all()
        val said = phone.take(with(*names.map { it to ByteArray(3) }.toTypedArray()))
        assertEquals("the rest of it is good", 1, said.trips)
        assertEquals(before, phone.all())
        val evil = setOf("evil", "going", "chosen", "before")
        assertEquals(emptyList<String>(), folder.root.walkTopDown().filter { it.name in evil }.map { it.path }.toList())
    }

    @Test
    fun `more than there is in any`() {
        refused(BackupProblem.TOO_MUCH, with("settings.txt" to ByteArray(1_000_000)))
        refused(BackupProblem.TOO_MUCH, with("gallery.txt" to ByteArray(1_000_000)))
        refused(BackupProblem.TOO_MUCH, with(*(1..4_100).map { "other$it" to ByteArray(0) }.toTypedArray()))
        refused(BackupProblem.TOO_MUCH, with("trips.zip" to zipped(mapOf("reau/5.trip" to ByteArray(18 * 1024 * 1024)))))
    }

    @Test
    fun `a phone with no room`() {
        phone.free = BackupDesk.ROOM
        refused(BackupProblem.NO_ROOM, good)
        phone.free = BackupDesk.ROOM + 1_000
        refused(BackupProblem.NO_ROOM, good)
    }

    @Test
    fun `a phone whose room ends in the middle of one large file`() {
        val large = "picture".toByteArray() + ByteArray(3_500_000)
        val bytes = with("pictures/u1/original.jpg" to large)
        val coming = File(phone.staging, "in/pictures/u1/original.jpg")
        // Only while that file is half here: before it, and after, there is room.
        phone.room = { if (coming.length() in 1 until large.size) 0 else Long.MAX_VALUE / 2 }
        refused(BackupProblem.NO_ROOM, bytes)
        phone.room = { Long.MAX_VALUE / 2 }
        assertEquals(null, phone.refusal(bytes))
    }

    @Test
    fun `a phone that cannot write down which pictures are here has no room`() {
        phone.room = {
            // In the way of the file that is written.
            File(phone.staging, "in/pictures.twins.new/x").mkdirs()
            Long.MAX_VALUE / 2
        }
        refused(BackupProblem.NO_ROOM, good)
    }

    @Test
    fun `whoever gives it up has nothing of it left, and hears no problem`() {
        var times = 0
        val giveUp = { if (++times == 3) throw CancellationException() }
        assertThrows(CancellationException::class.java) { phone.desk().take({ ByteArrayInputStream(good) }, giveUp) }
        assertFalse(phone.staging.exists())
    }
}
