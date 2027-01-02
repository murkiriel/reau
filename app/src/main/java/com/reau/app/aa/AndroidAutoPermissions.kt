package com.reau.app.aa

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build

/** What the Android Auto on this phone was installed without. */
internal object AndroidAutoPermissions {
    /**
     * The permissions that Android Auto needs to take a phone as its display and does not have, for the log: on some phones and systems it was installed without them, and it ends as soon as an app connects. Only Android Auto
     * asks for them, never REau. Empty before Android 13, which does not know them all, and when it is not installed ([held] says null).
     */
    fun missing(sdk: Int, held: (String) -> Boolean?): List<String> =
        if (sdk < Build.VERSION_CODES.TIRAMISU) emptyList() else PROJECTION_PERMISSIONS.filter { held("android.permission.$it") == false }

    /** [missing] of the Android Auto on this phone, as a line; null with nothing to say. */
    fun lineOf(context: Context): String? = line(
        missing(Build.VERSION.SDK_INT) { name ->
            val there = AndroidAuto.installedVersion(context) != null
            if (there) context.packageManager.checkPermission(name, AndroidAuto.PACKAGE) == PackageManager.PERMISSION_GRANTED else null
        },
    )

    fun line(missing: List<String>): String? =
        if (missing.isEmpty()) null else "Android Auto was installed without ${missing.joinToString(" and ")}: it may end as soon as REau connects"

    private val PROJECTION_PERMISSIONS = listOf("REQUEST_COMPANION_PROFILE_AUTOMOTIVE_PROJECTION", "REQUEST_COMPANION_SELF_MANAGED")
}
