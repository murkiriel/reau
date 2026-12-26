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

    private fun pack(n: Int, frameMs: Int = 200) = File(tmp.root, "p").also { file ->
        MotionPack.Writer(file, frameMs).use { writer ->
            repeat(n) { writer.add("p$it".toByteArray()) }
            writer.finish()
        }
    }

    /** A pack as the app made it at 12 pictures a second: today's writer stops at its own, lower, limit. */
    private fun earlierPack(n: Int) = File(tmp.root, "p").also { file ->
        val pictures = List(n) { "p$it".toByteArray() }
        java.io.DataOutputStream(file.outputStream()).use { out ->
            out.writeInt(0x52454D31)
            out.writeInt(0)
            pictures.forEach(out::write)
            pictures.runningFold(8L) { at, picture -> at + picture.size }.forEach(out::writeLong)
            out.writeInt(n)
            out.writeInt(83)
            out.writeInt(0x454E4431)
        }
    }

    private fun movie(file: File?) = WallpaperMovie<String>(
        CoroutineScope(Dispatchers.Unconfined),
        source = { file },
        showing = { showing },
        decode = { bytes, _ -> String(bytes).also { if (it == failAt) error("damaged") } },
        draw = { picture, turn -> CardShow.drawIfCurrent(Any(), turn) { drawn += picture } },
        still = { id, _ -> stills += id },
        streamFps = { 6 },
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
        assertEquals(listOf(200L, 200L, 200L, 200L, 200L), waits)
    }

    @Test
    fun `late, it skips instead of piling up, and the stop says how it went`() {
        val movie = movie(pack(10))
        movie.play("u1")
        step(700)
        assertEquals(listOf("p3"), drawn)
        step()
        assertEquals(listOf("p3", "p4"), drawn)
        assertEquals("u1", movie.stop())
        assertEquals("the moving wallpaper stops: 2 pictures drawn, 2 skipped, 0 ms a picture", lines.last())
        assertTrue(lines.first(), lines.first().startsWith("the moving wallpaper starts: 10 pictures, 2000 ms, ") && lines.first().endsWith("it asks 5.0 fps, the stream runs at 6 fps"))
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
        assertEquals(1_000L, movie.lapMs("u1"))
        assertNull("another picture's", movie.lapMs("u2"))
        movie.stop()
        assertNull(movie.lapMs("u1"))
        failAt = "p1"
        movie.play("u1")
        step()
        assertNull("it holds no slide back", movie.lapMs("u1"))
    }

    @Test
    fun `a pack made at 12 a second plays at its own speed, one picture read for each step of the stream`() {
        val movie = movie(earlierPack(720))
        movie.play("u1")
        repeat(6) { step() }
        assertEquals("every other picture, 166 ms apart", listOf("p2", "p4", "p6", "p8", "p10", "p12"), drawn)
        assertEquals(List(7) { 166L }, waits)
        step(30_000 - now)
        assertEquals("30 s in, the picture of 30 s", "p360", drawn.last())
        step(59_760 + 166 - now)
        assertEquals("and round again", "p2", drawn.last())
        movie.stop()
    }

    @Test
    fun `an old pack of a 10 a second GIF keeps the GIF's speed`() {
        val movie = movie(pack(100, frameMs = 100))
        movie.play("u1")
        repeat(3) { step() }
        assertEquals("the pictures on the screen at 166, 332 and 498 ms", listOf("p1", "p3", "p4"), drawn)
        assertEquals(listOf(166L, 166L, 166L, 166L), waits)
    }

    @Test
    fun `with no pictures to be had nothing happens`() {
        movie(null).play("u1")
        assertEquals(emptyList<String>(), drawn + lines + warned)
        assertEquals(emptyList<Long>(), waits)
    }
}
