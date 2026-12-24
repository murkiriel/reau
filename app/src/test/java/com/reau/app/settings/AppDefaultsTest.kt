package com.reau.app.settings

import com.reau.app.data.KeystoreBackedPrefsTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The settings chosen after use are what a new install starts with. Not the debug ones (recordings, detailed log:
 * on in a debug build, off in a release), not the slow pace experiment (decided after its report), and the card picture apart.
 */
class AppDefaultsTest {
    // The owner's own page (28/10/2026): the app menu and Gemini in the media mode, zoom on the map mode's sides.
    private val joystick = "media.up.once=HOME;media.down.once=ASSISTANT;map.left.once=ZOOM_OUT;map.right.once=ZOOM_IN"

    @Test
    fun `a new install starts with the chosen defaults`() {
        val s = REauSettings.defaultsOf(debugBuild = false)
        assertEquals(180, s.density)
        assertEquals(0 to 0, s.marginW to s.marginH)
        // The fits of the owner's phone, taken as the defaults on 25/10/2026 and again on 28/10/2026 (the apps' crop 64% at -34, 54) (no zoom, no black bands)
        assertEquals(FitParams(Fit.WHOLE_VISIBLE, 64, -34, 54, 0, 0), s.appsFit) // the apps' move 0 since 21/11/2026 (it was 20)
        assertEquals(FitParams(Fit.WHOLE_VISIBLE, 90, 32, 20, 20, 0), s.menuFit)
        assertEquals(FitParams(Fit.CROP, 75, 96, 62, 0, 0), s.navFit)
        // The video is fixed in a debug and in a release build, at the Original pace by default (4 fps on profile A, since 21/11/2026; FixedProfilesTest, VideoPaceSettingsTest).
        assertEquals(4, s.fpsCeiling)
        assertEquals(4, s.sanitized(debugBuild = false).fpsCeiling)
        assertEquals(MapTheme.AUTO, s.mapTheme)
        assertEquals(DrivingSideMode.AUTO, s.drivingSideMode)
        assertEquals(com.reau.app.dash.NavProfileMode.PESSIMISTA, s.navProfileMode)
        assertEquals(joystick, s.joystick)
        val on = listOf(s.maneuverData, s.autoJoinWifi, s.dashMusic, s.dashCaller,
            s.dashMask, s.phoneTouch, s.rideLog, s.maneuverFpsProfile, s.speedFpsProfile, s.aaNewProtocol,
            s.useLocation, s.dashPhoneStatus, s.dashAlbumArt, s.answerCalls, s.gemini)
        assertEquals(
            "manobra, Wi-Fi, música, quem liga, máscara, toque, registro, perfil por manobra, perfil por velocidade, protocolo 1.7, " +
                "localização, estado do celular, capa do álbum, atender ligação, Gemini (as quatro últimas só funcionam com a permissão liberada)",
            List(15) { true },
            on,
        )
        val off = listOf(s.maneuverRing)
        assertEquals("anel de manobras (o painel fica mais limpo)", List(1) { false }, off)
        // The debug options come on in a debug build (the owner's phone, 28/10/2026) and are written as the build type, so off in a release.
        assertEquals(List(3) { com.reau.app.BuildConfig.DEBUG }, listOf(s.recordVideo, s.recordSessions, s.detailedLog))
        assertEquals("o registro de diagnóstico vem ligado também na produção", true, s.rideLog)
        assertEquals("o tempo sem o painel", 20, s.noDashStopMinutes)
        assertEquals("nunca na build de debug, 30 dias na produção", if (com.reau.app.BuildConfig.DEBUG) 0 else 30, s.logKeepDays)
    }

    @Test
    fun `an empty store loads the same, and the defaults are already sane`() {
        assertEquals(REauSettings.defaultsOf(debugBuild = false), REauSettings.defaultsOf(debugBuild = false).sanitized())
        assertEquals(REauSettings.defaultsOf(debugBuild = false), SettingsStore(KeystoreBackedPrefsTest.FakePrefs(), debugBuild = false).load())
    }

