package com.eventslooped.klyph.gradle

import groovy.json.JsonSlurper
import org.gradle.api.GradleException

/**
 * One device from `devicectl list devices`. [identifier] is the CoreDevice id `devicectl
 * --device` takes, [udid] the hardware id `xcodebuild -destination id=` takes. Every other
 * field is the text `devicectl` gives, or `null` when the list leaves it out: [transport] is
 * `wired` or `localNetwork`, [reality] `physical` or `simulated`, [developerMode] `enabled` or
 * `disabled`.
 */
internal class IosDevice(
    val name: String,
    val identifier: String,
    val udid: String?,
    val pairingState: String?,
    val developerMode: String?,
    val transport: String?,
    val reality: String?,
    val platform: String?,
    val deviceType: String?,
    val marketingName: String?,
    val osVersion: String?,
) {
    /** Returns the device as the tasks print it: `Name (iPhone 17 Pro, iOS 27.2, wired)`. */
    fun describe(): String {
        val details = listOfNotNull(marketingName ?: deviceType, osVersion?.let { "${platform ?: "iOS"} $it" }, transport)
        return if (details.isEmpty()) name else "$name (${details.joinToString()})"
    }

    override fun toString(): String = "IosDevice($name, $identifier, udid=$udid, $pairingState, $transport, $reality, $deviceType)"
}

/** Which device a phone task builds for, or why none could be chosen. */
internal sealed interface DeviceChoice {
    /** The [device] chosen, with [notes] for the console about devices it was chosen over. */
    class Chosen(val device: IosDevice, val notes: List<String> = emptyList()) : DeviceChoice {
        override fun toString(): String = "Chosen($device, $notes)"
    }

    class Failed(val message: String) : DeviceChoice {
        override fun toString(): String = "Failed($message)"
    }
}

/**
 * Reads the device list `xcrun devicectl list devices --json-output <file>` writes and picks the
 * phone a build is for. Xcode 27 moved every field into a `properties` dictionary and marked the
 * three older ones, `hardwareProperties`, `deviceProperties` and `connectionProperties`,
 * deprecated, so each field is read from `properties` first and from the older place second.
 */
internal object IosDevices {
    /** The Gradle property that picks a device by name, UDID or CoreDevice identifier. */
    const val DEVICE_PROPERTY: String = "klyph.ios.device"

    /**
     * Returns the devices in the JSON [text] of a `devicectl` device list.
     *
     * @throws GradleException if [text] is not such a list.
     */
    fun parse(text: String): List<IosDevice> {
        val root = try {
            JsonSlurper().parseText(text)
        } catch (e: groovy.json.JsonException) {
            throw GradleException("The device list from devicectl is not JSON: ${e.message}", e)
        }
        val devices = (root as? Map<*, *>)?.path("result", "devices") as? List<*>
            ?: throw GradleException("The device list from devicectl has no result.devices array.")
        return devices.filterIsInstance<Map<*, *>>().mapNotNull { device(it) }
    }

    private fun device(json: Map<*, *>): IosDevice? {
        val identifier = json["identifier"] as? String ?: return null
        fun read(new: List<String>, old: List<String>): Any? =
            json.path("properties", *new.toTypedArray()) ?: json.path(*old.toTypedArray())
        fun text(new: List<String>, old: List<String>): String? = read(new, old)?.let { textOf(it) }
        return IosDevice(
            name = text(listOf("state", "name"), listOf("deviceProperties", "name")) ?: identifier,
            identifier = identifier,
            udid = text(listOf("hardware", "udid"), listOf("hardwareProperties", "udid")),
            pairingState = text(listOf("connection", "pairingState"), listOf("connectionProperties", "pairingState")),
            developerMode = text(listOf("state", "developerModeStatus"), listOf("deviceProperties", "developerModeStatus")),
            transport = text(listOf("connection", "transportType"), listOf("connectionProperties", "transportType")),
            reality = text(listOf("hardware", "reality"), listOf("hardwareProperties", "reality")),
            platform = text(listOf("hardware", "platform"), listOf("hardwareProperties", "platform")),
            deviceType = text(listOf("hardware", "deviceType"), listOf("hardwareProperties", "deviceType")),
            marketingName = text(listOf("hardware", "marketingName"), listOf("hardwareProperties", "marketingName")),
            osVersion = text(listOf("software", "osVersionNumber"), listOf("deviceProperties", "osVersionNumber")),
        )
    }

