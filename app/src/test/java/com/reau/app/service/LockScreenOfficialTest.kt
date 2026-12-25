package com.reau.app.service

import com.reau.app.data.LockModeNotice.Kind
import com.reau.app.ui.LockModeNoticeLook
import com.reau.app.ui.LockModeNoticeLook.Action
import com.reau.app.ui.ScreenLockMode
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * REau's lock screen as an official feature (0.4.1): the brightness (the phone's own at the lock and while the texts fade at 5 s, 1 % only with the black at 30 s, the phone's own again
 * each time the screen is lit out of a pocket or touched: LockScreenPhasesTest has the times), the thumb and the track that are always seen, the short line about the power button, the black screen of the pocket's plan B, what each sensor
 * says of itself in the log, and the words and buttons of the one notice.
 */
class LockScreenOfficialTest {
    private val main = "src/main/java/com/reau/app/"
    private fun source(path: String) = File(main + path).readText()
    private fun String.between(a: String, b: String): String {
        assertTrue("the anchor is gone: $a", contains(a))
        return substringAfter(a).substringBefore(b)
    }

    private fun string(folder: String, name: String) =
        Regex("""<string name="$name">(.*?)</string>""", RegexOption.DOT_MATCHES_ALL).find(File("src/main/res/$folder/strings.xml").readText())?.groupValues?.get(1)
            ?: error("$folder has no $name")

    // -- the brightness -------------------------------------------------------------------------------------------------------------------

    @Test
    fun `at the lock the brightness is the phone's own, and it is at the minimum 30 seconds later with the black, not one before`() {
        val locked = 1_000_000L
        val rule = ScreenLock.BrightnessRule(ScreenLockMode.DIM_AFTER_MS, locked)
        assertFalse("0 s", rule.dimmed(locked))
        assertFalse("5 s: the texts fade, the brightness does not", rule.dimmed(locked + 5_000))
        assertFalse("29 s", rule.dimmed(locked + 29_000))
        assertFalse("29.999 s", rule.dimmed(locked + 29_999))
        assertTrue("30 s", rule.dimmed(locked + 30_000))
        assertTrue(rule.dimmed(locked + 600_000))
        assertEquals(5_000L, rule.msUntilFade(locked))
        assertEquals(1_000L, rule.msUntilFade(locked + 4_000))
        assertEquals(0L, rule.msUntilFade(locked + 45_000))
        assertEquals("the time has a name", 5_000L, ScreenLockMode.DIM_AFTER_MS)
        assertEquals(30_000L, ScreenLock.BLACKOUT_AFTER_MS)
    }

    @Test
    fun `taken out of the pocket the brightness is the phone's own again and the times begin again, each time`() {
        val rule = ScreenLock.BrightnessRule(ScreenLockMode.DIM_AFTER_MS, 0)
        assertTrue(rule.dimmed(100_000))
        rule.lit(100_000)
        assertFalse("at the moment the screen is lit", rule.dimmed(100_000))
        assertFalse(rule.dimmed(129_999))
        assertTrue(rule.dimmed(130_000))
        rule.lit(500_000)
        assertFalse("the second time too", rule.dimmed(529_999))
        assertTrue(rule.dimmed(530_000))
        assertEquals(5_000L, rule.msUntilFade(500_000))
        assertEquals(30_000L, rule.msUntilBlack(500_000))
    }

