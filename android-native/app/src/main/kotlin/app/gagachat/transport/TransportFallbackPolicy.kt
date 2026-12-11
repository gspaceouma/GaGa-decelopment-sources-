package app.gagachat.transport

/** Available delivery paths. SIM actions are always user-confirmed intents. */
enum class TransportPath { INTERNET, WIFI_DIRECT, BLUETOOTH, SIM_SMS, SIM_CALL, UNAVAILABLE }

data class TransportAvailability(
    val internetValidated: Boolean,
    val wifiDirectSupported: Boolean,
    val bluetoothEnabled: Boolean,
    val pairedNearbyPeerAvailable: Boolean = false,
)

data class TransportDecision(
    val path: TransportPath,
    val requiresUserAction: Boolean,
    val reason: String,
)

/** Deterministic transport priority and explicit SIM fallback policy. */
object TransportFallbackPolicy {
    fun choose(availability: TransportAvailability): TransportDecision = when {
        availability.internetValidated -> TransportDecision(
            TransportPath.INTERNET, false, "Validated internet connection is available.",
        )
        availability.pairedNearbyPeerAvailable && availability.wifiDirectSupported -> TransportDecision(
            TransportPath.WIFI_DIRECT, true, "Internet is unavailable; confirm a nearby Wi-Fi Direct peer.",
        )
        availability.pairedNearbyPeerAvailable && availability.bluetoothEnabled -> TransportDecision(
            TransportPath.BLUETOOTH, true, "Internet is unavailable; confirm a nearby Bluetooth peer.",
        )
        else -> TransportDecision(
            TransportPath.UNAVAILABLE, true,
            "No validated internet or authenticated nearby peer is available. SMS can be offered as a separate user action.",
        )
    }

    fun selectSmsFallback() = TransportDecision(
        TransportPath.SIM_SMS, true, "Confirm the recipient and send in the system SMS app.",
    )

    fun selectCallFallback() = TransportDecision(
        TransportPath.SIM_CALL, true, "Confirm the number and place the call in the system dialer.",
    )
}
