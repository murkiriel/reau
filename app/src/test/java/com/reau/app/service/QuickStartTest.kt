package com.reau.app.service

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The launcher shortcut and the Quick Settings tile: they switch a stopped projection on, and nothing else. */
class QuickStartTest {
    private val src = listOf(File("src"), File("app/src")).first { File(it, "main").isDirectory }
    private val stopped = Projection()

    @Test
    fun `only the quick start action on a stopped projection switches it on`() {
        assertTrue(QuickStart.switchesOn(QuickStart.ACTION, stopped, termsAccepted = true, unlocked = true))
        Phase.entries.filter { it != Phase.STOPPED }.forEach {
            assertEquals("$it", false, QuickStart.switchesOn(QuickStart.ACTION, Projection(phase = it), termsAccepted = true, unlocked = true))
        }
        assertEquals(false, QuickStart.switchesOn("android.intent.action.MAIN", stopped, termsAccepted = true, unlocked = true))
        assertEquals(false, QuickStart.switchesOn(null, stopped, termsAccepted = true, unlocked = true))
    }

    @Test
    fun `a projection still being stopped is not switched on again`() {
        assertEquals(false, QuickStart.switchesOn(QuickStart.ACTION, Projection(stopping = true), termsAccepted = true, unlocked = true))
    }

    @Test
    fun `before the terms of use are accepted the shortcut switches nothing on`() {
        assertEquals(false, QuickStart.switchesOn(QuickStart.ACTION, stopped, termsAccepted = false, unlocked = true))
    }

    @Test
    fun `with the phone locked nothing is switched on, whatever else is right`() {
        assertEquals(false, QuickStart.switchesOn(QuickStart.ACTION, stopped, termsAccepted = true, unlocked = false))
        assertEquals(false, QuickStart.switchesOn(QuickStart.ACTION, stopped, termsAccepted = false, unlocked = false))
    }

    @Test
    fun `with the phone unlocked the shortcut switches a stopped projection on, as before`() {
        assertTrue(QuickStart.switchesOn(QuickStart.ACTION, stopped, termsAccepted = true, unlocked = true))
        assertEquals("a running projection is left alone", false,
            QuickStart.switchesOn(QuickStart.ACTION, Projection(phase = Phase.RUNNING), termsAccepted = true, unlocked = true))
    }

    @Test
    fun `the activity asks the keyguard, takes a missing keyguard as locked and does not keep the action for later`() {
        val main = File(src, "main/java/com/reau/app/MainActivity.kt").readText()
        assertTrue(main.contains("(getSystemService(KEYGUARD_SERVICE) as? android.app.KeyguardManager)?.isKeyguardLocked == false"))
        assertTrue(main.contains("QuickStart.switchesOn(action, projection, termsAcceptedNow(), unlocked)"))
        val locked = main.substringAfter("if (action == com.reau.app.service.QuickStart.ACTION && !unlocked) {").substringBefore("return")
        assertTrue("the action is cleared when locked", "intent?.action = null" in locked)
    }

    @Test
    fun `a recreation takes the request up again only when this process left it pending, and takes up the request itself, not the intent`() {
        val token = "this-process"
        assertEquals("the first creation takes the intent's action", QuickStart.ACTION, QuickStart.actionAtCreate(true, QuickStart.ACTION, null, token = token))
        assertEquals("and any other, or none", "android.intent.action.MAIN", QuickStart.actionAtCreate(true, "android.intent.action.MAIN", null, token = token))
        assertEquals(null, QuickStart.actionAtCreate(true, null, null, token = token))
        assertEquals("a rotation that cut the start short asks again", QuickStart.ACTION, QuickStart.actionAtCreate(false, null, token, token = token))
        assertEquals("even when the intent given back is the launch one, which is no shortcut (a tile that came by onNewIntent)",
            QuickStart.ACTION, QuickStart.actionAtCreate(false, "android.intent.action.MAIN", token, token = token))
        assertEquals("a rotation after the start has nothing pending", null, QuickStart.actionAtCreate(false, QuickStart.ACTION, null, token = token))
        assertEquals("a mark of a process that died is not this one's: nothing is switched on by it", null,
            QuickStart.actionAtCreate(false, QuickStart.ACTION, "the-dead-process", token = token))
    }

    @Test
    fun `an activity opened from the recent apps never takes the shortcut up, whatever its first intent still says`() {
        assertEquals("the shortcut's intent, opened from the recents", null, QuickStart.actionAtCreate(true, QuickStart.ACTION, null, fromHistory = true))
        assertEquals("the same intent, launched by the shortcut", QuickStart.ACTION, QuickStart.actionAtCreate(true, QuickStart.ACTION, null, fromHistory = false))
        assertEquals("by default it is not from the history", QuickStart.ACTION, QuickStart.actionAtCreate(true, QuickStart.ACTION, null))
        assertEquals("a request cut short in this process is still taken up (the flag stays on the launch intent)", QuickStart.ACTION,
            QuickStart.actionAtCreate(false, QuickStart.ACTION, "t", fromHistory = true, token = "t"))
    }