    @Test
    fun `the screen gives the brightness back when the mode says the screen was lit, and the mode says it for the proximity and for the light`() {
        val screen = source("ui/ScreenLockScreen.kt")
        // Ends where the "back in front" effect begins: up to the DisposableEffect the slice held that one's rule.lit and touches++ too, and the pocket's own could go unseen.
        val lit = screen.between("val lit = mode.litCount", "val frontAtStart")
        assertTrue(lit, "LaunchedEffect(lit) {" in lit && "rule.lit(SystemClock.elapsedRealtime())" in lit && "touches++" in lit && "ScreenLockLog.BRIGHT_POCKET" in lit)
        // The count of a second lock of the session begins where the first left it (the mode never zeroes it): only a light after the composition counts, or the log says `pocket` at the start.
        assertTrue(lit, "LaunchedEffect(lit) {\n        if (lit > litAtStart) {" in lit && "val litAtStart = remember { mode.litCount }" in screen)
        val window = screen.between("LaunchedEffect(touches) {", "val litAtStart = remember { mode.litCount }")
        val order = listOf("mode.dim(false, why)", "delay(rule.msUntilBlack(SystemClock.elapsedRealtime()))", "mode.dim(true)").map { window.indexOf(it) }
        assertTrue("the phone's own brightness first, the minimum after the wait for the black: $order", order.all { it >= 0 } && order == order.sorted())
        assertTrue("the rule counts from the lock, with the named time", "ScreenLock.BrightnessRule(ScreenLockMode.DIM_AFTER_MS, SystemClock.elapsedRealtime())" in screen)
        val mode = source("ui/ScreenLockMode.kt")
        assertTrue("the display on again after the proximity had it off", "if (displayOff) screenLit()" in mode.between("if (change.off) {", "proximityEdge.on()?.let(::log)"))
        assertTrue("every way out of the plan B that lights the screen", "if (change.lit) screenLit()" in mode.between("private fun pocketChanged(", "\n    }\n"))
        assertTrue("the minimum is 1 %", "private const val DIMMEST = 0.01f" in mode)
        val dim = mode.between("fun dim(on: Boolean, reason: String? = null) {", "\n    }\n")
        assertTrue("the phone's own brightness is no override of the window's", "if (on) DIMMEST else WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE" in dim)
    }

    @Test
    fun `REau back in front with the mode on gives the brightness, the texts and the times back together, like the screen lit out of a pocket`() {
        val screen = source("ui/ScreenLockScreen.kt")
        val front = screen.between("val frontAtStart = remember { mode.frontCount }", "val repair = mode.repairNotice")
        assertTrue(front, "LaunchedEffect(front) {" in front && "front > frontAtStart" in front)
        assertTrue(front, "rule.lit(SystemClock.elapsedRealtime())" in front && "touches++" in front && "ScreenLockLog.BRIGHT_FRONT" in front)
        // touches++ is what puts faded back to false and the brightness back (the window of the effect above it).
        assertTrue("faded = false" in screen.between("LaunchedEffect(touches) {", "val lit = mode.litCount"))
        val mode = source("ui/ScreenLockMode.kt")
        assertTrue("only with the mode on", "if (active) frontCount++" in mode.between("fun resumed() {", "private fun pocketChanged("))
        assertEquals("the pocket's two ways, unchanged, and one place that counts them", 2, mode.split("screenLit()").size - 1 - 1)
        assertEquals(1, mode.split("litCount++").size - 1)
    }

    // -- the thumb, the track and the short line --------------------------------------------------------------------------------------------

    @Test
    fun `the thumb and its track have a colour of their own, as strong as the screen gives, and the touch that takes the thumb may land a little beside it`() {
        val screen = source("ui/ScreenLockScreen.kt")
        assertTrue(screen, "internal val LockThumb = Marfim\n" in screen)
        assertTrue(screen, "internal val LockTrack = Marfim.copy(alpha = 0.90f)" in screen && "internal val LockTrackText = Marfim.copy(alpha = 0.85f)" in screen)
        val track = screen.between("private fun SlideTrack(", "private val THUMB = ")
        assertTrue(track, ".border(TRACK_OUTLINE, LockTrack, CircleShape)" in track && ".background(LockThumb)" in track && "color = LockTrackText" in track)
        assertFalse("none of the dim colours is left on them", "LockInk.outline, CircleShape" in track || ".background(LockInk.label)" in track)
        assertTrue(track, "padPx + thumbPx / 2 * ScreenLock.THUMB_SLOP" in track)
        assertTrue("the screen test of the black touches the track by this tag", ".testTag(\"lock_track\")" in track)
        assertEquals(0.5f, ScreenLock.THUMB_SLOP, 0f)
        // A thumb of 28 px of radius at (32, 32): with the slop of half a radius and the pad, a touch 45 px from its centre takes it, one 47 px away does not.
        val slop = 4f + 28f * ScreenLock.THUMB_SLOP
        assertTrue(ScreenLock.hitsThumb(77f, 32f, 32f, 32f, 28f, slop))
        assertFalse(ScreenLock.hitsThumb(79f, 32f, 32f, 32f, 28f, slop))
        assertFalse("without it, the same touch misses", ScreenLock.hitsThumb(77f, 32f, 32f, 32f, 28f, 4f))
        // Only the track answers a touch: the screen around it swallows them all, as before.
        assertTrue("if (!mode.pocketDark) Surface(\n            Modifier.fillMaxSize().swallowTouches {\n                mode.touched()" in screen && "color = LockBlack,\n        ) {" in screen)
    }

