package com.reau.app.video

import com.reau.app.settings.REauSettings

/**
 * Whether the side bar has its say in this Android Auto session, and with it who reads the picture ([BarJudge.on]): only with "Trocar o recorte
 * automaticamente" and "Reconhecer o mapa pela barra do Android Auto" on, and Android Auto 18.3 or newer installed ([hasSideBar]). Otherwise the
 * picture is read by [ScreenNet] alone, as before the bar. Android Auto updates itself, so its version is read at each session ([read]), never at a look; the
 * rider's switches count at once ([on]). [installed] is the phone's answer; one that throws is an unknown version.
 */
class BarChoice(private val installed: () -> String?) {
    @Volatile private var version: String? = null

    /** A session starts: the installed version is read again. */
    fun read() {
        version = runCatching(installed).getOrNull()
    }

    /** Whether the bar and its net read, with the switches as they are and the version last [read]. */
    fun on(autoCrop: Boolean, chosen: Boolean): Boolean = autoCrop && chosen && hasSideBar(version)

    /**
     * The switches in force reach the judge ([judge]; [barOff] when the bar has no say) and, with [say], the ride log gets the session's line. Followed from the service's thread and from Android
     * Auto's: one at a time, the settings ([settings]; none, nothing happens) read inside, so a caller that waited its turn does not put back what was in force before.
     */
    @Synchronized
    fun follow(settings: () -> REauSettings?, judge: (Boolean) -> Unit, barOff: () -> Unit, say: ((String) -> Unit)?) {
        val now = settings() ?: return
        val reads = on(now.autoCrop, now.barMapInUse())
        judge(reads)
        if (!reads) barOff()
        say?.invoke(line(now.autoCrop, now.barMapInUse()))
    }

    /** The ride log's line of a session: the version, which net reads and whether the bar has a say, with why not. */
    fun line(autoCrop: Boolean, chosen: Boolean): String {
        val said = version?.take(VERSION_CHARS) ?: "unknown"
        val how = when {
            !autoCrop -> "the picture is not read (automatic crop off), the side bar has no say"
            on(autoCrop, chosen) ->
                "the side bar has a say (where it says not a map, its net ${ScreenNetBar.MODEL} reads; where it is not recognised, the net of before)"
            else -> "the net of before reads the picture, the side bar has no say (${if (chosen) "Android Auto under 18.3 or unknown" else "switched off"})"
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

        // "18.3", "18.3.1", "18.3.662350-release": two numbers, then the end or a separator.
        private val LEADING_NUMBERS = Regex("""^(\d{1,6})\.(\d{1,6})(?:$|[.\-+ _])""")
        private const val SIDE_BAR_MAJOR = 18
        private const val SIDE_BAR_MINOR = 3
    }
}
