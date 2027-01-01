package com.reau.app.trips

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What of the phone's side of the trips no test on a computer can run: the names that must be there, and the ones that must not. The rest is run by [AndroidTripPhoneTest], [TripWatchTest] and [TripThreadTest]. */
class TripPhoneIsWiredTest {
    private fun source(name: String) = File("src/main/java/com/reau/app/trips/$name.kt").readText()
    private val phone = source("TripPhone")
    private val watch = source("TripWatch")
    private val all = File("src/main/java/com/reau/app/trips").listFiles()!!.joinToString("\n") { it.readText() }

    @Test
    fun `there is one ask for the GPS, and no other way to a place`() {
        assertEquals(1, Regex("""\brequestLocationUpdates\(""").findAll(all).count())
        assertFalse(Regex("""NETWORK_PROVIDER|FUSED_PROVIDER|PASSIVE_PROVIDER|getLastKnownLocation|getCurrentLocation""").containsMatchIn(all))
        assertFalse("the ring's listener stays as it is", Regex("""GpsWatch(er)?\.|GpsOwner""").containsMatchIn(all))
    }

    @Test
    fun `the time and the room are the phone's`() {
        assertTrue("override fun sinceStartMs(): Long = SystemClock.elapsedRealtime()" in phone)
        assertTrue("override fun wallMs(): Long = System.currentTimeMillis()" in phone)
        assertTrue("fun freeBytesOf(context: Context): Long = StatFs(context.noBackupFilesDir.path).availableBytes" in phone)
        assertTrue("override fun freeBytes(): Long = freeBytesOf(context)" in phone)
    }

    @Test
    fun `the switch of where the bike was left reaches the recorder, and turned off takes the place away also with nothing being recorded`() {
        assertTrue("keepsSpot = settings.parkedPlace," in phone)
        assertTrue("val was = settings.keepsParked || runs == null\n        settings = now\n" in watch)
        assertTrue("if (was && !now.keepsParked) scope.launch { change(app) { it.parked.forget() } }" in watch)
    }

    @Test
    fun `the signs of the Pod's rider are never made here`() {
        assertFalse("PodRiderSigns.shared.touched" in all)
    }

    @Test
    fun `the recorder's thread is of low priority, hears the GPS and is over with the recording`() {
        val turns = source("TripThread").substringAfter("internal class HandlerTurns").substringBefore("\n}\n")
        assertTrue("HandlerThread(\"trip-recorder\", Process.THREAD_PRIORITY_BACKGROUND).apply { start() }" in turns)
        assertTrue("handler.postDelayed(work, afterMs)" in turns)
        assertTrue("        thread.quitSafely()\n        thread.join(waitMs)\n" in turns)
        assertTrue("AndroidTripPhone(context, turns.looper, { settings }) { recorder.take(it) }" in watch)
        assertTrue("TripRuns(ProjectionService.projection, ProjectionService.startedAt, scope) { open(app) }" in watch)
        assertTrue("CoroutineScope(SupervisorJob() + Dispatchers.Default)" in watch)
    }
}
