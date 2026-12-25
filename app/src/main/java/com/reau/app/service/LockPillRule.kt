package com.reau.app.service

/**
 * Who sees the dash's notice of the phone's own lock ([com.reau.app.dash.LockPill]): the projection running with a dash that is ready (not the wallpaper, not the Tripper Pod,
 * not the network server), REau's lock mode switched on, the phone's lock screen up and REau's own lock not on, nor a lock that came because REau itself let the screen go
 * with the dash away ([ScreenKeepFront.letGo]). The reads are given as functions and are only made when
 * everything before them holds.
 */
internal object LockPillRule {
    const val DASH = "dash"
    const val SWITCH_OFF = "off"
    const val UNLOCKED = "unlocked"
    const val REAU_LOCK = "reau-lock"
    const val LET_GO = "reau-let-go"

    /** Null when the rider is eligible, else why not (the word of the ride log's line). A lock screen that cannot be read (null) is not taken as locked. */
    @Suppress("LongParameterList") // the state and the four facts that decide it, each read only when needed
    fun ineligible(
        state: Projection,
        lockMode: () -> Boolean,
        keyguardLocked: () -> Boolean?,
        reauLockOn: Boolean,
        letGo: () -> Boolean = { false },
    ): String? = when {
        state.phase != Phase.RUNNING || state.card || state.podMode || state.networkServer || state.dash != DashLink.READY -> DASH
        !lockMode() -> SWITCH_OFF
        keyguardLocked() != true -> UNLOCKED
        reauLockOn -> REAU_LOCK
        letGo() -> LET_GO
        else -> null
    }
}
