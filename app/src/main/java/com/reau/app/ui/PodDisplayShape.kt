package com.reau.app.ui

/** Whether the natural position of the display the view's window is on is on its side ([PodRotationGuard.naturalLandscapeOf]); false when nothing says it. */
internal fun readNaturalLandscape(view: android.view.View): Boolean = PodRotationGuard.naturalLandscapeOf(readLandscape(view), readRotation(view))
