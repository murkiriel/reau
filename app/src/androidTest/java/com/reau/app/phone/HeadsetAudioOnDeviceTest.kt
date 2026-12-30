package com.reau.app.phone

import android.Manifest
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.reau.app.aa.AaMicrophone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Android's real services under the headset's route: the voice is read all along, and nothing starts without a headset. The emulator has no Bluetooth headset: that the link
 * opens is seen on the phone ("a ver no celular").
 */
@RunWith(AndroidJUnit4::class)
class HeadsetAudioOnDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val manager = context.getSystemService(AudioManager::class.java)
    private val audio = AndroidHeadsetAudio(context, manager)
    private val nearbyDevices = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
        context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    /** The audio service does what it is asked on a thread of its own. */
    private fun soon(what: () -> Boolean): Boolean {
        val end = SystemClock.elapsedRealtime() + 2_000
        while (!what() && SystemClock.elapsedRealtime() < end) Thread.sleep(20)
        return what()
    }

    @Test
    fun theVoiceIsReadAllAlongAndWaitsForASlowLook() {
        instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.RECORD_AUDIO)
        val voice = PhoneVoice(context) { }
        assertTrue(voice.open())
        try {
            val buffer = ShortArray(AaMicrophone.CHUNK_SAMPLES)
            fun read(chunks: Int) = repeat(chunks) { assertTrue(voice.read(buffer) > 0) }
            read(10)
            // A look that took 0.7 s: what was said meanwhile is all there, and comes at once.
            Thread.sleep(700)
            val start = SystemClock.elapsedRealtime()
            read(30)
            val took = SystemClock.elapsedRealtime() - start
            assertTrue("0.6 s of voice in $took ms", took < 400)
        } finally {
            voice.close()
        }
    }

    @Test
    fun withoutAHeadsetTheLinkIsNotKnownAndNothingStarts() {
        assertFalse(audio.callOnHeadset())
        val link = audio.voiceLink()
        val headset = Headset(AudioDeviceInfo.TYPE_BLUETOOTH_SCO, "00:00")
        assertNull(link.connected(headset))
        val answer = link.start(headset)
        val expected = if (nearbyDevices) setOf(LinkStart.NOT_READY, LinkStart.NO_HEADSET) else setOf(LinkStart.NO_PERMISSION)
        assertTrue("$answer", answer in expected)
        link.stop()
        repeat(2) { link.close() }
    }

    @Test
    fun whatADeadProcessLeftOnIsEndedOnceAndOnlyWithThePermission() {
        val note = context.getSharedPreferences("voice_link", Context.MODE_PRIVATE)
        note.edit().putBoolean("on", true).commit()
        try {
            AndroidVoiceLink.endLeftover(context)
            val bluetooth = context.getSystemService(BluetoothManager::class.java)?.adapter?.isEnabled == true
            if (nearbyDevices && bluetooth) {
                assertTrue("ended and forgotten", soon { !note.contains("on") })
            } else {
                Thread.sleep(500)
                assertTrue("kept for a process that can end it", note.contains("on"))
            }
        } finally {
            note.edit().clear().commit()
        }
    }
}
