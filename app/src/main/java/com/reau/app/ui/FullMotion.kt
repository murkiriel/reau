package com.reau.app.ui

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.platform.AndroidUiDispatcher
import androidx.compose.ui.platform.compositionContext
import androidx.compose.ui.platform.createLifecycleAwareWindowRecomposer

/**
 * REau's animations are few, and each says something (it connects, it looks for the bike, the server is up): they go at their own pace whatever the phone's animation scales say, also with "remove animations"
 * (scale 0), which Android's battery saving turns on by itself. The owner's choice of 01/01/2027, as the heart has done since October.
 */
internal object FullMotion : MotionDurationScale {
    override val scaleFactor: Float = 1f
}

/** As setContent, with every screen of this window, its dialogs and sheets too, going by [FullMotion]. For its first [content]: what is composed already keeps the clock it has. */
@OptIn(ExperimentalComposeUiApi::class)
internal fun ComponentActivity.setMovingContent(content: @Composable () -> Unit) {
    val root = window.decorView
    root.compositionContext = root.createLifecycleAwareWindowRecomposer(AndroidUiDispatcher.CurrentThread + FullMotion, lifecycle)
    setContent(content = content)
}