    @Test
    fun `two small paragraphs say not to use the power button and that the screen will go off, in the four languages, and take nothing away`() {
        assertEquals("Não use o botão de bloqueio do celular", string("values-pt", "lock_hint_power"))
        assertEquals("Guarde no bolso que a tela apagará", string("values-pt", "lock_hint_pocket"))
        assertEquals("Do not use the phone’s lock button", string("values", "lock_hint_power"))
        assertEquals("Put it in your pocket and the screen will go off", string("values", "lock_hint_pocket"))
        assertEquals("No uses el botón de bloqueo del teléfono", string("values-es", "lock_hint_power"))
        assertEquals("Guárdalo en el bolsillo y la pantalla se apagará", string("values-es", "lock_hint_pocket"))
        for (key in listOf("lock_hint_power", "lock_hint_pocket")) {
            assertTrue(key, string("values-hi", key).let { it.isNotBlank() && it.length <= 60 && it != string("values", key) })
            assertFalse("no full stop at the end (the owner's decision of 01/12/2026), in any of the four languages", listOf("values", "values-pt", "values-es", "values-hi", "values-it", "values-th", "values-de", "values-fr", "values-in", "values-ko").any { string(it, key).trimEnd().let { text -> text.endsWith(".") || text.endsWith("।") } })
            assertFalse("one paragraph each, no line break inside the string", listOf("values", "values-pt", "values-es", "values-hi", "values-it", "values-th", "values-de", "values-fr", "values-in", "values-ko").any { "\\n" in string(it, key) })
        }
        val screen = source("ui/ScreenLockScreen.kt")
        // 0.4.1: whole inside the card's column, two lines at most, smaller step by step when it still overflows (the old one line of 12 sp, wider than the screen, was cut on both sides).
        val line = screen.between("internal fun LockHintText(", "private fun LockHeader(")
        assertTrue(line, "maxLines = ScreenLock.HINT_LINES" in line && "softWrap = false" !in line && "ScreenLock.smallerHint(size)" in line && "fontSize = size.sp" in line)
        for (kept in listOf("LockHeader(mode, gaps, kept)", "LockCard()", "R.string.lock_stop_first", "LockHint(gaps, kept)", "SlideTrack(")) assertTrue(kept, kept in screen)
        // The two paragraphs are two Texts of the same ink, in this order, under a blank line (a line of the text above) that comes after "Stop the bike" and before them.
        val block = screen.between("private fun LockHint(gaps: ScreenLock.TextGaps, kept: LockKept) {", "private val HINT_PARAGRAPHS_GAP")
        assertTrue(block, "MaterialTheme.typography.bodyMedium.lineHeight.toDp()" in block && "Modifier.padding(top = blankLine)" in block)
        val first = block.indexOf("LockHintText(stringResource(R.string.lock_hint_power), LockInk.detail, kept = kept.hintSizes)")
        val second = block.indexOf("LockHintText(stringResource(R.string.lock_hint_pocket), LockInk.detail, tag = \"lock_hint_pocket\", kept = kept.hintSizes)")
        assertTrue("power line first, pocket line second", first in 0 until second)
        assertTrue("\"Stop the bike\" comes first, then the two paragraphs, with no other row between", screen.indexOf("R.string.lock_stop_first") < screen.indexOf("LockHint(gaps, kept)\n        // Only on the screen the screen-keep put"))
    }

    // -- the pocket's plan B on the screen ---------------------------------------------------------------------------------------------------

