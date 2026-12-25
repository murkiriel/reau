package com.reau.app.ui

import android.view.MotionEvent
import com.reau.app.aa.PhoneTouch
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OneFingerTest {
    private val finger = OneFinger()

    /** An event of the fingers [on], each (id, x, y) in the event's order. */
    private fun event(masked: Int, vararg on: Triple<Int, Float, Float>, index: Int = 0): PhoneTouch? = finger.next(
        masked, index, IntArray(on.size) { on[it].first }, FloatArray(on.size) { on[it].second }, FloatArray(on.size) { on[it].third },
    )

    private fun at(id: Int, x: Float) = Triple(id, x, x + 1)
    private fun sent(action: PhoneTouch.Action, x: Float) = PhoneTouch(action, x, x + 1)

    @Test
    fun oneFingerIsDownMoveAndUp() {
        assertEquals(sent(PhoneTouch.Action.DOWN, 10f), event(MotionEvent.ACTION_DOWN, at(0, 10f)))
        assertEquals(sent(PhoneTouch.Action.MOVE, 20f), event(MotionEvent.ACTION_MOVE, at(0, 20f)))
        assertEquals(sent(PhoneTouch.Action.UP, 30f), event(MotionEvent.ACTION_UP, at(0, 30f)))
    }

    @Test
    fun aCancelOfTheSystemEndsTheTouchAsALift() {
        event(MotionEvent.ACTION_DOWN, at(0, 10f))
        assertEquals(sent(PhoneTouch.Action.UP, 12f), event(MotionEvent.ACTION_CANCEL, at(0, 12f)))
    }

    @Test
    fun aSecondFingerSaysNothing() {
        event(MotionEvent.ACTION_DOWN, at(0, 10f))
        assertNull(event(MotionEvent.ACTION_POINTER_DOWN, at(0, 10f), at(1, 500f), index = 1))
        assertEquals(sent(PhoneTouch.Action.MOVE, 11f), event(MotionEvent.ACTION_MOVE, at(0, 11f), at(1, 510f)))
        assertNull(event(MotionEvent.ACTION_POINTER_UP, at(0, 11f), at(1, 510f), index = 1))
        assertEquals(sent(PhoneTouch.Action.UP, 13f), event(MotionEvent.ACTION_UP, at(0, 13f)))
    }

    @Test
    fun theFollowedFingerLiftingEndsTheTouchAtItsPlaceAndTheOtherNeverTakesOver() {
        event(MotionEvent.ACTION_DOWN, at(0, 10f))
        event(MotionEvent.ACTION_POINTER_DOWN, at(0, 10f), at(1, 500f), index = 1)
        assertEquals(sent(PhoneTouch.Action.UP, 15f), event(MotionEvent.ACTION_POINTER_UP, at(0, 15f), at(1, 500f), index = 0))
        assertNull(event(MotionEvent.ACTION_MOVE, at(1, 520f)))
        // Android gives a new finger the lowest free id: the one of the finger that lifted. It is not the followed one.
        assertNull(event(MotionEvent.ACTION_POINTER_DOWN, at(0, 40f), at(1, 520f), index = 0))
        assertNull(event(MotionEvent.ACTION_MOVE, at(0, 41f), at(1, 520f)))
        assertNull(event(MotionEvent.ACTION_POINTER_UP, at(0, 41f), at(1, 520f), index = 0))
        assertNull(event(MotionEvent.ACTION_UP, at(1, 530f)))
        assertEquals("the next touch is a new one", sent(PhoneTouch.Action.DOWN, 40f), event(MotionEvent.ACTION_DOWN, at(0, 40f)))
    }

    @Test
    fun theFingerIsFollowedByItsIdNotByItsPlaceInTheEvent() {
        event(MotionEvent.ACTION_DOWN, at(3, 10f))
        assertEquals(sent(PhoneTouch.Action.MOVE, 11f), event(MotionEvent.ACTION_MOVE, at(1, 500f), at(3, 11f)))
        assertEquals(sent(PhoneTouch.Action.UP, 12f), event(MotionEvent.ACTION_CANCEL, at(1, 500f), at(3, 12f)))
    }

    @Test
    fun theScreenSendsWhatItSays() {
        assertTrue("finger.next(event)?.let(PhonePreview::touch)" in File("src/main/java/com/reau/app/ui/AndroidAutoScreen.kt").readText())
    }
}
