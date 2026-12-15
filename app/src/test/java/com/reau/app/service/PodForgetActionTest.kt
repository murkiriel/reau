package com.reau.app.service

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** "Esquecer o Pod" waits for the projection to stop and forgets only when it did. */
class PodForgetActionTest {
    @Test
    fun `a projection that is stopped, or stops within the time, is a stop`() = runBlocking {
        assertTrue(PodForgetAction.stoppedIn(MutableStateFlow(Phase.STOPPED), 1_000))
        val phase = MutableStateFlow(Phase.RUNNING)
        val late = Thread { Thread.sleep(50); phase.value = Phase.STOPPED }.also { it.start() }
        assertTrue(PodForgetAction.stoppedIn(phase, 5_000))
        late.join()
    }

    @Test
    fun `a projection that does not stop in time is not a stop, and nothing is forgotten after it`() = runBlocking {
        assertFalse(PodForgetAction.stoppedIn(MutableStateFlow(Phase.RUNNING), 100))
        val source = java.io.File("src/main/java/com/reau/app/service/PodForgetAction.kt").readText()
        val forgets = source.substringAfter("if (stoppedIn(").substringBefore("} else {")
        assertTrue("PodForget.forget(" in forgets)
        assertFalse("the late branch never forgets", "PodForget.forget(" in source.substringAfter("} else {"))
    }
}