    @Test
    fun `while the plan B is in the screen is absolute black with nothing drawn, and no touch reaches the track or the count of touches`() {
        val screen = source("ui/ScreenLockScreen.kt")
        val content = screen.between("REauTheme(dark = true) {", "Column(")
        assertTrue(content, "if (mode.pocketDark) PocketBlack(mode)" in content)
        assertTrue("the rest of the screen only out of it", "if (!mode.pocketDark) Surface(\n            Modifier.fillMaxSize().swallowTouches {\n                mode.touched()" in content)
        val dark = screen.between("private fun PocketBlack(mode: ScreenLockMode) {", "\n}\n")
        assertTrue(dark, "Box(Modifier.fillMaxSize().background(LockBlack).pocketSwipe(swipe, mode::pocketSwiped)" in dark && "Text(" !in dark)
        val swipe = screen.between("private fun Modifier.pocketSwipe(", "\n}\n")
        assertTrue("every touch is still swallowed", "changes.forEach { it.consume() }" in swipe && "onSwiped()" in swipe && "swipe.move(" in swipe)
        assertTrue("internal val LockBlack = Color(0xFF000000)" in screen)
        val mode = source("ui/ScreenLockMode.kt")
        val touched = mode.between("fun touched() {", "\n    }\n")
        assertTrue(touched, "if (!active || pocketDark) return" in touched && "pocket.touch(SystemClock.elapsedRealtime())" in touched)
        val changed = mode.between("private fun pocketChanged(", "\n    }\n")
        assertTrue(changed, "if (change is com.reau.app.service.PocketDark.Change.In) dim(true, ScreenLockLog.DIM_POCKET)" in changed)
        assertTrue("each change goes to the ride log", "log(change.line)" in changed)
        assertTrue("the sensor only speaks when the light changes, so the look is asked for", "pocket.msUntilLook(SystemClock.elapsedRealtime())?.let { main.postDelayed(pocketLook" in changed)
    }

    @Test
    fun `the light is heard only with the lock screen in front, the power button holds the plan B off, and the proximity is read with it`() {
        val mode = source("ui/ScreenLockMode.kt")
        assertTrue("light.onLux = { lux -> pocketChanged(pocket.light(lux, SystemClock.elapsedRealtime(), ProximityLock.near)) }" in mode)
        assertTrue(mode.between("fun enter(entry: ScreenLock.Entry", "fun resumed()").contains("if (front()) light.start()"))
        assertTrue(mode.between("fun resumed() {", "private fun pocketChanged(").contains("if (active) light.start()"))
        assertTrue(mode.between("fun paused() {", "private fun front()").contains("pocketOver()"))
        val paused = mode.between("fun paused() {", "private fun front()")
        assertTrue("left the front with the plan B in: held off, said, before it is cleared", "if (active) pocket.left(SystemClock.elapsedRealtime())?.let { log(it.line) }" in paused)
        assertTrue(paused, paused.indexOf("pocket.left(") < paused.indexOf("pocketOver()"))
        val swiped = mode.between("fun pocketSwiped() {", "\n    }\n")
        assertTrue(swiped, "if (!active || !pocketDark) return" in swiped && "pocketChanged(pocket.swipe(SystemClock.elapsedRealtime()))" in swiped)
        val exit = mode.between("fun exit(reason: ScreenLock.Exit) {", "proximityEdge.on()")
        assertTrue(exit, "if (reason == ScreenLock.Exit.SCREENOFF) {" in exit && "else log(pocket.powerButton(SystemClock.elapsedRealtime()).line)" in exit)
        assertTrue(exit, exit.indexOf("pocket.powerButton(") < exit.indexOf("pocketOver()"))
        val over = mode.between("private fun pocketOver() {", "\n    }\n")
        assertTrue(over, "light.stop()" in over && "pocket.ended()" in over && "pocketDark = false" in over)
    }

