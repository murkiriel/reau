package com.reau.app

import android.os.Build
import androidx.test.platform.app.InstrumentationRegistry

/** Which kind of device the instrumented tests are running on, for the few that depend on the emulator image's own setup and for the ones that change the system. */
object TestDevice {
    /** True on an Android emulator (the images carry a stub of Android Auto and a Wi-Fi called "AndroidWifi"). See [DeviceKind.looksLikeEmulator] for how it is told. */
    val isEmulator: Boolean
        get() = DeviceKind.looksLikeEmulator(Build.FINGERPRINT, Build.HARDWARE, Build.PRODUCT, Build.MODEL, Build.MANUFACTURER)

    /** True on an emulator, or when the run was started with `-e allowDeviceChanges true`: the tests that change the phone's system may run. */
    val mayChangeTheSystem: Boolean
        get() = DeviceKind.mayChangeTheSystem(isEmulator, InstrumentationRegistry.getArguments().getString(DeviceKind.ALLOW_ARGUMENT))
}
