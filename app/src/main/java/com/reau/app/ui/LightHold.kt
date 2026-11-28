package com.reau.app.ui

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import com.reau.app.data.RideDiagnostics
import com.reau.app.service.LockLog
import com.reau.app.service.ScreenLock
import com.reau.app.service.ScreenLockLog

/**
 * The light sensor of REau's lock mode (0.4.1): heard only while the lock screen is in front, for the pocket's plan B ([com.reau.app.service.PocketDark]). Each reading
 * goes to [onLux]; the sensor is described once at each registration ([ScreenLockLog.sensorInfoLine]), so every rider's log says what sensor his phone has. A phone
 * with no light sensor, or one that will not register, is a line in the log and nothing else: the plan B then never goes in. Main thread; never throws.
 */
internal class LightHold(
    private val context: Context,
    private val main: Handler,
    private val log: (String) -> Unit = { RideDiagnostics.log(ScreenLock.TAG, it) },
) {
    private var listener: SensorEventListener? = null

    /** Told each reading, in lux. */
    var onLux: ((Float) -> Unit)? = null

    /** Whether the sensor is being heard. */
    val listening: Boolean get() = listener != null

    fun start() {
        if (listener != null) return
        runCatching {
            val sensors = context.getSystemService(SensorManager::class.java)
            val sensor = sensors?.getDefaultSensor(Sensor.TYPE_LIGHT)
            if (sensors == null || sensor == null) {
                log(LockLog.unavailableLine(if (sensors == null) "sensor manager" else "light sensor"))
                return
            }
            val reader = object : SensorEventListener {
                override fun onSensorChanged(event: SensorEvent) {
                    event.values.firstOrNull()?.let { onLux?.invoke(it) }
                }

                override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) = Unit
            }
            if (!sensors.registerListener(reader, sensor, SensorManager.SENSOR_DELAY_NORMAL, main)) {
                log(LockLog.unavailableLine("light sensor listener"))
                return
            }
            listener = reader
            log(ScreenLockLog.sensorInfoLine("light", ScreenLockLog.SensorInfo.of(sensor)))
        }.onFailure { log(LockLog.warnLine("light sensor", it)) }
    }

    fun stop() {
        val reader = listener ?: return
        listener = null
        runCatching { context.getSystemService(SensorManager::class.java)?.unregisterListener(reader) }
            .onFailure { log(LockLog.warnLine("light sensor listener release", it)) }
    }
}
