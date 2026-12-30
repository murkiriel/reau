package com.reau.app.settings

import com.reau.app.R
import com.reau.app.data.KeystoreBackedPrefsTest
import com.reau.app.ui.MainLook
import com.reau.app.ui.headsetWarnings
import com.reau.app.phone.HelmetMic
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The permissions page and the Tripper Pod: the Bluetooth rows are listed only with the Pod chosen, as one row for the two of Android 12. */
class AppPermissionsPodTest {
    private val p = "android.permission."
    private val scan = p + "BLUETOOTH_SCAN"
    private val connect = p + "BLUETOOTH_CONNECT"
    private val legacy = listOf(p + "BLUETOOTH", p + "BLUETOOTH_ADMIN")
    private val asked = listOf(p + "ACCESS_FINE_LOCATION", scan, connect) + legacy

    @Test
    fun `with the switch off the page lists no Bluetooth permission, even in a build that declares them`() {
        val rows = AppPermissions.rows(asked, { true }, batteryExempt = true)
        assertTrue(rows.none { it.explained.permission.contains("BLUETOOTH") })
        assertEquals(rows, AppPermissions.rows(asked, { true }, batteryExempt = true, podOn = false))
    }

    @Test
    fun `with the switch on, the two nearby-devices permissions are one row, granted only when both are`() {
        val rows = AppPermissions.rows(asked, { it != connect }, batteryExempt = true, podOn = true)
        val nearby = rows.filter { it.explained.title == R.string.perm_nearby_title }
        assertEquals(1, nearby.size)
        assertEquals(scan, nearby.single().explained.permission)
        assertFalse(nearby.single().granted)
        assertTrue(AppPermissions.rows(asked, { true }, true, podOn = true).single { it.explained.title == R.string.perm_nearby_title }.granted)
        assertEquals(2, rows.count { it.explained.title == R.string.perm_bluetooth_title })
    }

    @Test
    fun `the row is asked as one dialog with both permissions on Android 12 and later, and not at all before`() {
        val row = AppPermissions.rows(asked, { false }, true, podOn = true).single { it.explained.title == R.string.perm_nearby_title }
        assertEquals(AppPermissions.Ask.Runtime(listOf(scan, connect)), AppPermissions.ask(row, sdk = 31, locationAllowed = false))
        assertEquals("before Android 12 the scan needs the precise location", AppPermissions.Ask.Runtime(listOf(p + "ACCESS_FINE_LOCATION")), AppPermissions.ask(row, sdk = 30, locationAllowed = false))
        assertNull(AppPermissions.ask(row.copy(granted = true), sdk = 34, locationAllowed = false))
    }

    @Test
    fun `before Android 12 the row is the precise location's, granted with it, missing and asked without it, whatever the rider allowed`() {
        val fine = p + "ACCESS_FINE_LOCATION"
        val without = AppPermissions.rows(asked, { false }, true, podOn = true, sdk = 30).single { it.explained.title == R.string.perm_nearby_title }
        val with = AppPermissions.rows(asked, { it == fine }, true, podOn = true, sdk = 30).single { it.explained.title == R.string.perm_nearby_title }
        assertFalse(without.granted)
        assertTrue(with.granted)
        assertEquals(AppPermissions.Ask.Runtime(listOf(fine)), AppPermissions.ask(without, sdk = 30, locationAllowed = false))
        assertNull(AppPermissions.ask(with, sdk = 30, locationAllowed = false))
        val rows = AppPermissions.rows(asked, { false }, true, podOn = true, sdk = 30)
        assertTrue(fine in AppPermissions.askAll(rows, 30, locationAllowed = false))
    }

    @Test
    fun `it is missing and asked in bulk only with the switch on and the phone new enough`() {
        val withSwitch = AppPermissions.rows(asked, { false }, batteryExempt = true, podOn = true)
        val without = AppPermissions.rows(asked, { false }, batteryExempt = true)
        assertEquals(listOf(scan, connect), AppPermissions.askAll(withSwitch, 34, locationAllowed = false).filter { it.contains("BLUETOOTH") })
        assertTrue(AppPermissions.askAll(without, 34, locationAllowed = false).none { it.contains("BLUETOOTH") })
        assertEquals(1, AppPermissions.missing(withSwitch, 34, locationAllowed = false) - AppPermissions.missing(without, 34, locationAllowed = false))
    }

    private fun headsetRows(sdk: Int = 37, headset: Boolean = true, granted: Boolean = false, pod: Boolean = false) =
        HeadsetPermission.addTo(AppPermissions.rows(asked, { granted }, batteryExempt = true, podOn = pod, sdk = sdk), { granted }, sdk, headset)
            .filter { it.explained.permission in listOf(scan, connect) }

