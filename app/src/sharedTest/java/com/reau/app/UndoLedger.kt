package com.reau.app

import java.io.File

/**
 * The book of what a test changed in the phone's system, written BEFORE each change, with the command that undoes it. The test's own tearDown runs
 * [undoAll]; and when the run dies in the middle (an `am force-stop`, a crash), the next run's runner runs it first, so the phone does not stay with a simulated
 * battery, forced doze, a Wi-Fi switched off or the app out of the battery exemption.
 *
 * One entry per resource, and the FIRST one wins: it holds how the resource was before the test touched it (a second change of the same thing does not
 * overwrite it with the state the test itself made). Only a short list of commands can be written or run (see [isAllowed]): the file is read back with
 * the shell's identity, so nothing else is ever executed from it. The file is written whole and renamed, so a death in the middle never leaves half of it.
 */
class UndoLedger(private val file: File) {
    /** Writes that [undo] is how [resource] goes back; ignored when the resource is already in the book. */
    fun record(resource: String, undo: String) {
        require(isAllowed(undo)) { "not a command the ledger may run: $undo" }
        require(resource.isNotBlank() && '\t' !in resource && '\n' !in resource) { "resource: $resource" }
        val entries = read()
        if (entries.any { it.first == resource }) return
        write(entries + (resource to undo))
    }

    /** The commands waiting, in the order they were written. */
    fun pending(): List<String> = read().map { it.second }

    /**
     * Runs the commands waiting, the last written first, and empties the book. A command that fails does not stop the others; the ones that failed are given back.
     * The book is emptied before the commands run, so a run that dies in the middle of the undo does not repeat them for ever.
     */
    fun undoAll(run: (String) -> Unit): List<String> {
        val commands = pending()
        file.delete()
        val failed = mutableListOf<String>()
        for (command in commands.asReversed()) {
            if (!isAllowed(command)) {
                failed += command
                continue
            }
            runCatching { run(command) }.onFailure { failed += command }
        }
        return failed
    }

    private fun read(): List<Pair<String, String>> {
        if (!file.isFile) return emptyList()
        return file.readLines().mapNotNull { line ->
            val at = line.indexOf('\t')
            if (at <= 0) null else line.substring(0, at) to line.substring(at + 1)
        }.filter { isAllowed(it.second) }
    }

    private fun write(entries: List<Pair<String, String>>) {
        file.absoluteFile.parentFile?.mkdirs()
        val tmp = File(file.path + ".tmp")
        tmp.writeText(entries.joinToString("") { "${it.first}\t${it.second}\n" })
        if (!tmp.renameTo(file)) {
            file.delete()
            check(tmp.renameTo(file)) { "could not write ${file.path}" }
        }
    }

    companion object {
        /** The only commands that go into the book or come out of it: the undo of what the tests change. */
        private val ALLOWED = listOf(
            Regex("dumpsys battery reset"),
            Regex("dumpsys deviceidle unforce"),
            Regex("dumpsys deviceidle whitelist [+-][A-Za-z0-9_.]+"),
            Regex("cmd power set-mode [01]"),
            Regex("svc wifi (enable|disable)"),
            Regex("cmd location set-location-enabled (true|false)"),
            Regex("input keyevent KEYCODE_WAKEUP"),
            Regex("settings (put global animator_duration_scale [0-9]+(\\.[0-9]+)?|delete global animator_duration_scale)"),
            Regex("appops set [A-Za-z0-9_.]+ android:mock_location default"),
            Regex("cmd location providers remove-test-provider gps"),
        )

        fun isAllowed(command: String): Boolean = ALLOWED.any { it.matches(command) }
    }
}

/**
 * The undo of a switch the tests turn: always the state it was in BEFORE the test touched it, whichever way the test turned it (a switch that was on goes back on, one that was off goes
 * back off). `SystemChanges` writes these in the [UndoLedger] before the change.
 */
object UndoCommands {
    /** Battery saver as it was: `cmd power set-mode 1` when it was on, `0` when it was off. */
    fun saver(wasOn: Boolean) = "cmd power set-mode ${if (wasOn) 1 else 0}"

    /** The Wi-Fi radio as it was. */
    fun wifi(wasOn: Boolean) = "svc wifi ${if (wasOn) "enable" else "disable"}"

    /** The system's location as it was. */
    fun location(wasOn: Boolean) = "cmd location set-location-enabled $wasOn"

    /** The app's battery exemption as it was: `+` gives it back, `-` takes it away. */
    fun exemption(packageName: String, wasExempt: Boolean) = "dumpsys deviceidle whitelist ${if (wasExempt) "+" else "-"}$packageName"
}
