package com.reau.app.video

/**
 * The bar's word over the net's answer of each look ([BarLook]), when it is [on] ("Reconhecer o mapa pela barra do Android Auto"). Off, or with a source
 * that is not the dash's 800×480, every look is the net's answer untouched and the bar is not read. Driven by the compositor's thread.
 */
class BarJudge(private val say: (String) -> Unit, private val now: () -> Long) {
    @Volatile var on = false

    /** Whether the last look is an app's on the bar's word alone, the net having said otherwise ([com.reau.app.aa.AaScreenWatch.look]). */
    var appsByBar = false
        private set

    private val result = BarLook.Result()
    private val audit = BarAudit()

    /**
     * The answer to hand on for the look of [rgba] that the net read as [net] (with [best] the class it put first), the source being
     * [sourceW]×[sourceH]; where the two differ, a line for the ride log is said, at its pace ([BarAudit]).
     */
    fun judge(rgba: ByteArray, net: PictureLook.Kind, best: PictureLook.Kind?, sourceW: Int, sourceH: Int): PictureLook.Kind {
        appsByBar = false
        if (!on || sourceW != com.reau.app.aa.AaVideo.WIDTH || sourceH != com.reau.app.aa.AaVideo.HEIGHT) return net
        val bar = BarLook.read(rgba, PictureLook.SAMPLE_W, PictureLook.SAMPLE_H, result)
        val joined = BarLook.join(bar, net, best)
        audit.line(result, net, best, joined, now())?.let(say)
        appsByBar = joined == PictureLook.Kind.APPS && net != PictureLook.Kind.APPS
        return joined
    }
}
