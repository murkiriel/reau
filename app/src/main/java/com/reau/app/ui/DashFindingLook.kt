package com.reau.app.ui

/**
 * What the Wi-Fi screen shows while the dash is not known: what stands for the search, and whether the field of the name is there before anything is typed.
 * The list only comes with the permission and the phone's Location switch on (the rule of [PhonePlace.listComes][com.reau.app.service.PhonePlace.listComes]:
 * [scanAllowed] without [locationOff]); without it the field is there, for it is the only way left to the name (and what the notice of the main screen asks for).
 */
internal object DashFindingLook {
    enum class Help { SEARCHING, RADIO_OFF, ALLOW_LIST, LOCATION_OFF }

    data class Look(val help: Help?, val fieldWhenEmpty: Boolean)

    fun of(known: Boolean, scanAllowed: Boolean, locationOff: Boolean, wifiRadioOff: Boolean): Look {
        val help = when {
            known -> null
            !scanAllowed -> Help.ALLOW_LIST
            // With the phone's radio off there is nothing to search with, whatever the Location switch says.
            wifiRadioOff -> Help.RADIO_OFF
            locationOff -> Help.LOCATION_OFF
            else -> Help.SEARCHING
        }
        return Look(help, fieldWhenEmpty = help == Help.ALLOW_LIST || help == Help.LOCATION_OFF)
    }
}
