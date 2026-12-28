package com.reau.app.data

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.TimeZone
import java.util.concurrent.Executors

/** The phone goes into another time zone with the app running: the threads that had already logged follow it like the ones that had not. */
class RideDiagnosticsTimeZoneTest {
    @get:Rule val tmp = TemporaryFolder()
    private val phoneZone = TimeZone.getDefault()
    private val other = Executors.newSingleThreadExecutor()
    private lateinit var dir: File

    @Before
    fun setUp() {
        dir = tmp.newFolder("diag")
        RideDiagnostics.testOnlyUseDir(dir)
    }

    @After
    fun tearDown() {
        TimeZone.setDefault(phoneZone)
        RideDiagnostics.testOnlyReset()
        other.shutdownNow()
    }

    private fun zone(id: String) = TimeZone.setDefault(TimeZone.getTimeZone(id))

    private fun logFromAnotherThread(line: String) = other.submit { RideDiagnostics.logAndWait("ui", line) }.get()

    private fun lines() = dir.listFiles()!!.flatMap { it.readLines() }

    @Test
    fun `a thread that had already logged writes the hour of the new zone`() {
        zone("GMT+00:00")
        RideDiagnostics.startProcess("app")
        RideDiagnostics.logAndWait("ui", "before")
        zone("GMT+05:00")
        RideDiagnostics.logAndWait("ui", "after")

        fun minutes(text: String) = lines().single { it.endsWith("[ui] $text") }.let { it.substring(0, 2).toInt() * 60 + it.substring(3, 5).toInt() }
        // Rounded to the hour: the two lines may fall on both sides of a minute.
        assertEquals("hours between the two lines", 5, ((minutes("after") - minutes("before") + 24 * 60) % (24 * 60) + 1) / 60)
    }

    @Test
    fun `the threads agree on the day of the new zone, so it opens one file and not one at each line`() {
        // 26 hours apart: never on the same day.
        zone("GMT-12:00")
        RideDiagnostics.startProcess("app")
        RideDiagnostics.logAndWait("ui", "the old day")
        zone("GMT+14:00")
        repeat(4) {
            logFromAnotherThread("from another thread $it")
            RideDiagnostics.logAndWait("ui", "from the first thread $it")
        }
        assertEquals("the file of the old day and the one of the new", 2, dir.listFiles()!!.size)
    }
}
