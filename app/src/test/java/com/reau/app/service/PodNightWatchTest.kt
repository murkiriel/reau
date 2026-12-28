package com.reau.app.service

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Day or night told to Android Auto in the Tripper Pod mode: the pure watch with a hand clock, and where PodSides uses it (read from its source, as [PodSidesTest]). */
class PodNightWatchTest {
    private var night = false
    private val told = mutableListOf<Boolean>()
    private val waits = mutableListOf<Pair<Long, () -> Unit>>()
    private val calledOff = mutableListOf<Int>()

    private val watch = PodNightWatch(
        night = { night },
        tell = { told += it },
        schedule = { delayMs, action ->
            val number = waits.size
            waits += delayMs to action
            ({ calledOff += number })
        },
        everyMs = 60_000L,
    )

    @Test
    fun `told at the start and again at each look, with the value of that moment`() {
        watch.start()
        assertEquals(listOf(false), told)
        assertEquals(60_000L, waits.single().first)
        night = true
        waits.last().second()
        assertEquals(listOf(false, true), told)
        assertEquals("the looks go on", 2, waits.size)
    }

    @Test
    fun `a change of the settings is told at once and adds no second wait`() {
        watch.start()
        night = true
        watch.now()
        assertEquals(listOf(false, true), told)
        assertEquals(1, waits.size)
    }

    @Test
    fun `nothing is told before the start nor after the stop, and a late wait does nothing`() {
        watch.now()
        assertEquals(emptyList<Boolean>(), told)
        watch.start()
        watch.stop()
        assertEquals(listOf(0), calledOff)
        watch.now()
        waits.last().second()
        assertEquals(listOf(false), told)
        assertEquals(1, waits.size)
    }

    @Test
    fun `started again there is one wait only`() {
        watch.start()
        watch.start()
        assertEquals(listOf(0), calledOff)
    }

    @Test
    fun `the pod's sides start it with Android Auto, stop it with it, and look again when the theme or the location switch changes`() {
        val sides = File("src/main/java/com/reau/app/service/PodSides.kt").readText()
        val start = sides.substringAfter("override fun startAndroidAuto() {").substringBefore("override fun freezeRecording")
        assertTrue(start, "handler.post { nightWatch.start() }" in start)
        assertTrue(start, start.indexOf("nightWatch.start()") < start.indexOf("receiver.start()"))
        val stop = sides.substringAfter("override fun stopAndroidAuto() {").substringBefore("override fun startDash")
        assertTrue(stop, "handler.post { nightWatch.stop() }" in stop)
        val retune = sides.substringAfter("override fun retune(settings: REauSettings) {").substringBefore("private fun watchedNow")
        assertTrue(retune, "LiveTuning.Step.NIGHT_NOW in LiveTuning.steps(before, settings)" in retune)
        assertTrue(retune, "nightAtMs = NEVER\n                nightWatch.now()" in retune)
        assertTrue("told to the receiver", "receiver.setNight(isNight)" in sides)
        val tell = sides.substringAfter("tell = { isNight ->").substringBefore("schedule =")
        assertTrue("and said in the log, with the value that was sent: $tell", "nightSaid.told(isNight, tuned.mapTheme)" in tell)
        assertTrue("by the same sayer as the dash's", """NightSaid { RideDiagnostics.log("projection", it) }""" in sides)
        assertTrue("looked at afresh, not the minute's answer", "night = { nightAfresh() }," in sides)
        assertTrue("the dash mode's rule, with the rider's theme and place", "DayNight.isNightNow(s.mapTheme, SunPlace.saved(appContext, s.useLocation))" in sides)
    }
}
