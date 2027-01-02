package com.reau.app.util

import android.bluetooth.BluetoothAdapter
import android.content.Intent
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The broadcasts that only Android sends, maybe from a part of it other than its core: heard by an exported receiver ([hearFromAndroid]). */
class SystemBroadcastsTest {
    private val sources = File("src/main/java").walkTopDown().filter { it.extension == "kt" }.associate { it.name to it.readText() }

    @Test
    fun `the exported receiver is for the unlock and the Bluetooth's state alone`() {
        assertEquals(setOf(Intent.ACTION_USER_PRESENT, BluetoothAdapter.ACTION_STATE_CHANGED), FROM_ANDROID_ALONE)
        val text = sources.getValue("SystemBroadcasts.kt")
        assertTrue("IntentFilter(action), null, handler, ContextCompat.RECEIVER_EXPORTED)" in text)
        assertTrue("require(action in FROM_ANDROID_ALONE)" in text)
        assertEquals(listOf("SystemBroadcasts.kt"), sources.filterValues { Regex("""\bRECEIVER_EXPORTED\b""").containsMatchIn(it) }.keys.toList())
    }

    @Test
    fun `whoever hears one of them hears it that way`() {
        for ((name, call) in mapOf("LockOverHost.kt" to "activity, unlocked", "ScreenKeeper.kt" to "app, heard", "SystemEvents.kt" to "app, receiver")) {
            assertTrue(name, "hearFromAndroid($call, Intent.ACTION_USER_PRESENT)" in sources.getValue(name))
        }
        val apart = Regex("""(IntentFilter|addAction)\((Intent\.ACTION_USER_PRESENT|BluetoothAdapter\.ACTION_STATE_CHANGED)""")
        assertEquals(emptySet<String>(), sources.filterValues { apart.containsMatchIn(it) }.keys)
        assertTrue("nor in the list of the others", "Intent.ACTION_USER_PRESENT" !in sources.getValue("SystemEvents.kt").substringAfter("val ACTIONS = listOf(").substringBefore("\n    )\n"))
    }
}
