package com.reau.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which devices are an emulator (where the tests that change the system may run) and when a phone may be changed anyway. */
class DeviceKindTest {
    private fun emulator(fingerprint: String = "", hardware: String = "", product: String = "", model: String = "", manufacturer: String = "") =
        DeviceKind.looksLikeEmulator(fingerprint, hardware, product, model, manufacturer)

    @Test
    fun `the emulator images of today are told by their hardware, product or fingerprint`() {
        assertTrue(emulator(hardware = "ranchu"))
        assertTrue(emulator(hardware = "goldfish"))
        assertTrue(emulator(hardware = "RANCHU"))
        assertTrue(emulator(product = "sdk_gphone64_x86_64"))
        assertTrue(emulator(fingerprint = "google/sdk_gphone64_x86_64/emu64xa:14/UE1A.230829.036/11228894:userdebug/dev-keys"))
        assertTrue(emulator(product = "sdk_atd_x86_64", hardware = "ranchu"))
        assertTrue(emulator(product = "emulator_x86_64"))
        assertTrue(emulator(model = "Android SDK built for x86"))
        assertTrue(emulator(model = "sdk_gphone64_x86_64"))
    }

    @Test
    fun `the old emulators and the ones of other makers`() {
        assertTrue(emulator(fingerprint = "generic/sdk/generic:4.1.2/MASTER/495685:eng/test-keys"))
        assertTrue(emulator(fingerprint = "Generic_x86/whatever"))
        assertTrue(emulator(hardware = "vbox86"))
        assertTrue(emulator(manufacturer = "Genymotion"))
        assertTrue(emulator(product = "vbox86p"))
    }

    @Test
    fun `a real phone is not an emulator, and a generic system image on one stays a phone`() {
        assertFalse(emulator(fingerprint = "acme/phone_x/phone_x:14/AP2A.240905.003/1234567:userdebug/dev-keys", hardware = "qcom", product = "phone_x", model = "Phone X"))
        // A generic system image (GSI) on a real phone says "generic" in the middle of its fingerprint, but its hardware is the phone's.
        assertFalse(emulator(fingerprint = "google/gsi_gms_arm64/generic_arm64:14/UP1A/123:userdebug/dev-keys", hardware = "mt6893", product = "gsi_gms_arm64", model = "Phone X"))
        assertFalse(emulator())
        assertFalse(DeviceKind.looksLikeEmulator(null, null, null, null))
    }

    @Test
    fun `a phone may be changed only when the run says so, an emulator always`() {
        assertTrue(DeviceKind.mayChangeTheSystem(emulator = true, allowArgument = null))
        assertFalse(DeviceKind.mayChangeTheSystem(emulator = false, allowArgument = null))
        assertFalse(DeviceKind.mayChangeTheSystem(emulator = false, allowArgument = "false"))
        assertFalse(DeviceKind.mayChangeTheSystem(emulator = false, allowArgument = ""))
        assertFalse(DeviceKind.mayChangeTheSystem(emulator = false, allowArgument = "yes"))
        assertTrue(DeviceKind.mayChangeTheSystem(emulator = false, allowArgument = "true"))
        assertTrue(DeviceKind.mayChangeTheSystem(emulator = false, allowArgument = " TRUE "))
    }

    @Test
    fun `the argument is the one the docs name`() {
        assertEquals("allowDeviceChanges", DeviceKind.ALLOW_ARGUMENT)
    }
}
