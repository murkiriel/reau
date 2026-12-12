package com.reau.app.video

/**
 * Where Android Auto draws its screen inside the coded frame when a margin is announced ([AaMargins]).
 *
 * Nobody knows it for sure: the head unit emulator that comes with the Android Auto tools centres the screen ([CENTER], the dash's rule since the beginning), while
 * reports from phones in the field say that Android Auto draws at the buffer's top left and leaves the margin at the bottom and the
 * right ([TOP_LEFT]). The Tripper Pod's full-screen picture asks for margins to fit the phone's tall screen, so the cut of the picture and,
 * later, the conversion of a finger into Android Auto's coordinates both take it as a parameter, not as a rule written in their code.
 */
enum class AaAnchor {
    /** The usable area starts at the frame's top left corner; the margin is left at the bottom and at the right. */
    TOP_LEFT,

    /** The usable area is centred: half of each margin on each side. */
    CENTER,
}
