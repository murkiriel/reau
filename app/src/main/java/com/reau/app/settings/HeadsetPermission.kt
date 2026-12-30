package com.reau.app.settings

import com.reau.app.pod.PodPermissions

/**
 * The connection permission for a Dash's rider with a Bluetooth headset. From Android 17 an assistant shuts the headset's link, and only the headset's voice recognition, which
 * needs BLUETOOTH_CONNECT, opens it: the permissions page lists it, alone, for Android Auto's microphone.
 */
object HeadsetPermission {
    private const val ANDROID_17 = 37

    /**
     * [rows] with [AppPermissions.HEADSET] among the asked ones, when a Bluetooth [headset] is there on Android 17 or later, the permission is not granted and the Pod's row, which asks for it,
     * is not listed.
     */
    fun addTo(rows: List<AppPermissions.Row>, granted: (String) -> Boolean, sdk: Int, headset: Boolean): List<AppPermissions.Row> {
        val wanted = headset && sdk >= ANDROID_17 && !granted(PodPermissions.CONNECT)
        if (!wanted || rows.any { it.explained.permission == PodPermissions.SCAN || it.explained.permission == PodPermissions.CONNECT }) return rows
        val asked = rows.takeWhile { it.explained.kind == AppPermissions.Kind.SPECIAL || it.explained.kind == AppPermissions.Kind.ASKED }.size
        return rows.toMutableList().apply { add(asked, AppPermissions.Row(AppPermissions.HEADSET, false)) }
    }
}
