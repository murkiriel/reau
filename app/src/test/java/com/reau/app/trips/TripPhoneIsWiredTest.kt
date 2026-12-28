package com.reau.app.trips

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Android side of the trip history, which needs a phone to run: this keeps in place what the rules tested elsewhere count on. */
class TripPhoneIsWiredTest {
    private fun source(name: String) = File("src/main/java/com/reau/app/trips/$name.kt").readText()
    private val phone = source("TripPhone")
    private val watch = source("TripWatch")

    @Test
    fun `a reading is dated by its own clock, never by the time of day, and says only what the phone said`() {
        val fix = phone.substringAfter("private fun fixOf(")
        assertTrue("atMs = location.elapsedRealtimeNanos / NS_PER_MS" in fix)
        assertFalse(Regex("""location\.(time|getTime)\b""").containsMatchIn(phone))
        for (said in listOf("hasAccuracy", "hasSpeed", "hasAltitude", "hasVerticalAccuracy")) assertTrue(said, "if (location.$said())" in fix)
        assertTrue("override fun sinceStartMs(): Long = SystemClock.elapsedRealtime()" in phone)
    }

    @Test
    fun `only the GPS is asked, once a second, on the recorder's thread, and no last known place`() {
        assertTrue("requestLocationUpdates(LocationManager.GPS_PROVIDER, PERIOD_MS, 0f, listener, looper)" in phone)
        assertTrue("PERIOD_MS = 1_000L" in phone)
        assertFalse(Regex("""NETWORK_PROVIDER|FUSED_PROVIDER|PASSIVE_PROVIDER|getLastKnownLocation|getCurrentLocation""").containsMatchIn(phone))
        assertTrue("manager?.removeUpdates(listener)" in phone)
        // An Android 10 calls them, and an app without them crashes there.
        for (old in listOf("onStatusChanged", "onProviderEnabled", "onProviderDisabled")) assertTrue(old, "override fun $old(" in phone)
        assertFalse("the ring's listener stays as it is", Regex("""GpsWatch(er)?\.|GpsOwner""").containsMatchIn(phone + watch))
    }

    @Test
    fun `each fact is read where it lives`() {
        val facts = phone.substringAfter("fun factsOf(").substringBefore("/**")
        for (read in listOf(
            "wanted = settings.tripHistoryInUse()", "useLocation = settings.useLocation", "granted(Manifest.permission.ACCESS_FINE_LOCATION) -> PlaceAccess.PRECISE",
            "granted(Manifest.permission.ACCESS_COARSE_LOCATION) -> PlaceAccess.APPROXIMATE", "?.isLocationEnabled != false",
            "ProjectionService.acceptedTypes and ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION != 0", ".with(ProjectionService.projection.value)",
        )) assertTrue(read, read in facts)
        assertTrue("ProjectionService.projection.value.phase == Phase.RUNNING" in phone)
        assertTrue("StatFs(context.noBackupFilesDir.path).availableBytes" in phone)
    }

    @Test
    fun `the signs of the Pod's rider are looked at and never made`() {
        val signs = phone.substringAfter("override fun riderSignMs()").substringBefore("override fun")
        assertTrue(signs, "if (!ProjectionService.projection.value.podMode) return null" in signs)
        assertTrue("by its age, since the two clocks are not the same", "PodRiderSigns.shared.look(onCall = false)?.let { sinceStartMs() - (MonotonicClock.nowMs() - it) }" in signs)
        assertFalse("PodRiderSigns.shared.touched" in phone + watch + source("TripRecorder"))
        assertTrue("and so is the bike's movement, for the Pod", "runs?.run?.movedMs?.let { MonotonicClock.nowMs() - (SystemClock.elapsedRealtime() - it) }" in watch)
    }

    @Test
    fun `the recorder's thread is of low priority and is over with the recording`() {
        assertTrue("HandlerThread(\"trip-recorder\", Process.THREAD_PRIORITY_BACKGROUND)" in watch)
        val end = watch.substringAfter("private class TripThread").substringAfter("override fun end() {").substringBefore("}").lines().map { it.trim() }.filter { it.isNotEmpty() }
        assertEquals(listOf("handler.removeCallbacks(tick)", "handler.post(recorder::end)", "thread.quitSafely()", "thread.join(END_MS)"), end)
        assertTrue(watch, "TripRuns(ProjectionService.projection, ProjectionService.startedAt, scope) { TripThread(app) }" in watch)
        assertTrue("CoroutineScope(SupervisorJob() + Dispatchers.Default)" in watch)
    }
}
