package com.reau.app.aa

import com.reau.app.service.PodVideoFallback

/**
 * Whether the next Android Auto session of one projection asks for the high resolution ([AaHighRes]), and its way back to 800×480 when Android Auto does not take it: a picture of another size, a session
 * open with no picture, or sessions that end with no picture again and again ([PodVideoFallback], the rule of the Tripper Pod's plan B). Once refused it stays refused for the life of this object (the
 * projection). With [wanted] false nothing here acts. Told from several threads.
 */
internal class AaHighResChoice(private val wanted: () -> Boolean, private val now: () -> Long, private val log: (String) -> Unit) {
    private val fallback = PodVideoFallback()
    private var asking = false
    private var pictured = false

    var refused = false
        @Synchronized get
        private set

    /** A session is being made for [asked], the settings' configuration: whether it goes in high resolution. Only the dash's own 800×480 ever does. */
    @Synchronized
    fun begin(asked: AaConfig): Boolean {
        asking = asked.video.dash && !refused && wanted()
        pictured = false
        if (asking) {
            val wire = AaHighRes.wire(asked.copy(highRes = true))
            log(
                "aa high res: asking ${wire.video.label}, margins ${wire.margins.marginW}x${wire.margins.marginH}, density ${wire.density} " +
                    "(settings: margins ${asked.margins.marginW}x${asked.margins.marginH}, density ${asked.density})",
            )
        }
        return asking
    }

    /** The session is up (its handshake done). */
    @Synchronized
    fun opened() {
        if (asking) fallback.link(true, now())
    }

    /** REau ends the session itself (a change of settings): no failure of the size. */
    @Synchronized
    fun stopAsked() = fallback.stopAsked()

    /** The decoder says the picture is [width]×[height]. True when the session must end, to be made again in 800×480. */
    @Synchronized
    fun picture(width: Int, height: Int): Boolean {
        if (!asking) return false
        val asked = "asked ${AaHighRes.SIZE.label}"
        log("aa high res: Android Auto's picture is ${width}x$height ($asked); Android Auto does not tell back the margins or the density")
        if (!AaHighRes.isAsked(width)) return refuse("the picture is ${width}x$height")
        pictured = true
        fallback.picture()
        return false
    }

    /** The open session has had no picture for too long. True when it must end, to be made again in 800×480. */
    @Synchronized
    fun silent(): Boolean = asking && !pictured && refuse("no picture")

    /** The session that was [opened] ended. */
    @Synchronized
    fun ended() {
        if (asking && fallback.link(false, now())?.fallBack == true) refuse("${PodVideoFallback.LIMIT} sessions with no picture")
        asking = false
    }

    private fun refuse(why: String): Boolean {
        if (refused) return false
        refused = true
        log("aa high res: Android Auto did not take ${AaHighRes.SIZE.label} ($why): 800x480 for the rest of this projection")
        return true
    }
}
