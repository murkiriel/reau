package com.reau.app.ui

/*
 * What stands beside the way on what is shared, as on the page ([flagMark], [signMark]): a small flag at each place marked and waypoint, its pole standing on the place, and a triangle at each point of attention.
 */

/** The flag, the foot of its pole [at] the place. */
internal fun TripBrush.flag(at: TripSpot) {
    val top = TripSpot(at.x, at.y - CARD_FLAG_HIGH)
    val tip = TripSpot(at.x + CARD_FLAG_WIDE, at.y - CARD_FLAG_HIGH * CARD_CLOTH_TIP)
    val cloth = listOf(top, tip, TripSpot(at.x, at.y - CARD_FLAG_HIGH * CARD_CLOTH_FOOT), top)
    line(cloth, TripStroke.CLOTH)
    line(cloth, TripStroke.SCALE)
    line(listOf(at, top), TripStroke.SCALE)
}

/** The triangle of a point of attention, around [at]. */
internal fun TripBrush.sign(at: TripSpot) {
    val top = TripSpot(at.x, at.y - CARD_SIGN_HALF)
    val triangle = listOf(top, TripSpot(at.x + CARD_SIGN_HALF, at.y + CARD_SIGN_HALF), TripSpot(at.x - CARD_SIGN_HALF, at.y + CARD_SIGN_HALF), top)
    line(triangle, TripStroke.SIGN_EDGE)
    line(triangle, TripStroke.SIGN)
}

/** How high a flag is, and how wide its cloth, in the pixels of the card. */
internal const val CARD_FLAG_HIGH = 44f
internal const val CARD_FLAG_WIDE = 28f
private const val CARD_CLOTH_TIP = 0.75f
private const val CARD_CLOTH_FOOT = 0.5f

/** Half of the side of the triangle of a point of attention. */
internal const val CARD_SIGN_HALF = 15f
