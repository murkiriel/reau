package com.reau.app.service

import android.app.ActivityManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.display.DisplayManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.wifi.WifiInfo
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
import android.view.Display
import androidx.core.content.ContextCompat
import com.reau.app.data.AppStandby
import com.reau.app.data.CpuWindow
import com.reau.app.data.DeviceState
import com.reau.app.data.LoadAverage
import com.reau.app.data.MemoryProc
import com.reau.app.data.PowerReadings
import com.reau.app.data.RideDiagnostics

/**
 * Reads the phone's [DeviceState] with no new permission: the battery from its sticky
 * broadcast, PowerManager, the memory, the bike's Wi-Fi ([bikeNetwork], held by REau) and the default network.
 * Whatever cannot be read stays null.
 */
class DeviceStateReader(private val context: Context, private val bikeNetwork: () -> Network?) {
    private val power = context.getSystemService(PowerManager::class.java)
    private val activity = context.getSystemService(ActivityManager::class.java)
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    private val display = context.getSystemService(DisplayManager::class.java)
    private val batteryManager = context.getSystemService(BatteryManager::class.java)
    private val usageStats = context.getSystemService(UsageStatsManager::class.java)
    private val cpu = CpuWindow()
    private val load = LoadAverage { RideDiagnostics.log("device", LoadAverage.UNREADABLE_LINE) }
    private val procMemory = MemoryProc(onPressureUnreadable = { RideDiagnostics.log("device", MemoryProc.UNREADABLE_LINE) })

    /** The state now; what it says of the charger, the screen and doze is also kept for the line on a link's end. */
    fun read(): DeviceState = readNow().also {
        com.reau.app.data.PhoneNow.update(it.charging, it.screenOn, it.dozing, it.batteryTempC, batteryPct = it.batteryPct)
    }

    /**
     * REau's standby bucket and whether its background use is restricted (both API 28, own package, no permission), and the USB debugging and developer options switches;
     * each one that fails is unknown, never a throw (26/11/2026: what the system had decided about the app was not in any log).
     */
    fun appStandby(): AppStandby.Reading = AppStandby.Reading(
        bucket = runCatching { usageStats.appStandbyBucket }.getOrNull(),
        backgroundRestricted = runCatching { activity.isBackgroundRestricted }.getOrNull(),
        adb = globalSwitch(android.provider.Settings.Global.ADB_ENABLED),
        devOptions = globalSwitch(android.provider.Settings.Global.DEVELOPMENT_SETTINGS_ENABLED),
    )

    /** A system switch of `Settings.Global` (public, no permission) as on or off; null when the phone does not have it or refuses the read (26/11/2026). */
    private fun globalSwitch(name: String): Boolean? =
        runCatching { android.provider.Settings.Global.getInt(context.contentResolver, name) != 0 }.getOrNull()

    /**
     * Gives the system REau's state summary for this process (API 30, up to 128 bytes): it comes back in the `ApplicationExitInfo` of this process's death
     * ([com.reau.app.data.ProcessStateSummary], 26/11/2026). A failure is never a throw.
     */
    fun keepSummary(bytes: ByteArray) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) runCatching { activity.setProcessStateSummary(bytes) }
    }

    private fun readNow(): DeviceState {
        val battery = runCatching {
            ContextCompat.registerReceiver(context, null, IntentFilter(Intent.ACTION_BATTERY_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED)
        }.getOrNull()
        val memory = runCatching { ActivityManager.MemoryInfo().also { activity.getMemoryInfo(it) } }.getOrNull()
        val runtime = Runtime.getRuntime()
        val defaultCaps = runCatching { connectivity.getNetworkCapabilities(connectivity.activeNetwork) }.getOrNull()
        val charging = battery?.getIntExtra(BatteryManager.EXTRA_PLUGGED, -1)?.takeIf { it >= 0 }?.let { it != 0 }
        return DeviceState(
            batteryPct = battery?.let { percent(it) },
            charging = charging,
            batteryTempC = battery?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
                ?.takeIf { it != Int.MIN_VALUE }?.let { it / TENTHS },
            batteryMv = battery?.let { PowerReadings.voltageMv(it.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1)) },
            thermal = runCatching { power.currentThermalStatus }.getOrNull(),
            // Not asked in this build (a test of the owner's, 08/11/2026): the headroom query every 5 s seems to be what keeps this phone's dead
            // thermal HAL flooding the system log. The field stays unknown and the line leaves it out; the thermal status above is still read.
            headroom = null,
            appUsedMb = ((runtime.totalMemory() - runtime.freeMemory()) / MB).toInt(),
            appMaxMb = (runtime.maxMemory() / MB).toInt(),
            phoneAvailMb = memory?.let { (it.availMem / MB).toInt() },
            lowMemory = memory?.lowMemory,
            screenOn = runCatching { display.getDisplay(Display.DEFAULT_DISPLAY).state == Display.STATE_ON }.getOrNull(),
            interactive = runCatching { power.isInteractive }.getOrNull(),
            dozing = runCatching { power.isDeviceIdleMode }.getOrNull(),
            powerSave = runCatching { power.isPowerSaveMode }.getOrNull(),
            batteryExempt = runCatching { power.isIgnoringBatteryOptimizations(context.packageName) }.getOrNull(),
            bikeWifi = bikeWifi(context, bikeNetwork()),
            data = when {
                defaultCaps == null -> DeviceState.Data.NONE
                defaultCaps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> DeviceState.Data.WIFI
                defaultCaps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> DeviceState.Data.CELL
                else -> DeviceState.Data.OTHER
            },
            dataValidated = defaultCaps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true,
            currentMa = runCatching {
                PowerReadings.currentMa(batteryManager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW), unplugged = charging == false)
            }.getOrNull(),
            chargeMah = runCatching { PowerReadings.chargeMah(batteryManager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER)) }.getOrNull(),
            cpuPct = runCatching { cpu.offer(Process.getElapsedCpuTime(), SystemClock.elapsedRealtime()) }.getOrNull(),
            lowMemoryAtMb = memory?.let { (it.threshold / MB).toInt() },
            loadAverage = load.read(),
            memAvailableMb = procMemory.availableMb(),
            memPressure = procMemory.pressure(),
        )
    }


    private fun percent(battery: Intent): Int? {
        val level = battery.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = battery.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        return if (level >= 0 && scale > 0) level * PERCENT / scale else null
    }

    companion object {
        /** The bike's Wi-Fi as Android reads it on [network] (held by REau); null when it is not there or not readable. */
        fun bikeWifi(context: Context, network: Network?): DeviceState.BikeWifi? = runCatching {
            network ?: return null
            val connectivity = context.getSystemService(ConnectivityManager::class.java)
            val info = connectivity.getNetworkCapabilities(network)?.transportInfo as? WifiInfo ?: return null
            DeviceState.BikeWifi(dbm = info.rssi, mhz = info.frequency, mbps = info.linkSpeed)
        }.getOrNull()

        private const val TENTHS = 10f
        private const val PERCENT = 100
        private const val MB = 1024L * 1024
    }
}
