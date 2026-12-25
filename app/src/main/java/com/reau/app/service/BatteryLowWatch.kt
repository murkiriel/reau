package com.reau.app.service

/**
 * When the rider is told the phone's battery is nearly out (plan 35, step E, 26/11/2026). Ride of 25/11/2026: the phone went from 12 % to 4 % in about
 * 2 minutes at 3.0 V with the projection on and the bike not charging it, and the system closed REau twice. Nothing in the app said the phone was about
 * to die; the rider found out when the picture went.
 *
 * Two decisions, pure, from the same looks (every 5 s: the battery percentage and the charging state).
 *
 * A cable in is not a phone that charges: with a weak cable or charger the battery still falls, and the rider was never told. With the cable in, the battery counts as low only while it is really
 * losing: the percentage came down [FALL_PCT] points from the highest seen since the cable went in (one point is the gauge's own wobble), and stops counting when it came up [FALL_PCT] from the
 * lowest. One jump of the gauge is not a fall (25/12/2026): the battery is falling only when, besides the [FALL_PCT] points, the level went lower in [CONFIRM_FALLS] different looks since that highest
 * level, so a jump of 2 that holds says nothing, and a jump followed by one more step down does. A gauge that comes down a point at a time is told at the same level as before; the ride of
 * 25/11/2026 lost about a point every 15 s (12 % to 4 % in 2 minutes), so a real fall that begins with a jump waits about that much more. Neither the status nor the current of an instant is
 * read. A battery that charges or holds its level says nothing.
 *
 * A second notice (25/12/2026): told with the cable out, then a cable in that does not keep up (the same confirmed fall, at [lowPct] or under): the rider is told once more, in the words of a
 * charger that does not keep up, or the rider would believe the phone is charging. Once per fall, armed as below; none after a first notice given with the cable in, nor in a resumed projection
 * ([alreadyTold] does not say how the first one was given).
 *
 * The phone's notice: [offer] says `true` the first time the battery is at [lowPct] or under and losing; not again for that fall (but for the second notice above), however much the
 * percentage wobbles around the limit (15, 16, 15). The limit is 15 % since the owner's decision of 06/12/2026 (it was 10 %: the phone went from 27 % to 1 % in an hour on the bike and
 * shut down). The fall is closed with a hysteresis: the watch is armed again only when a look that knows the level sees it at [rearmPct] or over (5 points above the limit, 20 %), with
 * or without the charger; a battery that only goes up to 16 or 19 (a short charge, a wobble) is the same fall, and says nothing new. [takeRearmed] says once that it happened, so
 * the ride's mark is cleared too. A projection that starts already under the limit is told at its first look. A look that does not know (a null or
 * negative percentage, an unknown charging state) says nothing and changes nothing, and a charger in says nothing and leaves the watch armed (it is the charger out that is the
 * danger). One watch per projection: a new projection is a new object, armed, as [BatteryHeatWatch]. A projection resumed after a death by the system is a new object too, but
 * the same ride: it is made with [alreadyTold] true when the ride's mark says the notice was given, so the rider hears it once per trip, not once per process (26/11/2026, the
 * review of the plan 35: with 8 % of battery and two deaths in 40 s the notice would have sounded again).
 *
 * The dash's pill ([com.reau.app.dash.BatteryPill]): the owner's decision of 26/11/2026 is that it alternates (a minute on, a minute out) for as long as the battery is low,
 * not once. [pillStep] says what to do with it at each look: [PillStep.START] when the battery is at [lowPct] or under with no charger and the dash is up; [PillStep.KEEP] while
 * that holds (the level in its words changes); a stop, with its reason, when the charger came in, the battery rose to [rearmPct] (the same margin that arms the notice again: 16 to 19 % keeps the pill as it is) or the dash went; nothing otherwise. It does
 * not depend on [alreadyTold]: a resumed projection has the notice told already, and the pill has still to be seen on the dash. A battery that falls again after a stop (charger out, under the
 * limit) starts it again, without a second notice. What the last look that knew said is what is kept through the looks that do not know.
 */
class BatteryLowWatch(private val lowPct: Int = LOW_PCT, alreadyTold: Boolean = false, private val rearmPct: Int = REARM_PCT) {
    private var told = alreadyTold
    private var rearmed = false
    private var low = false
    private var chargerIn = false
    private var pillOn = false

    // With the cable in: the highest level seen (the lowest, while [draining]), to measure the fall or the recovery from.
    private var cableMark: Int? = null
    private var draining = false

    // Until [draining]: the lowest level seen since [cableMark], and how many looks went lower than all before them.
    private var cableFloor = 0
    private var cableFalls = 0

    // The first notice went with the cable out: a cable that does not keep up is still to be told.
    private var cableNoticeOpen = false

    /** What to do with the dash's pill at a look. */
    enum class PillStep(val reason: String) {
        NONE(""),
        START(""),
        KEEP(""),
        STOP_CHARGER("charger in"),
        STOP_LEVEL("battery above the limit"),
        STOP_DASH("dash gone, it starts again when the dash is back"),
        STOP_END("projection over"),
        ;

        /** The pill is to be asked for (or have its words changed). */
        val asks: Boolean get() = this == START || this == KEEP

        /** The pill is to be taken off. */
        val stops: Boolean get() = reason.isNotEmpty()
    }

