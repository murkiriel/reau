package com.reau.app.service

import com.reau.app.R
import com.reau.app.aa.AaLinkState
import com.reau.app.ui.MainLook
import com.reau.app.ui.MainLook.Warning
import com.reau.app.ui.ScreenText
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The guided repair of Android Auto (0.4.1), as the rider meets it: after a change of the USB left its server mute for two negotiations, the notification, the
 * main screen, the lock screen and the pocket's black screen say the steps (stop and start its head unit server, in its own menu) and the tap opens its settings.
 * Android Auto's settings opened by REau alone cured none of two mutes on 28/11/2026; the rider's stop and start cured four of four.
 */
class AaRepairNoticeTest {
    private val main = "src/main/java/com/reau/app/"
    private fun source(path: String) = File(main + path).readText()

    private fun running(aa: AaLinkState = AaLinkState.CONNECTING, repair: Boolean = true) =
        Projection(phase = Phase.RUNNING, androidAuto = aa, dash = DashLink.READY, aaRepair = repair)

    // -- the state ---------------------------------------------------------------------------------------------------------------

    @Test
    fun `the alarm is up while the request stands and Android Auto has no session, never for a card or a stopped projection`() {
        assertTrue(running(AaLinkState.CONNECTING).repairAlarm)
        assertTrue(running(AaLinkState.UNRESPONSIVE).repairAlarm)
        assertFalse("a session is there", running(AaLinkState.ACTIVE).repairAlarm)
        assertFalse(running(repair = false).repairAlarm)
        assertFalse(running().copy(card = true).repairAlarm)
        assertFalse(Projection(aaRepair = true).repairAlarm)
    }

    @Test
    fun `the headline is the repair, before the not-responding and the server-off ones`() {
        assertEquals(Headline.ANDROID_AUTO_REPAIR, running(AaLinkState.UNRESPONSIVE).headline)
        assertEquals(Headline.ANDROID_AUTO_REPAIR, running(AaLinkState.SERVER_OFF).headline)
        assertEquals(Headline.ANDROID_AUTO_UNRESPONSIVE, running(AaLinkState.UNRESPONSIVE, repair = false).headline)
    }

    // -- the words ---------------------------------------------------------------------------------------------------------------

    @Test
    fun `each place has its words, and the card, the line and the notice say the same thing`() {
        assertEquals(R.string.headline_android_auto_repair, ScreenText.headline(Headline.ANDROID_AUTO_REPAIR))
        assertEquals(R.string.sub_aa_repair, MainLook.sub(running()))
        assertEquals(R.string.notif_title_aa_repair to R.string.notif_text_aa_repair, ProjectionNotification.contentFor(Headline.ANDROID_AUTO_REPAIR))
        assertEquals(
            "the headline's notification is no other's", 1,
            Headline.entries.count { ProjectionNotification.contentFor(it).second == R.string.notif_text_aa_repair },
        )
        assertEquals(ProjectionNotification.colorFor(Headline.ANDROID_AUTO_UNRESPONSIVE), ProjectionNotification.colorFor(Headline.ANDROID_AUTO_REPAIR))
    }

    @Test
    fun `the main screen's card comes first and takes the not-responding card's place`() {
        val fine = com.reau.app.ui.BatteryUi(saverOn = false, exempt = true)
        assertEquals(listOf(Warning.REPAIR), MainLook.warnings(running(AaLinkState.CONNECTING), fine))
        assertEquals("the third mute says 'not responding': not twice", listOf(Warning.REPAIR), MainLook.warnings(running(AaLinkState.UNRESPONSIVE), fine))
        assertEquals(listOf(Warning.UNRESPONSIVE), MainLook.warnings(running(AaLinkState.UNRESPONSIVE, repair = false), fine))
        assertEquals("the repair's steps come before the others", listOf(Warning.REPAIR, Warning.SERVER_OFF), MainLook.warnings(running(AaLinkState.SERVER_OFF), fine))
        assertEquals(
            listOf(Warning.REPAIR, Warning.BATTERY_SAVER),
            MainLook.warnings(running(AaLinkState.CONNECTING), com.reau.app.ui.BatteryUi(saverOn = true, exempt = true)),
        )
    }

