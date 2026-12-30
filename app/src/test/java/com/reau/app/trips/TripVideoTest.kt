package com.reau.app.trips

import java.io.File
import kotlin.coroutines.cancellation.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** How a video gets written, with encoders that write a letter for each frame: which one is used, and that whatever stops it, no half of a file stays. */
class TripVideoTest {
    @get:Rule val tmp = TemporaryFolder()
    private val opened = ArrayList<String>()
    private val shot = ArrayList<String>()
    private var closed = 0
    private var projecting = false

    private inner class Camera(
        val name: String, override val wide: Int = 720, val opens: Boolean = true, val failsAt: Int = -1, val atEnd: Exception? = null, val fileFails: Boolean = false,
    ) : TripCamera {
        override fun open(file: File): TripTake {
            opened += name
            check(opens)
            file.writeText("")
            return object : TripTake {
                override fun shoot(frame: Int, wanted: () -> Unit) {
                    wanted()
                    check(frame != failsAt)
                    if (fileFails && frame == 1) throw TripFileFailed(IllegalStateException())
                    file.appendText("x")
                    shot += "$name$frame"
                }

                override fun finish() {
                    atEnd?.let { throw it }
                }

                override fun close() {
                    closed++
                }
            }
        }
    }

    private val file by lazy { File(tmp.root, "video") }

    /** A clock that only waiting, or the work of a frame, moves. */
    private var now = 0L
    private val waits = ArrayList<Long>()
    private val tempo = TripTempo({ now }) { ms ->
        waits += ms
        now += ms * 1_000_000
    }

    private fun make(vararg cameras: TripCamera, alive: () -> Unit = {}, progress: (Int) -> Unit = {}) =
        TripVideoMaker(cameras.toList(), { projecting }, frames = 4, tempo).make(file, alive, progress) != null

    @Test
    fun `every frame is shot once in its order, and it says how far it is`() {
        val said = ArrayList<Int>()
        assertTrue(make(Camera("a"), progress = { said += it }))
        assertEquals(listOf("a0", "a1", "a2", "a3"), shot)
        assertEquals(listOf(0, 25, 50, 75), said)
        assertEquals("xxxx", file.readText())
        assertEquals(1, closed)
    }

    @Test
    fun `an encoder that fails to open or in the middle leaves it to the next, which begins again`() {
        assertTrue(make(Camera("a", opens = false), Camera("b", failsAt = 2), Camera("c", failsAt = 0), Camera("d")))
        assertEquals(listOf("a", "b", "c", "d"), opened)
        assertEquals("xxxx", file.readText())
        assertEquals("all that was opened is let go", 3, closed)
    }

    @Test
    fun `no more than three tries fail with pictures written, and those that wrote none do not count`() {
        val none = arrayOf(Camera("a", opens = false), Camera("b", failsAt = 0), Camera("c", opens = false), Camera("d", failsAt = 0))
        assertTrue(make(*none, Camera("e", failsAt = 1), Camera("f", failsAt = 3), Camera("g")))
        assertEquals(listOf("a", "b", "c", "d", "e", "f", "g"), opened)
        opened.clear()
        assertFalse(make(Camera("h", failsAt = 1), Camera("i", failsAt = 1), Camera("j", failsAt = 1), Camera("k")))
        assertEquals(listOf("h", "i", "j"), opened)
        assertFalse(file.exists())
    }

    @Test
    fun `when a picture cannot be written in the file, no other is tried`() = fileFails(Camera("a", fileFails = true))

    @Test
    fun `when the muxer cannot end the file, no other is tried`() = fileFails(Camera("a", atEnd = TripFileFailed(IllegalStateException())))

    private fun fileFails(broken: Camera) {
        assertFalse(make(broken, Camera("b")))
        assertEquals(listOf("a"), opened)
        assertFalse(file.exists())
    }

    @Test
    fun `an encoder that gives nothing leaves it to the next`() = endFails(IllegalStateException("Check failed."))

