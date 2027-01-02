package com.reau.app.video

/**
 * Who reads each look of Android Auto's picture. Off ([on] and [both] false), or with a source that is not the dash's 800×480, it is [ScreenNet] alone and the
 * bar is not read. With an Android Auto under 18.3 ([both]) the bar is not read either, and the two nets read ([bothNets]).
 * With a say ([on], [BarChoice]: Android Auto 18.3 or newer), the colour of the side bar decides ([BarLook]):
 * - the bar's map is the map, for the crop and for everything that reads the screen (the joystick, the music mode, the light screen, the focus clearer);
 * - the bar's "not a map" asks the net made for it ([ScreenNetBar]) which screen it is, and that net's map is not sure; the crop goes on as [BarLook.join] has it;
 * - with the bar not recognised, [ScreenNet] reads as with no bar at all.
 * The decision goes into the caller's [ScreenNet.Result], from where its readers take it. Driven by the compositor's thread.
 */
class BarJudge(
    private val say: (String) -> Unit,
    private val now: () -> Long,
    /** The net made for the bar's "not a map", which reads first with [both]; a test puts its own, so as not to hang on the weights. */
    private val barNet: (ByteArray, ScreenNet.Result) -> PictureLook.Kind = { rgba, into ->
        PictureLook.of(rgba, PictureLook.SAMPLE_W, PictureLook.SAMPLE_H, into, barNet = true)
    },
    /** The net of before, as above. */
    private val netBefore: (ByteArray, ScreenNet.Result) -> PictureLook.Kind = { rgba, into ->
        PictureLook.of(rgba, PictureLook.SAMPLE_W, PictureLook.SAMPLE_H, into)
    },
) {
    /** Which reading decided the last look; [NET], the net of before asked alone, has no [label] in the ride log. */
    enum class Reader(val label: String?) {
        NET(null),
        BAR("read by the side bar"),
        BAR_NET("read by the side bar's net"),
        BAR_NET_NAV("read by the side bar's net, its NAV put aside"),
        BAR_UNKNOWN("side bar not recognised, read by the net of before"),
        BOTH("read by the newer net, no side bar"),
        BOTH_BEFORE("newer net not sure, a map by the net of before"),
    }

    @Volatile var on = false

    /** Whether the two nets read with no bar ([bothNets]; [BarChoice.older]). Nothing of it with the bar [on]. */
    @Volatile var both = false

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

    // The net of before's own answer, where it is asked after the newer one ([bothNets]).
    private val before = ScreenNet.Result()
    private val audit = BarAudit()

    /** Whether the bar has a say over a source of [sourceW]×[sourceH]. */
    fun reads(sourceW: Int, sourceH: Int): Boolean = on && dashSized(sourceW, sourceH)

    private fun dashSized(sourceW: Int, sourceH: Int) = sourceW == com.reau.app.aa.AaVideo.WIDTH && sourceH == com.reau.app.aa.AaVideo.HEIGHT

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
        if (!reads(sourceW, sourceH)) return if (both && !on && dashSized(sourceW, sourceH)) bothNets(rgba, into) else netBefore(rgba, into)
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

    /**
     * The two nets with no bar: the newer one ([ScreenNetBar]) reads, and where it is not sure only a map of the net of before's counts, with its class and
     * confidence in [into]; its menus and apps do not. Neither net is enough alone with an Android Auto under 18.3: the newer one leaves more maps of Waze and
     * Google Maps unsure, and the net of before misses most maps of Organic Maps, many of them for an app with certainty, and more menus and apps.
     */
    private fun bothNets(rgba: ByteArray, into: ScreenNet.Result): PictureLook.Kind {
        reader = Reader.BOTH
        val kind = barNet(rgba, into)
        if (kind != PictureLook.Kind.UNSURE || netBefore(rgba, before) != PictureLook.Kind.MAP) return kind
        reader = Reader.BOTH_BEFORE
        into.screen = before.screen
        into.best = before.best
        into.confidence = before.confidence
        return PictureLook.Kind.MAP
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
    fun tell(watch: com.reau.app.aa.AaScreenWatch, net: PictureLook.Kind, nowMs: Long, seen: com.reau.app.aa.AaApp) {
        synchronized(watch) { watch.look(net, nowMs, seen, said.takeIf { on }, appsByBar, atRight.takeIf { on }) }
    }
}
