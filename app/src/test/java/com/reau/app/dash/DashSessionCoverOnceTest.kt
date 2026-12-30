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
import org.junit.Rule
import org.junit.Test

/** The album's picture on a real session streaming to [FakeDashPeer]: it goes once, not again with the card's rounds, the same song or another one of the same picture. */
class DashSessionCoverOnceTest {
    @get:Rule val phonePorts = PhonePortsRule()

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
    }

    private fun streaming(): DashSession {
        val peer = FakeDashPeer(clock = { System.nanoTime() / 1_000_000L }).also { fake = it }
        val s = DashSession(scope, socketFactory = { DashSocket(null, ctrlDest = peer.ctrlDest, rtpDest = peer.rtpDest) }).also { session = it }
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

    private fun play(s: DashSession, song: String, cover: ByteArray = picture) = s.updateNowPlaying(song, "Album", "Band", coverJpeg = cover)

    @Test
    fun `the picture goes once for the song, and a new picture once too`() {
        val s = streaming()
        play(s, "Song")
        await("the picture") { sent() == slices }
        // Longer than the 5 s after which a second send used to go.
        Thread.sleep(6_000)
        play(s, "Song")
        play(s, "Other")
        Thread.sleep(1_500)
        assertEquals(slices, sent())
        val other = ByteArray(900) { 7 }
        val small = DashCommands.albumArtChunks(other).size
        play(s, "Third", cover = other)
        await("the new one") { sent() == slices + small }
        Thread.sleep(1_500)
        assertEquals(slices + small, sent())
    }
}
