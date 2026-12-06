package com.reau.app.service

/**
 * What a change of the projection's state asks of the notices to the rider, as a pure rule: the notice of the phone's Wi-Fi being off comes when the
 * state raises [Projection.wifiOffAlarm] and goes when it falls, and the dash being back is told (by the voice, if the rider asked for it) when a
 * running projection's dash turns ready. The request to repair Android Auto by hand ([Projection.repairAlarm]) comes with the state that raises it and goes with the one
 * that takes it away: the notice is told once, in the alert channel.
 */
object StateAlerts {
    enum class Alert { WIFI_OFF_SHOW, WIFI_OFF_CLEAR, DASH_BACK, AA_REPAIR_SHOW, AA_REPAIR_CLEAR }

    fun between(before: Projection, after: Projection): List<Alert> = listOfNotNull(
        Alert.WIFI_OFF_SHOW.takeIf { !before.wifiOffAlarm && after.wifiOffAlarm },
        Alert.WIFI_OFF_CLEAR.takeIf { before.wifiOffAlarm && !after.wifiOffAlarm },
        Alert.AA_REPAIR_SHOW.takeIf { !before.repairAlarm && after.repairAlarm },
        Alert.AA_REPAIR_CLEAR.takeIf { before.repairAlarm && !after.repairAlarm },
        Alert.DASH_BACK.takeIf { after.phase == Phase.RUNNING && before.dash != DashLink.READY && after.dash == DashLink.READY },
    )
}
