package com.reau.app.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Where the low battery's notice (plan 35, step E, 26/11/2026) is fed from and what it shows. These are of the text of the source (the places need a Context, a notification
 * manager or the compositor's GL thread, as in the other "...IsWired" tests); the rule is held by BatteryLowWatchTest and the pill's timing by BatteryPillTest.
 */
class BatteryLowIsWiredTest {
    private fun source(path: String) = File("src/main/java/com/reau/app/$path").readText()
    private fun strings(dir: String) = File("src/main/res/$dir/strings.xml").readText()

    @Test
    fun `the service makes a watch per projection, offers it each look with the level and the charger, and tells the rider on the phone and the dash`() {
        val service = source("service/ProjectionService.kt")
        val look = service.substringAfter("private fun lookAtTheDevice()").substringBefore("private fun warnIfHot")
        assertTrue(look, "val low = BatteryLowWatch(alreadyTold = told)" in look)
        assertTrue(look, "warnIfBatteryLow(low, state)" in look)
        val warn = service.substringAfter("private fun warnIfBatteryLow").substringBefore("/**")
        assertTrue(warn, "val due = low.offer(pct, state.charging)" in warn && "val step = low.pillStep(dashUp)" in warn)
        assertTrue(warn, "if (due) {" in warn)
        assertTrue("the voice says it with the notice", warn.indexOf("ProjectionNotification.showBatteryLow(this, pct, plugged)") in 0 until warn.indexOf("RiderVoice.speak(if (plugged) VoiceCue.BATTERY_LOW_PLUGGED else VoiceCue.BATTERY_LOW)"))
        assertTrue("armed again: the ride's mark is cleared", "if (low.takeRearmed()) {" in warn && "resumeBook.clearBatteryTold()" in warn)
        assertTrue(warn, "ProjectionNotification.showBatteryLow(this, pct, plugged)" in warn)
        assertTrue(warn, "val onDash = step.asks && sides?.showBatteryLow(pct, plugged) == true" in warn)
        assertTrue(warn, "if (step.stops) {" in warn && "sides?.stopBatteryLow()" in warn)
        assertTrue(warn, "battery pill alternation stops at \$pct%: \${step.reason}" in warn)
        assertTrue("the ride log says the level", "RideDiagnostics.warn(\n                \"battery\"," in warn && "battery at \$pct% \${if (plugged) \"and falling with the charger in\" else \"with no charger\"}" in warn)
    }

    @Test
    fun `each look tells the sides whether the battery falls with the cable in, and the pod's options read it`() {
        val warn = source("service/ProjectionService.kt").substringAfter("private fun warnIfBatteryLow").substringBefore("/**")
        assertTrue(warn, warn.indexOf("sides?.batteryFallingOnCable(low.fallingOnCable)") > warn.indexOf("low.offer(pct, state.charging)"))
        val pod = source("service/PodSides.kt")
        assertTrue("PodSides keeps what it is told", "override fun batteryFallingOnCable(falling: Boolean) {\n        fallingOnCable = falling\n" in pod)
        assertTrue("and reads it", "PodOptionsSource.BatteryReading(it.batteryPercent, it.charging, fallingOnCable)" in pod)
    }

    @Test
    fun `the service takes the pill off when the projection ends, and says it`() {
        val service = source("service/ProjectionService.kt")
        val release = service.substringAfter("stopLookingAtTheDevice()\n            endBatteryPill()", "").substringBefore("clearWifiOff")
        assertTrue("the stop calls endBatteryPill after the device look stops", release.isNotEmpty())
        val end = service.substringAfter("private fun endBatteryPill()").substringBefore("/**")
        assertTrue(end, "val line = batteryLow?.endLine()" in end && "if (line == null) return" in end && "sides?.stopBatteryLow()" in end)
        assertTrue(end, "RideDiagnostics.log(\"battery\", line)" in end)
        assertTrue("nothing is taken off nor written unless the pill was alternating", end.indexOf("if (line == null) return") < end.indexOf("sides?.stopBatteryLow()"))
        val look = service.substringAfter("private fun lookAtTheDevice()").substringBefore("private fun warnIfHot")
        assertTrue(look, "batteryLow = low" in look)
    }

    @Test
    fun `a resumed projection starts the pill and does not post the notice again`() {
        val look = source("service/ProjectionService.kt").substringAfter("private fun lookAtTheDevice()").substringBefore("private fun warnIfHot")
        // the watch is made with what the mark says was told, and the pill's decision is not made from that
        assertTrue(look, "BatteryLowWatch(alreadyTold = told)" in look)
        assertTrue("the pill's step does not read the told flag", "told" !in source("service/BatteryLowWatch.kt").substringAfter("fun pillStep").substringBefore("fun pillEnds"))
    }

