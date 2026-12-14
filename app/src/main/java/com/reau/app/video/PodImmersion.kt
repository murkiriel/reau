package com.reau.app.video

/**
 * When the full screen asks the system again to hide its bars (the owner's report of 13/12/2026: a black band the height of the navigation bar under the picture, which hid Android Auto's row of icons, until
 * the screen was left and come back to). A request made while the window is not up or has no focus yet may be lost, so the one made at the opening is made again after the times in [REASSERT_AT_MS] (counted from
 * the opening) and at every gain of the window's focus ([PodScreenWindow]'s listener); a bar the rider brings with a swipe later is not fought.
 */
object PodImmersion {
    /** The moments after the opening, in ms, at which the bars are asked to hide again (the first is the opening's own). */
    val REASSERT_AT_MS: List<Long> = listOf(0L, 200L, 600L, 1_200L, 2_500L)

    /** The waits between the requests, from [REASSERT_AT_MS]: the first is the wait before the opening's own request. */
    fun gaps(): List<Long> = REASSERT_AT_MS.zipWithNext { a, b -> b - a }.let { listOf(REASSERT_AT_MS.first()) + it }
}
