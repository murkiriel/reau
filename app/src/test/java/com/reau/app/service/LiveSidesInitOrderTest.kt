package com.reau.app.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Kotlin runs a class's initializers and its `init` blocks in the order of the text: a function the `init` calls that reads a property declared further
 * down finds it null, and the projection is never built (the side bar's lock and version did that to [LiveSides]). The sides cannot be built on the JVM
 * (the Context's strings are final there), so the compiled constructor is read: every field it reads, itself or through a method of the class it calls,
 * must have been written before. Lambdas kept for later are not followed.
 */
class LiveSidesInitOrderTest {
    private val name = "com.reau.app.service.LiveSides"

    /** What `javap -c -p` says of the class: each member's name and its instructions. */
    private fun methods(): Map<String, List<String>> {
        val from = File(LiveSides::class.java.protectionDomain!!.codeSource.location.toURI())
        val javap = File(System.getProperty("java.home"), "bin/javap").path
        val process = ProcessBuilder(javap, "-c", "-p", "-classpath", from.path, name).redirectErrorStream(true).start()
        val text = process.inputStream.bufferedReader().readText()
        assertEquals(text, 0, process.waitFor())
        val found = LinkedHashMap<String, MutableList<String>>()
        var current: MutableList<String>? = null
        for (line in text.lines()) {
            if (line.startsWith("  ") && !line.startsWith("   ") && line.endsWith(");")) {
                val head = line.trim().substringBefore('(').substringAfterLast(' ')
                // The constructor is under the class's name; Kotlin may add a short synthetic one, which goes to the same list.
                current = found.getOrPut(if (head == name) "<init>" else head) { mutableListOf() }
            } else if (line.startsWith("   ")) {
                current?.add(line)
            }
        }
        return found
    }

    private val field = Regex("""(getfield|putfield)\s+#\d+\s+// Field ([\w$]+):""")
    private val call = Regex("""invoke(?:virtual|special|static)\s+#\d+\s+// Method ([\w$-]+):""")

    private fun reads(method: String, all: Map<String, List<String>>, seen: MutableSet<String>): Set<String> {
        if (!seen.add(method)) return emptySet()
        return all[method].orEmpty().flatMapTo(mutableSetOf()) { line ->
            val read = field.find(line)?.takeIf { it.groupValues[1] == "getfield" }?.groupValues?.get(2)
            val called = call.find(line)?.groupValues?.get(1)
            listOfNotNull(read) + called?.let { reads(it, all, seen) }.orEmpty()
        }
    }

    @Test
    fun `nothing the constructor runs reads a property before it is written`() {
        val all = methods()
        val constructor = all.getValue("<init>")
        val written = mutableSetOf<String>()
        val writtenHere = constructor.mapNotNullTo(mutableSetOf()) { line -> field.find(line)?.takeIf { it.groupValues[1] == "putfield" }?.groupValues?.get(2) }
        val tooSoon = mutableListOf<String>()
        var calls = 0
        for (line in constructor) {
            val own = field.find(line)
            if (own != null) {
                if (own.groupValues[1] == "putfield") written += own.groupValues[2] else if (own.groupValues[2] !in written) tooSoon += own.groupValues[2]
            }
            val called = call.find(line)?.groupValues?.get(1) ?: continue
            if (called !in all) continue
            calls++
            (reads(called, all, mutableSetOf()) - written).filter { it in writtenHere }.forEach { tooSoon += "$it (through $called)" }
        }
        assertTrue("the init's calls were read", calls > 0 && "followAutoCrop" in all && writtenHere.size > 20)
        assertEquals(emptyList<String>(), tooSoon.distinct())
    }
}