    /**
     * Returns a field's text: a string as it is, a version as its `stringValue`, and a state
     * written as a dictionary of one key, as `{"enabled": {"mode": 1}}`, as that key.
     */
    private fun textOf(value: Any): String? = when (value) {
        is String -> value
        is Number, is Boolean -> value.toString()
        is Map<*, *> -> (value["stringValue"] as? String) ?: value.keys.singleOrNull()?.toString()
        else -> null
    }

    private fun Map<*, *>.path(vararg keys: String): Any? {
        var value: Any? = this
        for (key in keys) value = (value as? Map<*, *>)?.get(key) ?: return null
        return value
    }

    /** Returns whether [device] is a phone or tablet a build can go to: a real iPhone or iPad. */
    fun isPhysicalPhone(device: IosDevice): Boolean =
        device.reality == "physical" && device.platform == "iOS" && (device.deviceType == "iPhone" || device.deviceType == "iPad")

    /** Ranks how a device is reached: a cable before the network, anything else last. */
    private fun rank(device: IosDevice): Int = when (device.transport) {
        "wired" -> 0
        "localNetwork" -> 1
        else -> 2
    }

    /**
     * Returns the device a phone build is for. With [wanted], the value of
     * `-Pklyph.ios.device`, it is the device of that name (case ignored), UDID or identifier.
     * Without it, it is the paired iPhone or iPad, one on a cable before one on the network;
     * two equally good candidates are a failure that lists them. A chosen device whose
     * Developer Mode is off is a failure that says where to turn it on.
     *
     * Whether a paired phone can be reached now is not judged: both recordings of a reachable
     * phone, on the cable and on Wi-Fi, show `tunnelState` `disconnected`, and the offline case
     * waits for a recording of a paired phone that is switched off or out of range.
     */
    fun choose(devices: List<IosDevice>, wanted: String?): DeviceChoice {
        val phones = devices.filter { isPhysicalPhone(it) }
        val pick = wanted?.trim()?.takeIf { it.isNotEmpty() }
        val choice = if (pick != null) pick(phones, pick) else best(phones)
        return if (choice is DeviceChoice.Chosen && choice.device.developerMode == "disabled") {
            DeviceChoice.Failed(developerModeOff(choice.device))
        } else {
            choice
        }
    }

    private fun pick(phones: List<IosDevice>, pick: String): DeviceChoice {
        val match = phones.filter { device ->
            listOfNotNull(device.name, device.udid, device.identifier).any { it.equals(pick, ignoreCase = true) }
        }
        val known = if (phones.isEmpty()) {
            "devicectl lists none; plug the phone in with a cable and unlock it."
        } else {
            "These are known: ${list(phones)}."
        }
        return when {
            match.isEmpty() -> DeviceChoice.Failed("No iPhone or iPad matches -P$DEVICE_PROPERTY=$pick. $known")
            match.size > 1 -> DeviceChoice.Failed(
                "Several devices match -P$DEVICE_PROPERTY=$pick: ${list(match)}. Pass the UDID of one instead.",
            )
            match[0].pairingState != "paired" -> DeviceChoice.Failed(notPaired(match[0]))
            else -> DeviceChoice.Chosen(match[0])
        }
    }

    private fun best(phones: List<IosDevice>): DeviceChoice {
        val paired = phones.filter { it.pairingState == "paired" }
        val rank = paired.minOfOrNull { rank(it) }
        val candidates = paired.filter { rank(it) == rank }
        return when {
            phones.isEmpty() -> DeviceChoice.Failed(
                "No iPhone or iPad is connected. " +
                    "Plug the phone into this Mac with a cable, unlock it and tap Trust, then run the task again.",
            )
            paired.isEmpty() -> DeviceChoice.Failed(notPaired(phones.first()))
            candidates.size > 1 -> DeviceChoice.Failed(
                "Several iPhones or iPads are equally close: ${list(candidates)}. Pick one with -P$DEVICE_PROPERTY=<name or UDID>.",
            )
            else -> DeviceChoice.Chosen(
                candidates.single(),
                phones.filter { it.pairingState != "paired" }.map { "Left out ${it.describe()}: it is not paired with this Mac." },
            )
        }
    }

    private fun list(devices: List<IosDevice>): String = devices.joinToString("; ") { "${it.describe()}, UDID ${it.udid ?: "unknown"}" }
}

private fun developerModeOff(device: IosDevice): String =
    "${device.describe()} has Developer Mode off, so it runs no app built here. " +
        "Turn it on in the phone's Settings, Privacy & Security, Developer Mode; the phone restarts, then run the task again."

private fun notPaired(device: IosDevice): String =
    "${device.describe()} is not paired with this Mac. " +
        "Connect it with a cable, unlock it and tap Trust, or pair it in Xcode under Window > Devices and Simulators."
