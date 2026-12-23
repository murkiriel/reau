package com.reau.app.video

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which installed Android Auto has the side bar REau reads: 18.3 or newer, number by number. */
class SideBarVersionTest {
    @Test
    fun `18_3 and newer have it, compared number by number`() {
        for (version in listOf("18.3", "18.3.0", "18.3.662350-release", "18.4", "18.10", "18.10.1", "19.0", "100.0", "18.3 beta", "18.3-dev", "18.3+1", "18.3_1", "018.03")) {
            assertTrue(version, BarChoice.hasSideBar(version))
        }
    }

    @Test
    fun `older, absent or strange versions do not`() {
        val older = listOf("18.2", "18.2.999999", "18.0", "17.9", "17.30", "11.8", "1.83", "9.99")
        val strange = listOf(null, "", "18", "19", "18.", "18.3abc", "v18.3", " 18.3", "release-18.3", "18,3", "dev", ".3", "18..3", "99999999999.1", "-18.3")
        for (version in older + strange) assertFalse("$version", BarChoice.hasSideBar(version))
    }
}
