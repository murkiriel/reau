package com.reau.app.video

/**
 * Whether the side bar has its say in this Android Auto session, and with it who reads the picture ([BarJudge.on]): only with Android Auto 18.3 or
 * newer installed ([hasSideBar]). Under it the picture is read by the two nets with no bar ([older], [BarJudge.both]), and with an unknown version by
 * [ScreenNet] alone, as it may be one with the bar. Android Auto updates itself, so its version is read at each session ([read]), never at a look.
 * [installed] is the phone's answer; one that throws is an unknown version.
 */
class BarChoice(private val installed: () -> String?) {
    @Volatile private var version: String? = null

    /** A session starts: the installed version is read again. */
    fun read() {
        version = runCatching(installed).getOrNull()
    }

    /** Whether the bar and its net read, with the version last [read]. */
    fun on(): Boolean = hasSideBar(version)

    /** Whether the version last [read] is known and has no side bar: both nets read then. */
    fun older(): Boolean = isOlder(version)

    /**
     * The version's word reaches the judge ([judge]: the bar reads; [both]: the two nets do, with no bar; [barOff] when the bar has no say) and, with [say],
     * the ride log gets the session's line. Followed from the service's thread and from Android Auto's: one at a time, the version looked at inside, so a
     * caller that waited its turn does not put back what was in force before.
     */
    @Synchronized
    fun follow(judge: (Boolean) -> Unit, both: (Boolean) -> Unit, barOff: () -> Unit, say: ((String) -> Unit)?) {
        val reads = on()
        judge(reads)
        both(older())
        if (!reads) barOff()
        say?.invoke(line())
    }

    /** The ride log's line of a session: the version, which net reads and whether the bar has a say, with why not. */
    fun line(): String {
        val said = version?.take(VERSION_CHARS) ?: "unknown"
        val how = when {
            on() -> "the side bar has a say (where it says not a map, its net ${ScreenNetBar.MODEL} reads; where it is not recognised, the net of before)"
            older() -> "the net ${ScreenNetBar.MODEL} reads the picture and, where it is not sure, a map of the net of before's; no side bar (under 18.3)"
            else -> "the net of before reads the picture, the side bar has no say (unknown version)"
        }
        return "aa-screen: Android Auto $said, $how"
    }

    companion object {
        private const val VERSION_CHARS = 40

        /**
         * Whether Android Auto [version] (as [com.reau.app.aa.AndroidAuto.installedVersion] gives it) is 18.3 or newer, the one with the floating bar whose colour
         * [BarLook] reads. Compared number by number (18.10 is newer than 18.3); a version that is not there or does not start with two numbers is not.
         */
        fun hasSideBar(version: String?): Boolean {
            val numbers = version?.let { LEADING_NUMBERS.find(it) } ?: return false
            val (major, minor) = numbers.destructured
            return major.toInt() > SIDE_BAR_MAJOR || (major.toInt() == SIDE_BAR_MAJOR && minor.toInt() >= SIDE_BAR_MINOR)
        }

        /** Whether Android Auto [version] is known (it starts with two numbers) and under the one of [hasSideBar]. */
        fun isOlder(version: String?): Boolean = version != null && LEADING_NUMBERS.find(version) != null && !hasSideBar(version)

        // "18.3", "18.3.1", "18.3.662350-release": two numbers, then the end or a separator.
        private val LEADING_NUMBERS = Regex("""^(\d{1,6})\.(\d{1,6})(?:$|[.\-+ _])""")
        private const val SIDE_BAR_MAJOR = 18
        private const val SIDE_BAR_MINOR = 3
    }
}
