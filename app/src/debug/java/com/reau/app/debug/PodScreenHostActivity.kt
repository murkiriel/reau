package com.reau.app.debug

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.reau.app.ui.PodAndroidAutoScreen
import com.reau.app.video.PodOrientation

/** Debug builds only, for the instrumented tests that turn the phone (PodAndroidAutoScreenTurnedTest): the host of the Tripper Pod's full screen, handling the turn itself as REau's own activity does: the position comes in the intent (degrees), `closed` counts the bar's arrow and the confirmed Back. */
class PodScreenHostActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val chosen = PodOrientation.ofDegrees(intent.getIntExtra(DEGREES, 0))
        setContent { PodAndroidAutoScreen(onBack = { left++ }, chosen = chosen) }
    }

    companion object {
        const val DEGREES = "degrees"

        @Volatile var left = 0
    }
}
