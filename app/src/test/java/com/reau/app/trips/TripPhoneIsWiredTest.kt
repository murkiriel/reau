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
        assertTrue("fun freeBytesOf(context: Context): Long = StatFs(context.noBackupFilesDir.path).availableBytes" in phone)
        assertTrue("override fun freeBytes(): Long = freeBytesOf(context)" in phone)
    }

    @Test
    fun `the page has the recording under way look again, and with none it looks by itself, off the main thread`() {
        fun body(after: String) = watch.substringAfter(after).substringBefore("\n    }\n").lines().map { it.trim() }.filter { it.isNotEmpty() }
        assertEquals(listOf("runCatching { runs?.run?.look() ?: seeOff(context) }", "Unit"), body("suspend fun look(context: Context) = withContext(Dispatchers.IO) {"))
        assertEquals(
            listOf(
                "val room = TripRoom.isEnough(AndroidTripPhone.freeBytesOf(context), recording = true)", "val facts = AndroidTripPhone.factsOf(context, settings).copy(room = room)",
                "told.update { it.seenOff(facts) }",
            ),
            body("private fun seeOff(context: Context) {"),
        )
        assertTrue("one store for the app, or each screen would open every file again", "TripStore = kept ?: TripStore(" in watch && "::offsetOf).also { kept = it }" in watch)
    }

    @Test
    fun `an erasing is the recorder's while there is one, on its thread, and the page waits for it`() {
        assertTrue("suspend fun erase(context: Context, id: Long?): Boolean = withContext(Dispatchers.IO) { runs?.run?.erase(id) ?: eraseOff(store(context), id) }" in watch)
        fun body(after: String) = watch.substringAfter(after).substringBefore("\n    }\n").substringBefore("\n        }\n").lines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("//") }
        assertEquals(
            listOf("val gone = if (id == null) store.eraseAll() else store.erase(id)", "told.update { it.copy(changes = it.changes + 1) }", "return gone"),
            body("private fun eraseOff(store: TripStore, id: Long?): Boolean {"),
        )
        assertEquals(
            listOf(
                "val done = FutureTask { recorder.erase(id) }", "if (handler.post(done)) return runCatching { done.get(END_MS, TimeUnit.MILLISECONDS) }.getOrDefault(false)",
                "thread.join(END_MS)", "return null",
            ),
            body("override fun erase(id: Long?): Boolean? {"),
        )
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