    @Test
    fun `no screen of the lock mode leaves a composition half way, which broke its slot table when the activity was destroyed`() {
        // 28/11/2026, on the emulator (its light sensor reads 0 lux, so the plan B went in 5 s after every lock): `return@REauTheme PocketBlack()` in the middle of
        // the lock screen's content, and `?: return` in the notice's host, and MainActivity's destruction threw ArrayIndexOutOfBounds from the composition's dispose.
        val code = { path: String -> source(path).lines().filterNot { it.trimStart().startsWith("//") || it.trimStart().startsWith("*") }.joinToString("\n") }
        val screen = code("ui/ScreenLockScreen.kt")
        assertFalse("return@REauTheme" in screen || "return@Surface" in screen || "return@Column" in screen)
        val host = code("MainActivity.kt").between("private fun LockNoticeHost(", "\n    }\n")
        assertFalse(host, "return" in host)
        assertTrue(host, "if (shown && kind != null) {" in host)
        val follow = code("MainActivity.kt").between("private fun FollowLockAutoOn(", "\n    }\n")
        assertFalse(follow, "return" in follow)
        val dialog = code("ui/LockModeNoticeLook.kt").substringAfter("internal fun LockModeNoticeDialog(")
        assertFalse(dialog, "return " in dialog || "return@" in dialog)
    }

    @Test
    fun `the state the screens read is written on the main thread only, by listeners and runnables of the main handler`() {
        val mode = source("ui/ScreenLockMode.kt")
        assertTrue("the light sensor's listener is registered on the main handler", "private val light = LightHold(activity, main)" in mode)
        assertTrue("sensors.registerListener(reader, sensor, SensorManager.SENSOR_DELAY_NORMAL, main)" in source("ui/LightHold.kt"))
        assertTrue("so is the proximity's", "private val proximity = ProximityHold(activity, main)" in mode)
        assertTrue("and the display's", "manager.registerDisplayListener(listener, main)" in mode)
        assertTrue("the look that time asks for is posted to it", "main.postDelayed(pocketLook" in mode && "private val main = Handler(Looper.getMainLooper())" in mode)
        // The two states are written in these places alone, all reached from the above, from the screen's own touch or from the activity's lifecycle.
        assertEquals("the plan B's change, its end, and the test's own hook", 3, mode.split("pocketDark = ").size - 1)
        assertEquals("the proximity uncovered and the light back, both through the one count", 2, mode.split("screenLit()").size - 2)
        assertEquals("counted in one place", 1, mode.split("litCount++").size - 1)
        // The notice and the settings touched behind the screen are flows (safe from any thread); the activity's own settings are written in a LaunchedEffect.
        val notice = source("data/LockModeNotice.kt")
        assertTrue("private val now = MutableStateFlow<Kind?>(null)" in notice && "private val touched = MutableStateFlow(0)" in notice)
        assertFalse("no Compose state in it", "mutableStateOf" in notice)
        assertTrue("androidx.compose.runtime.LaunchedEffect(touched) { if (touched > 0) reload() }" in source("MainActivity.kt"))
    }

    // -- what the sensors say of themselves ----------------------------------------------------------------------------------------------------

    @Test
    fun `each sensor is described in the log when it is registered, so a made-up proximity sensor shows`() {
        val info = ScreenLockLog.SensorInfo("Virtual Proximity Sensor", "Example Vendor", 8, "android.sensor.proximity", 5.0f, wakeUp = true, reportingMode = 1)
        assertEquals(
            "sensor proximity info: name='Virtual Proximity Sensor' vendor='Example Vendor' type=8 (android.sensor.proximity) maximumRange=5.0 " +
                "isWakeUpSensor=true reportingMode=on-change",
            ScreenLockLog.sensorInfoLine("proximity", info),
        )
        val light = ScreenLockLog.SensorInfo("Ambient Light Sensor", "Example Vendor", 5, "android.sensor.light", 65_535f, wakeUp = false, reportingMode = 0)
        assertTrue(ScreenLockLog.sensorInfoLine("light", light).startsWith("sensor light info: name='Ambient Light Sensor' vendor='Example Vendor' type=5 (android.sensor.light)"))
        assertTrue(ScreenLockLog.sensorInfoLine("light", light).endsWith("isWakeUpSensor=false reportingMode=continuous"))
        assertEquals(listOf("continuous", "on-change", "one-shot", "special-trigger", "mode9"), listOf(0, 1, 2, 3, 9).map(ScreenLockLog::reportingName))
        assertTrue("log(ScreenLockLog.sensorInfoLine(\"proximity\", ScreenLockLog.SensorInfo.of(sensor)))" in source("ui/ProximityHold.kt"))
        assertTrue("log(ScreenLockLog.sensorInfoLine(\"light\", ScreenLockLog.SensorInfo.of(sensor)))" in source("ui/LightHold.kt"))
        val of = source("service/ScreenLockLog.kt").between("fun of(sensor: android.hardware.Sensor) = SensorInfo(", ")\n")
        for (field in listOf("sensor.name", "sensor.vendor", "sensor.type", "sensor.maximumRange", "sensor.isWakeUpSensor", "sensor.reportingMode")) assertTrue(field, field in of)
    }

