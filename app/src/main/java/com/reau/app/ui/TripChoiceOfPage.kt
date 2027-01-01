package com.reau.app.ui

import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.reau.app.trips.TripChoices

/**
 * How the rider wants the picture and the video: the drawing flat or in three dimensions ([solid], which is as the page of the trip is until one is tapped here), dark or [light], and the numbers of each. All but the first are
 * remembered. Each of its changes says whether something did change: only then is what was made as it was before given up.
 */
internal class TripChoiceOfPage(private val choices: TripChoices, private val drawn: MutableState<Boolean>) {
    val solid: Boolean get() = drawn.value

    var light by mutableStateOf(choices.light)
        private set

    var places by mutableStateOf(choices.places)
        private set

    var signs by mutableStateOf(choices.signs)
        private set

    fun showPlaces(on: Boolean): Boolean {
        if (on == places) return false
        choices.places = on
        places = on
        return true
    }

    fun showSigns(on: Boolean): Boolean {
        if (on == signs) return false
        choices.signs = on
        signs = on
        return true
    }

    private var ofPicture by mutableStateOf(TripKpi.chosen(choices.pictureNumbers, video = false))
    private var ofVideo by mutableStateOf(TripKpi.chosen(choices.videoNumbers, video = true))

    fun numbers(kind: TripFile): List<TripKpi> = if (kind == TripFile.VIDEO) ofVideo else ofPicture

    /** The page [rises] when there are altitudes: without them it shows the flat drawing whatever was chosen. */
    fun threeD(on: Boolean, rises: Boolean): Boolean {
        if (on == (solid && rises)) return false
        drawn.value = on
        return true
    }

    fun inLight(on: Boolean): Boolean {
        if (on == light) return false
        choices.light = on
        light = on
        return true
    }

    /** With the default picked, nothing is kept: it is what there is until the rider picks otherwise. */
    fun pick(kind: TripFile, numbers: List<TripKpi>): Boolean {
        if (numbers == numbers(kind)) return false
        val kept = numbers.takeIf { it != TripKpi.DEFAULT }.orEmpty().map { it.tag }
        if (kind == TripFile.VIDEO) {
            choices.videoNumbers = kept
            ofVideo = numbers
        } else {
            choices.pictureNumbers = kept
            ofPicture = numbers
        }
        return true
    }
}