    @Test
    fun `the texts name the two menu items and warn against the one below them, in every language`() {
        for ((folder, items) in mapOf(
            "values" to listOf("Stop head unit server", "Start head unit server", "Quit developer mode"),
            "values-pt" to listOf("Parar servidor da unid. princ.", "Iniciar servidor da unidade principal", "Sair do modo de desenvolvedor"),
            "values-es" to listOf("Parar servidor unidad principal", "Iniciar servidor de la unidad principal", "Salir de modo de desarrollador"),
            "values-hi" to listOf("मुख्य इकाई सर्वर बंद करें", "मुख्य इकाई सर्वर प्रारंभ करें", "डेवलपर मोड से बाहर निकलें"),
            "values-it" to listOf("Arresta server unità principale", "Avvia server unità principale", "Esci da modalità sviluppatore"),
            "values-th" to listOf("\\\"หยุดเซิร์ฟเวอร์เครื่องเสียง\\\"", "\\\"เริ่มเซิร์ฟเวอร์เครื่องเสียง\\\"", "\\\"ออกจากโหมดนักพัฒนาซอฟต์แวร์\\\""),
            "values-de" to listOf("\\\"Server für Infotainmentsystem stoppen\\\"", "\\\"Server für Infotainmentsystem starten\\\"", "\\\"Entwicklermodus beenden\\\""),
            "values-fr" to listOf("\\\"Arrêter serveur unité principale\\\"", "\\\"Démarrer serveur unité princ.\\\"", "\\\"Quitter le mode développeur\\\""),
            "values-in" to listOf("\\\"Hentikan server head unit\\\"", "\\\"Mulai server head unit\\\"", "\\\"Keluar dari mode pengembang\\\""),
            "values-ko" to listOf("\\\"헤드 유닛 서버 중지\\\"", "\\\"헤드 유닛 서버 시작\\\"", "\\\"개발자 모드 종료\\\""),
        )) {
            val xml = File("src/main/res/$folder/strings.xml").readText()
            val card = Regex("""<string name="aa_repair_warning">(.*?)</string>""", RegexOption.DOT_MATCHES_ALL).find(xml)?.groupValues?.get(1) ?: error("$folder: no card text")
            for (item in items) assertTrue("$folder: $item", item in card)
            for (name in listOf("notif_title_aa_repair", "notif_text_aa_repair", "headline_android_auto_repair", "sub_aa_repair", "warn_aa_repair_title", "lock_aa_repair")) {
                assertTrue("$folder: $name", Regex("""<string name="$name">[^<]+</string>""").containsMatchIn(xml))
            }
        }
        // The Hindi text is marked as not reviewed by a native speaker, like the rest of that file.
        assertTrue(File("src/main/res/values-hi/strings.xml").readText().contains("reparo guiado (tradução sem revisão de falante nativo"))
    }

    // -- the alert ---------------------------------------------------------------------------------------------------------------

    @Test
    fun `the alert comes once with the state that raises the alarm and goes with the one that ends it`() {
        val before = running(repair = false)
        val raised = running(repair = true)
        assertEquals(listOf(StateAlerts.Alert.AA_REPAIR_SHOW), StateAlerts.between(before, raised))
        assertTrue("said once", StateAlerts.between(raised, raised.copy(androidAuto = AaLinkState.UNRESPONSIVE)).isEmpty())
        assertEquals(listOf(StateAlerts.Alert.AA_REPAIR_CLEAR), StateAlerts.between(raised, raised.copy(androidAuto = AaLinkState.ACTIVE)))
        assertEquals(listOf(StateAlerts.Alert.AA_REPAIR_CLEAR), StateAlerts.between(raised, raised.copy(aaRepair = false)))
        assertEquals("a stop takes it away", listOf(StateAlerts.Alert.AA_REPAIR_CLEAR), StateAlerts.between(raised, Projection(stopping = true)))
    }