    @Test
    fun `a crop saved centred stays centred, the default place is only for nothing saved`() {
        val prefs = KeystoreBackedPrefsTest.FakePrefs()
        val centred = REauSettings.defaultsOf(debugBuild = false).copy(cropX = null, cropY = null, menuFit = REauSettings.DEFAULT_MENU_FIT.copy(cropX = null, cropY = null))
        SettingsStore(prefs, debugBuild = false).save(centred)
        val back = SettingsStore(prefs, debugBuild = false).load()
        assertEquals(null to null, back.cropX to back.cropY)
        assertEquals(null to null, back.menuFit?.cropX to back.menuFit?.cropY)
    }

    /**
     * The default wallpaper (the owner's choice of 17/12/2026, a road at dusk) is the dash's frame size and already cut to the glass: black outside the dome, the picture
     * inside it; and it is no longer the measuring grid (whose frame had a red border in the corners).
     */
    @Test
    fun `the default wallpaper is the road at dusk, 526 by 300 and cut to the glass`() {
        val image = javax.imageio.ImageIO.read(java.io.File("src/main/res/drawable-nodpi/grade_medicao.png"))
        assertEquals(526 to 300, image.width to image.height)
        fun rgb(x: Int, y: Int) = image.getRGB(x, y) and 0xFFFFFF
        for ((x, y) in listOf(0 to 0, 525 to 0, 0 to 120, 525 to 120)) assertEquals("outside the glass at $x,$y", 0, rgb(x, y))
        val sun = rgb(263, 170)
        assertTrue("the sun at the horizon is warm and bright", (sun shr 16 and 0xFF) > 200 && (sun shr 8 and 0xFF) > 150)
        val stripe = rgb(263, 264)
        assertTrue("the road's centre stripe is gold", (stripe shr 16 and 0xFF) > 180 && (stripe and 0xFF) < 80)
    }

    /** The default wallpaper goes inside the app as the card's default (the resource keeps the name of the grid it replaced). */
    @Test
    fun `the card starts with the built-in wallpaper, and the legibility card once chosen stays`() {
        assertEquals("android.resource://com.reau.app/drawable/grade_medicao", REauSettings.defaultsOf(debugBuild = false).cardImage)
        assertEquals("grade_medicao", com.reau.app.card.CardName.of(REauSettings.defaultsOf(debugBuild = false).cardImage!!))
        assertEquals(REauSettings.defaultsOf(debugBuild = false).cardImage, SettingsStore(KeystoreBackedPrefsTest.FakePrefs(), debugBuild = false).load().cardImage)
        val prefs = KeystoreBackedPrefsTest.FakePrefs()
        SettingsStore(prefs, debugBuild = false).save(REauSettings.defaultsOf(debugBuild = false).copy(cardImage = null))
        assertEquals("the legibility card, chosen, is not the default again", null, SettingsStore(prefs, debugBuild = false).load().cardImage)
    }

    @Test
    fun `what a phone stored is kept`() {
        val prefs = KeystoreBackedPrefsTest.FakePrefs()
        prefs.edit().putInt("density", 220).putString("fit", "FILL_DOME").putInt("fps_ceiling", 16)
            .putBoolean("menu_fit_on", false).putBoolean("gemini", false).putString("joystick", "media.up.once=HOME").apply()
        val s = SettingsStore(prefs, debugBuild = false).load()
        assertEquals(220, s.density)
        assertEquals("the fill-the-dome of before reads as the whole picture", Fit.WHOLE_VISIBLE, s.fit)
        // But for the video, which an older store gets conservative once (the old pace key is not read: the video is fixed at the default pace, 4 fps).
        assertEquals(4, s.fpsCeiling)
        assertEquals("the menu's own fit switched off stays off", null, s.menuFit)
        assertEquals(false, s.gemini)
        assertEquals("media.up.once=HOME", s.joystick)
    }
}
