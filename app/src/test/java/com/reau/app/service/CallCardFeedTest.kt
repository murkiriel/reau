package com.reau.app.service

import com.reau.app.aa.AaCaller
import com.reau.app.dash.CallCards
import com.reau.app.dash.CallNotice
import com.reau.app.dash.CallPhase
import com.reau.app.dash.CallWords
import com.reau.app.phone.CallState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What the call card is given to draw ([CallCardFeed]) when Android Auto tells the number of a call before the name of its contact (a call the rider makes): the name field stays
 * empty while the name is waited for, the name is written when it comes (half a second later, say), and the number only when it never comes in 2 s. The clock is the test's own
 * (the tracker's); the timer that draws again waits for [look], so nothing is drawn by itself unless the test says so.
 *
 * And which calls get the joystick's hints, by where the phone tells of them and in what order the two words come.
 */
class CallCardFeedTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private var now = 10_000L
    private val shown = mutableListOf<CallNotice?>()
    private val logs = mutableListOf<String>()
    private val words = CallWords("Answer", "Decline", { "On call $it" }, "End", "Calling", { "Ended $it" }, "Missed", "Incoming")
    private var byJoystick = true
    private var phone = CallState.IDLE
    private val waits = mutableListOf<Long>()
    private val timer = Channel<Unit>()
    private val feed = CallCardFeed(
        scope, { shown += it }, { words }, { logs += it }, CallCards.Tracker { now },
        pause = { waits += it; timer.receive() }, seenCall = { phone },
    ) { byJoystick }.also { it.switch(true) }

    /** The wait runs out: the feed looks again by itself. */
    private fun look() {
        now += waits.last()
        assertTrue("no timer is waiting", timer.trySend(Unit).isSuccess)
    }

    private fun line() = shown.last()!!.spans.joinToString("") { it.text }

    @After
    fun tearDown() = scope.cancel()

    private fun lastName() = shown.last()!!.card.name

    @Test
    fun `the number comes first and the name half a second later, and only the name is ever written`() {
        feed.heard(AaCaller("5511999990000", inCall = true, numberOnly = true), "Private")
        assertEquals("", lastName())
        now += 500
        feed.heard(AaCaller("Ana", inCall = true), "Private")
        assertEquals("Ana", lastName())
        now += 5_000
        feed.heard(AaCaller("Ana", inCall = true), "Private")
        assertEquals("Ana", lastName())
        assertEquals("the number was not drawn at any moment", emptyList<String>(), shown.filterNotNull().map { it.card.name }.filter { "55" in it })
    }

    @Test
    fun `a name that never comes is the number once the 2 s are over, at the next drawing`() {
        feed.heard(AaCaller("5511999990000", numberOnly = true), "Private")
        assertEquals("", lastName())
        now += CallCards.NAME_WAIT_MS
        feed.heard(AaCaller("5511999990000", numberOnly = true), "Private")
        assertEquals("5511999990000", lastName())
    }

    @Test
    fun `a call with no name and no number says the private word at once`() {
        feed.heard(AaCaller(""), "Private")
        assertEquals("Private", lastName())
    }

    @Test
    fun `a ringing call that ends unanswered is the missed card, with the name it had`() {
        feed.heard(AaCaller("Ana"), "Private")
        feed.heard(null, "Private")
        assertEquals(CallPhase.MISSED, shown.last()!!.card.phase)
        assertEquals("Ana", lastName())
    }

    @Test
    fun `what the joystick can do is asked at each drawing`() {
        phone = CallState.RINGING
        feed.heard(AaCaller("Ana"), "Private")
        assertEquals(listOf("Answer", " · ", "Decline"), shown.last()!!.spans.map { it.text })
        byJoystick = false
        feed.heard(AaCaller("Ana"), "Private")
        assertEquals(listOf("Incoming"), shown.last()!!.spans.map { it.text })
    }

    @Test
    fun `a call the phone does not tell of has no hints, ringing and going on`() {
        feed.heard(AaCaller("Ana"), "Private")
        assertEquals("Incoming", line())
        look()
        assertEquals("Incoming", line())
        feed.heard(AaCaller("Ana", inCall = true), "Private")
        look()
        assertEquals("On call 00:00", line())
    }

    @Test
    fun `the phone first, Android Auto after - the hints are there at the first drawing`() {
        phone = CallState.RINGING
        feed.heard(AaCaller("Ana"), "Private")
        assertEquals("Answer · Decline", line())
        phone = CallState.IN_CALL
        feed.heard(AaCaller("Ana", inCall = true), "Private")
        assertEquals("On call 00:00 · End", line())
    }

    @Test
    fun `Android Auto first, the phone after - the card gets the hints by itself, within the look's wait`() {
        feed.heard(AaCaller("Ana"), "Private")
        assertEquals("Incoming", line())
        assertEquals(CallCardFeed.LOOK_MS, waits.last())
        phone = CallState.RINGING
        look()
        assertEquals("Answer · Decline", line())
    }

    @Test
    fun `answered - the hints stay while either of the two is late`() {
        phone = CallState.RINGING
        feed.heard(AaCaller("Ana"), "Private")
        // The phone says answered before Android Auto does.
        phone = CallState.IN_CALL
        look()
        assertEquals("Answer · Decline", line())
        // And the other way round: Android Auto says answered while the phone still says ringing.
        phone = CallState.RINGING
        feed.heard(AaCaller("Ana", inCall = true), "Private")
        assertEquals("On call 00:00 · End", line())
    }

    @Test
    fun `a voice app's call that rings while a phone call goes on has no hints, and the phone call has its own again after`() {
        phone = CallState.IN_CALL
        feed.heard(AaCaller("Ana", inCall = true), "Private")
        assertEquals("On call 00:00 · End", line())
        feed.heard(AaCaller("Bia"), "Private")
        assertEquals("Incoming", line())
        feed.heard(AaCaller("Ana"), "Private")
        assertEquals("the same name ringing is another call", "Incoming", line())
        feed.heard(AaCaller("Ana", inCall = true), "Private")
        assertTrue(line(), line().endsWith(" · End"))
    }

    @Test
    fun `what was told of a ringing call is not another caller's`() {
        phone = CallState.RINGING
        feed.heard(AaCaller("Ana"), "Private")
        phone = CallState.IDLE
        feed.heard(AaCaller("Bia", inCall = true), "Private")
        assertEquals("On call 00:00", line())
    }

    @Test
    fun `what was told of a call that ended is not the next one's`() {
        phone = CallState.RINGING
        feed.heard(AaCaller("Ana"), "Private")
        phone = CallState.IDLE
        feed.heard(null, "Private")
        feed.heard(AaCaller("Ana"), "Private")
        assertEquals("Incoming", line())
    }

    @Test
    fun `the switch changed while the phone rings changes the card at the next look, both ways`() {
        phone = CallState.RINGING
        feed.heard(AaCaller("Ana"), "Private")
        assertEquals("Answer · Decline", line())
        // Off: the joystick's state reads idle too.
        byJoystick = false
        phone = CallState.IDLE
        look()
        assertEquals("Incoming", line())
        byJoystick = true
        phone = CallState.RINGING
        look()
        assertEquals("Answer · Decline", line())
    }

    @Test
    fun `a call going on is looked at again no later than the look's wait, and a card that is over is not`() {
        phone = CallState.IN_CALL
        feed.heard(AaCaller("Ana", inCall = true), "Private")
        assertEquals(CallCardFeed.LOOK_MS, waits.last())
        now += 800
        feed.heard(AaCaller("Ana", inCall = true), "Private")
        assertEquals("the next second comes first", 200L, waits.last())
        feed.heard(null, "Private")
        assertEquals(CallCards.END_SHOW_MS, waits.last())
    }
}
