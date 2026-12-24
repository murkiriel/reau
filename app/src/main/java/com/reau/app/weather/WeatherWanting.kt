package com.reau.app.weather

import java.util.concurrent.atomic.AtomicInteger

/**
 * Whether the weather is wanted (13/12/2026): the settings say so (the dash's switch "Clima no painel", the one switch of the weather), or a pod mode's Clima screen is open. The pod has no switch that wants the weather,
 * so its screen asks for it while it is shown ([shown]); the dash mode never counts here, and the keeper behaves as it always did.
 */
internal object WeatherWanting {
    private val screens = AtomicInteger(0)

    /** How many Clima screens of the pod mode are open now. */
    fun podScreens(): Int = screens.get()

    /** The pod mode's Clima screen is shown ([on]) or leaves. */
    fun shown(on: Boolean) {
        if (on) screens.incrementAndGet() else screens.updateAndGet { maxOf(0, it - 1) }
    }

    /** Whether the weather is wanted now: [settingsWant] (the settings' own rule, [com.reau.app.settings.REauSettings.weatherWanted]) or a pod screen is open. */
    fun of(settingsWant: Boolean): Boolean = of(settingsWant, screens.get())

    /** The rule on its own, for the JVM tests. */
    fun of(settingsWant: Boolean, podScreens: Int): Boolean = settingsWant || podScreens > 0

    /**
     * Whether opening REau forgets the weather kept: the settings want none, so what an earlier version kept for the info ring alone goes away. Never with the [pod], which has
     * no such switch and whose Clima screen asks by itself.
     */
    fun forgets(settingsWant: Boolean, pod: Boolean, podScreens: Int = screens.get()): Boolean = !pod && !of(settingsWant, podScreens)
}
