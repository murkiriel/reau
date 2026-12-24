package com.reau.app.ui

/**
 * How an experimental line stands for the panel in use (the owner's decision of 11/12/2026: the experimental ones are always in sight, dimmed when they do not serve): [PLAIN] is the
 * line as it always was (the dash mode); in the pod mode a line that serves both is [BOTH] (its second line says so) and one that serves only the dash is [DASH_ONLY]: dimmed, it
 * keeps its value, keeps its own line with "Only on the Tripper Dash" under it, has no "NA HORA" chip and cannot be switched.
 */
internal enum class ExperimentalMode { PLAIN, BOTH, DASH_ONLY }
