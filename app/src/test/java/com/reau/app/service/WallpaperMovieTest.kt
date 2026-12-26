package com.reau.app.service

import com.reau.app.card.CardShow
import com.reau.app.card.motion.MotionPack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** The movement on the dash, with a clock the test turns: each [step] is one wait that ended. */
class WallpaperMovieTest {
    @get:Rule val tmp = TemporaryFolder()

    private var now = 0L
    private var showing = true
    private var failAt: String? = null
    private val waits = mutableListOf<Long>()
    private val gate = Channel<Unit>(Channel.UNLIMITED)
    private val drawn = mutableListOf<String>()
    private val lines = mutableListOf<String>()
    private val warned = mutableListOf<String>()
    private val stills = mutableListOf<String>()

    private fun pack(n: Int, frameMs: Int = 100) = File(tmp.root, "p").also { file ->
        MotionPack.Writer(file, frameMs).use { writer ->
            repeat(n) { writer.add("p$it".toByteArray()) }
            writer.finish()
        }
    }

    private fun movie(file: File?) = WallpaperMovie<String>(
        CoroutineScope(Dispatchers.Unconfined),
        source = { file },
        showing = { showing },
        decode = { bytes, _ -> String(bytes).also { if (it == failAt) error("damaged") } },
        draw = { picture, turn -> CardShow.drawIfCurrent(Any(), turn) { drawn += picture } },
        still = { id, _ -> stills += id },
        streamFps = { 8 },
        log = { lines += it },
        warn = { warned += it },
        clockMs = { now },
        pause = { waits += it; gate.receive() },
    )

    private fun step(ms: Long = waits.last()) {
        now += ms
        assertTrue(gate.trySend(Unit).isSuccess)
    }

    @Test
    fun `it goes on from the first picture at the pack's pace, round and round`() {
        val movie = movie(pack(3))
        movie.play("u1")
        assertEquals("the first one is on the dash already", emptyList<String>(), drawn)
        repeat(4) { step() }
        assertEquals(listOf("p1", "p2", "p0", "p1"), drawn)
        assertEquals(listOf(100L, 100L, 100L, 100L, 100L), waits)
    }

    @Test
    fun `late, it skips instead of piling up, and the stop says how it went`() {
        val movie = movie(pack(10))
        movie.play("u1")
        step(350)
        assertEquals(listOf("p3"), drawn)
        step()
        assertEquals(listOf("p3", "p4"), drawn)
        assertEquals("u1", movie.stop())
        assertEquals("the moving wallpaper stops: 2 pictures drawn, 2 skipped, 0 ms a picture", lines.last())
        assertTrue(lines.first(), lines.first().startsWith("the moving wallpaper starts: 10 pictures, 1000 ms, ") && lines.first().endsWith("it asks 10.0 fps, the stream runs at 8 fps"))
    }

    @Test
    fun `it walks only while the video goes to the dash`() {
        showing = false
        val movie = movie(pack(5))
        movie.play("u1")
        step(10_000)
        assertEquals(emptyList<String>(), lines)
        showing = true
        step()
        assertEquals("the time it was not showing counts for nothing", emptyList<String>(), drawn)
        step()
        assertEquals(listOf("p1"), drawn)
    }

    @Test
    fun `stopped, nothing more of it is drawn, and another starts from its beginning`() {
        val movie = movie(pack(5))
        movie.play("u1")
        step()
        movie.play("u2")
        step()
        assertEquals(listOf("p1", "p1"), drawn)
        assertEquals("u2", movie.stop())
        assertNull(movie.stop())
    }

    @Test
    fun `a picture that fails ends it, said once, with the still one back`() {
        failAt = "p2"
        val movie = movie(pack(5))
        movie.play("u1")
        step()
        step()
        step()
        assertEquals(listOf("p1"), drawn)
        assertEquals(1, warned.size)
        assertEquals(listOf("u1"), stills)
    }

    @Test
    fun `while it moves it says how long a round takes, and a movement that failed or stopped says none`() {
        val movie = movie(pack(5))
        assertNull(movie.lapMs("u1"))
        movie.play("u1")
        assertEquals(500L, movie.lapMs("u1"))
        assertNull("another picture's", movie.lapMs("u2"))
        movie.stop()
        assertNull(movie.lapMs("u1"))
        failAt = "p1"
        movie.play("u1")
        step()
        assertNull("it holds no slide back", movie.lapMs("u1"))
    }

    @Test
    fun `with no pictures to be had nothing happens`() {
        movie(null).play("u1")
        assertEquals(emptyList<String>(), drawn + lines + warned)
        assertEquals(emptyList<Long>(), waits)
    }
}
