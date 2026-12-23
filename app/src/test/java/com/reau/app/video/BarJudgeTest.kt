package com.reau.app.video

import com.reau.app.video.BarFrames.DAY_APP
import com.reau.app.video.BarFrames.DAY_MAP
import com.reau.app.video.BarFrames.frame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BarJudgeTest {
    private val said = mutableListOf<String>()
    private val judge = BarJudge({ said += it }) { 10_000L }

    private fun look(rgba: ByteArray, net: PictureLook.Kind, best: PictureLook.Kind? = net, w: Int = 800, h: Int = 480): PictureLook.Kind {
        judge.judge(rgba, net, best, w, h)
        return judge.said ?: net
    }

    @Test
    fun `off, every look is the net's, whatever the bar would say, and nothing is written`() {
        for (colour in listOf(DAY_MAP, DAY_APP)) {
            for (net in PictureLook.Kind.entries) {
                assertEquals(net, look(frame(colour), net))
                assertFalse(judge.appsByBar)
                assertNull(judge.said)
            }
        }
        assertEquals(emptyList<String>(), said)
    }

    @Test
    fun `on, the bar has the last word, and an app on its word alone is said to be so`() {
        judge.on = true
        assertEquals(PictureLook.Kind.APPS, look(frame(DAY_APP), PictureLook.Kind.MAP))
        assertTrue(judge.appsByBar)
        assertEquals(PictureLook.Kind.APPS, look(frame(DAY_APP), PictureLook.Kind.APPS))
        assertFalse("the net said so too", judge.appsByBar)
        assertEquals(PictureLook.Kind.MAP, look(frame(DAY_MAP), PictureLook.Kind.APPS))
        assertFalse(judge.appsByBar)
        assertEquals(PictureLook.Kind.APPS, look(frame(DAY_APP), PictureLook.Kind.MAP))
        assertTrue(judge.appsByBar)
        judge.on = false
        assertEquals(PictureLook.Kind.MAP, look(frame(DAY_APP), PictureLook.Kind.MAP))
        assertFalse("the switch off forgets the last look's word", judge.appsByBar)
        assertNull(judge.said)
    }

    private val watch = com.reau.app.aa.AaScreenWatch { }
    private var now = 1L

    private fun tell() {
        now += 1_000L
        judge.tell(watch, PictureLook.Kind.MAP, now, com.reau.app.aa.AaApp.UNKNOWN, watch.epoch)
    }

    /** The bar says apps over the net's maps: the crop goes apart from the screen. */
    private fun apart() {
        judge.on = true
        judge.judge(frame(DAY_APP), PictureLook.Kind.MAP, PictureLook.Kind.MAP, 800, 480)
        repeat(12) { tell() }
        assertEquals(com.reau.app.aa.AaScreen.APPS, watch.crop.value)
        assertEquals(com.reau.app.aa.AaScreen.NAV, watch.screen.value)
    }

    /** Two looks of an app without the bar: a third, were the bar still heard, would take the crop to the apps'. */
    private fun twoApps() = repeat(2) {
        now += 1_000L
        watch.look(PictureLook.Kind.APPS, now)
    }

    @Test
    fun `a look judged before the switch went off, and told after, brings no say back`() {
        apart()
        judge.on = false
        watch.barOff()
        twoApps()
        tell()
        assertEquals(com.reau.app.aa.AaScreen.NAV, watch.crop.value)
    }

    @Test
    fun `nor one that was being told while it went off`() {
        apart()
        val late = Thread { tell() }
        synchronized(watch) {
            late.start()
            val end = System.nanoTime() + 5_000_000_000L
            while (late.state != Thread.State.BLOCKED && System.nanoTime() < end) Thread.sleep(1)
            assertEquals(Thread.State.BLOCKED, late.state)
            judge.on = false
            watch.barOff()
            twoApps()
        }
        late.join(5_000L)
        assertFalse(late.isAlive)
        assertEquals(com.reau.app.aa.AaScreen.NAV, watch.crop.value)
    }

    @Test
    fun `a source that is not the dash's 800 by 480 is the net's alone`() {
        judge.on = true
        for ((w, h) in listOf(1080 to 1920, 1920 to 1080, 1280 to 720, 800 to 481)) {
            assertEquals("$w x $h", PictureLook.Kind.MAP, look(frame(DAY_APP), PictureLook.Kind.MAP, w = w, h = h))
        }
        assertEquals(emptyList<String>(), said)
    }

    @Test
    fun `the net made for the bar reads only while the bar has a say`() {
        assertFalse(judge.reads(800, 480))
        judge.on = true
        assertTrue(judge.reads(800, 480))
        for ((w, h) in listOf(1080 to 1920, 1280 to 720, 800 to 481, 801 to 480)) assertFalse("$w x $h", judge.reads(w, h))
    }

    @Test
    fun `a look where they differ is written with both answers and the colour, and one where they agree is not`() {
        judge.on = true
        look(frame(DAY_APP), PictureLook.Kind.APPS)
        assertEquals(emptyList<String>(), said)
        look(frame(DAY_APP), PictureLook.Kind.MAP)
        assertEquals(listOf("bar look: bar NOT_MAP (right, 236,238,237), net MAP (best MAP), taken APPS"), said)
    }

    @Test
    fun `the lines keep their pace, one a second and twenty a minute, and stop at the limit`() {
        val audit = BarAudit(maxLines = 30)
        val bar = BarLook.Result(BarLook.Answer.MAP, 255, 255, 255, atRight = false, found = true)
        fun line(at: Long) = audit.line(bar, PictureLook.Kind.UNSURE, null, PictureLook.Kind.MAP, at)
        assertEquals("bar look: bar MAP (left, 255,255,255), net UNSURE (best none), taken MAP", line(100_000L))
        assertNull(line(100_999L))
        assertEquals("bar look: bar MAP (left, 255,255,255), net UNSURE (best none), taken MAP; 1 not written", line(101_000L))
        val minute = (2 until 60).count { line(100_000L + it * 1_000L) != null }
        assertEquals("twenty in the minute", 18, minute)
        val later = (60 until 200).count { line(100_000L + it * 1_000L) != null }
        assertEquals("thirty in all", 10, later)
    }

    @Test
    fun `the limit of a ride's lines`() {
        val audit = BarAudit()
        val bar = BarLook.Result(BarLook.Answer.MAP, 255, 255, 255, atRight = true, found = true)
        val written = (0 until 2_000).count { audit.line(bar, PictureLook.Kind.UNSURE, null, PictureLook.Kind.MAP, 100_000L + it * 4_000L) != null }
        assertEquals(500, written)
    }
}
