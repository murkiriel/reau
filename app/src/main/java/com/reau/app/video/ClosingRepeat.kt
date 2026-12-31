package com.reau.app.video

/**
 * The first repeat of a screen that stopped, brought to the next tick instead of the idle interval (the Dev build's trial [com.reau.app.dash.DashTrial.CLOSING_PICTURE]):
 * once for each new picture of Android Auto that is followed by nothing. No frame goes closer to that repeat, before or after it, than a tick of the pace in force, so it never
 * takes the video above that pace: a touch right after it waits for the tick. The compositor's thread only.
 */
internal class ClosingRepeat {
    private var pictureOut = false
    private var early = false

    /** A frame went out; [newPicture]: it carried a picture of Android Auto that the output did not have. */
    fun frameOut(newPicture: Boolean) {
        pictureOut = newPicture
        early = false
    }

    /** Whether a tick with nothing new sends the last picture at once, with the trial [on]; a pace whose repeat is every tick has nothing to bring forward. */
    fun due(on: Boolean, pace: DashCompositor.Pace): Boolean = on && pictureOut && pace.activeMs < pace.idleMs

    /** The frame just told to [frameOut] was that repeat. */
    fun sentEarly() {
        early = true
    }

    /** The least a frame off the tick waits after the last one: a tick of [pace] after that repeat, nothing (0) after any other. */
    fun floorMs(pace: DashCompositor.Pace): Long = if (early) pace.activeMs else 0L
}
