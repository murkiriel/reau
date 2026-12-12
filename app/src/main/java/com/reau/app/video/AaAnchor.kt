package com.reau.app.video

/**
 * Where Android Auto draws its screen inside the coded frame when a margin is announced ([AaMargins]).
 *
 * MEASURED on the owner's phone on 12/12/2026, with a margin announced for the upright 720x1280 frame: Android Auto CENTRES its screen ([CENTER]): the black bands on the two sides of the
 * preview were equal (86 and 87 px on the phone's screen). That is the rule the dash has always used, and the default. Before that it was an open question: the head unit emulator that comes with the
 * Android Auto tools centres, while reports from phones in the field said that Android Auto draws at the buffer's top left and leaves the margin at the bottom and the right ([TOP_LEFT]), which
 * stays as a parameter in case another phone or another version of Android Auto does it. The Tripper Pod's full-screen picture asks for margins to fit the phone's tall screen, so the cut of the
 * picture and, later, the conversion of a finger into Android Auto's coordinates both take the anchor as a parameter, not as a rule written in their code.
 */
enum class AaAnchor {
    /** The usable area starts at the frame's top left corner; the margin is left at the bottom and at the right (not what the owner's phone does). */
    TOP_LEFT,

    /** The usable area is centred: half of each margin on each side (measured on the owner's phone, 12/12/2026). */
    CENTER,
}
