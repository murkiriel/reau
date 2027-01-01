package com.reau.app.ui

/** The ground of the whole, the one of the drawing and of a number's tile, their edge (0: none), and the band behind REau's name (0: none, the whole is dark already). */
internal class TripGrounds(val ground: Int, val panel: Int, val edge: Int, val foot: Int)

/** The large letters, the day and the small letters. */
internal class TripLetters(val ink: Int, val day: Int, val soft: Int)

/** The way: around its gold, which a light ground would swallow (0: none), the way not seen, its shadow in three dimensions and the curtain under it. */
internal class TripWay(val casing: Int, val gap: Int, val shade: Int, val curtain: Int)

/** The same of what the bike of a video has not come to yet. */
internal class TripAhead(val casing: Int, val way: Int, val gap: Int, val curtain: Int)

/**
 * The colours of what is shared (0xAARRGGBB), [DARK] or [LIGHT] as the rider picked, never by the phone's theme. What is faint is mixed with the ground of the drawing and is not see-through: where two pieces overlap, seeing
 * through would show as beads. Only the curtain under a road in three dimensions lets what is behind it be seen.
 */
internal enum class TripPaper(val grounds: TripGrounds, val letters: TripLetters, val way: TripWay, val ahead: TripAhead) {
    DARK(
        TripGrounds(ground = 0xFF121212.toInt(), panel = 0xFF211D16.toInt(), edge = 0, foot = 0),
        TripLetters(ink = 0xFFECE7DD.toInt(), day = 0xFFC5A059.toInt(), soft = 0xFFB9B2A3.toInt()),
        TripWay(casing = 0, gap = 0xFFB9B2A3.toInt(), shade = 0xFF464139.toInt(), curtain = 0x52E1AD01),
        TripAhead(casing = 0, way = 0xFF5B4810.toInt(), gap = 0xFF4F4A40.toInt(), curtain = 0x1FE1AD01),
    ),
    LIGHT(
        TripGrounds(ground = 0xFFECE7DD.toInt(), panel = 0xFFF7F3EA.toInt(), edge = 0xFFC5A059.toInt(), foot = 0xFF121212.toInt()),
        TripLetters(ink = 0xFF121212.toInt(), day = 0xFF55524A.toInt(), soft = 0xFF55524A.toInt()),
        TripWay(casing = 0xFF211D16.toInt(), gap = 0xFF6B675F.toInt(), shade = 0xFFD8D1C0.toInt(), curtain = 0x66E1AD01),
        TripAhead(casing = 0, way = 0xFFA89F86.toInt(), gap = 0xFF9C978C.toInt(), curtain = 0x24E1AD01),
    ),
    ;

    /** The colour of the letters of [type]. */
    fun colorOf(type: TripType): Int = when (type.role) {
        TripRole.INK -> letters.ink
        TripRole.DAY -> letters.day
        TripRole.SOFT -> letters.soft
        TripRole.BRAND -> BRAND
        TripRole.ACCENT -> GOLD
        TripRole.NOTE -> NOTE
        TripRole.ON_GOLD -> ON_GOLD
    }

    companion object {
        /** The same in both: the gold that fills, what is written on it, and the square of the icon on a tile that is gold already. */
        const val GOLD = 0xFFE1AD01.toInt()
        const val ON_GOLD = 0xFF121212.toInt()
        const val GOLD_SHADE = 0xFFC69902.toInt()

        /** At the foot, which is dark in both: the first half of REau's name (the second is [GOLD]) and what is said beside it. */
        const val BRAND = 0xFFECE7DD.toInt()
        const val NOTE = 0xFFB9B2A3.toInt()

        fun of(light: Boolean): TripPaper = if (light) LIGHT else DARK
    }
}

/** What some letters on what is shared are, whatever the colours. */
internal enum class TripRole { INK, DAY, SOFT, BRAND, ACCENT, NOTE, ON_GOLD }
