package com.reau.app.phone

import android.Manifest
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.reau.app.aa.AaMicrophone
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Android's real audio service under the headset's route: REau becomes the owner of the audio mode with its silent track, keeps it past the moment Android looks who really uses
 * it, and gives it back; the voice is read all along. The emulator has no Bluetooth headset: that the link opens is seen on the phone ("a ver no celular").
 */
@RunWith(AndroidJUnit4::class)
class HeadsetAudioOnDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val manager = context.getSystemService(AudioManager::class.java)
    private val audio = AndroidHeadsetAudio(context, manager)
    private val nearbyDevices = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
        context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    @After
    fun nothingIsKept() = repeat(3) { audio.leaveMode() }

    /** The audio service does what it is asked on a thread of its own. */
    private fun soon(what: () -> Boolean): Boolean {
        val end = SystemClock.elapsedRealtime() + 2_000
        while (!what() && SystemClock.elapsedRealtime() < end) Thread.sleep(20)
        return what()
    }

    private fun callTracks(): Int = manager.activePlaybackConfigurations.count { it.audioAttributes.usage == AudioAttributes.USAGE_VOICE_COMMUNICATION }

    @Test
    fun theModeIsTakenWithASilentTrackThatHoldsItAndGivenBack() {
        assertEquals("the phone is in no call", AudioManager.MODE_NORMAL, audio.mode())
        audio.takeMode()
        assertTrue("taken", soon { audio.mode() == AudioManager.MODE_IN_COMMUNICATION })
        assertTrue("with a track of that use", soon { callTracks() == 1 })
        // From Android 12, six seconds on, the mode is taken from an owner that neither plays nor records with that use.
        Thread.sleep(7_000)
        assertEquals("held", AudioManager.MODE_IN_COMMUNICATION, audio.mode())
        audio.leaveMode()
        assertTrue("given back", soon { audio.mode() == AudioManager.MODE_NORMAL })
        assertTrue("nothing plays on", soon { callTracks() == 0 })
    }

    @Test
    fun ofTwoListeningsOnlyTheLastGivesTheModeBack() {
        audio.takeMode()
        audio.takeMode()
        assertTrue("one track for both", soon { callTracks() == 1 })
        audio.leaveMode()
        Thread.sleep(500)
        assertEquals("the other still has it", AudioManager.MODE_IN_COMMUNICATION, audio.mode())
        assertEquals(1, callTracks())
        audio.leaveMode()
        assertTrue(soon { audio.mode() == AudioManager.MODE_NORMAL && callTracks() == 0 })
        audio.leaveMode()
        assertEquals("nothing held, nothing changed", AudioManager.MODE_NORMAL, audio.mode())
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
            audio.takeMode()
            read(25)
            audio.leaveMode()
            read(25)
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
