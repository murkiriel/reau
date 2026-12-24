package com.reau.app.settings

import com.reau.app.pod.PodPermissions
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The N of "Pedir as que faltam (N)" is the number of rows the rider sees missing and the button asks for, not the number of
 * permissions handed to Android: one row may stand for two of them, or bring its granted pair along.
 */
class PermissionsAskCountTest {
    private val p = "android.permission."
    private val fine = p + "ACCESS_FINE_LOCATION"
    private val coarse = p + "ACCESS_COARSE_LOCATION"
    private val answer = p + "ANSWER_PHONE_CALLS"
    private val state = p + "READ_PHONE_STATE"
    private val notifications = p + "POST_NOTIFICATIONS"

    private fun rows(vararg requested: String, granted: Set<String> = emptySet(), battery: Boolean = true, pod: Boolean = false) =
        AppPermissions.rows(requested.toList(), { it in granted }, battery, podOn = pod, sdk = 34)

    @Test
    fun `the location row counts once, and both of its permissions are still asked`() {
        val rows = rows(fine, coarse, notifications)
        assertEquals(2, AppPermissions.askCount(rows, 34, locationAllowed = true))
        assertEquals(listOf(fine, coarse, notifications), AppPermissions.askAll(rows, 34, locationAllowed = true))
        assertEquals("not allowed by the rider: optional, neither counted nor asked", 1, AppPermissions.askCount(rows, 34, locationAllowed = false))
    }

    @Test
    fun `the Pod's nearby devices row counts once`() {
        val rows = rows(PodPermissions.SCAN, PodPermissions.CONNECT, pod = true)
        assertEquals(1, AppPermissions.askCount(rows, 34, locationAllowed = false))
        assertEquals(listOf(PodPermissions.SCAN, PodPermissions.CONNECT), AppPermissions.askAll(rows, 34, locationAllowed = false))
    }

    @Test
    fun `one phone row missing counts once, though its granted pair is asked along, and both missing count two`() {
        val one = rows(answer, state, granted = setOf(state))
        assertEquals(1, AppPermissions.askCount(one, 34, locationAllowed = false))
        assertEquals(listOf(answer, state), AppPermissions.askAll(one, 34, locationAllowed = false))
        assertEquals(2, AppPermissions.askCount(rows(answer, state), 34, locationAllowed = false))
    }

    @Test
    fun `the main screen's count is the button's plus the battery exemption, which has its own button`() {
        val rows = rows(fine, coarse, notifications, battery = false)
        assertEquals(2, AppPermissions.askCount(rows, 34, locationAllowed = true))
        assertEquals(3, AppPermissions.missing(rows, 34, locationAllowed = true))
        val granted = rows(fine, coarse, notifications)
        assertEquals(AppPermissions.missing(granted, 34, true), AppPermissions.askCount(granted, 34, true))
        assertEquals("only the battery: no bulk button", 0, AppPermissions.askCount(rows(battery = false), 34, true))
    }

    @Test
    fun `a function switched off takes its row out of the count`() {
        val off = AppPermissions.Functions(answerCalls = false, gemini = false)
        assertEquals(1, AppPermissions.askCount(rows(answer, state, notifications), 34, false, off))
    }

    @Test
    fun `the page's button says the count of rows and asks for the permissions`() {
        val src = File("src").takeIf { it.isDirectory } ?: File("app/src")
        val screen = File(src, "main/java/com/reau/app/ui/PermissionsScreen.kt").readText()
        assertTrue(screen.contains("val missingRows = AppPermissions.askCount(rows, sdk, locationAllowed, functions)"))
        assertTrue(screen.contains("stringResource(R.string.permissions_ask_all_n, missingRows), \"ask_all\") { actions.onAskAll(missing) }"))
    }
}
