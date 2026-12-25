package com.reau.app.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Where the notice of the phone's own lock is fed from and drawn, read from the source (the places need a Context or the compositor's GL thread). */
class LockPillIsWiredTest {
    private fun source(path: String) = File("src/main/java/com/reau/app/$path").readText()

    @Test
    fun `the service looks at each device look, at the dash's, the settings' and the locks' changes, and ends it with the projection`() {
        val service = source("service/ProjectionService.kt")
        val look = service.substringAfter("private fun lookAtTheDevice()").substringBefore("private fun lookAtPhoneLock")
        assertTrue("lookAtPhoneLock()\n" in look)
        assertTrue("ScreenWatch.lockChanged = { runCatching { worker.execute { tryLookAtPhoneLock() } } }" in look)
        assertTrue("ScreenWatch.lockChanged = null" in service.substringAfter("private fun stopLookingAtTheDevice() {").substringBefore("\n    }\n"))
        val refit = service.substringAfter("ACTION_REFIT -> worker.execute {").substringBefore("ACTION_REDRAW_CARD ->")
        assertTrue("tryLookAtPhoneLock()" in refit)
        val told = service.substringAfter("private fun tellTheRider(").substringBefore("private fun countDrop")
        assertTrue("if (before.dash != after.dash) tryLookAtPhoneLock()" in told)
        assertTrue("sides?.lockPill(::phoneLockIneligible)" in service)
        val rule = service.substringAfter("private fun phoneLockIneligible(): String? = ").substringBefore("/**")
        assertTrue("LockPillRule.ineligible(" in rule && "current.value," in rule)
        assertTrue("lockMode = { SettingsStore.open(this).load().lockMode }" in rule)
        assertTrue("isKeyguardLocked.also {" in rule && "reauLockOn = ScreenWatch.reauLockOn" in rule)
        assertTrue("endBatteryPill()\n            sides?.endLockPill()" in service)
        assertTrue("fun lockPill(ineligible: () -> String?) = Unit" in service && "fun endLockPill() = Unit" in service)
    }

    @Test
    fun `the live sides put it under the low battery's pill, behind its gate, and tell the legend`() {
        val live = source("service/LiveSides.kt")
        assertTrue("under = lockPill," in live)
        assertTrue("LockPill(log = { RideDiagnostics.log(\"lock-pill\", it) }, ask = { lockGate.confirm() })" in live)
        val gate = live.substringAfter("private val lockGate: com.reau.app.dash.LockPillGate =").substringBefore("// The pill of the low battery")
        assertTrue("lockPill, wallpaper," in gate)
        assertTrue("R.string.lock_pill_title" in gate && "R.string.lock_pill_hint" in gate)
        assertTrue("later = { action -> scope.launch { action() } }" in gate && "changed = { batteryPill.underChanged() }" in gate)
        assertTrue("override fun lockPill(ineligible: () -> String?) = lockGate.look(ineligible)" in live)
        assertTrue("override fun endLockPill() = lockGate.end()" in live)
        val legend = live.substringAfter("private fun legendChanged() {").substringBefore("\n    }\n")
        assertTrue("batteryPill.legendChanged(WallpaperOverlays.drawn(wallpaper, legend.current()) != null)" in legend)
    }

    @Test
    fun `only the lock mode that is on ends REau's lock when its activity is destroyed`() {
        val destroyed = source("ui/ScreenLockMode.kt").substringAfter("override fun onDestroy(owner: LifecycleOwner)").substringBefore("})")
        assertTrue("if (active) ScreenWatch.end(ScreenWatch.SOURCE_LOCK)" in destroyed)
    }

    @Test
    fun `it is drawn amber with a padlock in the call card's place, with its own layout`() {
        val ink = source("video/CallCardInk.kt")
        assertTrue("if (notice.lock) return renderLock(notice)" in ink)
        val lock = ink.substringAfter("private fun renderLock(").substringBefore("private fun drawPill(")
        assertTrue("LockCardLayout.card(notice.card.name" in lock)
        assertTrue("drawPill(canvas, words.height, AMBER)" in lock && "drawIcon(canvas, PADLOCK," in lock)
    }

    @Test
    fun `the words are in the ten languages and quote the button's own label`() {
        val dirs = listOf("values", "values-pt", "values-es", "values-hi", "values-it", "values-th", "values-de", "values-fr", "values-in", "values-ko")
        for (dir in dirs) {
            val text = File("src/main/res/$dir/strings.xml").readText()
            fun word(name: String) = Regex("""name="$name">([^<]+)<""").find(text)!!.groupValues[1]
            assertTrue(dir, word("lock_pill_title").isNotBlank())
            assertTrue(dir, word("action_lock_screen") in word("lock_pill_hint"))
        }
        assertEquals(10, dirs.size)
    }
}