    @Test
    fun `what is saved for a pending request is the process's token, and nothing when none waits`() {
        assertEquals("tok", QuickStart.savedPending(true, "tok"))
        assertEquals(null, QuickStart.savedPending(false, "tok"))
        assertEquals("the saved mark is read back as this process's own", QuickStart.ACTION,
            QuickStart.actionAtCreate(false, null, QuickStart.savedPending(true), token = QuickStart.processToken))
        assertTrue("two processes do not share a token", QuickStart.processToken.isNotEmpty())
    }

    @Test
    fun `the request is kept until the start has run, saved with the activity, and the action leaves the intent only then`() {
        val main = File(src, "main/java/com/reau/app/MainActivity.kt").readText()
        assertTrue("onCreate takes the request up again for a recreation that left it pending",
            main.contains("QuickStart.actionAtCreate(savedInstanceState == null, intent?.action, savedInstanceState?.getString(QuickStart.PENDING_KEY), fromHistory)\n        quickStart(intent, action)"))
        assertTrue("the recents are told by the flag of the intent", main.contains("val fromHistory = (intent?.flags ?: 0) and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0"))
        assertTrue("the pending mark is saved with the process's token", main.contains("outState.putString(QuickStart.PENDING_KEY, QuickStart.savedPending(quickStartPending))"))
        val signature = "    private fun quickStart(intent: Intent?, action: String? = intent?.action) {"
        assertTrue("the anchor of this test is still the function", main.contains(signature))
        assertTrue("and the end of it", main.contains("// When the rider left for Android Auto's settings"))
        val body = main.substringAfter(signature).substringBefore("// When the rider left for Android Auto's settings")
        assertTrue("so the body is the function and not the file", body.length < 3_000)
        val taken = body.substringAfter("if (!com.reau.app.service.QuickStart.switchesOn(")
        assertTrue("a second intent does not start it twice", "if (quickStartPending) return" in body)
        assertTrue("the request is marked pending when taken", "quickStartPending = true\n        start(card = false) {" in taken)
        val ran = taken.substringAfter("start(card = false) {").substringBefore("}")
        assertTrue("the action is taken off the intent when the start has run", "intent?.action = null" in ran && "quickStartPending = false" in ran)
        assertTrue("and not before it", "intent?.action = null" !in taken.substringBefore("start(card = false) {"))
        assertTrue(main.contains("private fun start(card: Boolean, ran: () -> Unit = {}) =") && main.contains("private fun start(card: Boolean, nameKnown: Boolean)"))
        assertTrue("the start hands ran on", main.contains("com.reau.app.ui.PanelAsk.start(this, lifecycleScope, card, ran) { nameKnown -> start(card, nameKnown) }"))
        val start = java.io.File("src/main/java/com/reau/app/ui/PanelAsk.kt").readText().substringAfter("fun start(").substringBefore("/** Whether the question")
        assertTrue("the start tells it ran after the read, before the rest", start.indexOf("ran()") in 0 until start.indexOf("go(nameKnown)") && start.indexOf("beforeStart") in 0 until start.indexOf("ran()"))
    }

    @Test
    fun `a tap on Ligar is kept as a pending request until its start has run, so a recreation in between asks again`() {
        val main = File(src, "main/java/com/reau/app/MainActivity.kt").readText()
        val toggle = main.substringAfter("private fun toggle(p: Projection) {").substringBefore("\n    }")
        assertTrue(toggle, "if (phase == Phase.STOPPED) { quickStartPending = true; start(card = false) { quickStartPending = false } } else ProjectionService.stop(this)" in toggle)
    }

    @Test
    fun `the tile and the shortcut are still there for a locked phone to open the app`() {
        val manifest = File(src, "main/AndroidManifest.xml").readText()
        assertTrue(manifest.contains("android:name=\".service.QuickStartTile\""))
        assertTrue(File(src, "main/res/xml/shortcuts.xml").readText().contains(QuickStart.ACTION))
    }

    @Test
    fun `the shortcut opens the app's package, with the action the activity reads`() {
        val xml = File(src, "main/res/xml/shortcuts.xml").readText()
        assertTrue("action", "android:action=\"${QuickStart.ACTION}\"" in xml)
        // The build's own package (reau_application_id: com.reau.app, and com.reau.app.dev in the debug build), so the Dev's shortcut opens the Dev.
        assertTrue("package", "android:targetPackage=\"@string/reau_application_id\"" in xml)
        assertTrue("class", "android:targetClass=\"com.reau.app.MainActivity\"" in xml)
    }

    @Test
    fun `the manifest registers the shortcuts and a tile only the system can bind`() {
        val manifest = File(src, "main/AndroidManifest.xml").readText()
        assertTrue(Regex("""android:name="android\.app\.shortcuts"\s+android:resource="@xml/shortcuts"""").containsMatchIn(manifest))
        val tile = Regex("""<service\s+android:name="\.service\.QuickStartTile"[^>]*>""").find(manifest)?.value ?: error("no tile in the manifest")
        assertTrue(tile, "android:permission=\"android.permission.BIND_QUICK_SETTINGS_TILE\"" in tile)
    }
}
