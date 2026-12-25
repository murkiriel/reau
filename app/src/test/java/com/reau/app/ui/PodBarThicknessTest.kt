package com.reau.app.ui

import com.reau.app.video.PodOrientation
import com.reau.app.video.PodScreenSpec
import com.reau.app.video.PodVideoPlan
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PodBarThicknessTest {
    private val deepCutout = PodScreenSpec(1080, 2400, 393f, 393f, 420, barPx = 84, topInsetPx = 130)

    @Test
    fun beforeThePlanTheBarIsAlreadyAsThickAsThePlanWillMakeIt() {
        for (phone in listOf(deepCutout, deepCutout.copy(topInsetPx = 0), deepCutout.copy(topInsetPx = 60))) {
            for (orientation in PodOrientation.entries) {
                val plan = PodVideoPlan.plan(phone, orientation = orientation)
                assertEquals("${phone.topInsetPx} ${orientation.degrees}", plan.barPx, podBarPx(null, phone))
            }
        }
        assertEquals(130, podBarPx(null, deepCutout))
    }

    @Test
    fun thePlanRulesOnceItIsThere() {
        assertEquals(130, podBarPx(PodVideoPlan.plan(deepCutout), deepCutout.copy(topInsetPx = 0)))
    }

    @Test
    fun theScreenReadsThePhoneAsThePlanDoes() {
        val screen = File("src/main/java/com/reau/app/ui/PodAndroidAutoScreen.kt").readText()
        assertTrue("val phone = remember(context) { PodScreenProbe.read(context) }" in screen)
        assertTrue("podBarPx(plan, phone).toDp()" in screen)
    }
}
