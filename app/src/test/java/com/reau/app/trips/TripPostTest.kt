package com.reau.app.trips

import java.io.File
import java.io.IOException
import org.junit.Assert.assertEquals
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
}
