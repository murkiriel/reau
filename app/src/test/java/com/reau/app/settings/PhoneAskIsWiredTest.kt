package com.reau.app.settings

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Ligar asks for the phone permissions of the joystick's answering (see [PhoneAsk]): these are of the text of the sources (the places need an Activity or a Service, as in the other "...IsWired" tests);
 * what each piece decides is held by PhoneAskTest, and the dash mode's protocol is held by PanelModeGoldenTest, which this change leaves alone.
 */
class PhoneAskIsWiredTest {
    private fun source(path: String) = File("src/main/java/com/reau/app/$path").readText().replace(Regex("\\s+"), " ")
    private val activity = source("MainActivity.kt")

    @Test
    fun `Ligar passes the switch and the permissions' state to its questions, in the dash mode only`() {
        val start = activity.substringAfter("private fun start(card: Boolean, nameKnown: Boolean) {").substringBefore("val asks")
        assertTrue(start, "phoneCalls = PhoneAsk.wantedBy(card) { SettingsStore.open(this).load() }, phoneGranted = StartAsks.PHONE.all(::granted)," in start)
    }

    @Test
    fun `the answer is saved before the projection starts`() {
        val answered = activity.substringAfter("private val askBeforeStart").substringBefore("// When Ligar's window was launched")
        assertTrue(answered, answered.indexOf("if (PhoneAsk.answeredAtStart(SettingsStore.open(this), answers)) settingsVersion++") in 0 until answered.indexOf("ProjectionService.start(this)"))
    }

    @Test
    fun `the switch's own question stays as it was`() {
        assertTrue("if (after.answerCalls && !before.answerCalls && !PhoneCalls(this).permitted()) askForCalls.launch(PhoneCalls.PERMISSIONS)" in activity)
    }

    @Test
    fun `the page rule leaves the phone out and a refusal switches the answering off`() {
        assertTrue("AppPermissions.openAppPageAfter(answers.filterKeys { it !in PHONE }, elapsedMs)" in source("settings/StartAsks.kt"))
        assertTrue("settings.copy(answerCalls = false)" in source("settings/PhoneAsk.kt"))
    }

    @Test
    fun `the projection's start writes the phone line after the settings line, from the permissions as they stand`() {
        val prepare = source("service/ProjectionService.kt").substringAfter("override fun prepare(): String? {").substringBefore("marks.reset()")
        assertTrue(prepare, prepare.indexOf("SettingsInUse.line(inUse)") in 0 until prepare.indexOf("PhoneAsk.line(inUse.answerCalls, PhoneCalls(this@ProjectionService).permitted())"))
        assertTrue("only the dash mode, which reads calls, writes the phone line", "val dashMode = !controller.state.podMode && !controller.state.card" in prepare && "if (dashMode) RideDiagnostics.log(\"settings\", PhoneAsk.line(" in prepare)
    }

    @Test
    fun `no string is new and nothing of the panel's protocol reads the phone ask`() {
        for (path in listOf("aa/ServiceDiscoveryResponse.kt", "service/PodSides.kt")) assertFalse(path, "PhoneAsk" in source(path))
        assertFalse("the phone ask has no text of its own for the rider", "R.string" in source("settings/PhoneAsk.kt"))
    }
}
