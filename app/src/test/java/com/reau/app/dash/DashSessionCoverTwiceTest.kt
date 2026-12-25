package com.reau.app.dash

import com.reau.app.dash.protocol.DashCommands
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The trial [DashTrial.COVER_TWICE] on a real session streaming to [FakeDashPeer]: off, the album's picture goes once, as ever; on, once more, only while nothing changed. */
class DashSessionCoverTwiceTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var session: DashSession? = null
    private var fake: FakeDashPeer? = null

    private val picture = ByteArray(2_500) { it.toByte() }
    private val slices = DashCommands.albumArtChunks(picture).size

    @After
    fun tearDown() {
        session?.disconnect()
        scope.cancel()
        fake?.close()
        DashTrials.apply(emptySet(), NoTimeTrial.AS_NOW, debugBuild = true)
    }

    private fun on() = DashTrials.apply(setOf(DashTrial.COVER_TWICE), NoTimeTrial.AS_NOW, debugBuild = true)

    private fun streaming(againMs: Long = 700L): DashSession {
        val peer = FakeDashPeer(clock = { System.nanoTime() / 1_000_000L }).also { fake = it }
        val s = DashSession(
            scope, timing = DashSession.Timing(coverAgainMs = againMs),
            socketFactory = { DashSocket(null, ctrlDest = peer.ctrlDest, rtpDest = peer.rtpDest) },
        ).also { session = it }
        s.connect("DashFake")
        await("ready") { s.state.value == DashState.READY }
        s.startStreaming()
        peer.ackIdrFrame()
        scope.launch {
            while (isActive) {
                peer.ackPFrame()
                Thread.sleep(300)
            }
        }
        return s
    }

    private fun await(what: String, until: () -> Boolean) {
        val end = System.nanoTime() + 8_000_000_000L
        while (!until()) {
            assertTrue("timed out waiting for $what", System.nanoTime() < end)
            Thread.sleep(10)
        }
    }

    private fun sent() = fake!!.countOf(0x05, 0x40)

    private fun play(s: DashSession, song: String, cover: ByteArray? = picture) = s.updateNowPlaying(song, "Album", "Band", coverJpeg = cover)

    @Test
    fun `off, the picture goes once`() {
        val s = streaming()
        play(s, "Song")
        await("the picture") { sent() == slices }
        Thread.sleep(1_800)
        assertEquals(slices, sent())
    }

    @Test
    fun `on, the picture goes a second time and no third`() {
        on()
        val s = streaming()
        play(s, "Song")
        await("the picture") { sent() == slices }
        Thread.sleep(300)
        assertEquals("not at once", slices, sent())
        await("the second time") { sent() == 2 * slices }
        Thread.sleep(1_800)
        play(s, "Song")
        Thread.sleep(1_500)
        assertEquals("once per song", 2 * slices, sent())
    }

    @Test
    fun `on, another song before the second time and the old picture does not go again`() {
        on()
        val s = streaming()
        play(s, "Song")
        await("the picture") { sent() == slices }
        play(s, "Other", cover = null)
        Thread.sleep(1_800)
        assertEquals(slices, sent())
    }

    @Test
    fun `on, the next song of the same picture does not get the old one's second send`() {
        on()
        val s = streaming()
        play(s, "Song")
        await("the picture") { sent() == slices }
        play(s, "Other")
        Thread.sleep(1_800)
        assertEquals(slices, sent())
    }

    @Test
    fun `on, a new picture gets its own two and the one before no second`() {
        on()
        val s = streaming()
        play(s, "Song")
        await("the picture") { sent() == slices }
        play(s, "Other", cover = ByteArray(900) { 7 })
        val small = DashCommands.albumArtChunks(ByteArray(900) { 7 }).size
        await("the new one twice") { sent() == slices + 2 * small }
        Thread.sleep(1_200)
        assertEquals(slices + 2 * small, sent())
    }

    @Test
    fun `on, no second send while a call is on`() {
        on()
        val s = streaming()
        play(s, "Song")
        await("the picture") { sent() == slices }
        s.showCaller("Someone")
        Thread.sleep(1_800)
        assertEquals(slices, sent())
    }

    @Test
    fun `the wait of the second send is some seconds`() {
        assertEquals(5_000L, DashSession.Timing().coverAgainMs)
    }
}
