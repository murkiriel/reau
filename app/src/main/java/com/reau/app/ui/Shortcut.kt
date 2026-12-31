package com.reau.app.ui

/** The shortcuts of the main screen, in its order (the owner's decision of 31/12/2026). */
internal enum class Shortcut { AA_SCREEN, TRIPS, WALLPAPER, WEATHER, BIKE_DATA, SETTINGS, ANDROID_AUTO, PERMISSIONS, YOUR_DATA }

/** The ones on show: the wallpaper is the dash's only (the pod gets no picture), and the trips' is there only when it has something to say ([trips]). */
internal fun shortcuts(pod: Boolean, trips: Boolean): List<Shortcut> =
    Shortcut.entries.filter { (it != Shortcut.WALLPAPER || !pod) && (it != Shortcut.TRIPS || trips) }
