package com.reau.app.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The log says which day or night Android Auto was told, once for each change, and nothing of why. */
class NightSaidTest {
    private val lines = mutableListOf<String>()
    private val said = NightSaid { lines.add(it) }

    @Test
    fun `the first value is said, and then only a change`() {
        listOf(false, false, true, true, false).forEach(said::told)
        assertEquals(
            listOf(
                "day or night for Android Auto's night sensor: day",
                "day or night for Android Auto's night sensor: night",
                "day or night for Android Auto's night sensor: day",
            ),
            lines,
        )
    }

    @Test
    fun `both places that tell Android Auto go through the one that says it, with the value that was sent`() {
        val sides = File("src/main/java/com/reau/app/service/LiveSides.kt").readText()
        val tell = sides.substringAfter("private fun tellNight(receiver: AaReceiver) {").substringBefore("\n        }")
        assertTrue(tell, "val night = setup.night()" in tell && "receiver.setNight(night)" in tell && "nightSaid.told(night)" in tell)
        assertEquals("nothing else sends it", 1, Regex("""\.setNight\(""").findAll(sides).count())
        assertTrue("runCatching { tellNight(receiver) }" in sides)
        assertTrue("LiveTuning.Step.NIGHT_NOW in steps) receiver?.let { r -> scope.launch { runCatching { tellNight(r) } } }" in sides)
    }
}
