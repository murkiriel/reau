package com.reau.app.ui

import org.junit.Assert.assertEquals
import org.junit.Test

/** The reading of the letterbox windows in the dump, on lines as the phone writes them. */
class LetterboxDumpTest {
    private val phone = """
        channelName='Letterbox_left_ActivityRecord{1a2b3c4 u0 com.reau.app.pod/com.reau.app.MainActivity t12} (server)', windowName='x'
        channelName='Letterbox_right_ActivityRecord{1a2b3c4 u0 com.reau.app.pod/com.reau.app.MainActivity t12} (server)', windowName='x'
        channelName='Letterbox_top_ActivityRecord{9f9f9f9 u0 com.other.app/com.other.app.Main t13} (server)'
        channelName='d9b9c44 com.reau.app.pod/com.reau.app.MainActivity (server)', result='NOT_FOCUSABLE'
        name=Letterbox_bottom_ActivityRecord{1a2b3c4 u0 com.reau.app.pod/com.reau.app.MainActivity t12}, id=7
    """.trimIndent()

    @Test
    fun theLinesOfAppsOwnLetterboxAreFoundInTheWayThePhoneWritesThem() {
        val own = LetterboxDump.linesOf(phone, "com.reau.app.pod")
        assertEquals(3, own.size)
        assertEquals(listOf("Letterbox_left", "Letterbox_right", "Letterbox_bottom"), own.map { Regex("""Letterbox_\w+?_ActivityRecord""").find(it)!!.value.removeSuffix("_ActivityRecord") })
    }

    @Test
    fun anotherAppsLetterboxAndAWindowThatIsNotOneAreNotFound() {
        assertEquals(emptyList<String>(), LetterboxDump.linesOf(phone, "com.reau.app.dev"))
        assertEquals(1, LetterboxDump.linesOf(phone, "com.other.app").size)
        assertEquals("a package that is a prefix of another is not that package", emptyList<String>(), LetterboxDump.linesOf(phone, "com.reau.app"))
    }
}