    // -- the one notice ------------------------------------------------------------------------------------------------------------------------

    private fun names(ids: List<Int>): List<String> {
        val byId = com.reau.app.R.string::class.java.declaredFields.filter { it.type == Int::class.javaPrimitiveType }.associate { it.getInt(null) to it.name }
        return ids.map { byId.getValue(it) }
    }

    @Test
    fun `every kind of the notice says how the mode works, and a phone of the list is pointed to the maker's steps`() {
        // The notice of the cleaning of the recent apps is about something else (the padlock), and has its own test below.
        for (kind in Kind.entries - Kind.CLEANED) {
            for (listed in listOf(true, false)) {
                val texts = names(LockModeNoticeLook.texts(kind, listed).second)
                // The one exception: "how it works" on a phone of the list, which has words of its own (the dash connected, what that maker's phones do).
                val how = if (kind == Kind.HOW && listed) "lock_notice_how_listed" else "lock_notice_how"
                assertTrue("$kind/$listed: $texts", how in texts)
                assertEquals("$kind/$listed", listed, "lock_notice_brand" in texts)
            }
        }
        assertEquals(listOf("lock_notice_how_listed", "lock_notice_brand"), names(LockModeNoticeLook.texts(Kind.HOW, true).second))
        assertEquals("a phone outside the list keeps the words it had", listOf("lock_notice_how"), names(LockModeNoticeLook.texts(Kind.HOW, false).second))
        assertEquals(listOf("lock_notice_suggest", "lock_notice_how"), names(LockModeNoticeLook.texts(Kind.SUGGEST, false).second))
        // After a death: the system closed REau, so the mode was turned on, how it works now, and that it can be turned off in the settings.
        assertEquals(listOf("lock_notice_auto", "lock_notice_how", "lock_notice_auto_off"), names(LockModeNoticeLook.texts(Kind.AUTO_ON, false).second))
        assertEquals(
            listOf("lock_notice_title", "lock_notice_suggest_title", "lock_notice_auto_title", "lock_notice_cleaned_title"),
            names(Kind.entries.map { LockModeNoticeLook.texts(it, true).first }),
        )
    }

    @Test
    fun `the notice of the cleaning of the recent apps has its own words, the same on every phone, and Ver os passos before Entendi`() {
        for (listed in listOf(true, false)) {
            assertEquals(listOf("lock_notice_cleaned"), names(LockModeNoticeLook.texts(Kind.CLEANED, listed).second))
            assertEquals("the steps are the point, on any phone", listOf(Action.STEPS, Action.OK), LockModeNoticeLook.buttons(Kind.CLEANED, listed))
        }
        assertEquals("O REau foi fechado pela limpeza de apps", string("values-pt", "lock_notice_cleaned_title"))
        assertEquals(
            "Limpar os apps recentes fecha o REau e derruba a projeção. Trave o REau nos apps recentes: abra os apps recentes, mantenha o dedo sobre o cartão do REau e toque no cadeado.",
            string("values-pt", "lock_notice_cleaned"),
        )
        assertEquals("Ver os passos", string("values-pt", "lock_notice_steps"))
        assertEquals("Entendi", string("values-pt", "lock_notice_ok"))
        // The padlock is said with the words of the page's own step, in each language, and the page the button leads to is the one of the steps.
        for (folder in listOf("values", "values-pt", "values-es", "values-hi", "values-it", "values-th", "values-de", "values-fr", "values-in", "values-ko")) {
            assertTrue(folder, string(folder, "lock_notice_cleaned").endsWith(string(folder, "keepalive_step_lock").substringAfter(": ")))
            assertTrue(folder, string(folder, "lock_notice_cleaned_title").isNotBlank())
        }
    }

