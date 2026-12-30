package com.reau.app.settings

import android.content.SharedPreferences
import androidx.core.content.edit
import com.reau.app.pod.PodPermissions

/**
 * What is kept of the headset: once one of the call link was [seen] on this phone (REau's screen came to the front with it there, or the voice listened through it), its row and
 * notice stay with it switched off too; [dismiss] ends the notice and leaves the row as optional.
 */
class HeadsetBook(private val prefs: SharedPreferences) {
    /** Whether a headset is there now ([connected]) or was before. */
    fun seen(connected: Boolean): Boolean {
        if (connected && !prefs.getBoolean(SEEN, false)) prefs.edit { putBoolean(SEEN, true) }
        return connected || prefs.getBoolean(SEEN, false)
    }

    val dismissed: Boolean get() = prefs.getBoolean(DISMISSED, false)

    fun dismiss() = prefs.edit { putBoolean(DISMISSED, true) }

    companion object {
        const val PREFS = "headset_permission"
        private const val SEEN = "seen"
        private const val DISMISSED = "dismissed"
    }
}

/**
 * The connection permission for a Dash's rider with a Bluetooth headset. From Android 17 an assistant shuts the headset's link, and only the headset's voice recognition, which
 * needs BLUETOOTH_CONNECT, opens it: the permissions page lists it, alone, for Android Auto's microphone, and the main screen says so until it is given or dismissed.
 * Dismissed, the row stays and can still be allowed, but is not counted as missing.
 */
object HeadsetPermission {
    private const val ANDROID_17 = 37

    /**
     * Whether the main screen says it: the page lists [AppPermissions.HEADSET] ([rows], so it is missing and there is a headset), the voice is on ([voiceOn]) and the rider did
     * not dismiss the notice.
     */
    fun noticeDue(rows: List<AppPermissions.Row>, voiceOn: Boolean, dismissed: Boolean): Boolean =
        voiceOn && !dismissed && rows.any { it.explained == AppPermissions.HEADSET }

    /**
     * [rows] with [AppPermissions.HEADSET] among the asked ones, when a Bluetooth [headset] is there on Android 17 or later, the permission is not granted and the Pod's row, which asks for it,
     * is not listed. With the notice [dismissed] the row is set aside ([AppPermissions.Row.setAside]).
     */
    fun addTo(rows: List<AppPermissions.Row>, granted: (String) -> Boolean, sdk: Int, headset: Boolean, dismissed: Boolean = false): List<AppPermissions.Row> {
        val wanted = headset && sdk >= ANDROID_17 && !granted(PodPermissions.CONNECT)
        if (!wanted || rows.any { it.explained.permission == PodPermissions.SCAN || it.explained.permission == PodPermissions.CONNECT }) return rows
        val asked = rows.takeWhile { it.explained.kind == AppPermissions.Kind.SPECIAL || it.explained.kind == AppPermissions.Kind.ASKED }.size
        return rows.toMutableList().apply { add(asked, AppPermissions.Row(AppPermissions.HEADSET, false, setAside = dismissed)) }
    }
}
