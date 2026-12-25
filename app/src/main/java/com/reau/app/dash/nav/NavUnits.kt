package com.reau.app.dash.nav

import android.app.LocaleManager
import android.content.Context
import android.content.res.Resources
import android.os.Build
import com.reau.app.dash.DashReport
import com.reau.app.settings.PodDistanceUnit
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Whether the maneuver distances go to the dash in miles and feet ([AaManeuvers.distance]'s `imperial`): the unit the dash says it is set to
 * (`03 04`, [DashReport.Settings.distance]) wins, so the bubble and the dash's own screens agree; before the dash has said it (the first seconds of
 * a connection, or never) the phone's region decides: the COUNTRY of the phone's own locales (what the rider set in Android's system settings), never the
 * language of the app, which is the rider's choice of text and says nothing about the road signs (an American with the app in Portuguese is in miles).
 */
object NavUnits {
    /** A distance in miles and feet: [value] in feet when [feet], else in tenths of a mile. */
    data class Imperial(val value: Int, val feet: Boolean)

    /**
     * [meters] with the numbers Android Auto's own text shows in miles, for the dash and the Tripper Pod alike (seen in ride logs, "shown 350 ft"): feet in
     * steps of 50 up to 500 ft ([FEET_MAX_METRES]), then tenths of a mile, and from 10 miles on whole miles (still counted in tenths). It goes by the metres
     * alone, so the figure never jumps between a message with Android Auto's text and one without, and never rises as the metres fall. 0 is 0 ft (negative too);
     * anything short of the turn says at least one step.
     */
    fun imperialDistance(meters: Int): Imperial {
        if (meters <= 0) return Imperial(0, feet = true)
        if (meters <= FEET_MAX_METRES) {
            val steps = (meters * FEET_PER_METRE / FEET_STEP).roundToInt().coerceAtLeast(1)
            return Imperial(steps * FEET_STEP, feet = true)
        }
        val tenths = (meters / METRES_PER_MILE_TENTH).roundToInt()
        val value = if (tenths < TEN_MILES_IN_TENTHS) tenths else (meters / (METRES_PER_MILE_TENTH * TENTHS)).roundToInt() * TENTHS
        return Imperial(value, feet = false)
    }

    /** The longest distance Android Auto still says in feet (500 ft); from 154 m on it says 0.1 mi. */
    private const val FEET_MAX_METRES = 153
    private const val FEET_STEP = 50
    private const val FEET_PER_METRE = 3.28084
    private const val METRES_PER_MILE_TENTH = 160.9344
    private const val TENTHS = 10
    private const val TEN_MILES_IN_TENTHS = 100

    /**
     * The regions that road signs measure in miles: the United States and its territories, the United Kingdom, Liberia and Myanmar. A region
     * not here (or none) is metric, as before.
     */
    private val MILE_REGIONS = setOf("US", "GB", "LR", "MM", "PR", "GU", "VI", "AS", "MP")

    /** True for miles: the dash's own unit when it said one, else the phone's [region] (an ISO country code, `Locale.country`). */
    fun imperial(panel: DashReport.DistanceUnit?, region: String?): Boolean = when (panel) {
        DashReport.DistanceUnit.MILES -> true
        DashReport.DistanceUnit.KM -> false
        null -> region?.uppercase(java.util.Locale.ROOT) in MILE_REGIONS
    }

    /** True for miles on the Tripper Pod, which does not say its unit: the rider's [choice], else the phone's [region]. */
    fun podImperial(choice: PodDistanceUnit, region: String?): Boolean = when (choice) {
        PodDistanceUnit.AUTO -> imperial(null, region)
        PodDistanceUnit.KILOMETERS -> false
        PodDistanceUnit.MILES -> true
    }

    /** What the ride log says of the pod's unit: which and why, never the country (as [line]). */
    fun podLine(choice: PodDistanceUnit, region: String?): String {
        val why = when {
            choice != PodDistanceUnit.AUTO -> "the rider's choice"
            region.isNullOrBlank() -> "automatic, the phone's region is unknown"
            else -> "automatic, by the phone's region"
        }
        return "distances in ${unitName(podImperial(choice, region))} ($why)"
    }

    private fun unitName(imperial: Boolean) = if (imperial) "feet and tenths of a mile" else "metres and tenths of a kilometre"

    /**
     * The country (ISO code) of the first of the phone's [locales], in the order the rider ranked them, that has one; "" when none does. Pure, so
     * it is tested with made-up lists: the app's own language is not among them (see [phoneRegion]).
     */
    fun regionOf(locales: List<Locale>): String = locales.firstOrNull { it.country.isNotBlank() }?.country.orEmpty()

    /**
     * The region of the phone itself: the system's locales (from Android 13 the system keeps them apart from the app's own language, which
     * changes [Locale.getDefault]; before that the app's language only lives in its wrapped contexts and the system configuration is the phone's).
     */
    fun phoneRegion(context: Context): String {
        val system = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.getSystemService(LocaleManager::class.java).systemLocales
        } else {
            Resources.getSystem().configuration.locales
        }
        return regionOf((0 until system.size()).map { system[it] })
    }

    /**
     * What the ride log says when the choice changes: the unit and why. The country itself never goes to the log (a rule of the project: the log
     * may be shared); only whether the phone had one to go by.
     */
    fun line(imperial: Boolean, panel: DashReport.DistanceUnit?, region: String?): String {
        val why = when {
            panel != null -> "the dash says ${panel.name.lowercase()}"
            region.isNullOrBlank() -> "the dash has not said yet, the phone's region is unknown"
            else -> "the dash has not said yet, by the phone's region"
        }
        return "nav distances in ${unitName(imperial)} ($why)"
    }
}