    @Test
    fun `how it works on a phone of the list says why, with the dash connected, in the owner's words and in each language`() {
        assertEquals(
            "Celulares desta marca costumam fechar o REau com a tela apagada. Por isso, com o painel conectado, toque em “Bloquear a tela”, guarde o celular e pilote. " +
                "Para sair, arraste o círculo até o fim. Não use o botão de bloqueio do celular.",
            string("values-pt", "lock_notice_how_listed"),
        )
        assertEquals("Modo de bloqueio do REau", string("values-pt", "lock_notice_title"))
        // The words of the phones outside the list are not touched.
        assertTrue(string("values-pt", "lock_notice_how").startsWith("Como funciona: com o painel pronto"))
        // Each language quotes the button as its own "Lock the screen" says it, with its own quotation marks.
        for ((folder, button) in mapOf(
            "values" to "“Lock the screen”", "values-pt" to "“Bloquear a tela”", "values-es" to "“Bloquear la pantalla”", "values-hi" to "“स्क्रीन लॉक करें”", "values-it" to "“Blocca lo schermo”", "values-th" to "“ล็อกหน้าจอ”",
            "values-de" to "„Bildschirm sperren“", "values-fr" to "« Verrouiller l\\'écran »", "values-in" to "“Kunci layar”", "values-ko" to "“화면 잠금”",
        )) {
            assertTrue(folder, button in string(folder, "lock_notice_how_listed"))
            assertTrue("$folder says the button of the screen", button.trim('“', '”', '„', '«', '»', '\u00a0') == string(folder, "action_lock_screen"))
        }
        assertTrue(string("values", "lock_notice_how_listed").startsWith("Phones of this maker tend to close REau with the screen off."))
        assertTrue(string("values-es", "lock_notice_how_listed").startsWith("Los teléfonos de esta marca suelen cerrar REau con la pantalla apagada."))
    }

    @Test
    fun `the suggestion asks Turn on now or Not now, and the others are understood, with the maker's steps on a phone of the list`() {
        assertEquals(listOf(Action.TURN_ON, Action.NOT_NOW), LockModeNoticeLook.buttons(Kind.SUGGEST, listed = true))
        assertEquals(listOf(Action.OK, Action.STEPS), LockModeNoticeLook.buttons(Kind.HOW, listed = true))
        assertEquals(listOf(Action.OK), LockModeNoticeLook.buttons(Kind.HOW, listed = false))
        assertEquals(listOf(Action.OK), LockModeNoticeLook.buttons(Kind.AUTO_ON, listed = false))
        assertEquals(listOf(Action.OK, Action.STEPS), LockModeNoticeLook.buttons(Kind.AUTO_ON, listed = true))
        assertEquals(listOf("lock_notice_ok", "lock_notice_turn_on", "lock_notice_not_now", "lock_notice_steps"), names(Action.entries.map(LockModeNoticeLook::label)))
        assertEquals("Ligar agora", string("values-pt", "lock_notice_turn_on"))
        assertEquals("Agora não", string("values-pt", "lock_notice_not_now"))
    }

    @Test
    fun `the words of the notice are in the four languages and say tap Lock, pocket, ride and drag to leave`() {
        val all = listOf(
            "lock_notice_title", "lock_notice_suggest_title", "lock_notice_auto_title", "lock_notice_how", "lock_notice_brand", "lock_notice_suggest", "lock_notice_auto",
            "lock_notice_auto_off", "lock_notice_ok", "lock_notice_steps", "lock_notice_turn_on", "lock_notice_not_now",
        )
        for (folder in listOf("values", "values-pt", "values-es", "values-hi", "values-it", "values-th", "values-de", "values-fr", "values-in")) for (name in all) assertTrue("$folder/$name", string(folder, name).isNotBlank())
        val how = string("values-pt", "lock_notice_how")
        for (said in listOf("Bloquear a tela", "bolso", "pilote", "arraste", "botão de bloqueio")) assertTrue(said, said in how)
        val auto = string("values-pt", "lock_notice_auto")
        assertTrue(auto, "O sistema do celular fechou o REau durante a viagem" in auto && "foi ligado" in auto)
        assertTrue("Ajustes" in string("values-pt", "lock_notice_auto_off"))
        assertTrue("bateria" in string("values-pt", "lock_notice_brand") && "início automático" in string("values-pt", "lock_notice_brand"))
    }

