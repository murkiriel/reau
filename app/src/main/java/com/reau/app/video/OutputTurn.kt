package com.reau.app.video

/**
 * Whose the compositor's output is, when two video loops overlap: each one has a number, the later the higher ([com.reau.app.service.LoopSlot]). A loop that nobody wants any more may still be
 * finishing its start, or its stop, when the next one is already drawing: it neither takes the output from the later one nor lets go of the later one's. Without it the dash was left with no
 * picture, the loop that ran having no output. Only the compositor's thread uses it.
 */
internal class OutputTurn {
    private var holder = 0L

    /** Whether the loop [turn] may take the output, which is then its own: not when a later one has had it. */
    fun takes(turn: Long): Boolean = (turn >= holder).also { if (it) holder = turn }

    /** Whether the output is the loop [turn]'s to let go of; null is whoever asks for it to be let go of whatever loop has it. */
    fun leaves(turn: Long?): Boolean = turn == null || turn == holder
}