    @Test
    fun `with the Dash, a headset on Android 17 lists one row that asks for the connection alone`() {
        val row = headsetRows().single()
        assertEquals(connect, row.explained.permission)
        assertEquals(R.string.perm_headset_title, row.explained.title)
        assertEquals(R.string.perm_headset_why, row.explained.why)
        assertEquals(AppPermissions.Ask.Runtime(listOf(connect)), AppPermissions.ask(row, sdk = 37, locationAllowed = false))
        assertFalse(AppPermissions.optional(row, AppPermissions.Functions(), locationAllowed = false))
        assertTrue("with Gemini off it is not counted", AppPermissions.optional(row, AppPermissions.Functions(gemini = false), locationAllowed = false))
    }

    @Test
    fun `no headset, an older Android or the permission given, and the Dash's page is as it was`() {
        assertTrue(headsetRows(headset = false).isEmpty())
        assertTrue(headsetRows(sdk = 36).isEmpty())
        assertTrue(headsetRows(granted = true).isEmpty())
    }

    @Test
    fun `with the Pod the row is the Pod's, headset or not`() {
        val rows = headsetRows(pod = true)
        assertEquals(listOf(R.string.perm_nearby_title), rows.map { it.explained.title })
        assertEquals(AppPermissions.Ask.Runtime(listOf(scan, connect)), AppPermissions.ask(rows.single(), sdk = 37, locationAllowed = false))
        assertFalse("the Pod needs it with Gemini off too", AppPermissions.optional(rows.single(), AppPermissions.Functions(gemini = false), locationAllowed = false))
    }

    @Test
    fun `the headset's row sits with the asked ones, before what Android grants at install`() {
        val rows = HeadsetPermission.addTo(AppPermissions.rows(asked + (p + "INTERNET"), { false }, true, sdk = 37), { false }, 37, headset = true)
        assertEquals(listOf(AppPermissions.BATTERY, p + "ACCESS_FINE_LOCATION", connect, p + "INTERNET"), rows.map { it.explained.permission })
    }

    @Test
    fun `only a headset of the call link needs it, and the page is told`() {
        assertTrue(HelmetMic.needsLink(listOf(15, 7), null))
        assertTrue(HelmetMic.needsLink(listOf(15), listOf(7)))
        assertFalse("a BLE headset has no voice recognition link", HelmetMic.needsLink(listOf(15, 26), listOf(26)))
        assertFalse(HelmetMic.needsLink(emptyList(), null))
        val page = java.io.File("src/main/java/com/reau/app/MainActivity.kt").readText()
        assertTrue("val connected = com.reau.app.phone.HelmetMic.readTypes(context).let { (inputs, calls) -> com.reau.app.phone.HelmetMic.needsLink(inputs, calls) }" in page)
        assertTrue("return com.reau.app.settings.HeadsetPermission.addTo(rows, granted, Build.VERSION.SDK_INT, headset, headsetDismissed)" in page)
    }

    @Test
    fun `the main screen says it while the page lists it, with the voice on, until dismissed`() {
        fun rows(headset: Boolean = true, granted: Boolean = false, sdk: Int = 37, pod: Boolean = false) =
            HeadsetPermission.addTo(AppPermissions.rows(asked, { granted }, true, podOn = pod, sdk = sdk), { granted }, sdk, headset)
        assertTrue(HeadsetPermission.noticeDue(rows(), voiceOn = true, dismissed = false))
        assertFalse(HeadsetPermission.noticeDue(rows(), voiceOn = false, dismissed = false))
        assertFalse(HeadsetPermission.noticeDue(rows(), voiceOn = true, dismissed = true))
        for (quiet in listOf(rows(headset = false), rows(granted = true), rows(sdk = 36), rows(pod = true))) {
            assertFalse(HeadsetPermission.noticeDue(quiet, voiceOn = true, dismissed = false))
        }
    }

