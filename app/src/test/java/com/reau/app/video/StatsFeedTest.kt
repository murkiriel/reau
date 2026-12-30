package com.reau.app.video

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The text shows Android Auto's numbers on the phone ("app") until the dash is
 * connected, then the stream to the dash's ("painel"), and says which under the numbers.
 */
class StatsFeedTest {
    private val shown = mutableListOf<StatsText>()
    private val words = StatsWords(panel = "painel", defaultMode = "padrão", frameUnit = "KB/quadro", keyframe = "QC")
    private var language = words
    private val feed = StatsFeed({ language }) { shown += it }
    private val app = Reading(12.0, 480.0)
    private val panel = Reading(4.0, 200.0)

    @Test
    fun `without the dash it shows the app's numbers, labelled app`() {
        feed.app(app)
        assertEquals(StatsText("12.0 fps  480 kbps", "app", "", "5.0 KB/quadro"), shown.last())
        feed.panel(panel) // a stream that has not started says nothing yet
        assertEquals(StatsText("12.0 fps  480 kbps", "app", "", "5.0 KB/quadro"), shown.last())
    }

    @Test
    fun `with nothing measured it shows dashes under app`() {
        feed.app(null)
        assertEquals(StatsText("-- fps  -- kbps", "app", "", "-- KB/quadro"), shown.last())
    }

    @Test
    fun `with the dash it shows the stream's numbers, labelled painel, and the app's no longer count`() {
        feed.app(app)
        feed.panelStarted()
        assertEquals("dashes until the first second of the stream", StatsText("-- fps  -- kbps", "painel", "", "-- KB/quadro"), shown.last())
        feed.panel(panel)
        assertEquals(StatsText("4.0 fps  200 kbps", "painel", "", "6.3 KB/quadro"), shown.last())
        feed.app(Reading(30.0, 900.0))
        assertEquals(StatsText("4.0 fps  200 kbps", "painel", "", "6.3 KB/quadro"), shown.last())
    }

    @Test
    fun `when the dash goes the app's numbers come back, and the stream's old ones do not`() {
        feed.app(app)
        feed.panelStarted()
        feed.panel(panel)
        feed.panelStopped()
        assertEquals(StatsText("12.0 fps  480 kbps", "app", "", "5.0 KB/quadro"), shown.last())
        feed.panelStarted()
        assertEquals(StatsText("-- fps  -- kbps", "painel", "", "-- KB/quadro"), shown.last())
    }

    @Test
    fun `the app line has the average frame size and the speed when there is one, and no stream mode`() {
        feed.app(Reading(12.0, 480.0)) // 480 kbit/s over 12 fps: 5 KB a frame
        assertEquals(StatsText("12.0 fps  480 kbps", "app", "", "5.0 KB/quadro"), shown.last())
        feed.speed(41.6)
        assertEquals(StatsText("12.0 fps  480 kbps", "app", "", "5.0 KB/quadro  42 km/h"), shown.last())
        feed.speed(null)
        assertEquals("5.0 KB/quadro", shown.last().detail)
    }

    @Test
    fun `the painel line has the bitrate mode and the keyframe after the label, then the frame size and speed`() {
        feed.panelStarted()
        feed.stream(com.reau.app.dash.BitrateMode.VBR, 1, fixed = true)
        feed.panel(Reading(4.0, 200.0)) // 200 kbit/s over 4 fps: 6.25 KB a frame
        assertEquals(StatsText("4.0 fps  200 kbps", "painel", "VBR  QC 1s", "6.3 KB/quadro"), shown.last())
        feed.speed(80.4)
        assertEquals("6.3 KB/quadro  80 km/h", shown.last().detail)
        feed.panelStopped()
        assertEquals("the stream's mode goes with the stream", "", shown.last().extra)
    }

    @Test
    fun `a change of language is in the next text, the stream's mode too`() {
        feed.panelStarted()
        feed.stream(null, 1, fixed = true)
        language = StatsWords(panel = "dash", defaultMode = "default", frameUnit = "KB/frame", keyframe = "KF")
        feed.panel(Reading(4.0, 200.0))
        assertEquals(StatsText("4.0 fps  200 kbps", "dash", "default  KF 1s", "6.3 KB/frame"), shown.last())
    }

    @Test
    fun `a loop that stops after a later one started takes nothing away`() {
        feed.panelStarted(1)
        feed.panelStarted(2)
        feed.stream(com.reau.app.dash.BitrateMode.VBR, 1, fixed = true, turn = 2)
        assertFalse(feed.panelStopped(1))
        assertEquals("painel" to "VBR  QC 1s", shown.last().label to shown.last().extra)
        feed.panel(Reading(4.0, 200.0))
        feed.panelStarted(1) // the older one, finishing its start late
        feed.stream(com.reau.app.dash.BitrateMode.CBR, 2, fixed = true, turn = 1) // and saying its own mode after that
        assertEquals("the later one's mode stays", "VBR  QC 1s", shown.last().extra)
        feed.speed(80.0)
        assertEquals("the later one's numbers stay", "4.0 fps  200 kbps", shown.last().numbers)
        assertTrue(feed.panelStopped(2))
        assertEquals("app", shown.last().label)
    }

    @Test
    fun `it publishes only a change`() {
        feed.app(app)
        feed.app(app)
        feed.app(app.copy())
        assertEquals(1, shown.size)
    }
}
