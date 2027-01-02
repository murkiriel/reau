package com.reau.app.video

import com.reau.app.video.BarFrames.DAY_APP
import com.reau.app.video.BarFrames.DAY_MAP
import com.reau.app.video.BarFrames.NIGHT_APP
import com.reau.app.video.BarFrames.NIGHT_MAP
import com.reau.app.video.BarFrames.NIGHT_STAR
import com.reau.app.video.BarFrames.frame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BarJudgeTest {
    private val said = mutableListOf<String>()
    private val judge = BarJudge({ said += it }, { 10_000L })

    private val into = ScreenNet.Result()

    private fun look(rgba: ByteArray, w: Int = 800, h: Int = 480): PictureLook.Kind = judge.look(rgba, w, h, into)

    /** What [net] alone says of [rgba]. */
    private fun alone(rgba: ByteArray, barNet: Boolean = false) =
        ScreenNet.Result().let { r -> PictureLook.of(rgba, PictureLook.SAMPLE_W, PictureLook.SAMPLE_H, r, barNet) to r }

    private fun assertRead(rgba: ByteArray, barNet: Boolean = false) {
        val (kind, result) = alone(rgba, barNet)
        assertEquals(kind, look(rgba))
        assertEquals(result.screen, into.screen)
        assertEquals(result.best, into.best)
        assertEquals(result.confidence, into.confidence)
    }

    /** A bar of no known colour: found, and unknown. */
    private val unknownBar get() = frame(0x808080)

    @Test
    fun `off, every look is the net of before's, whatever the bar would say, and nothing is written`() {
        for (colour in listOf(DAY_MAP, DAY_APP, 0x808080)) {
            assertRead(frame(colour))
            assertEquals(BarJudge.Reader.NET, judge.reader)
            assertFalse(judge.appsByBar)
            assertNull(judge.said)
        }
        assertEquals(emptyList<String>(), said)
    }

    @Test
    fun `the bar's map is the map for everything, whatever either net would say`() {
        judge.on = true
        for (rgba in listOf(frame(DAY_MAP), frame(NIGHT_MAP, star = NIGHT_STAR), frame(DAY_MAP, right = false))) {
            into.screen = ScreenNet.Screen.SPOTIFY
            assertEquals(PictureLook.Kind.MAP, look(rgba))
            assertEquals(ScreenNet.Screen.NAV, into.screen)
            assertEquals(ScreenNet.Screen.NAV, into.best)
            assertEquals(1f, into.confidence)
            assertEquals(BarJudge.Reader.BAR, judge.reader)
            assertEquals(PictureLook.Kind.MAP, judge.said)
            assertFalse(judge.appsByBar)
        }
    }

    @Test
    fun `the bar's not a map asks its own net, whose map is not sure, and the crop takes the apps unless the menu`() {
        judge.on = true
        for (rgba in listOf(frame(DAY_APP), frame(NIGHT_APP, star = NIGHT_STAR), frame(DAY_APP, right = false))) {
            val (kind, result) = alone(rgba, barNet = true)
            val taken = look(rgba)
            assertEquals(if (kind == PictureLook.Kind.MAP) PictureLook.Kind.UNSURE else kind, taken)
            assertEquals(if (result.screen == ScreenNet.Screen.NAV) ScreenNet.Screen.UNSURE else result.screen, into.screen)
            assertEquals(result.confidence, into.confidence)
            assertEquals(if (result.screen == ScreenNet.Screen.NAV) BarJudge.Reader.BAR_NET_NAV else BarJudge.Reader.BAR_NET, judge.reader)
            assertEquals(BarLook.join(BarLook.Answer.NOT_MAP, taken, PictureLook.bestKind(into)), judge.said)
            assertEquals(judge.said == PictureLook.Kind.APPS && taken != PictureLook.Kind.APPS, judge.appsByBar)
        }
    }

    private fun kindOf(screen: ScreenNet.Screen) = when (screen) {
        ScreenNet.Screen.NAV -> PictureLook.Kind.MAP
        ScreenNet.Screen.MENU -> PictureLook.Kind.MENU
        ScreenNet.Screen.UNSURE -> PictureLook.Kind.UNSURE
        else -> PictureLook.Kind.APPS
    }

    /** A net that answers [screen], leaning to [best], with [confidence]. */
    private fun net(screen: ScreenNet.Screen, best: ScreenNet.Screen, confidence: Float): (ByteArray, ScreenNet.Result) -> PictureLook.Kind = { _, into ->
        into.screen = screen
        into.best = best
        into.confidence = confidence
        kindOf(screen)
    }

    /** A judge whose bar's net answers [screen], leaning to [best]: the rule around it, whatever the weights. */
    private fun answering(screen: ScreenNet.Screen, best: ScreenNet.Screen) =
        BarJudge({ said += it }, { 10_000L }, net(screen, best, 0.95f)).apply { on = true }

    /** A judge with no bar, whose newer net answers [newer] (leaning to [best]) and whose net of before answers [before]. */
    private fun noBar(newer: ScreenNet.Screen, best: ScreenNet.Screen, before: ScreenNet.Screen) =
        BarJudge({ said += it }, { 10_000L }, net(newer, best, 0.8f), net(before, before, 0.97f)).apply { both = true }

    private fun assertNoBar(judge: BarJudge, screen: ScreenNet.Screen, best: ScreenNet.Screen, confidence: Float, reader: BarJudge.Reader) {
        for (rgba in listOf(frame(DAY_MAP), frame(DAY_APP), unknownBar)) {
            assertEquals(kindOf(screen), judge.look(rgba, 800, 480, into))
            assertEquals(screen, into.screen)
            assertEquals(best, into.best)
            assertEquals(confidence, into.confidence)
            assertEquals(reader, judge.reader)
            assertNull(judge.said)
            assertFalse(judge.appsByBar)
        }
        assertEquals(emptyList<String>(), said)
    }

    @Test
    fun `with no bar a sure look of the newer net stands, whatever the net of before says and whatever colour a bar would have`() {
        for (newer in ScreenNet.Screen.entries - ScreenNet.Screen.UNSURE) {
            for (before in ScreenNet.Screen.entries) assertNoBar(noBar(newer, newer, before), newer, newer, 0.8f, BarJudge.Reader.BOTH)
        }
    }

    @Test
    fun `with no bar and the newer net not sure, only a map of the net of before's counts, with its class and confidence`() {
        val unsure = ScreenNet.Screen.UNSURE
        for (best in ScreenNet.Screen.entries) {
            assertNoBar(noBar(unsure, best, ScreenNet.Screen.NAV), ScreenNet.Screen.NAV, ScreenNet.Screen.NAV, 0.97f, BarJudge.Reader.BOTH_BEFORE)
            for (before in ScreenNet.Screen.entries - ScreenNet.Screen.NAV) {
                assertNoBar(noBar(unsure, best, before), unsure, best, 0.8f, BarJudge.Reader.BOTH)
            }
        }
    }

    @Test
    fun `with no bar the newer net is the bar's, and the other the net of before`() {
        val real = BarJudge({ said += it }, { 10_000L }).apply { both = true }
        for (rgba in listOf(frame(DAY_MAP), frame(DAY_APP), frame(NIGHT_MAP, star = NIGHT_STAR), frame(NIGHT_APP, star = NIGHT_STAR), ByteArray(10240))) {
            val (newer, result) = alone(rgba, barNet = true)
            val (before, resultBefore) = alone(rgba)
            val byBefore = newer == PictureLook.Kind.UNSURE && before == PictureLook.Kind.MAP
            assertEquals(if (byBefore) before else newer, real.look(rgba, 800, 480, into))
            assertEquals(if (byBefore) resultBefore.confidence else result.confidence, into.confidence)
        }
    }

    @Test
    fun `the two nets are nothing to a bar that reads, nor to a source that is not the dash's`() {
        val injected = answering(ScreenNet.Screen.NAV, ScreenNet.Screen.NAV).apply { both = true }
        assertEquals("the bar's not a map", PictureLook.Kind.UNSURE, injected.look(frame(DAY_APP), 800, 480, into))
        assertEquals(BarJudge.Reader.BAR_NET_NAV, injected.reader)
        injected.look(unknownBar, 800, 480, into)
        assertEquals(BarJudge.Reader.BAR_UNKNOWN, injected.reader)
        for (on in listOf(true, false)) {
            injected.on = on
            for ((w, h) in listOf(1080 to 1920, 1280 to 720, 800 to 481, 801 to 480)) {
                assertEquals("$w x $h", alone(frame(DAY_MAP)).first, injected.look(frame(DAY_MAP), w, h, into))
                assertEquals(BarJudge.Reader.NET, injected.reader)
            }
        }
    }

    private class Want(val screen: ScreenNet.Screen, val best: ScreenNet.Screen, val kind: PictureLook.Kind, val crop: PictureLook.Kind, val byBar: Boolean)

    @Test
    fun `where the bar says not a map, its net's map is taken out and the crop goes to the apps on the bar's word`() {
        val apps = PictureLook.Kind.APPS
        val unsure = PictureLook.Kind.UNSURE
        val menu = PictureLook.Kind.MENU
        val cases = listOf(
            Want(ScreenNet.Screen.NAV, ScreenNet.Screen.NAV, unsure, apps, true),
            Want(ScreenNet.Screen.UNSURE, ScreenNet.Screen.NAV, unsure, apps, true),
            Want(ScreenNet.Screen.UNSURE, ScreenNet.Screen.SPOTIFY, unsure, apps, true),
            Want(ScreenNet.Screen.UNSURE, ScreenNet.Screen.MENU, unsure, unsure, false),
            Want(ScreenNet.Screen.MENU, ScreenNet.Screen.MENU, menu, menu, false),
            Want(ScreenNet.Screen.SPOTIFY, ScreenNet.Screen.SPOTIFY, apps, apps, false),
            Want(ScreenNet.Screen.OTHER, ScreenNet.Screen.OTHER, apps, apps, false),
        )
        for (want in cases) {
            val injected = answering(want.screen, want.best)
            val name = "${want.screen} leaning ${want.best}"
            assertEquals(name, want.kind, injected.look(frame(DAY_APP), 800, 480, into))
            assertEquals(name, if (want.screen == ScreenNet.Screen.NAV) ScreenNet.Screen.UNSURE else want.screen, into.screen)
            assertEquals(name, if (want.best == ScreenNet.Screen.NAV) ScreenNet.Screen.UNSURE else want.best, into.best)
            assertEquals(name, 0.95f, into.confidence)
            assertEquals(name, want.crop, injected.said)
            assertEquals(name, want.byBar, injected.appsByBar)
            val reader = if (want.screen == ScreenNet.Screen.NAV) BarJudge.Reader.BAR_NET_NAV else BarJudge.Reader.BAR_NET
            assertEquals(name, reader, injected.reader)
        }
    }

    @Test
    fun `an app on the bar's word alone is its own look's only`() {
        val injected = answering(ScreenNet.Screen.UNSURE, ScreenNet.Screen.UNSURE)
        injected.look(frame(DAY_APP), 800, 480, into)
        assertTrue(injected.appsByBar)
        injected.look(frame(DAY_APP), 1280, 720, into)
        assertFalse(injected.appsByBar)
        assertNull(injected.said)
    }

    @Test
    fun `a map of the bar's net is taken out, sure or leaning, and every other class stays`() {
        for (screen in ScreenNet.Screen.entries) {
            for (best in ScreenNet.Screen.entries) {
                val r = ScreenNet.Result(screen, 0.5f, best)
                val kind = when (screen) {
                    ScreenNet.Screen.NAV -> PictureLook.Kind.MAP
                    ScreenNet.Screen.MENU -> PictureLook.Kind.MENU
                    ScreenNet.Screen.UNSURE -> PictureLook.Kind.UNSURE
                    else -> PictureLook.Kind.APPS
                }
                val taken = judge.notAMap(kind, r)
                assertEquals(if (kind == PictureLook.Kind.MAP) PictureLook.Kind.UNSURE else kind, taken)
                assertEquals(if (screen == ScreenNet.Screen.NAV) ScreenNet.Screen.UNSURE else screen, r.screen)
                assertEquals(if (best == ScreenNet.Screen.NAV) ScreenNet.Screen.UNSURE else best, r.best)
            }
        }
    }

    @Test
    fun `a bar not recognised is the net of before's look, untouched`() {
        judge.on = true
        for (rgba in listOf(unknownBar, frame(DAY_APP, star = emptyList()), frame(DAY_MAP, picture = ByteArray(10240)))) {
            assertRead(rgba)
            assertEquals(BarJudge.Reader.BAR_UNKNOWN, judge.reader)
            assertEquals(alone(rgba).first, judge.said)
            assertFalse(judge.appsByBar)
        }
        assertEquals(emptyList<String>(), said)
    }

    @Test
    fun `the switch off forgets the last look's word`() {
        judge.on = true
        look(frame(DAY_APP))
        judge.on = false
        assertRead(frame(DAY_APP))
        assertFalse(judge.appsByBar)
        assertNull(judge.said)
        assertEquals(BarJudge.Reader.NET, judge.reader)
    }

    private val watch = com.reau.app.aa.AaScreenWatch { }
    private var now = 1L

    private fun tell() {
        now += 1_000L
        judge.tell(watch, PictureLook.Kind.MAP, now, com.reau.app.aa.AaApp.UNKNOWN)
    }

    @Test
    fun `the watch is told the side the bar was seen at, which a look without the bar keeps`() {
        judge.on = true
        assertNull(watch.barAtRight)
        for ((rgba, atRight) in listOf(frame(DAY_MAP) to true, frame(DAY_APP, right = false) to false, unknownBar to true)) {
            look(rgba)
            tell()
            assertEquals(atRight, watch.barAtRight)
        }
        // Not recognised (no star), and another size of source: the side of before stays.
        look(frame(DAY_MAP, right = false, star = emptyList()))
        tell()
        assertEquals(true, watch.barAtRight)
        look(frame(DAY_MAP, right = false), 1280, 720)
        tell()
        assertEquals(true, watch.barAtRight)
    }

    @Test
    fun `a bar whose colour says nothing still says its side, and off says none`() {
        judge.on = true
        look(frame(DAY_MAP, right = false, picture = ByteArray(10240)))
        assertEquals(BarJudge.Reader.BAR_UNKNOWN, judge.reader)
        tell()
        assertEquals(false, watch.barAtRight)
        watch.reset()
        look(frame(DAY_MAP))
        judge.on = false
        tell()
        assertNull("judged before the switch went off", watch.barAtRight)
        look(frame(DAY_MAP))
        judge.on = true
        tell()
        assertNull("judged with the switch off", watch.barAtRight)
    }

    /** The bar says apps over the net's maps: the crop goes apart from the screen. */
    private fun apart() {
        judge.on = true
        // A blank app: whatever its net says of it, the crop is the apps'.
        judge.look(frame(DAY_APP), 800, 480, into)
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
    fun `a source that is not the dash's 800 by 480 is the net of before's alone`() {
        judge.on = true
        for ((w, h) in listOf(1080 to 1920, 1920 to 1080, 1280 to 720, 800 to 481, 801 to 480)) {
            assertFalse("$w x $h", judge.reads(w, h))
            look(frame(DAY_MAP), w, h)
            assertEquals(BarJudge.Reader.NET, judge.reader)
            assertNull(judge.said)
        }
        assertTrue(judge.reads(800, 480))
        judge.on = false
        assertFalse(judge.reads(800, 480))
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
