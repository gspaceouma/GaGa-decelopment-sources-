package app.gagachat.core.data.repository

import app.gagachat.core.model.Message
import kotlinx.coroutines.flow.StateFlow

/** Transport choices exposed to chat without leaking Android platform types. */
enum class NearbyTransportKind { BLUETOOTH, WIFI_DIRECT }

data class NearbyPeerDevice(
    val id: String,
    val name: String,
    val transport: NearbyTransportKind,
)

data class NearbyPairingQr(
    val value: String,
    val expiresAtEpochMillis: Long,
    val transport: NearbyTransportKind,
)

/** Session state for a locally paired peer. */
sealed interface NearbyTransportSessionState {
    data object Disconnected : NearbyTransportSessionState
    data class Connecting(val peerUserId: String, val conversationId: String) : NearbyTransportSessionState
    data class AwaitingConfirmation(
        val peerUserId: String,
        val conversationId: String,
        val transport: String,
        val sessionFingerprint: String,
    ) : NearbyTransportSessionState
    data class Connected(val peerUserId: String, val conversationId: String, val transport: String) : NearbyTransportSessionState
    data class Failed(val reason: String) : NearbyTransportSessionState
}

/** Optional nearby path for an existing durable pending text message. */
interface NearbyMessageTransport {
    val state: StateFlow<NearbyTransportSessionState>
    val discoveredPeers: StateFlow<List<NearbyPeerDevice>>
    val pairingQr: StateFlow<NearbyPairingQr?>

    suspend fun createPairingQr(
        conversationId: String,
        peerUserId: String,
        transport: NearbyTransportKind,
    ): Result<NearbyPairingQr>
    suspend fun consumePairingQr(
        value: String,
        conversationId: String,
        peerUserId: String,
    ): Result<Unit>
    suspend fun startDiscovery(transport: NearbyTransportKind): Result<Unit>
    suspend fun connectToPeer(deviceId: String): Result<Unit>
    suspend fun stopDiscovery()
    suspend fun confirmPeerIdentity(): Result<Unit>
    suspend fun sendPendingText(message: Message): Result<String>
    suspend fun disconnect()
}
