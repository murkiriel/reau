package com.reau.app.ui

import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.platform.AndroidUiDispatcher
import androidx.compose.ui.platform.WindowRecomposerPolicy
import androidx.compose.ui.platform.createLifecycleAwareWindowRecomposer

/**
 * REau's animations are few, and each says something (it connects, it looks for the bike, the server is up): they go at their own pace whatever the phone's animation scales say, also with "remove animations"
 * (scale 0), which Android's battery saving may turn on by itself. The owner's choice of 01/01/2027, as the heart has done since December.
 */
internal object FullMotion : MotionDurationScale {
    override val scaleFactor: Float = 1f

    /**
     * Every window of this process, with its dialogs and sheets, goes by it. Once, as the process starts: Compose's test rules put their own clock in place of this while a test runs, and one set at each window would take
     * it from them.
     */
    @OptIn(InternalComposeUiApi::class, ExperimentalComposeUiApi::class)
    fun everywhere() = WindowRecomposerPolicy.setFactory { root -> root.createLifecycleAwareWindowRecomposer(AndroidUiDispatcher.CurrentThread + FullMotion) }
}