    @Test
    fun `an encoder that does not end in time leaves it to the next`() = endFails(IllegalStateException("too long"))

    @Test
    fun `an encoder that fails at the end leaves it to the next`() = endFails(RuntimeException("codec"))

    private fun endFails(how: Exception) {
        assertTrue(make(Camera("a", atEnd = how), Camera("b")))
        assertEquals(listOf("a", "b"), opened)
        assertEquals("xxxx", file.readText())
        opened.clear()
        assertFalse("and it counts among the three", make(Camera("c", atEnd = how), Camera("d", atEnd = how), Camera("e", atEnd = how), Camera("f")))
        assertEquals(listOf("c", "d", "e"), opened)
    }

    @Test
    fun `at the end only what the muxer does is the file's, what the encoder fails to give is its own`() {
        val encoder = File("src/main/java/com/reau/app/trips/TripEncoder.kt").readText()
        assertTrue("\n            check(written > 0)\n            writing { muxer.stop() }\n" in encoder)
        assertTrue("\n                check(ended || SystemClock.elapsedRealtime() < until)\n" in encoder)
        assertTrue("\n                check(track >= 0)\n                writing { muxer.writeSampleData(track, picture, info) }\n" in encoder)
    }

    @Test
    fun `with none that can, or none at all, there is no file`() {
        assertFalse(make(Camera("a", failsAt = 3)))
        assertFalse(file.exists())
        assertFalse(make(Camera("b", atEnd = IllegalStateException())))
        assertFalse(file.exists())
        assertFalse(make())
    }

    @Test
    fun `given up, or with no room, it stops there, tries no other and leaves no file`() {
        for (thrown in listOf(CancellationException(), IllegalStateException())) {
            opened.clear()
            var left = 2
            val caught = assertThrows(Throwable::class.java) { make(Camera("a"), Camera("b"), alive = { if (left-- == 0) throw thrown }) }
            assertTrue(caught === thrown)
            assertEquals(listOf("a"), opened)
            assertFalse(file.exists())
        }
        var frames = 0
        assertThrows(CancellationException::class.java) { make(Camera("a"), progress = { frames++ }, alive = { if (frames == 4) throw CancellationException() }) }
        assertFalse("nor one that was just ready", file.exists())
    }

    @Test
    fun `REau on changes nothing of which encoder makes it, nor of the size`() {
        projecting = true
        val best = Camera("large", wide = 1_080)
        assertTrue(TripVideoMaker(listOf(best, Camera("less")), { projecting }, 4, tempo).make(file, {}, {}) === best)
        assertEquals(listOf("large"), opened)
    }

    @Test
    fun `REau turned on or off in the middle does not begin the video again`() {
        assertTrue(make(Camera("a"), Camera("b"), progress = { projecting = shot.size == 2 }))
        assertEquals(listOf("a0", "a1", "a2", "a3"), shot)
        assertEquals(listOf("a"), opened)
        assertEquals("xxxx", file.readText())
    }

    @Test
    fun `it says which camera made it, and none when none did`() {
        val second = Camera("b", wide = 432)
        assertTrue(TripVideoMaker(listOf(Camera("a", opens = false), second), { false }, 4, tempo).make(file, {}, {}) === second)
        assertEquals(null, TripVideoMaker(listOf(Camera("c", opens = false)), { false }, 4, tempo).make(file, {}, {}))
    }

    @Test
    fun `Full HD that fails late twice is left, and the smaller sizes still have their three tries`() {
        fun large(name: String) = Camera(name, wide = 1_080, failsAt = 1)
        fun small(name: String) = Camera(name, failsAt = 1)
        assertTrue(make(large("a"), large("b"), large("c"), small("d"), small("e"), Camera("f")))
        assertEquals(listOf("a", "b", "d", "e", "f"), opened)
        opened.clear()
        assertFalse(make(large("g"), small("h"), small("i"), small("j"), Camera("k")))
        assertEquals(listOf("g", "h", "i", "j"), opened)
        opened.clear()
        // One that wrote no picture does not count, in Full HD either.
        assertTrue(make(Camera("l", wide = 1_080, opens = false), Camera("m", wide = 1_080, failsAt = 0), large("n"), Camera("o", wide = 1_080)))
        assertEquals(listOf("l", "m", "n", "o"), opened)
    }

