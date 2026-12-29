package com.reau.app.trips

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** The copies of a trip on their way to another app: whole or not at all, one never over another, and gone an hour later. */
class TripPostTest {
    @get:Rule val folder = TemporaryFolder()
    private lateinit var dir: File
    private var now = 1_774_105_200_000L
    private val post get() = TripPost(dir) { now }

    @Before
    fun setUp() {
        dir = File(folder.root, "cache/trips")
    }

    private fun put(name: String = "REau_2026-03-21.gpx", text: String = "a trip") = post.put { it.write(text.toByteArray()); name }!!.also { it.parentFile!!.setLastModified(now) }
    private fun left() = dir.walkTopDown().filter { it.isFile }.map { it.readText() }.toList().sorted()

    @Test
    fun `each has a folder of its own, whose name says nothing, and none is written over another`() {
        val first = put(text = "one")
        val second = put(text = "two")
        assertEquals("REau_2026-03-21.gpx", first.name)
        assertEquals(first.name, second.name)
        assertNotEquals(first.parentFile, second.parentFile)
        assertEquals("the one given before is still what it was", "one", first.readText())
        assertTrue(first.parentFile!!.name, Regex("[0-9a-f-]{36}").matches(first.parentFile!!.name))
        assertEquals(dir, first.parentFile!!.parentFile)
        assertEquals("nothing else is in it", listOf(first.name), first.parentFile!!.list()!!.toList())
    }

    @Test
    fun `an hour later it is gone, at the next one or when REau tidies`() {
        put(text = "old")
        now += TripPost.KEEP_MS - 1
        put(text = "young")
        assertEquals("an app may still be reading it", listOf("old", "young"), left())
        now += 1
        put(text = "new")
        assertEquals(listOf("new", "young"), left())
        now += TripPost.KEEP_MS
        post.tidy()
        assertEquals(0, dir.list()!!.size)
    }

    @Test
    fun `one from ahead of now is from a clock that was wrong, and does not stay for years`() {
        put(text = "of tomorrow")
        now -= 30_000
        post.tidy()
        assertEquals("the network sets the clock back by some seconds", listOf("of tomorrow"), left())
        now -= 86_400_000
        post.tidy()
        assertEquals(emptyList<String>(), left())
    }

    @Test
    fun `it tidies again for as long as any is left, each when its hour is over`() = runBlocking {
        val first = now
        put(text = "one")
        now += 600_000
        put(text = "two")
        put(text = "with it")
        now += 60_000
        put(text = "three")
        val rounds = ArrayList<Pair<Long, List<String>>>()
        post.tidyWhileAny(afterMs = 0) { ms ->
            now += ms
            rounds += (now - first) / 60_000 to left()
        }
        assertEquals(listOf(11L to listOf("one", "three", "two", "with it"), 60L to listOf("one", "three", "two", "with it"), 70L to listOf("three", "two", "with it"), 71L to listOf("three")), rounds)
        assertEquals(emptyList<String>(), left())
    }

    @Test
    fun `one that would not go is tried again a minute later, and not at each moment`() = runBlocking {
        val began = now
        val waits = ArrayList<Long>()
        val stuck = object : File(dir, "stuck") {
            override fun lastModified() = began

            override fun delete() = false
        }
        val post = TripPost(object : File(dir.path) {
            override fun listFiles() = if (waits.size < 4) arrayOf<File>(stuck) else emptyArray()
        }) { now }
        post.tidyWhileAny(afterMs = TripPost.KEEP_MS) { ms ->
            waits += ms
            now += ms
        }
        assertEquals(listOf(TripPost.KEEP_MS, 60_000L, 60_000L, 60_000L), waits)
    }

    @Test
    fun `all of them go at once when a trip is erased`() {
        repeat(3) { put() }
        assertTrue(post.tidy(all = true))
        assertEquals(0, dir.list()!!.size)
        assertTrue("there were none", post.tidy(all = true))
        dir.deleteRecursively()
        assertTrue(post.tidy(all = true))
    }

    @Test
    fun `what is not written whole leaves nothing behind`() {
        assertNull(post.put { it.write(1); throw IOException("the phone is full") })
        assertNull("nothing was left to be seen", post.put { it.write(1); null })
        assertNull("no name of a file", post.put { it.write(1); "a/b.gpx" })
        assertEquals(0, dir.list()!!.size)
        dir.deleteRecursively()
        dir.writeText("a file where the folder should be")
        assertNull(post.put { it.write(1); "a.gpx" })
    }

