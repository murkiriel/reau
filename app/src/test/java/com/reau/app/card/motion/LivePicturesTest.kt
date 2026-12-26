package com.reau.app.card.motion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.CancellationException

/** The watching of a piece: each picture at its instant, pictures left out when the phone is behind, nothing written, and a way out while it waits. The clock is a fake one. */
class LivePicturesTest {
    @get:Rule val tmp = TemporaryFolder()

    private var now = 1_000L
    private val shown = mutableListOf<Pair<Long, String>>()
    private var stop = false
    private val live = LivePictures(
        { shown += now - 1_000L to String(it) }, { now }, { if (stop) throw CancellationException() }, { now += it },
    )

    private fun picture(name: String) = MotionPicture(name.toByteArray(), 4, 2)

    /** Ten source pictures of 100 ms into a sink of 100 ms, each taking [costMs] to be made. */
    private fun read(costMs: Long, made: MutableList<Int> = mutableListOf()): MotionSink {
        val sink = MotionSink(File(tmp.root, "none"), 100, 1_000_000L, 1_000_000L, live)
        for (i in 0 until 10) {
            sink.until((i + 1) * 100_000L) {
                made += i
                now += costMs
                picture("$i")
            }
        }
        live.finish()
        return sink
    }

    @Test
    fun `a phone that keeps up shows each picture at its own time, and writes nothing`() {
        val sink = read(10)
        assertEquals((0 until 10).map { "$it" }, shown.map { it.second })
        assertEquals("the first starts the clock, the rest keep its pace", (0 until 10).map { 10L + it * 100 }, shown.map { it.first })
        assertEquals("the last one stays its time", 1_010L, now - 1_000L)
        assertEquals(10, sink.count)
        assertTrue(sink.keep())
        assertFalse(File(tmp.root, "none").exists())
    }

    @Test
    fun `a phone behind leaves pictures out and is not slowed down`() {
        val made = mutableListOf<Int>()
        val sink = read(250, made)
        assertTrue("not every picture is made: $made", made.size < 6)
        assertEquals("all the instants are counted", 10, sink.count)
        assertTrue("about the piece's own length, not ten times 250 ms: ${now - 1_000L}", now - 1_000L < 1_600L)
    }

    @Test
    fun `hopelessly behind, one is still shown now and then`() {
        live.show(0L, 100_000L, "a".toByteArray())
        now += LivePictures.STALE_MS - 1
        assertTrue("late, and one was shown a moment ago", live.drops(200_000L))
        now += 1
        assertFalse("late, but nothing was shown for too long", live.drops(300_000L))
    }

    @Test
    fun `a second reading from the start begins the clock again`() {
        live.show(0L, 100_000L, "a".toByteArray())
        live.show(100_000L, 200_000L, "b".toByteArray())
        now += 5_000L
        assertFalse(live.drops(100_000L))
        live.show(0L, 100_000L, "a".toByteArray())
        live.show(100_000L, 200_000L, "b".toByteArray())
        assertEquals(listOf(0L, 100L, 5_100L, 5_200L), shown.map { it.first })
    }

    @Test
    fun `waiting ends as soon as it is asked to`() {
        live.show(0L, 10_000_000L, "a".toByteArray())
        stop = true
        val ended = runCatching { live.finish() }.exceptionOrNull()
        assertTrue(ended is CancellationException)
        assertTrue(now - 1_000L < 100L)
    }

    @Test
    fun `without watching nothing is passed over`() {
        val sink = MotionSink(File(tmp.root, "pack"), 100)
        assertFalse(sink.skips(100_000L))
        sink.close()
    }
}
