package com.reau.app.dash

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** Two of the rider's motorcycles in the same garage: while the second is being added, the search by the beginning of the name does not take the first, which is the one already paired. */
class DashPassOverTest {
    private val nowUs = 1_000_000_000L
    private val paired = ScanSeen("RE_ZZ99_000111", -40, 2_437, nowUs)
    private val new = ScanSeen("RE_ZZ99_000222", -71, 2_462, nowUs)
    private val other = ScanSeen("Cafe", -30, 2_412, nowUs)

    @Test
    fun `the one already paired is passed over, also with the better signal, and the new one is taken`() {
        val seen = listOf(other, paired, new)
        assertEquals("as always", paired.ssid, DashPick.strongest(DashPassOver.left(seen, emptySet()), "RE_", nowUs)?.name)
        assertEquals(new.ssid, DashPick.strongest(DashPassOver.left(seen, setOf(paired.ssid)), "RE_", nowUs)?.name)
        assertNull("alone in sight, it is not the new one", DashPick.strongest(DashPassOver.left(listOf(paired, other), setOf(paired.ssid)), "RE_", nowUs))
    }

    @Test
    fun `with none to pass over nothing is different`() {
        val seen = listOf(paired, new)
        assertSame(seen, DashPassOver.left(seen, emptySet()))
        assertEquals("RE_", DashPassOver.key("RE_", emptySet()))
        assertEquals("", DashPassOver.note(seen, emptySet()))
    }

    @Test
    fun `a search with others passed over is another search, whatever their order, and the log says how many and never which`() {
        val one = DashPassOver.key("RE_", setOf(paired.ssid, new.ssid))
        assertEquals(one, DashPassOver.key("RE_", setOf(new.ssid, paired.ssid)))
        assertEquals(4, setOf("RE_", one, DashPassOver.key("RE_", setOf(paired.ssid)), DashPassOver.key("RE_", setOf(new.ssid))).size)
        // Seen by two access points, it is one.
        assertEquals(" (1 already paired passed over)", DashPassOver.note(listOf(paired, paired.copy(level = -60), new), setOf(paired.ssid, "RE_ZZ99_000999")))
        assertEquals("none of them in sight", "", DashPassOver.note(listOf(new, other), setOf(paired.ssid)))
    }

    @Test
    fun `only the searches by the beginning of the name ask it, and it is set in a debug build alone`() {
        val scan = File("src/main/java/com/reau/app/dash/DashScan.kt").readText()
        assertTrue("dashSearches.get(DashPassOver.key(prefix, passed), after = " in scan && "{ search(prefix, passed) }.name" in scan)
        assertTrue("DashPick.strongest(DashPassOver.left(seen, passed), prefix, nowUs)" in scan)
        assertTrue("val seen = if (prefix) list?.let { DashPassOver.left(it, DashPassOver.names(context)) } else list" in scan)
        val setter = File("src/main/java/com/reau/app/bikes/BikeLinkSteps.kt").readText().substringAfter("internal fun passOverPaired(").substringBefore("\n}\n")
        assertTrue(setter, setter.indexOf("if (!BuildConfig.DEBUG) return") in 0 until setter.indexOf("DashPassOver.names = "))
        assertTrue("each search passes over its own kind of panel", "DashPassOver.names = { BikeLinks.of(it).passedOver(PanelType.DASH) }\n" in setter && "PodPassOver.addresses = { BikeLinks.of(app).passedOver(PanelType.POD) }" in setter)
        val setters = File("src/main/java").walkTopDown().filter { it.extension == "kt" && Regex("""(DashPassOver\.names|PodPassOver\.addresses) = """).containsMatchIn(it.readText()) }.map { it.name }.toList()
        assertEquals(listOf("BikeLinkSteps.kt"), setters)
        val pod = File("src/main/java/com/reau/app/pod/AndroidPodTransport.kt").readText()
        assertTrue("before it is offered as the Pod", "        val key = device.address\n        if (key in PodPassOver.addresses()) return\n        val firstOther = picker.offer(" in pod)
    }
}