    @Test
    fun `the notice of 0-4-0 for Xiaomi and realme phones is gone from the main screen, so two never show, and their steps and ticks stay on the page`() {
        for (brand in com.reau.app.ui.KeepAliveGuide.Brand.entries) {
            assertFalse(brand.name, com.reau.app.ui.KeepAliveGuide.hasNotice(brand))
            assertFalse("so the card is never due", com.reau.app.data.KeepAliveNotice.due(com.reau.app.ui.KeepAliveGuide.hasNotice(brand), true, 0L, 5_000L, 0L))
        }
        assertTrue(com.reau.app.ui.KeepAliveGuide.hasSteps(com.reau.app.ui.KeepAliveGuide.Brand.XIAOMI) && com.reau.app.ui.KeepAliveGuide.hasSteps(com.reau.app.ui.KeepAliveGuide.Brand.OPPO))
        assertFalse(com.reau.app.ui.KeepAliveGuide.hasSteps(com.reau.app.ui.KeepAliveGuide.Brand.VIVO) || com.reau.app.ui.KeepAliveGuide.hasSteps(com.reau.app.ui.KeepAliveGuide.Brand.OTHER))
        assertTrue("if (KeepAliveGuide.hasSteps(brand)) {" in source("ui/KeepAliveScreen.kt"))
        assertTrue(
            "the notice's button opens that same page",
            "LockNoticeHost(termsAccepted, { saveSettings(settings.copy(lockMode = true)) }) { nav.page = SettingsPage.KEEP_ALIVE }" in source("MainActivity.kt"),
        )
    }

    // -- the fade and the black of 0.4.1 -----------------------------------------------------------------------------------------------------

    @Test
    fun `the texts fade at 5 s, the screen goes black at 30 s with the brightness at the minimum and a layer that takes no touch, and the track is not faded by the ink`() {
        val screen = source("ui/ScreenLockScreen.kt")
        val effect = screen.between("LaunchedEffect(touches) {", "val lit = mode.litCount")
        val order = listOf(
            "mode.blackout(false, why)", "mode.dim(false, why)", "delay(rule.msUntilFade(SystemClock.elapsedRealtime()))", "faded = true",
            "delay(rule.msUntilBlack(SystemClock.elapsedRealtime()))", "if (rule.black(SystemClock.elapsedRealtime(), mode.screenDark())) {", "mode.dim(true)", "mode.blackout(true)",
        ).map { effect.indexOf(it) }
        assertTrue("the light, the fade of the texts, then the black with the brightness: $order", order.all { it >= 0 } && order == order.sorted())
        assertTrue("the ink and the black go back with each touch", "faded = false\n        black = false" in effect)
        // The black is a layer over the content, an `if` and not an early return, and it has no touch handling: the track under it still answers.
        val layer = screen.between("private fun BlackOut(on: Boolean) {", "\n}\n")
        assertTrue(layer, "if (on) Box(Modifier.fillMaxSize().background(LockBlack)" in layer && "pointerInput" !in layer && "clickable" !in layer)
        assertTrue("drawn last, over the content, and not while the repair notice is up", "BlackOut(black && !noticeUp)" in screen)
        assertFalse("never an early return out of the content", Regex("""^\s*return(@|\s*$)""", RegexOption.MULTILINE).containsMatchIn(screen.between("internal fun ScreenLockScreen(", "private fun BlackOut(")))
        // The ink changes only the texts and the card; the track keeps its own colours (nothing of it reads `ink`).
        val track = screen.between("private fun SlideTrack(", "private val THUMB = ")
        assertFalse("the track does not read the ink", "LockInk" in track)
        val mode = source("ui/ScreenLockMode.kt")
        assertEquals(5_000L, ScreenLockMode.DIM_AFTER_MS)
        assertTrue("the black ends before the brightness comes back on the way out", mode.indexOf("blackout(false) }") in 0 until mode.indexOf("runCatching { dim(false) }"))
        assertTrue(mode, "dimTrack.blackout(on, reason, SystemClock.elapsedRealtime())?.let(::log)" in mode)
    }
}
