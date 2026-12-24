package com.reau.app.service

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.reau.app.MainActivity
import com.reau.app.R

/**
 * The way in from the launcher's shortcut (a long press on the icon) and from the Quick Settings tile: REau opens and, if it is off,
 * switches the projection on, so a rider can do it from the notification shade at home, before the helmet.
 */
object QuickStart {
    const val ACTION = "com.reau.app.QUICK_START"

    /** The key in the saved state of the activity for a request taken and not yet carried out. */
    const val PENDING_KEY = "quick_start_pending"

    /** Tells this process from an earlier one: a mark saved by a process that is gone says nothing about a request of this one. */
    val processToken: String = java.util.UUID.randomUUID().toString()

    /** What the activity saves for a request taken ([pending]) and not yet carried out: this process's token, nothing when none is waiting. */
    fun savedPending(pending: Boolean, token: String = processToken): String? = if (pending) token else null

    /**
     * The action the activity takes up as it is created. The first time ever ([firstCreate]) it is the intent's own ([intentAction]). A recreation in the same process
     * whose saved state ([saved]) carries that process's [token] cut a request short (the start dies with the activity's scope): the request itself is taken up again,
     * whatever the intent says (a tile that came by onNewIntent is not what getIntent gives after a recreation). Any other recreation takes nothing up: after the
     * start it would switch the projection on twice, and after the process died (another token) the rider asked for nothing now. An activity opened from the recent
     * apps ([fromHistory]) keeps the intent that first launched it, with the shortcut's action still in it: opening it again is not asking for the projection.
     */
    fun actionAtCreate(
        firstCreate: Boolean,
        intentAction: String?,
        saved: String?,
        fromHistory: Boolean = false,
        token: String = processToken,
    ): String? = when {
        firstCreate -> intentAction.takeUnless { fromHistory }
        saved != null && saved == token -> ACTION
        else -> null
    }

    /**
     * Whether an intent with [action] switches the projection on: only a quick start, only a projection that is stopped and not still
     * being stopped, only once the terms of use are accepted (nothing of the app is reachable before that, and a shortcut must not be
     * the way round them) and only with the phone unlocked ([unlocked], from `KeyguardManager`: a shortcut that reaches the app over a
     * lock screen, or another app's intent with this action, must not start the projection, its microphone and its location). The icon's
     * shortcut and the tile still open the app when the phone is locked; they only do not switch it on.
     */
    fun switchesOn(action: String?, projection: Projection, termsAccepted: Boolean, unlocked: Boolean): Boolean =
        action == ACTION && projection.phase == Phase.STOPPED && !projection.stopping && termsAccepted && unlocked

    fun intent(context: Context): Intent =
        Intent(context, MainActivity::class.java).setAction(ACTION).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
}

/**
 * The Quick Settings tile "REau": a touch opens REau, which switches on. Opening an activity from the tile is how Android lets the
 * switch-on ask for its permissions and show its warnings; the tile itself starts nothing in the background.
 */
class QuickStartTile : TileService() {
    override fun onStartListening() {
        val tile = qsTile ?: return
        tile.state = if (ProjectionService.projection.value.phase == Phase.STOPPED) Tile.STATE_INACTIVE else Tile.STATE_ACTIVE
        tile.label = getString(R.string.app_label)
        tile.icon = Icon.createWithResource(this, R.drawable.ic_stat_reau)
        tile.updateTile()
    }

    // The Intent form runs only before Android 14, where it is the only one; from there the PendingIntent one is used.
    @android.annotation.SuppressLint("StartActivityAndCollapseDeprecated")
    override fun onClick() {
        val intent = QuickStart.intent(this)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE))
        } else {
            @Suppress("DEPRECATION") // the Intent form is the only one before Android 14
            startActivityAndCollapse(intent)
        }
    }
}
