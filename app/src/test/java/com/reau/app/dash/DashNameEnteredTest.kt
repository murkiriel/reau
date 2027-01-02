package com.reau.app.dash

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** A dash name typed by hand is tried as soon as the rider is done with it, not at the end of the projection's wait, and never at each letter. */
class DashNameEnteredTest {
    @After
    fun tearDown() {
        DashSighting.listener = null
    }

    @Test
    fun `a name done with is kept and the projection is told to try, something too short is not heard`() {
        var told = 0
        DashSighting.listener = { told++ }

        DashSighting.nameEntered("RE_AB12_345678")
        assertEquals(1, told)
        assertEquals("RE_AB12_345678", DashSighting.enteredName)

        for (short in listOf("", "RE_")) DashSighting.nameEntered(short)
        assertEquals(1, told)
        assertEquals("RE_AB12_345678", DashSighting.enteredName)
    }

    /** Read from the source: the screen and the phone's pairing need a device to run. */
    @Test
    fun `the screen says the name is done at the keyboard's done and when the screen is left, and the link hears it`() {
        val main = "src/main/java/com/reau/app/"
        val screen = File(main + "ui/WifiScreen.kt").readText() + File(main + "ui/DashNameField.kt").readText()
        assertTrue("the keyboard's done", "onDone = { DashSighting.nameEntered(typed.trim()) }," in screen)
        assertTrue("the screen left", "EnterNameWhenScreenLeft { typed.trim() }" in screen)
        assertTrue("DisposableEffect(Unit) { onDispose { DashSighting.nameEntered(typed()) } }" in screen)
        assertEquals("and at no letter", 2, Regex("""DashSighting\.nameEntered\(""").findAll(screen).count())
        val sides = File(main + "service/LiveSides.kt").readText()
        assertTrue("override val enteredName: String get() = com.reau.app.dash.DashSighting.enteredName" in sides)
        val field = File(main + "ui/components/RowParts.kt").readText()
        assertTrue("KeyboardActions(onDone = { onDone(); defaultKeyboardAction(ImeAction.Done) })" in field)
    }
}