    /** An encoder with [behind] pictures in it, which gives one out at each drain when [gives] says so; each drain takes 20 ms. */
    private fun caught(behind: Int, gives: (Int) -> Boolean = { true }, wanted: () -> Unit = {}): Pair<Int, Int> {
        var left = behind
        var drains = 0
        now = 0
        TripBacklog({ left }, {
            now += 20_000_000
            if (gives(drains++)) left--
        }, { now }).catchUp(wanted)
        return left to drains
    }

    /**
     * An encoder as [TripEncoder] sees it over a whole video: it keeps [keeps] pictures until it is given more, loses those that [loses] says, gives out none after [deadAfter] of them, and has each one ready one
     * drain after it may. Gives how many were drawn before it was given up, and how many came out.
     */
    private fun filmed(keeps: Int = 0, loses: (Int) -> Boolean = { false }, deadAfter: Int = Int.MAX_VALUE, frames: Int = 720): Pair<Int, Int> {
        var posted = 0
        var written = 0
        var lost = 0
        now = 0
        val drain = {
            now += 20_000_000
            if (written < deadAfter && posted - written - lost > keeps) written++
        }
        val backlog = TripBacklog({ posted - written }, drain, { now })
        runCatching {
            repeat(frames) { frame ->
                backlog.catchUp {}
                posted++
                if (loses(frame)) lost++
                drain()
            }
        }
        return posted to written
    }

    @Test
    fun `before another picture is drawn, a full encoder is emptied to where there is room`() {
        assertEquals(6 to 0, caught(6))
        assertEquals(0 to 0, caught(0))
        assertEquals(6 to 3, caught(9))
    }

    @Test
    fun `one that keeps more than six, or loses some, still makes the whole video`() {
        assertEquals(720 to 712, filmed(keeps = 8))
        assertEquals(720 to 710, filmed(keeps = 10))
        // One in every 50 never comes out: 14 of them.
        assertEquals(720 to 706, filmed(loses = { it % 50 == 49 }))
        // Each wait that brought nothing is followed by pictures that came out: they do not add up.
        assertTrue(now / 1_000_000 < 60_000)
    }

    @Test
    fun `one that stops giving is left after ten seconds, with few more pictures handed to it`() {
        val (drawn, out) = filmed(deadAfter = 100)
        assertEquals(100, out)
        assertEquals(111, drawn)
        // Two seconds of the hundred that came out, and ten waiting.
        assertTrue(now / 1_000_000 in 12_000..13_000)
        assertThrows(IllegalStateException::class.java) {
            var held = 20
            val stuck = TripBacklog({ held }, { now += 20_000_000 }, { now })
            repeat(5) {
                stuck.catchUp {}
                held++
            }
        }
    }

    @Test
    fun `one that goes on giving, however slowly, is not stuck`() {
        // One in every 1.98 s, three times: six seconds in all, and no wait with nothing out in it.
        assertEquals(6, caught(9, gives = { it % 99 == 98 }).first)
        assertTrue(now / 1_000_000 > 5_000)
    }

    @Test
    fun `given up while the encoder is waited for, it waits no more`() {
        var asked = 0
        assertThrows(CancellationException::class.java) { caught(20, gives = { false }, wanted = { if (++asked == 3) throw CancellationException() }) }
        assertEquals(40L, now / 1_000_000)
    }

    @Test
    fun `the encoder is emptied before the picture is drawn`() {
        val encoder = File("src/main/java/com/reau/app/trips/TripEncoder.kt").readText()
        assertTrue("TripBacklog({ posted - written }, { drain(WAIT_US) })" in encoder)
        assertTrue("            backlog.catchUp(wanted)\n            val canvas = surface.lockHardwareCanvas()\n" in encoder)
    }