    @Test
    fun `only one of these is found again`() {
        val file = put()
        assertEquals(file, post.find(file.path))
        assertNull("one that is gone", post.find(File(file.parentFile, "another.gpx").path))
        val other = File(folder.root, "other.txt").apply { writeText("x") }
        for (path in listOf(other.path, dir.path, file.parentFile!!.path, "", File(dir, "loose.txt").apply { writeText("x") }.path)) assertNull(path, post.find(path))
    }

    /** What the rider picked in Android's page: a file that it made, empty, or one that was there with [had] in it. */
    private inner class Place(had: String = "") {
        val file = File(folder.root, "picked").apply { writeText(had) }
        var opens: () -> OutputStream? = { file.outputStream() }
        var reads: () -> InputStream? = { file.inputStream() }
        var goes: () -> Unit = { check(file.delete()) }
        val target = TripTarget({ opens() }, { reads() }, { goes() })
        val left get() = if (file.exists()) file.readText() else null
    }

    /** Lets [bytes] of it through, and then there is no more room. */
    private class Full(private val out: OutputStream, private var bytes: Int) : OutputStream() {
        override fun write(b: Int) = if (bytes-- > 0) out.write(b) else throw IOException()

        override fun close() = out.close()
    }

    @Test
    fun `it goes whole to the place picked, over whatever was there, and is in the cache no more`() {
        for (had in listOf("", "a longer trip, of another day")) {
            val place = Place(had)
            assertTrue(TripPost.place(put(text = "a trip"), place.target))
            assertEquals("a trip", place.left)
            assertEquals(emptyList<String>(), left())
        }
    }

    @Test
    fun `one that cannot go leaves no empty file that would pass for it, and nothing is done to one that had something`() {
        val ways = mapOf<String, (Place) -> Unit>(
            "refused" to { it.opens = { throw IOException() } }, "not given" to { it.opens = { null } }, "gone from the cache" to { },
        )
        for ((why, how) in ways) for ((had, stays) in listOf("" to null, "of another day" to "of another day")) {
            val place = Place(had).also(how)
            val file = if (why == "gone from the cache") null else put()
            assertFalse(why, TripPost.place(file, place.target))
            assertEquals("$why, over \"$had\"", stays, place.left)
            assertEquals(why, emptyList<String>(), left())
        }
        val gone = put()
        post.tidy(all = true)
        val place = Place()
        assertFalse("erased before it was read", TripPost.place(gone, place.target))
        assertEquals(null, place.left)
    }

    @Test
    fun `one that cannot be read either stays, for nobody knows whether it is empty`() {
        for (reads in listOf<() -> InputStream?>({ throw SecurityException() }, { null })) {
            val place = Place("a picture")
            place.opens = { null }
            place.reads = reads
            assertFalse(TripPost.place(put(), place.target))
            assertEquals("a picture", place.left)
        }
    }

    @Test
    fun `half of one is taken away, also from over another, of which nothing is left`() {
        for (had in listOf("", "of another day")) {
            val place = Place(had)
            place.opens = { Full(place.file.outputStream(), bytes = 3) }
            assertFalse(TripPost.place(put(), place.target))
            assertEquals(null, place.left)
        }
    }

    @Test
    fun `the trips erased while the place is being opened, what goes there is still whole`() {
        val place = Place()
        place.opens = { post.tidy(all = true).let { place.file.outputStream() } }
        assertTrue("it was asked for before", TripPost.place(put(text = "all the trips"), place.target))
        assertEquals("all the trips", place.left)
    }

    @Test
    fun `a place that lets nothing be done to it throws nothing here`() {
        val place = Place()
        place.opens = { throw SecurityException() }
        place.reads = { throw SecurityException() }
        place.goes = { throw UnsupportedOperationException() }
        assertFalse(TripPost.place(put(), place.target))
        assertEquals("nobody knows what is in it, so it stays", "", place.left)
        place.reads = { null }
        assertFalse(TripPost.place(put(), place.target))
        place.opens = { Full(place.file.outputStream(), bytes = 0) }
        assertFalse(TripPost.place(put(), place.target))
    }
}
