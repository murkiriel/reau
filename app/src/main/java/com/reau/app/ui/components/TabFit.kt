package com.reau.app.ui.components

/**
 * The rule that makes the tabs of a [TabRail] read alike whatever the language and the system's font size (1.0 to 2.0): one size for all of them, the biggest from
 * the usual one down to [FLOOR] in [STEP]s at which every label is on one line and no word of a label or a line under it would be cut; else the biggest at which
 * no word is cut (the labels then wrap at their spaces, all at the same size); else the floor. A tab does not get a size of its own: "Modo / mapa" in two
 * lines beside "Mídia" and "Chamada" in one was the banca of 02/12/2026 (font scale 2.0). The measuring is the caller's, as the tabs draw their words.
 */
internal object TabFit {
    /** The factor of the usual text sizes: 1 is as the theme says, [FLOOR] a little over half of it. */
    const val FLOOR = 0.55f
    private const val STEP = 0.05f

    fun choose(oneLine: (factor: Float) -> Boolean, wordsFit: (factor: Float) -> Boolean): Float {
        val factors = generateSequence(1f) { it - STEP }.takeWhile { it >= FLOOR - 0.0001f }.map { maxOf(it, FLOOR) }.toList()
        return factors.firstOrNull { wordsFit(it) && oneLine(it) } ?: factors.firstOrNull { wordsFit(it) } ?: FLOOR
    }

    private const val RAIL_PADDING_DP = 4f
    private const val TAB_GAP_DP = 4f
    private const val TAB_PADDING_DP = 6f

    /** The room of a tab's words in a rail [railDp] wide with [count] tabs: the rail's padding, the gaps and the tab's own padding taken out. */
    fun textRoomDp(railDp: Float, count: Int): Float =
        (railDp - 2 * RAIL_PADDING_DP - TAB_GAP_DP * (count - 1)) / count - 2 * TAB_PADDING_DP
}
