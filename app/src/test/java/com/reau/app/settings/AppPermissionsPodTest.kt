package com.reau.app.settings

import com.reau.app.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The permissions page and the Tripper Pod test: the Bluetooth rows are listed only with its switch on (and a release declares none), as one row for the two of Android 12. */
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

    @Test
    fun `a release's list, which declares none, is the same with the switch on or off`() {
        val release = listOf(p + "ACCESS_FINE_LOCATION", p + "INTERNET")
        assertEquals(AppPermissions.rows(release, { true }, true), AppPermissions.rows(release, { true }, true, podOn = true))
    }
}
