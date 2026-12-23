package com.reau.app.video

/**
 * The bar's word over the net's answer of each look ([BarLook]), when it is [on] ([BarChoice]: its switch and Android Auto 18.3 or newer). Off, or with a
 * source that is not the dash's 800×480, every look is the net's answer untouched, the bar is not read and the net is [ScreenNet] ([reads]). Driven by the
 * compositor's thread.
 */
class BarJudge(private val say: (String) -> Unit, private val now: () -> Long) {
    @Volatile var on = false

    /** The last look as the bar left it, for the crop alone; null when the bar had no say in it (off, or another size of source). */
    var said: PictureLook.Kind? = null
        private set

    /** Whether the last look is an app's on the bar's word alone, the net having said otherwise ([com.reau.app.aa.AaScreenWatch.look]). */
    var appsByBar = false
        private set

    private val result = BarLook.Result()
    private val audit = BarAudit()

    /** Whether the bar has a say over a source of [sourceW]×[sourceH]: the net made for it reads then ([ScreenNetBar]). */
    fun reads(sourceW: Int, sourceH: Int): Boolean = on && sourceW == com.reau.app.aa.AaVideo.WIDTH && sourceH == com.reau.app.aa.AaVideo.HEIGHT

    /**
     * Judges the look of [rgba] that the net read as [net] (with [best] the class it put first), the source being [sourceW]×[sourceH]: [said] and [appsByBar]
     * are this look's after it. Where the two differ, a line for the ride log is said, at its pace ([BarAudit]).
     */
    fun judge(rgba: ByteArray, net: PictureLook.Kind, best: PictureLook.Kind?, sourceW: Int, sourceH: Int) {
        appsByBar = false
        said = null
        if (!reads(sourceW, sourceH)) return
        val bar = BarLook.read(rgba, PictureLook.SAMPLE_W, PictureLook.SAMPLE_H, result)
        val joined = BarLook.join(bar, net, best)
        audit.line(result, net, best, joined, now())?.let(say)
        appsByBar = joined == PictureLook.Kind.APPS && net != PictureLook.Kind.APPS
        said = joined
    }

    /**
     * Hands the last judged look to [watch], with the bar's say only if it is still [on]. Under the watch's lock, that of
     * [com.reau.app.aa.AaScreenWatch.barOff], which the service calls after switching off: a look judged before that brings no say back.
     */
    fun tell(watch: com.reau.app.aa.AaScreenWatch, net: PictureLook.Kind, nowMs: Long, seen: com.reau.app.aa.AaApp, since: Int) {
        synchronized(watch) { watch.look(net, nowMs, seen, since, said.takeIf { on }, appsByBar) }
    }
}
