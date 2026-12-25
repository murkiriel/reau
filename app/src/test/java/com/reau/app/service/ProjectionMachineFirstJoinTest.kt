package com.reau.app.service

import com.reau.app.R
import com.reau.app.aa.AaLinkState
import com.reau.app.ui.MainLook
import com.reau.app.ui.askAgainShown
import com.reau.app.ui.ScreenText
import com.reau.app.ui.components.StatusKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The dash's Wi-Fi never approved by the rider: while Android's dialog is expected, the headline says so. */
class ProjectionMachineFirstJoinTest {
    private fun running(dash: DashLink, firstJoin: Boolean, wasReady: Boolean = false) = Projection(
        phase = Phase.RUNNING, androidAuto = AaLinkState.ACTIVE, dash = dash, dashFirstJoin = firstJoin, dashWasReady = wasReady,
    )

    @Test
    fun `asking for a network never approved says that Android may ask the rider`() {
        assertEquals(Headline.DASH_JOIN_ASK, running(DashLink.CONNECTING, firstJoin = true).headline)
    }

    @Test
    fun `between two tries of a network never approved the hint stays, with no flicker to looking`() {
        assertEquals(Headline.DASH_JOIN_ASK, running(DashLink.DROPPED, firstJoin = true).headline)
    }

    @Test
    fun `a network already approved keeps the old headlines`() {
        assertEquals(Headline.CONNECTING, running(DashLink.CONNECTING, firstJoin = false).headline)
        assertEquals(Headline.DASH_SEARCHING, running(DashLink.DROPPED, firstJoin = false).headline)
    }

    @Test
    fun `a dash lost after it was ready is lost, never a first approval`() {
        assertEquals(Headline.DASH_LOST, running(DashLink.DROPPED, firstJoin = true, wasReady = true).headline)
    }

    @Test
    fun `what the rider must act on comes before the hint`() {
        assertEquals(Headline.DASH_TAKEN, running(DashLink.TAKEN, firstJoin = true).headline)
        assertEquals(Headline.DASH_NAME_NEEDED, running(DashLink.NAME_NEEDED, firstJoin = true).headline)
        assertEquals(Headline.ANDROID_AUTO_SERVER_OFF, running(DashLink.CONNECTING, true).copy(androidAuto = AaLinkState.SERVER_OFF).headline)
        assertEquals(Headline.NETWORK_SERVER, running(DashLink.CONNECTING, true).copy(networkServer = true).headline)
    }

    @Test
    fun `the event sets and clears the flag of a running projection`() {
        val on = ProjectionMachine.step(running(DashLink.CONNECTING, false), ProjectionEvent.DashFirstJoin(true))
        assertTrue(on.state.dashFirstJoin)
        assertTrue("it only changes the state", on.effects.isEmpty())

        val off = ProjectionMachine.step(on.state, ProjectionEvent.DashFirstJoin(false))
        assertFalse(off.state.dashFirstJoin)
    }

    @Test
    fun `a dash out of reach shows the old looking-for text, with no tap Connect promise`() {
        // The link tells false while the scan does not see the dash (bike off): the dialog will not come.
        val absent = ProjectionMachine.step(running(DashLink.CONNECTING, false), ProjectionEvent.DashFirstJoin(false)).state
        assertEquals(Headline.CONNECTING, absent.headline)
        val dropped = absent.copy(dash = DashLink.DROPPED)
        assertEquals(Headline.DASH_SEARCHING, dropped.headline)
        assertEquals(R.string.sub_dash_searching, MainLook.sub(dropped))
        assertEquals(R.string.notif_title_dash_searching to R.string.notif_text_dash_searching, ProjectionNotification.contentFor(dropped.headline))
    }

    @Test
    fun `the hint shows once a later request finds the dash in the scan`() {
        val before = ProjectionMachine.step(running(DashLink.DROPPED, false), ProjectionEvent.DashFirstJoin(false)).state
        assertEquals(Headline.DASH_SEARCHING, before.headline)

        val after = ProjectionMachine.step(before, ProjectionEvent.DashFirstJoin(true)).state
        assertEquals(Headline.DASH_JOIN_ASK, after.headline)
        assertEquals(R.string.sub_dash_join_ask, MainLook.sub(after))
    }

