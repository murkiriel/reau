package com.reau.app.video

/**
 * Who reads each look of Android Auto's picture. Off ([on] false), or with a source that is not the dash's 800×480, it is [ScreenNet] alone and the bar is not
 * read. With a say ([on], [BarChoice]: its switch and Android Auto 18.3 or newer), the colour of the side bar decides ([BarLook]):
 * - the bar's map is the map, for the crop and for everything that reads the screen (the joystick, the music mode, the light screen, the focus clearer);
 * - the bar's "not a map" asks the net made for it ([ScreenNetBar]) which screen it is, and that net's map is not sure; the crop goes on as [BarLook.join] has it;
 * - with the bar not recognised, [ScreenNet] reads as with no bar at all.
 * The decision goes into the caller's [ScreenNet.Result], from where its readers take it. Driven by the compositor's thread.
 */
class BarJudge(
    private val say: (String) -> Unit,
    private val now: () -> Long,
    /** The net made for the bar's "not a map"; a test puts its own, so as not to hang on the weights. */
    private val barNet: (ByteArray, ScreenNet.Result) -> PictureLook.Kind = { rgba, into ->
        PictureLook.of(rgba, PictureLook.SAMPLE_W, PictureLook.SAMPLE_H, into, barNet = true)
    },
) {
    /** Which reading decided the last look; [NET] alone has no say of the bar, and so no [label] in the ride log. */
    enum class Reader(val label: String?) {
        NET(null),
        BAR("read by the side bar"),
        BAR_NET("read by the side bar's net"),
        BAR_NET_NAV("read by the side bar's net, its NAV put aside"),
        BAR_UNKNOWN("side bar not recognised, read by the net of before"),
    }

    @Volatile var on = false

    /** Which reading decided the last look. */
    var reader = Reader.NET
        private set

    /** The last look as the bar left it, for the crop alone; null when the bar had no say in it (off, or another size of source). */
    var said: PictureLook.Kind? = null
        private set

    /** Whether the last look is an app's for the crop on the bar's word alone ([com.reau.app.aa.AaScreenWatch.look]). */
    var appsByBar = false
        private set

    /** The side the last look saw the bar at (true: the right one); null when the bar was not read or not recognised in it. */
    private var atRight: Boolean? = null

    private val result = BarLook.Result()
    private val audit = BarAudit()

    /** Whether the bar has a say over a source of [sourceW]×[sourceH]. */
    fun reads(sourceW: Int, sourceH: Int): Boolean = on && sourceW == com.reau.app.aa.AaVideo.WIDTH && sourceH == com.reau.app.aa.AaVideo.HEIGHT

    /**
     * The look of [rgba] ([PictureLook.SAMPLE_W]×[PictureLook.SAMPLE_H] RGBA), the source being [sourceW]×[sourceH]: the kind it is taken for, with the class and
     * the confidence in [into] ([reader], [said] and [appsByBar] are this look's after it). Where the crop differs from it, a line for the ride log is said,
     * at its pace ([BarAudit]).
     */
    fun look(rgba: ByteArray, sourceW: Int, sourceH: Int, into: ScreenNet.Result): PictureLook.Kind {
        appsByBar = false
        said = null
        atRight = null
        reader = Reader.NET
        if (!reads(sourceW, sourceH)) return PictureLook.of(rgba, PictureLook.SAMPLE_W, PictureLook.SAMPLE_H, into)
        val bar = BarLook.read(rgba, PictureLook.SAMPLE_W, PictureLook.SAMPLE_H, result)
        val kind = when (bar) {
            BarLook.Answer.MAP -> barsMap(into)
            BarLook.Answer.NOT_MAP -> barsNet(rgba, into)
            BarLook.Answer.UNKNOWN -> {
                reader = Reader.BAR_UNKNOWN
                PictureLook.of(rgba, PictureLook.SAMPLE_W, PictureLook.SAMPLE_H, into)
            }
        }
        atRight = result.atRight.takeIf { result.found }
        val best = PictureLook.bestKind(into)
        val joined = BarLook.join(bar, kind, best)
        audit.line(result, kind, best, joined, now())?.let(say)
        appsByBar = joined == PictureLook.Kind.APPS && kind != PictureLook.Kind.APPS
        said = joined
        return kind
    }

    private fun barsMap(into: ScreenNet.Result): PictureLook.Kind {
        reader = Reader.BAR
        into.screen = ScreenNet.Screen.NAV
        into.best = ScreenNet.Screen.NAV
        into.confidence = 1f
        return PictureLook.Kind.MAP
    }

    private fun barsNet(rgba: ByteArray, into: ScreenNet.Result): PictureLook.Kind {
        reader = Reader.BAR_NET
        return notAMap(barNet(rgba, into), into)
    }

    /** What the bar's net said ([kind], [into]) with the bar saying it is not a map: a map, sure or leaning, is taken out of it. */
    internal fun notAMap(kind: PictureLook.Kind, into: ScreenNet.Result): PictureLook.Kind {
        if (into.best == ScreenNet.Screen.NAV) into.best = ScreenNet.Screen.UNSURE
        if (into.screen == ScreenNet.Screen.NAV) {
            into.screen = ScreenNet.Screen.UNSURE
            reader = Reader.BAR_NET_NAV
        }
        return if (kind == PictureLook.Kind.MAP) PictureLook.Kind.UNSURE else kind
    }

    /**
     * Hands the last judged look to [watch], with the bar's say only if it is still [on]. Under the watch's lock, that of
     * [com.reau.app.aa.AaScreenWatch.barOff], which the service calls after switching off: a look judged before that brings no say back.
     */
    fun tell(watch: com.reau.app.aa.AaScreenWatch, net: PictureLook.Kind, nowMs: Long, seen: com.reau.app.aa.AaApp, since: Int) {
        synchronized(watch) { watch.look(net, nowMs, seen, since, said.takeIf { on }, appsByBar, atRight.takeIf { on }) }
    }
}
