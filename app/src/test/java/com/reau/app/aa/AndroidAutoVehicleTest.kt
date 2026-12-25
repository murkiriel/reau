package com.reau.app.aa

import com.google.protobuf.CodedInputStream
import com.google.protobuf.WireFormat
import com.reau.app.data.KeystoreBackedPrefsTest
import com.reau.app.service.LiveTuning
import com.reau.app.settings.REauSettings
import com.reau.app.settings.SettingsInUse
import com.reau.app.settings.SettingsStore
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * "Como o REau se apresenta ao Android Auto" (the owner's request of 25/12/2026): "Moto", the default, or "Carro" ([AaConfig.vehicle]). With "Moto" the bytes are the ones [REauIdentityTest] and
 * [GoogleMotorcycleAnnouncementTest] hold; with "Carro" only the vehicle type (1) and the vehicle id (one of its own for each identity, never announced before) change.
 */
class AndroidAutoVehicleTest {
    /** A field of the wire: its number and its value, text or number. */
    private fun fields(bytes: ByteArray): List<Pair<Int, Any>> {
        val input = CodedInputStream.newInstance(bytes)
        val out = mutableListOf<Pair<Int, Any>>()
        while (!input.isAtEnd) {
            val tag = input.readTag()
            val number = WireFormat.getTagFieldNumber(tag)
            out += number to if (WireFormat.getTagWireType(tag) == WireFormat.WIRETYPE_VARINT) input.readInt64() else input.readByteArray().toList()
        }
        return out
    }

    private fun top(config: AaConfig) = fields(ServiceDiscoveryResponse(config).data.let { it.copyOfRange(HEADER, it.size) })

    @Suppress("UNCHECKED_CAST")
    private fun info(config: AaConfig) = fields((top(config).single { it.first == HEADUNIT_INFO }.second as List<Byte>).toByteArray())

    private fun text(value: Any) = String((value as List<*>).map { it as Byte }.toByteArray(), Charsets.UTF_8)

    private val everything = AaConfig(navigation = true, audio = true, media = true, phone = true, touch = true, density = 240)
    private val configs = listOf(AaConfig(), everything, AaConfig(video = AaVideoSize.PORTRAIT_720X1280, navigation = true))

    @Test
    fun `a car is told as vehicle type 1 under an id of its own for each identity, and nothing else of the announcement changes`() {
        for (base in configs) for ((google, id) in listOf(false to "reau-car-1", true to "reau-dhu-car-1")) {
            val moto = base.copy(googleHeadUnit = google)
            val car = moto.copy(vehicle = AaVehicle.CAR)
            assertEquals(id, text(info(car)[3].second))
            assertEquals(id, text(top(car).single { it.first == TOP_VEHICLE_ID }.second))
            assertEquals(9 to 1L, info(car)[8])
            assertEquals(9 to 3L, info(moto)[8])
            val changed = info(moto).indices.filter { info(moto)[it] != info(car)[it] }.map { info(moto)[it].first }
            assertEquals("in the head unit info only the id and the type change", listOf(4, 9), changed)
            assertEquals(info(moto).size, info(car).size)
            val rest = { c: AaConfig -> top(c).filterNot { it.first == TOP_VEHICLE_ID || it.first == HEADUNIT_INFO } }
            assertEquals("the top level and the services are the motorcycle's", rest(moto), rest(car))
        }
    }

    @Test
    fun `the car's ids are none of the ones ever announced, and back to Moto is the motorcycle's bytes again`() {
        val announcedBefore = setOf("reau", "reau-moto-1", "reau-dhu-1", "reau-dhu-moto-1")
        val cars = listOf(ServiceDiscoveryResponse.VEHICLE_ID_CAR, ServiceDiscoveryResponse.VEHICLE_ID_DHU_CAR)
        assertEquals(2, cars.toSet().size)
        assertTrue(cars.none { it in announcedBefore })
        for (google in listOf(false, true)) {
            val moto = AaConfig(googleHeadUnit = google)
            val back = moto.copy(vehicle = AaVehicle.CAR).copy(vehicle = AaVehicle.MOTORCYCLE)
            assertEquals(ServiceDiscoveryResponse(moto).data.toList(), ServiceDiscoveryResponse(back).data.toList())
        }
    }

    @Test
    fun `the ride log says the kind announced`() {
        val car = AaConfig(vehicle = AaVehicle.CAR)
        assertEquals("Service Discovery Response: head unit announced as a CAR (vehicle_type 1, vehicle_id reau-car-1)", DiscoveryLog.announcedLine(car))
        assertEquals("Service Discovery Response: head unit announced as a MOTORCYCLE (vehicle_type 3, vehicle_id reau-moto-1)", DiscoveryLog.announcedLine(AaConfig()))
        assertTrue("vehicle_id reau-dhu-car-1" in DiscoveryLog.identityLine(car.copy(googleHeadUnit = true)))
        assertTrue("aaVehicle=CAR" in SettingsInUse.line(REauSettings(aaVehicle = AaVehicle.CAR)))
    }

    @Test
    fun `every build starts as a motorcycle, also a phone that kept the switch of 0-4-1, and the choice is stored under a new key`() {
        assertEquals(AaVehicle.MOTORCYCLE, AaConfig().vehicle)
        for (debug in listOf(true, false)) assertEquals(AaVehicle.MOTORCYCLE, REauSettings.defaultsOf(debugBuild = debug).aaVehicle)
        for (old in listOf(true, false)) {
            val prefs = KeystoreBackedPrefsTest.FakePrefs().also { it.edit().putBoolean("announce_motorcycle", old).apply() }
            assertEquals("announce_motorcycle=$old is not read", AaVehicle.MOTORCYCLE, SettingsStore(prefs).load().aaVehicle)
        }
        val unknown = KeystoreBackedPrefsTest.FakePrefs().also { it.edit().putString("android_auto_vehicle", "TRUCK").apply() }
        assertEquals(AaVehicle.MOTORCYCLE, SettingsStore(unknown).load().aaVehicle)
        val prefs = KeystoreBackedPrefsTest.FakePrefs()
        SettingsStore(prefs).save(REauSettings(aaVehicle = AaVehicle.CAR))
        assertEquals("CAR", prefs.map["android_auto_vehicle"])
        assertEquals(AaVehicle.CAR, SettingsStore(prefs).load().aaVehicle)
        assertEquals(AaVehicle.CAR, SettingsStore(prefs).load().aaConfig.vehicle)
    }

    @Test
    fun `it counts from the next time the rider turns on - a running projection is not told, and its new sessions keep the kind it began with`() {
        val car = REauSettings(aaVehicle = AaVehicle.CAR)
        assertEquals(emptySet<LiveTuning.Step>(), LiveTuning.steps(REauSettings(), car))
        assertFalse(LiveTuning.reachesProjection(REauSettings(), car))
        assertEquals(AaVehicle.MOTORCYCLE, LiveTuning.sessionConfig(AaConfig(), car).vehicle)
        assertEquals(AaVehicle.CAR, LiveTuning.sessionConfig(AaConfig(vehicle = AaVehicle.CAR), REauSettings()).vehicle)
    }

    @Test
    fun `the row says each choice's consequence, has no now chip and writes the field`() {
        val row = File("src/main/java/com/reau/app/ui/AaVehicleChoice.kt").readText().substringAfter("internal fun AaVehicleChoice(").substringBefore("\n}\n")
        assertTrue(row, "change(s.copy(aaVehicle = AaVehicle.entries[it]))" in row)
        assertTrue(row, "AaVehicle.entries.indexOf(s.aaVehicle)" in row)
        assertTrue(row, "val car = s.aaVehicle == AaVehicle.CAR" in row)
        assertTrue(row, "stringResource(if (car) R.string.aa_vehicle_car_sub else R.string.aa_vehicle_moto_sub)" in row)
        assertTrue(row, "stringResource(R.string.aa_vehicle_info)" in row)
        assertFalse(row, "now = true" in row)
        val section = File("src/main/java/com/reau/app/ui/AdvancedSection.kt").readText()
        assertTrue(section, "ModeRow(Advanced.VEHICLE, Serves.BOTH) { AaVehicleChoice(s, change) }," in section)
    }

    private companion object {
        /** The message's channel, flags, length and type (AapMessage.HEADER_SIZE + MsgType.SIZE). */
        const val HEADER = 6
        const val TOP_VEHICLE_ID = 5
        const val HEADUNIT_INFO = 17
    }
}
