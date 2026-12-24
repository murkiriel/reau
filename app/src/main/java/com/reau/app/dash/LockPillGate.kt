package com.reau.app.dash

/**
 * What feeds [LockPill] its eligibility: the check it was last given ([look]) is made again each time the notice is about to come onto the glass ([confirm]), so nothing is shown
 * on a reading gone stale. Nothing is eligible in the wallpaper mode ([wallpaper]), and a check that fails reads as not eligible.
 *
 * The check reads the settings and the phone's lock screen, so it is never made inside [confirm] itself, which [LockPill] calls with the glass's locks held: it goes to [later].
 * [changed] has the glass looked at again.
 */
class LockPillGate(
    private val pill: LockPill,
    private val wallpaper: Boolean,
    private val words: () -> CallNotice,
    private val later: (() -> Unit) -> Unit,
    private val changed: () -> Unit,
) {
    private var check: () -> String? = { AWAY }

    /** A look at the eligibility: [ineligible] gives null when the rider is eligible, else why not. It is kept for [confirm]. */
    @Synchronized
    fun look(ineligible: () -> String?) {
        check = ineligible
        read(confirming = false)
    }

    /** [LockPill] wants to show: read again, off the caller's thread. */
    fun confirm() = later { confirmNow() }

    /** The projection is over: everything is forgotten. */
    @Synchronized
    fun end() {
        check = { AWAY }
        if (pill.reset(AWAY)) changed()
    }

    @Synchronized
    private fun confirmNow() = read(confirming = true)

    private fun read(confirming: Boolean) {
        val why = if (wallpaper) AWAY else runCatching(check).getOrElse { AWAY }
        var dirty = pill.set(if (why == null) words() else null, why ?: AWAY)
        if (confirming && why == null) {
            pill.confirmed()
            dirty = true
        }
        if (dirty) changed()
    }

    private companion object {
        /** The log's word when there is no dash to show it on. */
        const val AWAY = "dash"
    }
}
