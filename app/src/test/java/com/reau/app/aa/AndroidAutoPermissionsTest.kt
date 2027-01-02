package com.reau.app.aa

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The permissions Android Auto was installed without, for the log ([AndroidAutoPermissions.missing]). */
class AndroidAutoPermissionsTest {
    private val profile = "REQUEST_COMPANION_PROFILE_AUTOMOTIVE_PROJECTION"
    private val own = "REQUEST_COMPANION_SELF_MANAGED"

    @Test
    fun `each one it does not have is said, from Android 13 on, and only of an Android Auto that is there`() {
        assertEquals(listOf(profile, own), AndroidAutoPermissions.missing(33) { false })
        assertEquals(listOf(own), AndroidAutoPermissions.missing(36) { it == "android.permission.$profile" })
        assertEquals(emptyList<String>(), AndroidAutoPermissions.missing(34) { true })
        assertEquals("not installed", emptyList<String>(), AndroidAutoPermissions.missing(34) { null })
        assertEquals("Android 12 does not know them", emptyList<String>(), AndroidAutoPermissions.missing(32) { false })
    }

    @Test
    fun `the log has a line only when one is missing, and REau asks for none of them`() {
        assertNull(AndroidAutoPermissions.line(emptyList()))
        assertEquals("Android Auto was installed without $profile and $own: it may end as soon as REau connects", AndroidAutoPermissions.line(listOf(profile, own)))
        assertTrue("AndroidAutoPermissions.lineOf(context)" in File("src/main/java/com/reau/app/aa/AaReceiver.kt").readText())
        assertTrue(profile !in File("src/main/AndroidManifest.xml").readText())
    }
}