    @Test
    fun `the service tells it and takes it away with the projection, and the tap opens Android Auto's settings by the app`() {
        val service = source("service/ProjectionService.kt")
        assertTrue(service, "StateAlerts.Alert.AA_REPAIR_SHOW -> {" in service && "ProjectionNotification.showAaRepair(this)" in service)
        assertTrue(service, "StateAlerts.Alert.AA_REPAIR_CLEAR -> ProjectionNotification.clearAaRepair(this)" in service)
        assertTrue("the end of the projection takes it away", "ProjectionNotification.clearAaRepair(this@ProjectionService)" in service)
        val notification = source("service/ProjectionNotification.kt")
        val show = notification.substringAfter("fun showAaRepair(").substringBefore("fun clearAaRepair")
        assertTrue(show, "createAlertChannel(context)" in show && "ALERT_CHANNEL_ID" in show)
        assertTrue("the alert's tap", ".setContentIntent(openAaSettings(context))" in show)
        assertTrue(
            "the ongoing notice of that headline too",
            "val open = if (headline == Headline.ANDROID_AUTO_REPAIR) openAaSettings(context)" in notification,
        )
        val activity = source("MainActivity.kt")
        assertTrue(activity, "openSettingsFromNotice(intent)" in activity.substringAfter("override fun onNewIntent("))
        val opens = activity.substringAfter("private fun openSettingsFromNotice(").substringBefore("private fun quickStart")
        assertTrue("the same way as the card's button, which notes the way back", "openAndroidAutoSettings()" in opens)
        val takes = notification.substringAfter("fun takesAaSettingsTap(").substringBefore("private fun openAaSettings(")
        assertTrue(takes, "intent.removeExtra(EXTRA_OPEN_AA_SETTINGS)" in takes && "return opensAaSettings(asked, recreated, fromHistory)" in takes)
        // The destination is the one the code already uses for the card's button.
        assertTrue("AndroidAutoStore.open(this" in activity.substringAfter("private fun openAndroidAutoSettings()"))
        assertTrue(source("aa/AndroidAuto.kt").contains("""setClassName(PACKAGE, SETTINGS_ACTIVITY)"""))
    }

    @Test
    fun `a new tap opens Android Auto's settings, at the first creation and by onNewIntent`() {
        assertTrue("app closed or dead with no task", ProjectionNotification.opensAaSettings(true, recreated = false, fromHistory = false))
        assertTrue("onNewIntent gives neither mark", ProjectionNotification.opensAaSettings(true))
        assertFalse("an intent without the extra asks for nothing", ProjectionNotification.opensAaSettings(false))
    }

    @Test
    fun `the intent given back by the system does not open them again`() {
        assertFalse("recreated, the process having died or not", ProjectionNotification.opensAaSettings(true, recreated = true))
        assertFalse("opened from the recent apps", ProjectionNotification.opensAaSettings(true, fromHistory = true))
        assertFalse(ProjectionNotification.opensAaSettings(true, recreated = true, fromHistory = true))
    }

    @Test
    fun `the activity tells a recreation and the recent apps from a new tap`() {
        val activity = source("MainActivity.kt")
        val create = activity.substringAfter("override fun onCreate(").substringBefore("override fun onNewIntent(")
        assertTrue("onCreate says both", "openSettingsFromNotice(intent, recreated = savedInstanceState != null, fromHistory)\n" in create)
        val again = activity.substringAfter("override fun onNewIntent(").substringBefore("private fun openSettingsFromNotice(")
        assertTrue("a new intent is a new tap, whatever the activity was launched by", "openSettingsFromNotice(intent)\n" in again)
        val opens = activity.substringAfter("private fun openSettingsFromNotice(").substringBefore("private fun quickStart")
        assertTrue(opens, "if (!com.reau.app.service.ProjectionNotification.takesAaSettingsTap(intent, recreated, fromHistory)) return" in opens)
    }

    @Test
    fun `the receiver's request reaches the machine`() {
        val sides = source("service/LiveSides.kt")
        assertTrue(sides, "options.copy(onRepair = { needed -> report(ProjectionEvent.AndroidAutoRepair(needed)) })" in sides)
        assertNull(ProjectionMachine.step(running(repair = false), ProjectionEvent.AndroidAutoRepair(false)).effects.firstOrNull())
    }

    // -- the lock screen and the pocket --------------------------------------------------------------------------------------

    @Test
    fun `the lock screen says it and the black screen of the pocket gives way while it is up`() {
        val lock = source("ui/ScreenLockMode.kt")
        assertTrue(lock, "repairNoticeChanged(it.repairAlarm)" in lock)
        assertTrue(lock, "pocketChanged(pocket.notice(up, SystemClock.elapsedRealtime()))" in lock)
        val screen = source("ui/ScreenLockScreen.kt")
        assertTrue(screen, "RepairNotice(mode)" in screen)
        val notice = source("ui/ScreenLockNotice.kt")
        assertTrue(notice, "if (mode.repairNotice) {" in notice && "R.string.lock_aa_repair" in notice)
        assertFalse("never an early return out of the content", screen.substringAfter("internal fun ScreenLockScreen(").substringBefore("private fun PocketBlack").contains("return@"))
    }
}
