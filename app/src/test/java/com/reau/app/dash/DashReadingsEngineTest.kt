package com.reau.app.dash

import com.reau.app.data.KeystoreBackedPrefsTest.FakePrefs
import java.util.concurrent.Executor
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * The engine on "Dados da moto" (31/12/2026): live only, never kept, neither the state [EngineWatch] tells nor the raw 0C26. Turning the key
 * off turns the dash off before the stop is told, so a kept state would nearly always say "On".
 */
class DashReadingsEngineTest {
    private val queue = ArrayDeque<Runnable>()
    private val prefs = FakePrefs()
    private val savedSaver = DashReadings.saver

    private fun runQueue() {
        while (true) (queue.removeFirstOrNull() ?: return).run()
    }

    private fun shown() = DashReadings.engine.value

    @Before
    fun setUp() {
        DashReadings.saver = Executor { queue.addLast(it) }
        DashReadings.attach(DashReadingsStore(prefs))
        DashReadings.flush()
        DashReadings.clear()
        runQueue()
    }

    @After
    fun tearDown() {
        DashReadings.flush()
        DashReadings.clear()
        DashReadings.testOnlyDetach()
        DashReadings.saver = savedSaver
    }

    @Test
    fun `nothing of the engine reaches the storage or the kept readings`() {
        DashReadings.onConnectionStart()
        DashReadings.onValue(0x0C, 0x26, byteArrayOf(0xE8.toByte()), 10_000L)
        DashReadings.onEngine(true)
        DashReadings.onEngine(false)
        DashReadings.flush()
        runQueue()
        assertTrue(DashReadings.all.value.isEmpty())
        assertTrue("stored: ${prefs.all}", prefs.all.isEmpty())
    }

    @Test
    fun `in a connection it is unknown until told, then running or stopped at once`() {
        assertEquals(DashReport.Engine.OFFLINE, shown())
        DashReadings.onConnectionStart()
        assertEquals(DashReport.Engine.UNKNOWN, shown())
        DashReadings.onEngine(true)
        assertEquals(DashReport.Engine.RUNNING, shown())
        DashReadings.onEngine(false)
        assertEquals(DashReport.Engine.STOPPED, shown())
        DashReadings.onEngine(null)
        assertEquals(DashReport.Engine.UNKNOWN, shown())
    }

    @Test
    fun `a new connection forgets what the one before knew`() {
        DashReadings.onConnectionStart()
        DashReadings.onEngine(true)
        DashReadings.onConnectionStart()
        assertEquals(DashReport.Engine.UNKNOWN, shown())
    }

    @Test
    fun `a reading that arrives after the connection ended does not bring the engine back`() {
        DashReadings.onConnectionStart()
        DashReadings.onEngine(true)
        DashReadings.flush()
        DashReadings.onEngine(true)
        assertEquals(DashReport.Engine.OFFLINE, shown())
        DashReadings.onEngine(null)
        DashReadings.onEngine(false)
        assertEquals(DashReport.Engine.OFFLINE, shown())
    }

    @Test
    fun `an engine state kept by a test build is ignored`() {
        DashReadingsStore(prefs).save(mapOf("ENGINE" to DashReading("01", 5_000L, 1)))
        DashReadings.attach(DashReadingsStore(prefs))
        assertTrue(DashReadings.all.value.isEmpty())
        assertEquals(DashReport.Engine.OFFLINE, shown())
    }

    @Test
    fun `forgetting the bike forgets the engine, and does not call a live connection gone`() {
        DashReadings.clear()
        assertEquals(DashReport.Engine.OFFLINE, shown())
        DashReadings.onConnectionStart()
        DashReadings.onEngine(true)
        DashReadings.clear()
        assertEquals(DashReport.Engine.UNKNOWN, shown())
    }
}
