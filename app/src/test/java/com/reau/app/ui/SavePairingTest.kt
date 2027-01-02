package com.reau.app.ui

import android.content.SharedPreferences
import com.reau.app.dash.DashPairing
import com.reau.app.data.KeystoreBackedPrefsTest
import com.reau.app.savePairing
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Typing the dash's name or password saves through [savePairing] at every letter, and each write is a round of the Keystore on the main
 * thread: only what changed is written. It used to be read from the source of the activity.
 */
class SavePairingTest {
    /** A preferences store that counts the writes (each `edit()` is one round of the Keystore in the real one). */
    private class Counting(private val inner: SharedPreferences) : SharedPreferences by inner {
        var writes = 0
        override fun edit(): SharedPreferences.Editor = inner.edit().also { writes++ }
    }

    private val prefs = Counting(KeystoreBackedPrefsTest.FakePrefs())
    private val pairing = DashPairing(prefs)

    private fun same() = PairingUi(ssid = pairing.ssid, ssidPrefix = pairing.ssidPrefix, password = pairing.password)

    @Test
    fun `typing what is already saved writes nothing`() {
        val typed = same()
        assertEquals(typed, savePairing(pairing, typed))
        assertEquals(0, prefs.writes)
    }

    @Test
    fun `a changed password writes the password and only it`() {
        savePairing(pairing, same().copy(password = "hunter22"))
        assertEquals(1, prefs.writes)
        assertEquals("hunter22", pairing.password)
        assertEquals("RE_", pairing.ssidPrefix)
        assertEquals("", pairing.ssid)
    }

    @Test
    fun `a changed name writes the name and only it`() {
        savePairing(pairing, same().copy(ssid = "RE_AB12_345678"))
        assertEquals(1, prefs.writes)
        assertEquals("RE_AB12_345678", pairing.ssid)
        assertEquals(DashPairing.DEFAULT_PASSWORD, pairing.password)
    }

    @Test
    fun `a changed prefix writes the prefix and only it`() {
        savePairing(pairing, same().copy(ssidPrefix = "RE_AB"))
        assertEquals(1, prefs.writes)
        assertEquals("RE_AB", pairing.ssidPrefix)
    }

    @Test
    fun `a name and a password changed are two writes, and the next letter of each is two more`() {
        val typed = same().copy(ssid = "RE_X", ssidPrefix = "RE_", password = "abc")
        savePairing(pairing, typed)
        assertEquals(2, prefs.writes)
        savePairing(pairing, typed.copy(ssid = "RE_XY", password = "abcd"))
        assertEquals(4, prefs.writes)
        assertEquals("RE_XY" to "abcd", pairing.ssid to pairing.password)
    }

    /** The name typed lives in the screen, apart from the pairing: forgetting the dash takes both. Read from the source, since the screen needs a device to run. */
    @Test
    fun `forgetting the dash takes the name typed out of its field, asked about first or not`() {
        val screen = File("src/main/java/com/reau/app/ui/WifiScreen.kt").readText()
        assertTrue("both go together", "val forget = { typed = \"\"; actions.onForgetDash() }" in screen)
        assertTrue("from the dialog", "ForgetDashDialog({ confirmForget = false }) { confirmForget = false; forget() }" in screen)
        assertTrue("never of a motorcycle that is not on the card", "if (confirmForget && canForget) ForgetDashDialog(" in screen && "if (known && !canForget) null else ({" in screen)
        assertTrue("and from the row, with the projection off", "if (projectionRunning) confirmForget = true else forget()" in screen)
        assertEquals("and by no other way", 1, Regex("""actions\.onForgetDash\b""").findAll(screen).count())
    }

    /** The help above the field goes at the first letter typed. In a row of its own, its going moved the field up one place in the list and Compose made it anew, without the keyboard. */
    @Test
    fun `the field of the name shares its row with the help above it, so it keeps its place when the help goes`() {
        val screen = File("src/main/java/com/reau/app/ui/WifiScreen.kt").readText()
        val row = screen.substringAfter("if (!look.fieldWhenEmpty && typed.isEmpty()) {").substringBefore("SettingsGroup(")
        assertTrue("the help and the line under it only while there is a help", Regex("""if \(search != null\) \{\s+search\(\)\s+HorizontalDivider\(""").containsMatchIn(row))
        assertTrue("then the field, in the same row", row.indexOf("search()") < row.indexOf("DashNameField("))
        assertEquals("the list has one row for both", 1, Regex("""listOfNotNull<@Composable \(\) -> Unit>\(\s+if \(!look""").findAll(screen).count())
    }

    /** The suggestion to join by itself follows a name typed by hand when the rider leaves it, not only at the next start of the app. Read from the source. */
    @Test
    fun `a name typed by hand is suggested to Android when the screen or the app is left, not at each letter`() {
        val screen = File("src/main/java/com/reau/app/ui/WifiScreen.kt").readText() + File("src/main/java/com/reau/app/ui/DashNameField.kt").readText()
        assertTrue("only when something was typed", "SuggestWhenLeft { typed.isNotBlank() }" in screen)
        val effect = screen.substringAfter("internal fun SuggestWhenLeft(").substringBefore("\n}")
        assertTrue("what already exists", "val suggest = { if (typedSomething()) DashWifiSuggestions.syncSoon(context) }" in effect)
        assertTrue("leaving the app", "LifecycleEventEffect(Lifecycle.Event.ON_STOP) { suggest() }" in effect)
        assertTrue("leaving the screen", "DisposableEffect(Unit) { onDispose { suggest() } }" in effect)
        assertEquals("and at no letter", 1, Regex("syncSoon").findAll(screen).count())
    }
}