    @Test
    fun `a stopped projection takes no first approval`() {
        val step = ProjectionMachine.step(Projection(), ProjectionEvent.DashFirstJoin(true))

        assertEquals(Projection(), step.state)
    }

    @Test
    fun `the dash being ready ends the first approval`() {
        val step = ProjectionMachine.step(running(DashLink.CONNECTING, true), ProjectionEvent.DashChanged(DashLink.READY))

        assertFalse(step.state.dashFirstJoin)
        assertEquals(Headline.STREAMING, step.state.headline)
    }

    @Test
    fun `switching off clears it with the rest`() {
        val step = ProjectionMachine.step(running(DashLink.CONNECTING, true), ProjectionEvent.Stop)

        assertFalse(step.state.dashFirstJoin)
    }

    @Test
    fun `the hint reaches the notification, the line under the headline and the headline`() {
        assertEquals(R.string.notif_title_dash_searching to R.string.notif_text_dash_join_ask, ProjectionNotification.contentFor(Headline.DASH_JOIN_ASK))
        assertEquals(R.string.sub_dash_join_ask, MainLook.sub(running(DashLink.CONNECTING, true)))
        assertEquals(R.string.headline_dash_searching, ScreenText.headline(Headline.DASH_JOIN_ASK))
    }

    @Test
    fun `with nothing more to ask, the screen offers Try again and the notification says where it is`() {
        val spent = ProjectionMachine.step(running(DashLink.DROPPED, false), ProjectionEvent.DashAskSpent(true)).state

        assertEquals(Headline.DASH_ASK_SPENT, spent.headline)
        assertEquals(R.string.sub_dash_gave_up, MainLook.sub(spent))
        assertEquals(R.string.headline_dash_gave_up to R.string.notif_text_dash_gave_up, ProjectionNotification.contentFor(spent.headline))
        assertEquals(R.string.headline_dash_gave_up, ScreenText.headline(spent.headline))
        assertEquals(R.string.link_pod_gave_up, ScreenText.dash(spent))
    }

    @Test
    fun `Try again is offered only with nothing left to ask, never while a try is under way nor in the other states`() {
        val spent = ProjectionMachine.step(running(DashLink.DROPPED, false), ProjectionEvent.DashAskSpent(true)).state

        assertEquals(Headline.DASH_ASK_SPENT, spent.headline)
        assertTrue(askAgainShown(spent))
        assertFalse("a try under way", askAgainShown(spent.copy(dash = DashLink.CONNECTING)))
        assertFalse("Android may be asking", askAgainShown(spent.copy(dashFirstJoin = true)))
        assertFalse("a dash lost after it was ready", askAgainShown(spent.copy(dashWasReady = true)))
        assertFalse(askAgainShown(running(DashLink.DROPPED, false)))
        assertFalse(askAgainShown(Projection()))
    }

    @Test
    fun `the card has the button, with the words it is told by`() {
        val main = java.io.File("src/main/java/com/reau/app/ui/MainScreen.kt").readText()
        assertTrue(main.contains("stopping = p.stopping, action = tryAgain(p, extras),"))
        assertTrue(main.contains("CardAction(stringResource(R.string.pod_back_try_again), \"dash_try_again\", extras.onAskDashAgain).takeIf { askAgainShown(p) }"))
        val card = java.io.File("src/main/java/com/reau/app/ui/components/Bridge.kt").readText()
        assertTrue(card.contains("action?.let { SupportButton(it, Modifier.fillMaxWidth()) }"))
        val extras = java.io.File("src/main/java/com/reau/app/ui/UiState.kt").readText()
        assertTrue(extras.contains("val onAskDashAgain: () -> Unit = com.reau.app.dash.DashAskAgain::tapped,"))
    }

    @Test
    fun `with no name and no list to find one in, the screen and the notification ask for the name and say nothing of looking`() {
        val unseen = ProjectionMachine.step(running(DashLink.DROPPED, false), ProjectionEvent.DashNameUnseen(true)).state

        assertEquals(Headline.DASH_UNSEEN, unseen.headline)
        assertEquals(R.string.headline_dash_name_needed, ScreenText.headline(unseen.headline))
        assertEquals(R.string.notif_text_dash_name_needed, MainLook.sub(unseen))
        assertEquals(R.string.notif_title_dash_name_needed to R.string.notif_text_dash_name_needed, ProjectionNotification.contentFor(unseen.headline))
        assertEquals(R.string.link_name_needed, ScreenText.dash(unseen))
    }