    @Test
    fun `the notice is in the alert channel, opens the app, and is not posted when the notifications are off`() {
        val notification = source("service/ProjectionNotification.kt")
        val show = notification.substringAfter("fun showBatteryLow").substringBefore("/**")
        assertTrue(show, "if (!manager.areNotificationsEnabled()) return false" in show)
        assertTrue(show, "Notification.Builder(context, ALERT_CHANNEL_ID)" in show)
        assertTrue(show, "Intent(context, MainActivity::class.java)" in show && ".setContentIntent(open)" in show)
        assertTrue(show, "R.string.notif_text_battery_low, pct" in show)
        assertTrue("its own id", "private const val ID_BATTERY_LOW = 5309" in notification)
    }

    @Test
    fun `the notice's words are in the four languages, with the level`() {
        for (dir in listOf("values", "values-pt", "values-es", "values-hi", "values-it", "values-th", "values-de", "values-fr", "values-in", "values-ko")) {
            val text = strings(dir)
            assertTrue("$dir: the voice's phrase, with no placeholder", Regex("""name="voice_battery_low">[^<%]+\.|name="voice_battery_low">[^<%]+।|name="voice_battery_low">[^<%]+[\u0E01-\u0E5B]</""").containsMatchIn(text))
            assertTrue(dir, Regex("""name="notif_text_battery_low">[^<]*%1\${'$'}d%%""").containsMatchIn(text))
            assertTrue(dir, Regex("""name="notif_title_battery_low">[^<]+<""").containsMatchIn(text))
        }
    }

    @Test
    fun `with the cable in the notice, the voice and the pill say their own words, and the words are in English and Portuguese`() {
        val warn = source("service/ProjectionService.kt").substringAfter("private fun warnIfBatteryLow").substringBefore("/**")
        assertTrue(warn, "val plugged = state.charging == true" in warn)
        assertTrue(warn, "if (plugged) VoiceCue.BATTERY_LOW_PLUGGED else VoiceCue.BATTERY_LOW" in warn)
        assertTrue("if (plugged) R.string.notif_text_battery_low_plugged else R.string.notif_text_battery_low" in source("service/ProjectionNotification.kt"))
        assertTrue("if (plugged) R.string.battery_pill_hint_plugged else R.string.battery_pill_hint" in source("service/LiveSides.kt"))
        for (dir in listOf("values", "values-pt")) {
            val text = strings(dir)
            assertTrue(dir, Regex("""name="notif_text_battery_low_plugged">[^<]*%1\${'$'}d%%""").containsMatchIn(text))
            assertTrue(dir, "name=\"voice_battery_low_plugged\">" in text && "name=\"battery_pill_hint_plugged\">" in text)
        }
    }

    @Test
    fun `the live sides put the pill between the call card's feed and the compositor, tell it the volume card, and release it`() {
        val live = source("service/LiveSides.kt")
        val pill = live.substringAfter("private val batteryPill = com.reau.app.dash.BatteryPill(").substringBefore("private fun callCardSwitch(")
        assertTrue(pill, "show = compositor::setCallCard" in pill)
        assertTrue(pill, "scope, ::callCardShown," in pill && "batteryPill.callChanged(WallpaperOverlays.drawn(wallpaper, notice))" in pill)
        assertTrue(pill, "override fun showBatteryLow(pct: Int, plugged: Boolean): Boolean = batteryPill.request(" in pill)
        assertTrue(pill, "override fun stopBatteryLow() = batteryPill.stop()" in pill)
        assertTrue(pill, "R.string.battery_pill_level, pct" in pill && "R.string.battery_pill_hint" in pill)
        val volume = live.substringAfter("private fun volumeCardChanged() {").substringBefore("}\n")
        assertTrue(volume, "compositor.setVolumeCard(showing)" in volume && "batteryPill.volumeChanged(showing != null)" in volume)
        assertTrue("\"battery pill\" to { batteryPill.drop() }" in live)
        assertEquals("the compositor is given the call card's slot by the pill alone", 1, Regex("""compositor::setCallCard""").findAll(live).count())
        assertTrue("the sides' answer is false without video", "fun showBatteryLow(pct: Int, plugged: Boolean): Boolean = false" in source("service/ProjectionService.kt"))
        assertTrue("and without video there is nothing to take off", "fun stopBatteryLow() = Unit" in source("service/ProjectionService.kt"))
    }

    @Test
    fun `the call card's drawing is the pill's, red all over with a battery, and the handset for a call`() {
        val ink = source("video/CallCardInk.kt")
        assertTrue(ink, "val color = if (notice.battery) RED else colorOf(CallCards.isOver(notice.card))" in ink)
        assertTrue(ink, "if (notice.battery) BATTERY else VolumeCardInk.HANDSET" in ink)
    }

    @Test
    fun `the pill makes no thread of its own, the wait is the live sides' coroutine`() {
        val pill = source("dash/BatteryPill.kt")
        assertTrue("Thread(" !in pill && "Executor" !in pill && "launch" !in pill)
    }
}
