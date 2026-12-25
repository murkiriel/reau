package com.reau.app.service

import android.net.Network
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.reau.app.aa.AaReceiver
import com.reau.app.aa.AaScreen
import com.reau.app.aa.AaScreens
import com.reau.app.aa.FakeAndroidAutoPeer
import com.reau.app.aa.FakeAndroidAutoVideo
import com.reau.app.data.RideDiagnostics
import com.reau.app.settings.REauSettings
import com.reau.app.video.PictureLook
import com.reau.app.video.TestH264Source
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.net.ServerSocket
import java.util.concurrent.atomic.AtomicInteger

/**
 * The side bar's wiring in [LiveSides], on the real sides with a fake Android Auto and no dash: when the installed version is read, when the bar starts and stops reading
 * the picture, and what the ride log says of it. What the choice itself decides is BarChoiceTest's.
 */
@RunWith(AndroidJUnit4::class)
class BarWiringTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val aaPort = ServerSocket(0).use { it.localPort }
    private val settings = REauSettings()

    @Volatile private var installed = "18.3"
    private val reads = AtomicInteger()
    private var sides: LiveSides? = null
    private var androidAuto: FakeAndroidAutoPeer? = null
    private var video: FakeAndroidAutoVideo? = null
    private val marker = "bar-${System.nanoTime()}"

    private val noDash = object : DashLinkUp {
        override fun start(onReady: (ssid: String, network: Network?) -> Unit, onFailed: (String) -> Unit) = Unit
        override fun stop() = Unit
    }

    @Before
    fun setUp() {
        AaScreens.watch.pin(null)
        AaScreens.watch.reset()
        RideDiagnostics.logAndWait("test", marker)
        sides = LiveSides(
            context, {},
            LiveSides.Setup(
                aaOptions = AaReceiver.Options(aaPort, AaReceiver.Timing(redialMs = 300, afterDropMs = 200), wake = {}),
                linkUp = { _, _ -> noDash },
                settings = settings,
                aaVersion = {
                    reads.incrementAndGet()
                    installed
                },
            ),
        )
    }

    @After
    fun tearDown() {
        sides?.stopAndroidAuto()
        sides?.release()
        video?.close()
        androidAuto?.close()
        AaScreens.watch.reset()
    }

    private fun await(what: String, condition: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + 30_000
        while (!condition() && SystemClock.elapsedRealtime() < deadline) Thread.sleep(50)
        assertTrue("$what:\n${said().joinToString("\n")}", condition())
    }

    /** The ride log's lines of the bar since this test began. */
    private fun said(): List<String> {
        RideDiagnostics.logAndWait("test", "$marker-look")
        val newest = java.io.File(context.filesDir, "diag").listFiles { f -> f.name.startsWith("ride-") }!!.maxByOrNull { it.lastModified() }!!
        return newest.readText().substringAfter(marker).lines().filter { "aa-screen: Android Auto " in it }
    }

    private fun androidAutoComesUp() {
        val peer = FakeAndroidAutoPeer(listenOn = aaPort)
        androidAuto = peer
        video = FakeAndroidAutoVideo(peer, TestH264Source.encode(frames = 15, keyframeEvery = 15))
    }

    @Test
    fun theVersionIsReadBeforeAProjectionsFirstLook() {
        assertFalse("nothing was read yet", sides!!.barReads)
        sides!!.startAndroidAuto() // no Android Auto answers: no session, no look
        assertTrue("the bar reads from the start", sides!!.barReads)
        assertEquals(1, reads.get())
    }

    @Test
    fun eachAndroidAutoSessionReadsTheVersionAgainAndSaysWhichNetReads() {
        installed = "18.2"
        sides!!.startAndroidAuto()
        assertFalse(sides!!.barReads)
        installed = "18.3" // Android Auto updated itself before the session
        androidAutoComesUp()
        await("the session's line") { said().any { "Android Auto 18.3, the side bar has a say" in it } }
        assertTrue(sides!!.barReads)
        Thread.sleep(3_000) // pictures looked at: none of them asks for the version
        assertEquals("at the start and at the session, never at a look", 2, reads.get())
    }

    @Test
    fun theSwitchTurnedOffWhileRunningStopsTheBarGivesTheCropBackAndIsSaid() {
        sides!!.startAndroidAuto()
        assertTrue(sides!!.barReads)
        // The net says the map and the bar says it is not one: the crop parts from the screen.
        var now = 100_000L
        val watch = AaScreens.watch
        repeat(40) {
            if (watch.crop.value == watch.screen.value) {
                now += 1_000
                watch.look(PictureLook.Kind.MAP, now, bar = PictureLook.Kind.APPS)
            }
        }
        assertEquals(AaScreen.NAV, watch.screen.value)
        assertNotEquals("the bar holds the crop", watch.screen.value, watch.crop.value)
        sides!!.retune(settings.copy(barMap = false))
        assertFalse(sides!!.barReads)
        assertEquals("the crop is the screen's again", watch.screen.value, watch.crop.value)
        assertTrue(said().toString(), said().any { "switched off" in it })
    }
}
