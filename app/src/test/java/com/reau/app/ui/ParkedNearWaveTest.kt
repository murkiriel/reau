package com.reau.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The two waves of "close by", on the card "Where I parked". */
class ParkedNearWaveTest {
    private val disc = 60f
    private val rim = 108f

    @Test
    fun `a wave leaves the disc and is gone at the rim`() {
        val start = nearWave(0f, second = false)
        assertTrue("it comes out from under the disc", start.first < disc)
        assertEquals(1f, start.second, 0.001f)
        val end = nearWave(0.999f, second = false)
        assertEquals(rim, end.first, 0.2f)
        assertEquals("no jump when it begins again", 0f, end.second, 0.01f)
    }

    @Test
    fun `it only grows and only fades on the way`() {
        val way = (0..99).map { nearWave(it / 100f, second = false) }
        way.zipWithNext { a, b ->
            assertTrue(b.first > a.first)
            assertTrue(b.second < a.second)
        }
        assertTrue("never out of the drawing", way.all { it.first <= rim })
    }

    @Test
    fun `the second is half a way behind and begins again on its own`() {
        assertEquals(nearWave(0.75f, second = false).first, nearWave(0.25f, second = true).first, 0.01f)
        assertEquals(nearWave(0.25f, second = false).first, nearWave(0.75f, second = true).first, 0.01f)
    }

    @Test
    fun `with the animations off they stand where the drawing has them`() {
        assertEquals(84f to 0.75f, nearWave(null, second = false))
        assertEquals(rim to 0.45f, nearWave(null, second = true))
    }

    @Test
    fun `the mark moves only with the animations on`() {
        val mark = File("src/main/java/com/reau/app/ui/TripParkedDial.kt").readText().substringAfter("fun ParkedNearMark(").substringBefore("\n}\n")
        assertTrue(Regex("""val step = if \(rememberAnimationsOn\(\)\) \{\s+rememberInfiniteTransition""").containsMatchIn(mark))
        assertTrue("read where it is drawn", "nearWave(step?.value, second)" in mark.substringAfter("Canvas("))
    }
}
