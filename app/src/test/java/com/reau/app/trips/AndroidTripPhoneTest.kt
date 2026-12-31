package com.reau.app.trips

import android.Manifest
import android.content.pm.ServiceInfo
import android.location.TestLocation
import com.reau.app.service.DashLink
import com.reau.app.service.Phase
import com.reau.app.service.PodRiderSigns
import com.reau.app.service.Projection
import com.reau.app.settings.REauSettings
import com.reau.app.util.MonotonicClock
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** The recorder's side of the phone, run against a test's Android: what it asks for, what it reads and where from. */
class AndroidTripPhoneTest {
    private val android = TestAndroid(File("unused"))
    private val asks get() = android.gps!!.asks
    private var settings = REauSettings(tripHistory = true, tripHistoryAnswered = true, useLocation = true)
    private val heard = ArrayList<TripFix>()

    private fun phone() = AndroidTripPhone(android.context, android.looper, { settings }) { heard += it }

    @After
    fun tearDown() = android.forget()

    @Test
    fun `it listens to the GPS and to nothing else, once a second, on the recorder's thread, until it lets go`() {
        val phone = phone()
        assertTrue("nobody listens before it is asked", asks.isEmpty())
        assertTrue(phone.startGps())
        val ask = asks.single()
        assertEquals("gps", ask.provider)
        assertEquals(1_000L, ask.everyMs)
        assertEquals("a bike that stands still is heard too", 0f, ask.everyM)
        assertSame(android.looper, ask.looper)
        phone.stopGps()
        assertTrue(asks.isEmpty())
    }

    @Test
    fun `a phone that gives no GPS is a false, not a crash`() {
        val phone = phone()
        android.gps!!.refusal = SecurityException("no")
        assertFalse(phone.startGps())
        phone.stopGps()
        android.gps = null
        val without = phone()
        assertFalse(without.startGps())
        without.stopGps()
    }

    @Test
    fun `a reading is dated by the clock since the phone started and says only what the phone said`() {
        phone().startGps()
        val listener = asks.single().listener
        listener.onLocationChanged(TestLocation(full = true))
        listener.onLocationChanged(TestLocation(full = false))
        assertEquals(TripFix(7_654_321, 10.5, -20.25, 4f, 12f, 750.0, 3f), heard[0])
        assertEquals("a zero that nobody measured is not a measure", TripFix(7_654_321, 10.5, -20.25, null, null, null, null), heard[1])
        // An Android 10 calls these, and an app without them crashes there.
        @Suppress("DEPRECATION") listener.onStatusChanged("gps", 0, null)
        listener.onProviderEnabled("gps")
        listener.onProviderDisabled("gps")
        assertEquals(2, heard.size)
    }

    @Test
    fun `each fact is read where it lives, each time it is asked`() {
        val phone = phone()
        val dash = Projection(Phase.RUNNING, dash = DashLink.READY)
        android.project(dash)
        android.accept(ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
        val all = TripFacts(wanted = true).with(dash)
        assertEquals(all, phone.facts())
        assertTrue(phone.isOn())
        android.granted -= Manifest.permission.ACCESS_FINE_LOCATION
        assertEquals(all.copy(place = PlaceAccess.APPROXIMATE), phone.facts())
        android.granted.clear()
        assertEquals(all.copy(place = PlaceAccess.NONE), phone.facts())
        android.granted += Manifest.permission.ACCESS_FINE_LOCATION
        android.gps!!.phoneLocation = false
        assertEquals(all.copy(phoneLocation = false), phone.facts())
        android.gps!!.phoneLocation = true
        android.accept(ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        assertEquals("a service with no location hears no GPS from behind", all.copy(serviceLocates = false), phone.facts())
        android.accept(ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
        settings = settings.copy(useLocation = false)
        assertEquals(all.copy(useLocation = false), phone.facts())
        settings = REauSettings()
        assertFalse(phone.facts().wanted)
        android.project(Projection(Phase.PREPARING))
        assertFalse(phone.isOn())
        assertFalse(phone.facts().linked)
    }

    @Test
    fun `the Pod's rider is told by the age of the last sign, and looking for one makes none`() {
        val phone = phone()
        PodRiderSigns.shared.touched()
        val sign = checkNotNull(PodRiderSigns.shared.look(onCall = false))
        // Another sign now would be at another time.
        while (MonotonicClock.nowMs() < sign + 5) Thread.sleep(1)
        android.project(Projection(Phase.RUNNING, dash = DashLink.READY))
        assertNull("the dash has no such signs", phone.riderSignMs())
        android.project(Projection(Phase.RUNNING, podMode = true))
        // The clock of the test's Android stands at 0: what is left is how long ago the sign was, by the clock it is on.
        val atMost = sign - MonotonicClock.nowMs()
        assertTrue(checkNotNull(phone.riderSignMs()) in atMost - 60_000..atMost)
        assertEquals(sign, PodRiderSigns.shared.look(onCall = false))
    }
}
