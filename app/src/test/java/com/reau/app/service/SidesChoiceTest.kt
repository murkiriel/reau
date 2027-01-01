package com.reau.app.service

import android.content.Context
import com.reau.app.settings.REauSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Which sides a start builds: the pod's only with the Pod chosen, in any build, and not in the card mode; every other start gets the factory of always. */
class SidesChoiceTest {
    private val on = REauSettings(tripperPod = true)
    private val off = REauSettings()
    private val neverRead: () -> REauSettings = { error("the settings were read, and nothing needed them") }

    @Test
    fun `a release is in the pod mode with the Pod chosen and not with the Dash, like a debug build`() {
        assertTrue(SidesChoice.podMode(card = false, debugBuild = false) { on })
        assertFalse("an update from 0.4.1 stores no choice: the dash", SidesChoice.podMode(card = false, debugBuild = false) { off })
    }

    @Test
    fun `the card mode is never the pod mode and does not read the settings`() {
        assertFalse(SidesChoice.podMode(card = true, debugBuild = true, settings = neverRead))
    }

    @Test
    fun `a debug build is in the pod mode with the switch on and not with it off`() {
        assertTrue(SidesChoice.podMode(card = false, debugBuild = true) { on })
        assertFalse(SidesChoice.podMode(card = false, debugBuild = true) { off })
    }

    @Test
    fun `the start event is the card's, the pod's or the plain one`() {
        assertEquals(ProjectionEvent.StartCard, SidesChoice.startEvent(card = true, pod = false))
        assertEquals(ProjectionEvent.StartCard, SidesChoice.startEvent(card = true, pod = true))
        assertEquals(ProjectionEvent.StartPodMode, SidesChoice.startEvent(card = false, pod = true))
        assertEquals(ProjectionEvent.Start, SidesChoice.startEvent(card = false, pod = false))
    }

    @Test
    fun `the factory of the plain start is the phone's, of the card the card's, and the pod's only for the pod`() {
        val phone: (Context, (ProjectionEvent) -> Unit) -> ProjectionSides = { _, _ -> ProjectionSides.None }
        val card: (Context, (ProjectionEvent) -> Unit) -> ProjectionSides = { _, _ -> ProjectionSides.None }
        val pod: (Context, (ProjectionEvent) -> Unit) -> ProjectionSides = { _, _ -> ProjectionSides.None }
        assertSame(phone, SidesChoice.factory(card = false, pod = false, phone, card, pod))
        assertSame(card, SidesChoice.factory(card = true, pod = false, phone, card, pod))
        assertSame(card, SidesChoice.factory(card = true, pod = true, phone, card, pod))
        assertSame(pod, SidesChoice.factory(card = false, pod = true, phone, card, pod))
    }

    @Test
    fun `the service builds the phone's sides by default, the pod's only through its own factory, and chooses with this object`() {
        val source = File("src/main/java/com/reau/app/service/ProjectionService.kt").readText()
        assertTrue("{ context, report -> LiveSides(context, report, LiveSides.Setup.forPhone(context)) }" in source)
        assertTrue("{ context, report -> LiveSides(context, report, LiveSides.Setup.forCard(context)) }" in source)
        assertTrue("{ context, report -> PodSides(context, report) }" in source)
        assertTrue("SidesChoice.factory(card, pod, sidesFactory, cardSidesFactory, podSidesFactory)" in source)
        assertEquals("the pod's decision is made in one place, with the settings asked lazily", 1, Regex("""SidesChoice\.podMode\(""").findAll(source).count())
        assertTrue("SidesChoice.podMode(card) { SettingsStore.open(this).load() }" in source)
        assertEquals("both the Ligar and the resume ask for it", 2, Regex("""podModeNow\(""").findAll(source).count() - 1)
        assertTrue("SidesChoice.startEvent(card, pod)" in source && "SidesChoice.startEvent(verdict.card, pod)" in source)
        assertTrue("a service that was the phone's is not reused for the pod, nor the other way round", "sidesForCard == card && sidesForPod == pod" in source)
        assertTrue("a settings read that fails is no pod mode", "SidesChoice.podMode(card) { SettingsStore.open(this).load() }\n    }.getOrDefault(false)" in source)
        assertTrue("override fun startPod() = sides?.startPod() ?: Unit" in source && "override fun stopPod() = sides?.stopPod() ?: Unit" in source)
        assertFalse("the plain start event is no longer chosen by hand", "if (card) ProjectionEvent.StartCard else ProjectionEvent.Start" in source)
    }

    @Test
    fun `only the service and the pod's own sides know the pod mode of the projection`() {
        val services = File("src/main/java/com/reau/app/service").listFiles { f -> f.extension == "kt" }!!
        val mentions = services.filter { "PodSides(" in it.readText() }.map { it.name }.toSet()
        assertEquals(setOf("ProjectionService.kt", "PodSides.kt"), mentions)
    }
}
