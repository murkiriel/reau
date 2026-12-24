package com.reau.app.aa

import com.reau.app.aa.proto.Control
import com.reau.app.settings.REauSettings
import com.reau.app.settings.WebAudioMode
import java.security.MessageDigest

/**
 * The dash mode's announcement to Android Auto, written down: for every combination of the settings that reach it, the sha256 of the bytes of the whole [ServiceDiscoveryResponse] (the video's
 * size, margins and density, the touch screen, the services), plus the whole bytes for a few combinations, plus the cut of the picture that the same settings make (`content` and `mapping`).
 * The file `golden/panel-mode-42d36718.txt` was made with the code of 42d36718, before the Tripper Pod's upright picture existed, over 2304 combinations that included "Anunciar como moto" and
 * "Aparecer como o emulador do Google" on and off. On 16/12/2026 the owner made both native (a motorcycle of Google's "Desktop Head Unit" in every build, no switch), so the file now is
 * `golden/panel-mode-20261216.txt`: the 576 combinations of the rest, each line the same sha256 and length as the line of the old file with both switches on (checked when it was made), and the
 * whole bytes for the combinations of [whole]. [PanelModeGoldenTest] makes the lines again with the code of now and compares. Since 18/12/2026 the identity is the rider's switch ([REauSettings.googleHeadUnit], REau's own by default in a
 * release): the lines are made with the switch ON, the identity the file holds ([googleHeadUnit] true, the default of this function), and [com.reau.app.aa.REauIdentityTest] holds the switch OFF against the lines of the old file with "Aparecer como o emulador do Google" off. Only what both versions have is used here (no field of the pod).
 * The software version, which carries the build's time stamp, is replaced by as many `V` before hashing.
 */
object PanelModeGolden {
    private val DENSITIES = listOf(180, 200, 220)
    private val MARGINS = listOf(0 to 0, 26 to 4, 124 to 0)
    private val BOOLS = listOf(false, true)

    /** One of the combinations the file holds whole. */
    private fun whole(index: Int) = index % WHOLE_EVERY == 0

    fun lines(googleHeadUnit: Boolean = true, settingsOf: (REauSettings) -> REauSettings = { it }): List<String> {
        val out = ArrayList<String>()
        var index = 0
        for (density in DENSITIES) for ((mw, mh) in MARGINS) for (nav in BOOLS) for (touch in BOOLS) for (audio in BOOLS) for (media in BOOLS) for (phone in BOOLS) {
            for (newer in BOOLS) {
                val settings = settingsOf(
                    REauSettings(
                        density = density, marginW = mw, marginH = mh, maneuverData = nav, phoneTouch = touch, webAudio = if (audio) WebAudioMode.BOTH else WebAudioMode.PHONE, dashMusic = media, dashCaller = phone,
                        aaNewProtocol = newer, googleHeadUnit = googleHeadUnit,
                    ),
                )
                val config = settings.aaConfig
                val bytes = normalized(ServiceDiscoveryResponse(config).parse(Control.ServiceDiscoveryResponse.newBuilder()).build().toByteArray())
                val key = "d$density m${mw}x$mh n${b(nav)} t${b(touch)} a${b(audio)} md${b(media)} p${b(phone)} v${b(newer)}"
                val announced = ServiceDiscoveryResponse.announcedChannels(config).sorted().joinToString(",")
                out += "$key sha256=${sha(bytes)} len=${bytes.size} channels=$announced minor=${config.protocolMinor}"
                if (whole(index++)) out += "$key bytes=" + bytes.joinToString("") { "%02x".format(it) }
            }
        }
        for ((mw, mh) in MARGINS) {
            val settings = settingsOf(REauSettings(marginW = mw, marginH = mh))
            out += "cut m${mw}x$mh content=${settings.content} mapping=${settings.mapping}"
        }
        out += "defaults config=${settingsOf(REauSettings()).aaConfig.let { "density=${it.density} margins=${it.margins} touch=${it.touch} nav=${it.navigation}" }}"
        return out
    }

    private fun b(v: Boolean) = if (v) "1" else "0"

    private fun sha(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    /** The software version is in the message twice (and its length before each), and ends with the time of the build. */
    private fun normalized(bytes: ByteArray): ByteArray {
        val version = com.reau.app.BuildConfig.VERSION_NAME.toByteArray()
        val out = bytes.copyOf()
        var at = 0
        while (at <= out.size - version.size) {
            if (version.indices.all { out[at + it] == version[it] }) {
                for (i in version.indices) out[at + i] = 'V'.code.toByte()
                at += version.size
            } else {
                at++
            }
        }
        return out
    }

    private const val WHOLE_EVERY = 97 // 6 of the 576 combinations are held whole
}