    @Test
    fun `after the notice is dismissed the headset's row stays and can be allowed, and is counted as missing no more`() {
        val before = headsetRows()
        val after = HeadsetPermission.addTo(AppPermissions.rows(asked, { false }, true, sdk = 37), { false }, 37, headset = true, dismissed = true)
            .filter { it.explained.permission == connect }
        assertEquals(1, AppPermissions.missing(before, 37, locationAllowed = false))
        assertEquals(listOf(connect), AppPermissions.askAll(before, 37, locationAllowed = false))
        assertFalse(AppPermissions.optional(before.single(), AppPermissions.Functions(), locationAllowed = false))
        assertEquals(AppPermissions.HEADSET, after.single().explained)
        assertTrue(AppPermissions.optional(after.single(), AppPermissions.Functions(), locationAllowed = false))
        assertEquals(0, AppPermissions.missing(after, 37, locationAllowed = false))
        assertEquals(0, AppPermissions.askCount(after, 37, locationAllowed = false))
        assertTrue(AppPermissions.askAll(after, 37, locationAllowed = false).isEmpty())
        assertEquals(AppPermissions.Ask.Runtime(listOf(connect)), AppPermissions.ask(after.single(), 37, locationAllowed = false))
    }

    @Test
    fun `a row only set aside does not say that a switch is off`() {
        val screen = java.io.File("src/main/java/com/reau/app/ui/PermissionsScreen.kt").readText()
        assertTrue("val switchedOff = AppPermissions.optional(row.copy(setAside = false), functions, locationAllowed)" in screen)
        val words = screen.substringAfter("val state = when {").substringBefore("val why")
        assertTrue(words, words.indexOf("switchedOff -> R.string.permission_optional\n") in 0 until words.indexOf("optional -> R.string.permission_optional_set_aside"))
    }

    @Test
    fun `a headset seen once stays known, and the dismissal is kept`() {
        val prefs = KeystoreBackedPrefsTest.FakePrefs()
        assertFalse(HeadsetBook(prefs).seen(connected = false))
        assertTrue(HeadsetBook(prefs).seen(connected = true))
        assertTrue("switched off at home", HeadsetBook(prefs).seen(connected = false))
        assertFalse(HeadsetBook(prefs).dismissed)
        HeadsetBook(prefs).dismiss()
        assertTrue(HeadsetBook(prefs).dismissed)
    }

    @Test
    fun `the card is drawn with the two ways out and is wired`() {
        fun flat(path: String) = java.io.File("src/main/java/com/reau/app/$path").readText().replace(Regex("\\s+"), " ")
        assertEquals(listOf(MainLook.Warning.HEADSET_PERMISSION), headsetWarnings(true))
        assertTrue(headsetWarnings(false).isEmpty())
        assertTrue("+ headsetWarnings(state.headsetNotice)" in flat("ui/MainScreen.kt"))
        assertTrue("Warning.HEADSET_PERMISSION -> HeadsetPermissionWarning(extras)" in flat("ui/MainParts.kt"))
        val card = flat("ui/KeepAliveCard.kt").substringAfter("fun HeadsetPermissionWarning")
        assertTrue("\"headset_open_permissions\", extras.onOpenPermissions)" in card)
        assertTrue("\"dismiss_headset\", extras.onDismissHeadset)" in card)
        val page = flat("MainActivity.kt")
        assertTrue("headsetNotice = PermissionRows.headsetNotice(permissionRows, settings.gemini)," in page)
        assertTrue("com.reau.app.settings.HeadsetPermission.noticeDue(rows, voiceOn, headsetDismissed)" in page)
        assertTrue("val headset = book.seen(connected) headsetDismissed = book.dismissed" in page)
        assertTrue("onDismissHeadset = { permissionRows = PermissionRows.dismissHeadset(this@MainActivity) }" in page)
        assertTrue("headsetBook(context).dismiss() headsetDismissed = true" in page)
        assertTrue("the rows are read again", "return read(context)" in page.substringAfter("fun dismissHeadset(").substringBefore("private fun headsetBook"))
    }

    @Test
    fun `the notice names the permission between quotes, as the page and Android do, in the ten languages`() {
        for (folder in listOf("values", "values-pt", "values-es", "values-hi", "values-it", "values-th", "values-de", "values-fr", "values-in", "values-ko")) {
            val xml = java.io.File("src/main/res/$folder/strings.xml").readText()
            fun text(key: String) = xml.substringAfter("name=\"$key\">").substringBefore("</string>")
            val name = text("perm_headset_title").substringBefore('(').trim()
            val title = text("warn_headset_title")
            assertTrue("$folder: $title", listOf("“$name”", "„$name“", "«\u00a0$name\u00a0»").any { it in title })
            assertEquals("$folder: the same name as the Pod's row", text("perm_nearby_title").substringBefore('(').trim(), name)
        }
    }

    @Test
    fun `a list that declares no Bluetooth is the same with the Pod on or off`() {
        val release = listOf(p + "ACCESS_FINE_LOCATION", p + "INTERNET")
        assertEquals(AppPermissions.rows(release, { true }, true), AppPermissions.rows(release, { true }, true, podOn = true))
    }
}
