package com.eventslooped.klyph.gradle

import org.gradle.api.GradleException
import java.io.File
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs

/**
 * Reads device lists recorded with Xcode 27.1 (`devices-xcode27-*.json`, every identifier and
 * name replaced by a made-up one) and hand-made lists for the cases no recording has.
 */
class IosDevicesTest {
    private fun fixture(name: String): String = File("src/test/resources/ios/$name").readText()

    /** Returns a device list of [devices], each a JSON object. */
    private fun list(vararg devices: String): String = """{"info": {"outcome": "success"}, "result": {"devices": [${devices.joinToString()}]}}"""

    /** Returns a device in Xcode 27's form, with the `properties` dictionary only. */
    private fun phone(
        name: String,
        udid: String,
        transport: String = "wired",
        pairing: String = "paired",
        type: String = "iPhone",
        reality: String = "physical",
    ): String =
        """
        {"identifier": "ID-$udid", "properties": {
          "connection": {"pairingState": "$pairing", "transportType": "$transport"},
          "hardware": {"deviceType": "$type", "marketingName": "$type 17", "platform": "iOS", "reality": "$reality", "udid": "$udid"},
          "software": {"osVersionNumber": {"components": [27, 2, 0], "stringValue": "27.2"}},
          "state": {"developerModeStatus": {"enabled": {"mode": 1}}, "name": "$name"}
        }}
        """.trimIndent()

    @Test
    fun recordedListOverTheNetwork() {
        val devices = IosDevices.parse(fixture("devices-xcode27-network.json"))
        assertEquals(5, devices.size)
        val phone = devices.first()
        assertEquals("Test iPhone", phone.name)
        assertEquals("11110001-0000-4000-8000-000000000001", phone.identifier)
        assertEquals("00008006-0000000000001006", phone.udid)
        assertEquals("paired", phone.pairingState)
        assertEquals("enabled", phone.developerMode)
        assertEquals("localNetwork", phone.transport)
        assertEquals("physical", phone.reality)
        assertEquals("iOS", phone.platform)
        assertEquals("iPhone", phone.deviceType)
        assertEquals("iPhone 17 Pro", phone.marketingName)
        assertEquals("27.2.1", phone.osVersion)
        assertEquals(listOf("physical", "physical", "simulated", "simulated", "simulated"), devices.map { it.reality })
        assertEquals("watchOS", devices[1].platform)

        val chosen = assertIs<DeviceChoice.Chosen>(IosDevices.choose(devices, wanted = null))
        assertEquals("Test iPhone", chosen.device.name)
        assertEquals("Test iPhone (iPhone 17 Pro, iOS 27.2.1, localNetwork)", chosen.device.describe())
    }

    @Test
    fun recordedListOnTheCable() {
        val devices = IosDevices.parse(fixture("devices-xcode27-wired.json"))
        val chosen = assertIs<DeviceChoice.Chosen>(IosDevices.choose(devices, wanted = null))
        assertEquals("wired", chosen.device.transport)
        // The watch and the simulators are never candidates, even by name.
        val watch = IosDevices.choose(devices, wanted = "Test Watch")
        assertContains(assertIs<DeviceChoice.Failed>(watch).message, "No iPhone or iPad matches -Pklyph.ios.device=Test Watch.")
    }

    @Test
    fun deprecatedDictionariesAreTheFallback() {
        val old =
            """
            {"identifier": "ID-OLD", "hardwareProperties": {"deviceType": "iPad", "marketingName": "iPad Air", "platform": "iOS", "reality": "physical", "udid": "UDID-OLD"},
             "deviceProperties": {"developerModeStatus": "enabled", "name": "Old iPad", "osVersionNumber": "26.1"},
             "connectionProperties": {"pairingState": "paired", "transportType": "wired"}}
            """.trimIndent()
        val device = IosDevices.parse(list(old)).single()
        assertEquals("Old iPad", device.name)
        assertEquals("UDID-OLD", device.udid)
        assertEquals("enabled", device.developerMode)
        assertEquals("26.1", device.osVersion)
        assertEquals("wired", device.transport)
        assertEquals("Old iPad", assertIs<DeviceChoice.Chosen>(IosDevices.choose(listOf(device), null)).device.name)
    }

    @Test
    fun propertiesWinOverTheDeprecatedDictionaries() {
        val both =
            """
            {"identifier": "ID-1", "properties": {"state": {"name": "New Name"}, "connection": {"transportType": "wired"}},
             "deviceProperties": {"name": "Old Name"}, "connectionProperties": {"transportType": "localNetwork"}}
            """.trimIndent()
        val device = IosDevices.parse(list(both)).single()
        assertEquals("New Name", device.name)
        assertEquals("wired", device.transport)
    }

    @Test
    fun noPhone() {
        val choice = IosDevices.choose(IosDevices.parse(list(phone("Sim", "S1", reality = "simulated"))), null)
        assertEquals(
            "No iPhone or iPad is connected. Plug the phone into this Mac with a cable, unlock it and tap Trust, then run the task again.",
            assertIs<DeviceChoice.Failed>(choice).message,
        )
        assertIs<DeviceChoice.Failed>(IosDevices.choose(IosDevices.parse(list()), null))
    }

