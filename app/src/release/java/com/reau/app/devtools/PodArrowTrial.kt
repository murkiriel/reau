package com.reau.app.devtools

import com.reau.app.aa.NavGuidance

/** The release build's [PodArrowTrial] (the real one is in `src/debug`): always none and nothing to end, so the real guidance is always the one the Pod gets. PodArrowTrialTest holds that. */
object PodArrowTrial {
    fun guidance(): NavGuidance? = null

    fun stop() = Unit
}