    /** The look at [batteryPct] with the cable in or out ([charging]; null: not known); true when the rider is to be told now (the phone's notice: once, and once more for a cable that does not keep up). */
    fun offer(batteryPct: Int?, charging: Boolean?): Boolean {
        if (told && batteryPct != null && batteryPct >= rearmPct) {
            told = false
            rearmed = true
        }
        followCable(batteryPct, charging)
        val due = !told && batteryPct != null && batteryPct in 0..lowPct && losing(charging)
        val again = cableNoticeOpen && charging == true && draining && batteryPct in 0..lowPct
        follow(batteryPct, charging)
        if (due) {
            told = true
            cableNoticeOpen = charging == false
        }
        if (again) cableNoticeOpen = false
        return due || again
    }

    /** True once after the notice was armed again by a rise to [rearmPct] (the caller clears the ride's mark of the notice given); false until it happens again. */
    fun takeRearmed(): Boolean = rearmed.also { rearmed = false }

    /** Whether a look with [charging] is of a battery that is losing: the cable out, or in and not keeping up. */
    private fun losing(charging: Boolean?): Boolean = charging == false || charging == true && draining

    /** With the cable in, whether the level is really falling ([FALL_PCT], in [CONFIRM_FALLS] looks); the cable out forgets it, and the next one begins anew. */
    private fun followCable(batteryPct: Int?, charging: Boolean?) {
        if (charging == false) {
            cableMark = null
            draining = false
        }
        val level = batteryPct?.takeIf { it >= 0 } ?: return
        if (charging != true) return
        val mark = cableMark
        if (mark == null || (if (draining) level >= mark + FALL_PCT else level >= mark)) {
            draining = false
            cableMark = level
            cableFloor = level
            cableFalls = 0
        } else if (draining) {
            cableMark = minOf(mark, level)
        } else if (level < cableFloor) {
            cableFloor = level
            cableFalls++
            if (mark - level >= FALL_PCT && cableFalls >= CONFIRM_FALLS) {
                draining = true
                cableMark = level
            }
        }
    }

    /**
     * What the look knows of the pill's condition, with the notice's own margin: a known charger in that keeps up ends it; a known level at [rearmPct] or over ends it; a known level at
     * [lowPct] or under with the battery losing ([losing]) begins it. In between (16 to 19 %) nothing changes, so the pill that came at 15 % does not blink out at 16 % and the one that
     * was not there does not appear at 18 %: the same two limits that arm and disarm the phone's notice ([offer]), the owner's decision of 08/12/2026.
     */
    private fun follow(batteryPct: Int?, charging: Boolean?) {
        val level = batteryPct?.takeIf { it >= 0 }
        when {
            charging == true && !draining -> {
                low = false
                chargerIn = true
            }
            level != null && level >= rearmPct -> {
                low = false
                chargerIn = false
            }
            level != null && level <= lowPct && losing(charging) -> low = true
        }
    }

    /** Whether the battery is falling with the cable in, as the looks so far say it ([FALL_PCT], [CONFIRM_FALLS]), at whatever level: what the Pod's screens ask. */
    val fallingOnCable: Boolean get() = draining

    /** Whether the last look that knew said the battery is low and losing: the condition the pill alternates for. */
    val lowNow: Boolean get() = low

    /** What to do with the pill at this look, once [offer] has been given it: [dashUp] false means the dash is not connected (a pill drawn then would run its minute unseen). */
    fun pillStep(dashUp: Boolean): PillStep = when {
        low && dashUp -> if (pillOn) PillStep.KEEP else PillStep.START.also { pillOn = true }
        !pillOn -> PillStep.NONE
        else -> {
            pillOn = false
            when {
                low -> PillStep.STOP_DASH
                chargerIn -> PillStep.STOP_CHARGER
                else -> PillStep.STOP_LEVEL
            }
        }
    }

    /** The projection is over: [PillStep.STOP_END] when the pill was alternating (to be taken off and said), else [PillStep.NONE]. */
    fun pillEnds(): PillStep {
        if (!pillOn) return PillStep.NONE
        pillOn = false
        return PillStep.STOP_END
    }

    /**
     * The ride-log line for the end of the projection, or null when the pill was not alternating: there is nothing to say then (review of the plan 34, A1, 26/11/2026:
     * [pillEnds] answers [PillStep.NONE], which is not null, and a line with no reason was written at the end of every projection, battery full or not).
     */
    fun endLine(): String? = pillEnds().takeIf { it.stops }?.let { "battery pill alternation stops: ${it.reason}" }

    companion object {
        /** The battery percentage the rider is told at, or under it (26/11/2026: 10; the owner's decision of 06/12/2026: 15, a phone went from 27 % to 1 % in an hour). */
        const val LOW_PCT = 15

        /** The percentage a rise has to reach for the notice to be armed again: 5 points above [LOW_PCT], so a wobble or a short charge around the limit does not repeat it. */
        const val REARM_PCT = 20

        /** The points the percentage has to come down (or back up) with the cable in for the battery to count as falling (or no longer). */
        const val FALL_PCT = 2

        /** The looks in which the level has to go lower, with the cable in, for the fall to be believed: one jump of the gauge, however big, is not enough. */
        private const val CONFIRM_FALLS = 2
    }
}
