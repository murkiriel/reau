package com.reau.app.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.jar.JarFile

/**
 * Kotlin runs a class's initializers and its `init` blocks in the order of the text: what reads a property declared further down finds it null. The `init` of [LiveSides] calls functions and launches
 * coroutines on other threads that do (the side bar's lock and version never let the projection be built). The sides cannot be built on the JVM (the Context's strings are final there), so the
 * compiled classes are read: at every point of the constructor where it calls a method of its own, or makes a lambda or an object of an inner class, every property that code can read (what it
 * calls, the lambdas and inner classes it makes, all of an inner class's methods) must have been written before.
 *
 * It takes a lambda or an object as able to run from the moment it is made; the ones only stored for later are excused by name, each with the properties it may read. What it does not see:
 *  - the order of the bytecode is taken for the order of running: a property written in one branch of an `if` counts as written in the others;
 *  - a method reached through an object of another class (a listener that class calls back) is only seen where the lambda or the object was made;
 *  - a property read by reflection, or a delegate's inside (`by lazy` is seen: its lambda is made in the constructor);
 *  - code of other classes that is handed `this` and reads it through a getter;
 *  - a property with a default value (`= null`, `= 0`) gets no write of its own in the bytecode: it reads as its default anyway, and only a later write of the constructor's makes it show;
 *  - how threads see each other's writes: a property written before a coroutine is launched is seen by it, and nothing else is checked.
 */
class LiveSidesInitOrderTest {
    private class Instruction(val offset: Int, val op: String, val comment: String)

    private class Member(val owner: String, val name: String)

    /** [lines]: the LineNumberTable of each method, the offset where each line of the source starts. */
    private class Compiled(val methods: Map<String, List<Instruction>>, val lines: Map<String, List<Pair<Int, Int>>>, val bootstraps: List<List<Member>>)

    /** The class [root] and every class nested in it, out of `javap -c -p -v`, by internal name (`com/reau/.../LiveSides$Live`). */
    private fun family(root: Class<*>): Map<String, Compiled> {
        val from = File(root.protectionDomain!!.codeSource.location.toURI())
        val path = root.name.replace('.', '/')
        val entries = if (from.isDirectory) {
            from.walk().filter { it.isFile }.map { it.relativeTo(from).invariantSeparatorsPath }.toList()
        } else {
            JarFile(from).use { jar -> jar.entries().toList().map { it.name } }
        }
        val names = entries.filter { it.endsWith(".class") }.map { it.removeSuffix(".class") }.filter { it == path || it.startsWith("$path$") }
        val javap = File(System.getProperty("java.home"), "bin/javap").path
        val process = ProcessBuilder(listOf(javap, "-c", "-p", "-v", "-classpath", from.path) + names).redirectErrorStream(true).start()
        val text = process.inputStream.bufferedReader().readText()
        assertEquals(text, 0, process.waitFor())
        return text.split(Regex("(?m)^Classfile ")).drop(1).associate { one -> parse(one) }
    }

