package com.reau.app.dash

import com.reau.app.data.KeystoreBackedPrefsTest.FakePrefs
import java.util.concurrent.Executor
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * The engine on "Dados da moto" (31/12/2026): only the state [EngineWatch] tells is kept, never the raw 0C26 (it changes at almost every
 * reading), and a state kept from before is never taken for the engine now.
 */
class DashReadingsEngineTest {
    private val queue = ArrayDeque<Runnable>()
    private val prefs = FakePrefs()
    private val savedSaver = DashReadings.saver

    private fun runQueue() {
        while (true) (queue.removeFirstOrNull() ?: return).run()
    }

    private fun shown() = DashReport.engine(DashReadings.all.value[DashReport.ENGINE_KEY], DashReadings.engineLive.value)

    @Before
    fun setUp() {
        DashReadings.saver = Executor { queue.addLast(it) }
        DashReadings.attach(DashReadingsStore(prefs))
        DashReadings.clear()
        runQueue()
    }

    @After
    fun tearDown() {
        DashReadings.clear()
        DashReadings.testOnlyDetach()
        DashReadings.saver = savedSaver
    }

    @Test
    fun `the raw 0C26 is neither shown nor stored`() {
        DashReadings.onValue(0x0C, 0x26, byteArrayOf(0xE8.toByte()), 10_000L)
        DashReadings.flush()
        runQueue()
        assertTrue(DashReadings.all.value.isEmpty())
        assertTrue("stored: ${prefs.all}", prefs.all.isEmpty())
    }

    @Test
    fun `the state is stored when it changes, not at each reading, and once more when the connection ends`() {
        DashReadings.onEngine(true, 10_000L)
        runQueue()
        assertEquals("01|10000|1", prefs.getString(DashReport.ENGINE_KEY, null))
        DashReadings.onEngine(true, 20_000L)
        DashReadings.onEngine(true, 30_000L)
        assertTrue("the same state was written again", queue.isEmpty())
        DashReadings.onEngine(false, 40_000L)
        runQueue()
        assertEquals("00|40000|4", prefs.getString(DashReport.ENGINE_KEY, null))
        DashReadings.onEngine(false, 50_000L)
        assertTrue("the same state was written again", queue.isEmpty())
        DashReadings.flush()
        runQueue()
        assertEquals("when it was last read", "00|50000|5", prefs.getString(DashReport.ENGINE_KEY, null))
        DashReadings.flush()
        assertTrue("a second end writes again", queue.isEmpty())
    }

    @Test
    fun `a change and the first word of a connection reach the screen at once`() {
        DashReadings.onEngine(true, 10_000L)
        assertEquals(DashReport.Engine(true, null), shown())
        DashReadings.onEngine(false, 10_100L) // within the second the screen is otherwise held for
        assertEquals(DashReport.Engine(false, null), shown())
        DashReadings.flush()
        DashReadings.onEngine(false, 10_200L) // the same state, but the first word of this connection
        assertEquals(DashReport.Engine(false, null), shown())
    }

    @Test
    fun `after the connection ends the state is an old one, with its time`() {
        DashReadings.onEngine(true, 10_000L)
        DashReadings.onEngine(true, 10_100L) // held back from the screen until the end
        DashReadings.flush()
        assertFalse(DashReadings.engineLive.value)
        assertEquals(DashReport.Engine(true, 10_100L), shown())
    }

    @Test
    fun `a new connection that has not told it yet shows the old state as old`() {
        DashReadings.onEngine(true, 10_000L)
        DashReadings.onEngine(null, 20_000L)
        assertEquals(DashReport.Engine(true, 10_000L), shown())
    }

    @Test
    fun `a state kept from an earlier run comes back as an old one`() {
        DashReadingsStore(prefs).save(mapOf(DashReport.ENGINE_KEY to DashReading("00", 5_000L, 1)))
        DashReadings.attach(DashReadingsStore(prefs))
        assertEquals(DashReport.Engine(false, 5_000L), shown())
    }

    @Test
    fun `forgetting the bike forgets the engine too`() {
        DashReadings.onEngine(true, 10_000L)
        DashReadings.clear()
        runQueue()
        assertNull(shown())
        assertFalse(DashReadings.engineLive.value)
        assertTrue("still stored: ${prefs.all}", prefs.all.isEmpty())
    }

    @Test
    fun `a connection that never knew the engine leaves nothing`() {
        DashReadings.onEngine(null, 10_000L)
        DashReadings.flush()
        runQueue()
        assertNull(shown())
        assertTrue(prefs.all.isEmpty())
    }
}
