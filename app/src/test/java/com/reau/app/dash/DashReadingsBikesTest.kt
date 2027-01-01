package com.reau.app.dash

import com.reau.app.data.KeystoreBackedPrefsTest.FakePrefs
import java.util.concurrent.Executor
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** One set of the dash's readings for each motorcycle. */
class DashReadingsBikesTest {
    private val prefs = FakePrefs()
    private val store = DashReadingsStore(prefs)
    private val lines = ArrayList<String>()
    private lateinit var saver: Executor
    private lateinit var say: (String) -> Unit

    @Before
    fun setUp() {
        saver = DashReadings.saver
        say = DashReadings.say
        DashReadings.saver = Executor { it.run() }
        DashReadings.say = { lines += it }
        DashReadings.attach(null)
        DashReadings.attach(store)
        DashReadings.clear()
    }

    @After
    fun tearDown() {
        DashReadings.flush()
        DashReadings.clear()
        DashReadings.attach(null)
        DashReadings.saver = saver
        DashReadings.say = say
    }

    private fun connect(bike: Int, range: Int) {
        DashReadings.onConnectionStart()
        DashReadings.onValue(0x0C, 0x07, byteArrayOf(range.toByte()))
        DashReadings.use(bike, connected = true)
    }

    private fun shown() = DashReadings.all.value["0C07"]?.hex

    @Test
    fun `another motorcycle neither mixes with the one before nor erases it`() {
        DashReadings.use(1)
        connect(1, 10)
        DashReadings.flush()
        DashReadings.onConnectionStart()
        DashReadings.onValue(0x0C, 0x07, byteArrayOf(20))
        assertEquals("held while it is not known whose it is", "0A", shown())
        DashReadings.use(2, connected = true)
        DashReadings.flush()
        assertEquals("14", shown())
        assertEquals("0A", store.load(1).getValue("0C07").hex)
        assertEquals("14", store.load(2).getValue("0C07").hex)
        DashReadings.use(1)
        assertEquals("0A", shown())
    }

    @Test
    fun `one looked at while another is connected does not receive what that one says`() {
        DashReadings.use(1)
        connect(1, 10)
        DashReadings.flush()
        connect(2, 20)
        DashReadings.use(1)
        assertEquals("0A", shown())
        DashReadings.onValue(0x0C, 0x07, byteArrayOf(21))
        DashReadings.flush()
        assertEquals("0A", store.load(1).getValue("0C07").hex)
        assertEquals("15", store.load(2).getValue("0C07").hex)
    }

    @Test
    fun `forgetting one leaves the others`() {
        DashReadings.use(1)
        connect(1, 10)
        DashReadings.flush()
        connect(2, 20)
        DashReadings.flush()
        DashReadings.clear(1)
        assertTrue(store.load(1).isEmpty())
        assertEquals("14", shown())
        DashReadings.clear(2)
        assertNull(shown())
        assertTrue(store.load(2).isEmpty())
    }

    @Test
    fun `the set with no number is handed to a motorcycle once, and never over what it has`() {
        DashReadings.onValue(0x0C, 0x07, byteArrayOf(10))
        DashReadings.flush()
        assertTrue(store.adopt(3))
        assertEquals("0A", store.load(3).getValue("0C07").hex)
        assertTrue(store.load(null).isEmpty())
        store.save(mapOf("0C07" to DashReading("14", 1, 1)))
        assertTrue(store.adopt(3))
        assertEquals("0A", store.load(3).getValue("0C07").hex)
        assertEquals("14", store.load(null).getValue("0C07").hex)
    }

    @Test
    fun `a change of firmware is said of the same motorcycle alone`() {
        fun version(bike: Int, last: Char) {
            DashReadings.onConnectionStart()
            DashReadings.onValue(0x0B, 0x02, "app:1.0.$last".toByteArray())
            DashReadings.use(bike, connected = true)
            DashReadings.flush()
        }
        DashReadings.use(1)
        version(1, '1')
        version(2, '2')
        assertTrue(lines.none { "changed" in it })
    }
}