    private fun parse(text: String): Pair<String, Compiled> {
        val name = Regex("""this_class: #\d+\s+// (\S+)""").find(text)!!.groupValues[1].trim('"')
        val methods = LinkedHashMap<String, MutableList<Instruction>>()
        val bootstraps = mutableListOf<MutableList<Member>>()
        val lines = LinkedHashMap<String, MutableList<Pair<Int, Int>>>()
        var key: String? = null
        var header: String? = null
        var current: MutableList<Instruction>? = null
        var inBootstraps = false
        for (line in text.substringAfter("\n{\n").lines()) {
            if (line.startsWith("BootstrapMethods:")) inBootstraps = true
            if (inBootstraps) {
                if (Regex("""^\s+\d+: #\d+ """).containsMatchIn(line)) bootstraps += mutableListOf<Member>()
                handle.find(line)?.let { bootstraps.last() += Member(it.groupValues[1], "${it.groupValues[2].trim('"')}:${it.groupValues[3]}") }
            } else if (line.startsWith("  ") && !line.startsWith("   ") && line.endsWith(";")) {
                header = if ('(' in line) line.substringBefore('(').trim().substringAfterLast(' ').let { if (it == name.replace('/', '.')) "<init>" else it } else null
                current = null
            } else if (line.startsWith("    descriptor: ")) {
                key = header?.let { "$it:${line.substringAfter(": ")}" }
                current = key?.let { methods.getOrPut(it) { mutableListOf() } }
            } else {
                instruction.find(line)?.let { current?.add(Instruction(it.groupValues[1].toInt(), it.groupValues[2], it.groupValues[3])) }
                lineNumber.find(line)?.let { at -> key?.let { lines.getOrPut(it) { mutableListOf() } += at.groupValues[2].toInt() to at.groupValues[1].toInt() } }
            }
        }
        return name to Compiled(methods, lines, bootstraps)
    }

    private val instruction = Regex("""^\s+(\d+): ([a-z]\w*)[^/]*(?://\s*(.*))?$""")
    private val lineNumber = Regex("""^\s+line (\d+): (\d+)$""")
    private val handle = Regex("""REF_\w+ ([\w/$-]+)\."?([^":]+"?):(\S+)""")

    /** The owner and name (with the descriptor, of a method) of a `// Field` or `// Method` comment; no owner there is the class itself. */
    private fun member(comment: String, self: String): Member {
        val ref = comment.substringAfter(' ')
        val named = ref.substringBefore(':')
        val owner = if ('.' in named) named.substringBefore('.').trim('"') else self
        val name = named.substringAfter('.').trim('"')
        return Member(owner, if (comment.startsWith("Field")) name else "$name:${ref.substringAfter(':')}")
    }

    /** The code an instruction of [self] leads to: a method called, the lambda's body, every method of an object of the family made. */
    private fun leadsTo(at: Instruction, self: String, all: Map<String, Compiled>): List<Member> = when {
        at.op == "invokedynamic" -> all.getValue(self).bootstraps[at.comment.substringAfter('#').substringBefore(':').toInt()]
        at.op == "new" -> at.comment.substringAfter("class ").trim('"').let { made -> all[made]?.methods?.keys?.map { Member(made, it) }.orEmpty() }
        at.op.startsWith("invoke") -> listOf(member(at.comment, self))
        else -> emptyList()
    }.filter { all[it.owner]?.methods?.containsKey(it.name) == true }

    /** The properties of [root] that the code from [start] can read. */
    private fun reads(start: Member, root: String, all: Map<String, Compiled>, seen: MutableSet<String>): Set<String> {
        if (!seen.add("${start.owner}.${start.name}")) return emptySet()
        return all.getValue(start.owner).methods.getValue(start.name).flatMapTo(mutableSetOf()) { at ->
            val own = if (at.op == "getfield") member(at.comment, start.owner).takeIf { it.owner == root }?.name else null
            listOfNotNull(own) + leadsTo(at, start.owner, all).flatMap { reads(it, root, all, seen) }
        }
    }

    private class Found(val tooSoon: List<String>, val writtenHere: Set<String>, val followed: Set<String>)

    /** The last line of the class's `init` block in its source. */
    private fun initEnd(type: Class<*>): Int {
        val source = File("src/main/java/${type.name.replace('.', '/')}.kt").readLines()
        val start = source.indexOf("    init {")
        assertTrue("the init block is in the source", start >= 0)
        return start + source.drop(start).indexOf("    }") + 1
    }

    /**
     * [excused]: for the property (or function) whose code makes the lambda or the object, the properties it may read although they are written later, each checked by hand. No excuse covers a
     * property declared below the `init` block: a coroutine of the block's could reach the callback while it is still null. An entry that no longer happens fails too, so the list does not grow old.
     */
    private fun check(type: Class<*>, excused: Map<String, Set<String>>): Found {
        val root = type.name.replace('.', '/')
        val all = family(type)
        // Default arguments give a second, short constructor: the one that writes the properties is the one.
        val (key, constructor) = all.getValue(root).methods.filterKeys { it.startsWith("<init>:") }.entries.maxBy { (_, code) -> code.count { it.op == "putfield" } }
        val lines = all.getValue(root).lines.getValue(key).sortedBy { it.first }
        val end = initEnd(type)
        val below = constructor.filter { at -> at.op == "putfield" && lines.last { it.first <= at.offset }.second > end }
            .mapTo(mutableSetOf()) { member(it.comment, root).name }
        val writtenHere = constructor.filter { it.op == "putfield" }.mapTo(mutableSetOf()) { member(it.comment, root).name }
        val written = mutableSetOf<String>()
        val tooSoon = mutableListOf<String>()
        val used = mutableSetOf<Pair<String, String>>()
        val followed = mutableSetOf<String>()
        for (at in constructor) {
            when (at.op) {
                "putfield" -> written += member(at.comment, root).name
                "getfield" -> member(at.comment, root).let { if (it.owner == root && it.name !in written) tooSoon += it.name }
                else -> for (next in leadsTo(at, root, all)) {
                    val seen = mutableSetOf<String>()
                    val through = "${next.owner.substringAfterLast('/')}.${next.name.substringBefore(':')}"
                    // `LiveSides.session$lambda$8`, `LiveSides$analogActuator$1.startLoop`, `LiveSides$Live.newLoop`: the second word is who made it.
                    val words = through.substringAfter('$', "").takeIf { next.owner != root } ?: through.substringAfter('.')
                    val maker = words.substringBefore('$').substringBefore('.')
                    for (early in (reads(next, root, all, seen) - written).filter { it in writtenHere }) {
                        if (early in excused[maker].orEmpty() && early !in below) used += maker to early else tooSoon += "$early (through $through)"
                    }
                    followed += seen
                }
            }
        }
        val stale = excused.flatMap { (maker, properties) -> properties.map { maker to it } } - used
        stale.forEach { tooSoon += "stale excuse: $it" }
        return Found(tooSoon.distinct(), writtenHere, followed)
    }

    /**
     * Callbacks a property's initializer only stores: they run once the init block has set the dash, the joystick or Android Auto going, by when what they read is written. What the init block
     * writes itself (`started`, `receiver`, `joystick`) comes before it launches anything. `web` is null until the init block makes the server, and its readers take a null (`_init_`, `Live`).
     */
    private val liveExcused = mapOf(
        "swapMapMusic" to setOf("tuned"),
        "session" to setOf("tuned", "appContext", "navSpeed"),
        "aaNudge" to setOf("receiver"),
        // The loop it starts reads these three, declared just above the init block.
        "analogActuator" to setOf("receiver", "started", "live", "videoSettings", "tuned", "shown", "thermalStatus", "linkSample", "navSample"),
        "drivingSide" to setOf("tuned"),
        // `live = Live()`: its methods are called by the settings' changes and by the loop, all after the init block.
        "Live" to setOf("started", "shown", "soundHeard", "receiver", "joystick", "legend", "volumeCard", "callCard", "web", "thermalStatus", "linkSample", "navSample"),
        "touchTarget" to setOf("receiver"),
        "legend" to setOf("legend", "batteryPill"),
        "volumeCard" to setOf("volumeCard", "batteryPill"),
        "volumeWatch" to setOf("joystick"),
        "lockPill" to setOf("lockGate"),
        "lockGate" to setOf("batteryPill"),
        "_init_" to setOf("web"),
        "lambda" to setOf("web"),
    )

    /** The same for the pod's: all of them run on the handler or from Android Auto's session, which starts after the constructor. */
    private val podExcused = mapOf(
        "nightWatch" to setOf("receiver", "handler"),
        "drive" to setOf("ticker"),
        "events" to setOf("ticker"),
        "ticker" to setOf("caseHold"),
        "fingerTarget" to setOf("receiver"),
        "webTouch" to setOf("receiver"),
        // Android Auto's callbacks, given to the receiver as it is made.
        "receiverOrFreeThePicture" to setOf("receiver"),
    )

    @Test
    fun `nothing the constructor of LiveSides runs or starts reads a property before it is written`() {
        val found = check(LiveSides::class.java, liveExcused)
        val followed = found.followed.joinToString("\n")
        assertTrue("the init's calls were read", "followAutoCrop" in followed && found.writtenHere.size > 20)
        // A lambda, a method of an inner class and the body of a `by lazy`: the three things the first test did not follow.
        for (kind in listOf("\$lambda", "LiveSides\$Live.newLoop", "webPage")) assertTrue("$kind was followed:\n$followed", kind in followed)
        assertEquals(emptyList<String>(), found.tooSoon)
    }

    @Test
    fun `nothing the constructor of PodSides runs or starts reads a property before it is written`() {
        val found = check(PodSides::class.java, podExcused)
        assertTrue("the constructor was read", found.writtenHere.size > 20 && found.followed.size > 20)
        assertEquals(emptyList<String>(), found.tooSoon)
    }
}