    @Test
    fun `the unseen name is taken back by the link and by a switch off, and says nothing of a dash lost or a stopped projection`() {
        val unseen = ProjectionMachine.step(running(DashLink.DROPPED, false), ProjectionEvent.DashNameUnseen(true)).state

        val back = ProjectionMachine.step(unseen, ProjectionEvent.DashNameUnseen(false)).state
        assertEquals(Headline.DASH_SEARCHING, back.headline)
        assertEquals(R.string.link_searching_dash, ScreenText.dash(back))
        assertFalse(ProjectionMachine.step(unseen, ProjectionEvent.Stop).state.dashNameUnseen)
        assertEquals(Headline.DASH_LOST, unseen.copy(dashWasReady = true).headline)
        assertFalse(ProjectionMachine.step(Projection(), ProjectionEvent.DashNameUnseen(true)).state.dashNameUnseen)
    }

    @Test
    fun `spent is taken back by the link, by a switch off, and says nothing of a dash lost after it was ready`() {
        val spent = ProjectionMachine.step(running(DashLink.DROPPED, false), ProjectionEvent.DashAskSpent(true)).state

        assertEquals(Headline.DASH_SEARCHING, ProjectionMachine.step(spent, ProjectionEvent.DashAskSpent(false)).state.headline)
        assertFalse(ProjectionMachine.step(spent, ProjectionEvent.Stop).state.dashAskSpent)
        assertEquals(Headline.DASH_LOST, spent.copy(dashWasReady = true).headline)
        assertFalse(ProjectionMachine.step(Projection(), ProjectionEvent.DashAskSpent(true)).state.dashAskSpent)
    }

    @Test
    fun `with nothing left to ask for, the notification is red and the dash's icon stands still`() {
        val waiting = listOf(ProjectionEvent.DashAskSpent(true), ProjectionEvent.DashNameUnseen(true))
        for (event in waiting) {
            val state = ProjectionMachine.step(running(DashLink.DROPPED, false), event).state

            assertEquals(state.headline.name, ProjectionNotification.colorFor(Headline.DASH_NAME_NEEDED), ProjectionNotification.colorFor(state.headline))
            assertEquals(state.headline.name, StatusKind.ERROR, MainLook.dashKind(state))
            assertEquals("a try under way turns", StatusKind.CONNECTING, MainLook.dashKind(state.copy(dash = DashLink.CONNECTING)))
            assertEquals("a dash lost is looked for", StatusKind.CONNECTING, MainLook.dashKind(state.copy(dashWasReady = true)))
        }
        assertEquals(StatusKind.CONNECTING, MainLook.dashKind(running(DashLink.DROPPED, false)))
    }

    /** As the service runs it: each try passes through "connecting", and the link's answers come one after the other, well inside the notification's pace. */
    @Test
    fun `over several tries the state passes through connecting and the notification never shows it`() {
        for ((answer, waiting) in listOf(
            ProjectionEvent.DashAskSpent(true) to Headline.DASH_ASK_SPENT,
            ProjectionEvent.DashNameUnseen(true) to Headline.DASH_UNSEEN,
        )) {
            val states = mutableListOf<Headline>()
            val posted = mutableListOf<Headline>()
            var due: (() -> Unit)? = null
            val pacer = HeadlinePacer(250L, { _, action -> due = action; { due = null } }, { posted += it })
            var state = running(DashLink.DROPPED, false)
            fun take(event: ProjectionEvent) {
                val next = ProjectionMachine.step(state, event).state
                if (next == state) return
                state = next
                states += state.headline
                pacer.offer(state.headline)
            }
            take(answer)
            due?.invoke()
            repeat(3) {
                take(ProjectionEvent.DashRetryDue)
                take(answer)
                take(ProjectionEvent.DashChanged(DashLink.DROPPED))
                due?.invoke()
            }

            assertEquals(listOf(waiting) + List(3) { listOf(Headline.CONNECTING, waiting) }.flatten(), states)
            assertEquals(listOf(waiting), posted)
        }
    }
}
