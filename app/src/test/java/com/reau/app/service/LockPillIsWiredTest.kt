package com.reau.app.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Where the notice of the phone's own lock is fed from and drawn, read from the source (the places need a Context or the compositor's GL thread). */
class LockPillIsWiredTest {
    private fun source(path: String) = File("src/main/java/com/reau/app/$path").readText()

    @Test
    fun `the service looks at each device look, at the dash's changes and at the settings', and ends it with the projection`() {
        val service = source("service/ProjectionService.kt")
        val look = service.substringAfter("private fun lookAtTheDevice()").substringBefore("private fun lookAtPhoneLock")
        assertTrue("lookAtPhoneLock(controller.state)" in look)
        val refit = service.substringAfter("ACTION_REFIT -> worker.execute {").substringBefore("ACTION_REDRAW_CARD ->")
        assertTrue("tryLookAtPhoneLock(controller.state)" in refit)
        val told = service.substringAfter("private fun tellTheRider(").substringBefore("private fun countDrop")
        assertTrue("if (before.dash != after.dash) tryLookAtPhoneLock(after)" in told)
        val rule = service.substringAfter("private fun lookAtPhoneLock(state: Projection) {").substringBefore("/**")
        assertTrue("sides?.lockPill(" in rule && "LockPillRule.ineligible(" in rule)
        assertTrue("lockMode = { SettingsStore.open(this).load().lockMode }" in rule)
        assertTrue("isKeyguardLocked }" in rule && "reauLockOn = ScreenWatch.reauLockOn" in rule)
        assertTrue("endBatteryPill()\n            sides?.endLockPill()" in service)
        assertTrue("fun lockPill(ineligible: String?) = Unit" in service && "fun endLockPill() = Unit" in service)
    }

    @Test
    fun `the live sides put it under the low battery's pill and keep it off the wallpaper`() {
        val live = source("service/LiveSides.kt")
        assertTrue("under = lockPill," in live)
        assertTrue("LockPill(log = { RideDiagnostics.log(\"lock-pill\", it) })" in live)
        val fed = live.substringAfter("override fun lockPill(ineligible: String?) {").substringBefore("override fun endLockPill")
        assertTrue("if (ineligible != null || wallpaper) null" in fed)
        assertTrue("R.string.lock_pill_title" in fed && "R.string.lock_pill_hint" in fed)
        assertTrue("if (lockPill.set(words, ineligible ?: LockPillRule.DASH)) batteryPill.underChanged()" in fed)
        assertTrue("if (lockPill.reset(LockPillRule.DASH)) batteryPill.underChanged()" in live)
    }

    @Test
    fun `REau's own lock is told by the state watch, on and off`() {
        val watch = source("service/ScreenWatch.kt")
        val begin = watch.substringAfter("fun begin(context: Context, source: String) {").substringBefore("fun end(")
        assertTrue("if (source == SOURCE_LOCK) reauLockOn = true" in begin)
        val end = watch.substringAfter("fun end(source: String) {").substringBefore("fun screenEvent")
        assertTrue("reauLockOn = false" in end.substringBefore("if (!trace.end(source)) return"))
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
