package com.reau.app.aa

/**
 * The log line for Android Auto's service discovery request. The request carries the name the owner gave the phone, which the shared log
 * must not: the line says only how long the name is (the log is shared with whoever helps with a problem).
 */
internal object DiscoveryLog {
    fun line(phoneName: String): String = "Service Discovery Request (the phone's name, ${phoneName.length} characters, is not logged)"

    /**
     * What the response says about the vehicle, written with every response: the head unit is announced as a MOTORCYCLE in every build, under the vehicle id Android Auto
     * remembers the type under (REau's own, or the emulator identity's), so a ride log can be told apart from the ones of the builds that announced a car.
     */
    fun announcedLine(config: AaConfig): String =
        "Service Discovery Response: head unit announced as a MOTORCYCLE (vehicle_type ${ServiceDiscoveryResponse.VEHICLE_TYPE_MOTORCYCLE}, " +
            "vehicle_id ${ServiceDiscoveryResponse.vehicleIdOf(config)})"

    /**
     * What the response says about the head unit's identity, written with every response: REau's own, or Google's emulator "Desktop Head Unit" when the rider's switch is on, and the vehicle id Android
     * Auto will remember this identity under.
     */
    fun identityLine(config: AaConfig): String =
        "Service Discovery Response: head unit announced as ${ServiceDiscoveryResponse.makeOf(config)} ${ServiceDiscoveryResponse.modelOf(config)} " +
            "(vehicle_id ${ServiceDiscoveryResponse.vehicleIdOf(config)})"
}