    @Test
    fun unpairedPhone() {
        val choice = IosDevices.choose(IosDevices.parse(list(phone("Kid's iPhone", "U1", pairing = "unpaired"))), null)
        val message = assertIs<DeviceChoice.Failed>(choice).message
        assertContains(message, "Kid's iPhone (iPhone 17, iOS 27.2, wired) is not paired with this Mac.")
    }

    @Test
    fun wiredBeatsNetwork() {
        val devices = IosDevices.parse(list(phone("Far", "F1", transport = "localNetwork"), phone("Near", "N1", transport = "wired")))
        assertEquals("Near", assertIs<DeviceChoice.Chosen>(IosDevices.choose(devices, null)).device.name)
    }

    @Test
    fun twoEquallyGoodPhonesStopAndListThemselves() {
        val devices = IosDevices.parse(list(phone("Mine", "M1"), phone("Yours", "Y1", type = "iPad")))
        val message = assertIs<DeviceChoice.Failed>(IosDevices.choose(devices, null)).message
        assertEquals(
            "Several iPhones or iPads are equally close: " +
                "Mine (iPhone 17, iOS 27.2, wired), UDID M1; Yours (iPad 17, iOS 27.2, wired), UDID Y1. " +
                "Pick one with -Pklyph.ios.device=<name or UDID>.",
            message,
        )
    }

    @Test
    fun devicePropertyPicksByNameUdidOrIdentifier() {
        val devices = IosDevices.parse(list(phone("Mine", "M1"), phone("Yours", "Y1")))
        assertEquals("Yours", assertIs<DeviceChoice.Chosen>(IosDevices.choose(devices, "yours")).device.name)
        assertEquals("Yours", assertIs<DeviceChoice.Chosen>(IosDevices.choose(devices, " Y1 ")).device.name)
        assertEquals("Mine", assertIs<DeviceChoice.Chosen>(IosDevices.choose(devices, "ID-M1")).device.name)
        val missing = assertIs<DeviceChoice.Failed>(IosDevices.choose(devices, "Nobody")).message
        assertContains(missing, "No iPhone or iPad matches -Pklyph.ios.device=Nobody. These are known: Mine")
        val twins = IosDevices.parse(list(phone("Same", "A1"), phone("same", "B1")))
        assertContains(assertIs<DeviceChoice.Failed>(IosDevices.choose(twins, "SAME")).message, "Pass the UDID of one instead.")
    }

    @Test
    fun aListThatIsNotOneFails() {
        assertFailsWith<GradleException> { IosDevices.parse("not json") }
        assertFailsWith<GradleException> { IosDevices.parse("""{"result": {}}""") }
    }

    @Test
    fun developerModeOffStopsWithWhereToTurnItOn() {
        // The wired recording with the phone's Developer Mode switched to disabled.
        val devices = IosDevices.parse(fixture("devices-developer-mode-off.json"))
        assertEquals("disabled", devices.first().developerMode)
        for (wanted in listOf(null, "Test iPhone")) {
            val failed = assertIs<DeviceChoice.Failed>(IosDevices.choose(devices, wanted))
            assertEquals(
                "Test iPhone (iPhone 17 Pro, iOS 27.2.1, wired) has Developer Mode off, so it runs no app built here. " +
                    "Turn it on in the phone's Settings, Privacy & Security, Developer Mode; the phone restarts, then run the task again.",
                failed.message,
            )
        }
    }

    @Test
    fun anUnpairedPhoneOnTheCableIsLeftOutForAPairedOneOnWiFi() {
        val devices = IosDevices.parse(fixture("devices-unpaired-wired-paired-network.json"))
        val chosen = assertIs<DeviceChoice.Chosen>(IosDevices.choose(devices, wanted = null))
        assertEquals("Test iPhone", chosen.device.name)
        assertEquals("localNetwork", chosen.device.transport)
        assertEquals(listOf("Left out Spare iPhone (iPhone 17 Pro, iOS 27.2.1, wired): it is not paired with this Mac."), chosen.notes)
    }

    @Test
    fun aChoiceWithNothingLeftOutHasNoNotes() {
        val chosen = assertIs<DeviceChoice.Chosen>(IosDevices.choose(IosDevices.parse(fixture("devices-xcode27-wired.json")), null))
        assertEquals(emptyList(), chosen.notes)
    }

    @Test
    fun aPairedWatchWithDeveloperModeOffDoesNotStopThePhoneBuild() {
        // Recorded on Xcode 27.1 with the phone reached over the network (transportType
        // localNetwork): the phone, a paired watch with Developer Mode off and simulators, every
        // one with tunnelState disconnected although the phone was reachable.
        val devices = IosDevices.parse(fixture("devices-phone-and-watch.json"))
        assertEquals(listOf("Test iPhone", "Test Watch", "iPhone 17"), devices.map { it.name })
        val chosen = assertIs<DeviceChoice.Chosen>(IosDevices.choose(devices, wanted = null))
        assertEquals("Test iPhone", chosen.device.name)
        assertEquals(emptyList(), chosen.notes)
    }
}
