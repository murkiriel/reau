package com.reau.app.ui

/**
 * What the page "Compartilhar ou salvar" has beside the way: of [all] that may be seen of the trip, each kind goes only when its switch is on. A kind with nothing to be seen has no switch (null), whatever was chosen
 * before. The points of attention are among [all] only where the ride log may be shown ([shownSigns]): in the release build there is none, and what was chosen is of no matter.
 */
internal class TripToShare(all: TripBeside, places: Boolean, signs: Boolean) {
    val beside = TripBeside(if (signs) all.signs else emptyList(), if (places) all.places else emptyList())
    val places: Boolean? = places.takeIf { all.places.isNotEmpty() }
    val signs: Boolean? = signs.takeIf { all.signs.isNotEmpty() }
}