    /** When each frame was begun, in milliseconds, with [workMs] taken by each. */
    private fun beginnings(workMs: Long = 0, after: (Int) -> Unit = {}): List<Long> {
        val at = ArrayList<Long>()
        var frame = 0
        now = 0
        assertTrue(make(Camera("a"), progress = {
            at += now / 1_000_000
            now += workMs * 1_000_000
            after(frame++)
        }))
        return at
    }

    private fun apart(at: List<Long>) = at.zipWithNext { a, b -> b - a }

    @Test
    fun `no more than 30 frames a second are made, and 15 while REau is on, read anew for each`() {
        assertTrue(apart(beginnings()).all { it in 33..35 })
        assertTrue("waited in short turns, to be left at once", waits.all { it in 1..10 })
        assertTrue("a slow phone waits for nothing", apart(beginnings(workMs = 80)).all { it == 80L })
        val at = apart(beginnings { if (it == 1) projecting = true })
        assertTrue("$at", at[0] in 33..35 && at[1] in 66..69 && at[2] in 66..69)
        projecting = false
    }

    @Test
    fun `while REau is on, Full HD is made at 7 frames a second, and at 30 with it off`() {
        fun beginnings(): List<Long> {
            val at = ArrayList<Long>()
            now = 0
            assertTrue(make(Camera("a", wide = 1_080), progress = { at += now / 1_000_000 }))
            return at
        }
        projecting = true
        assertTrue(apart(beginnings()).all { it in 142..145 })
        projecting = false
        assertTrue(apart(beginnings()).all { it in 33..35 })
    }

    @Test
    fun `given up while it waits, it waits no more`() {
        var asked = 0
        assertThrows(CancellationException::class.java) { make(Camera("a"), alive = { if (++asked == 4) throw CancellationException() }) }
        assertEquals(listOf("a0"), shot)
        assertTrue("$waits", waits.sum() <= 20)
        assertFalse(file.exists())
    }

    @Test
    fun `it is made on a thread of its own, put back as it was, and what it throws comes out`() {
        val order = ArrayList<String>()
        val here = Thread.currentThread()
        val lower = {
            order += "lowered"
            val restore = { order += "restored"; Unit }
            restore
        }
        assertEquals(7, onOwnThread(lower) { order += if (Thread.currentThread() === here) "here" else "apart"; 7 })
        assertEquals(listOf("lowered", "apart", "restored"), order)
        val thrown = CancellationException()
        order.clear()
        assertTrue(assertThrows(CancellationException::class.java) { onOwnThread<Unit>(lower) { throw thrown } } === thrown)
        assertEquals(listOf("lowered", "restored"), order)
    }

    @Test
    fun `the file is written aside, and what a REau that was ended left half made goes at once`() {
        var now = System.currentTimeMillis()
        val post = TripPost(File(tmp.root, "cache")) { now }
        val whole = post.putFile { file -> "a.mp4".also { file.writeText("video") } }!!
        assertEquals("video", whole.readText())
        assertEquals(null, post.putFile { file -> file.writeText("half").let { null } })
        assertEquals(listOf(whole.parentFile), File(tmp.root, "cache").listFiles()!!.toList())
        val left = File(tmp.root, "cache/before").apply { mkdirs() }
        File(left, "whole").writeText("half")
        // One being written now is not one of these.
        post.putFile { file ->
            file.writeText("half")
            assertTrue(post.tidy())
            assertTrue(file.exists())
            assertFalse(left.exists())
            "b.mp4"
        }!!
        assertTrue(whole.exists())
    }

    @Test
    fun `when the time of the next frame comes while it is asked whether to go on, it is not an encoder that failed`() {
        val strict = TripTempo({ now }) { ms ->
            require(ms >= 0)
            now += ms * 1_000_000
        }
        strict.await(projecting = false) {}
        for (late in listOf(1L, 30L, 40L, 500L)) strict.await(projecting = false) { now += late * 1_000_000 }
    }
}
