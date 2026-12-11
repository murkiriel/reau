package com.reau.app.debug

/** What the lab needs of the world besides its [PodLabModel]: whether the switch is on, which permissions are missing and how to ask for them. */
class PodLabEnvironment(
    val switchOn: Boolean,
    val missingPermissions: List<String>,
    val needsLocationSwitch: Boolean,
    val askPermissions: () -> Unit,
)
