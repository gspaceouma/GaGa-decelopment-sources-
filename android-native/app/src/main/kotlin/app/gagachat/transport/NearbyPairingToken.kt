package app.gagachat.transport

import java.security.SecureRandom
import java.util.Base64
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json

/** High-entropy one-session pairing material suitable for a QR payload. */
object NearbyPairingToken {
    const val SECRET_BYTES = 32
    private const val MAX_PAIRING_TTL_MS = 5 * 60_000L
    private val json = Json { encodeDefaults = true; ignoreUnknownKeys = false }

    @Serializable
    data class Payload(
        val version: Int = 1,
        val hostUserId: String,
        val intendedPeerUserId: String,
        val conversationId: String,
        val transport: String = "BLUETOOTH",
        val secret: String,
        val issuedAtEpochMillis: Long,
        val expiresAtEpochMillis: Long,
    )

    data class DecodedPayload(val payload: Payload, val pairingSecret: ByteArray)

    fun generate(random: SecureRandom = SecureRandom()): ByteArray =
        ByteArray(SECRET_BYTES).also(random::nextBytes)

    fun encodeForQr(secret: ByteArray): String {
        require(secret.size == SECRET_BYTES) { "Pairing token must be exactly 256 bits." }
        return Base64.getUrlEncoder().withoutPadding().encodeToString(secret)
    }

    fun decodeQrValue(value: String): ByteArray {
        require(value.length in 40..48) { "Invalid nearby pairing QR value." }
        val decoded = Base64.getUrlDecoder().decode(value)
        require(decoded.size == SECRET_BYTES) { "Nearby pairing QR must contain exactly 256 bits." }
        return decoded
    }

    /** Builds a short-lived QR payload bound to one GaGa peer and conversation. */
    fun createPayload(
        hostUserId: String,
        intendedPeerUserId: String,
        conversationId: String,
        nowEpochMillis: Long = System.currentTimeMillis(),
        ttlMillis: Long = 120_000L,
        transport: String = "BLUETOOTH",
        random: SecureRandom = SecureRandom(),
    ): Pair<Payload, ByteArray> {
        require(hostUserId.isNotBlank() && intendedPeerUserId.isNotBlank() && hostUserId != intendedPeerUserId)
        require(conversationId.isNotBlank())
        require(ttlMillis in 10_000L..MAX_PAIRING_TTL_MS)
        require(nowEpochMillis > 0L && nowEpochMillis <= Long.MAX_VALUE - ttlMillis)
        val secret = generate(random)
        val payload = Payload(
            hostUserId = hostUserId,
            intendedPeerUserId = intendedPeerUserId,
            conversationId = conversationId,
            transport = transport,
            secret = encodeForQr(secret),
            issuedAtEpochMillis = nowEpochMillis,
            expiresAtEpochMillis = nowEpochMillis + ttlMillis,
        )
        return payload to secret
    }

    fun encodePayload(payload: Payload): String = Base64.getUrlEncoder().withoutPadding()
        .encodeToString(json.encodeToString(payload).toByteArray(Charsets.UTF_8))

    fun decodePayload(
        encoded: String,
        expectedLocalUserId: String,
        expectedPeerUserId: String,
        expectedConversationId: String,
        nowEpochMillis: Long = System.currentTimeMillis(),
    ): DecodedPayload {
        require(encoded.length in 100..4096) { "Invalid nearby pairing QR payload." }
        val payload = json.decodeFromString<Payload>(Base64.getUrlDecoder().decode(encoded).toString(Charsets.UTF_8))
        require(payload.version == 1) { "Unsupported nearby pairing QR version." }
        require(payload.hostUserId == expectedPeerUserId && payload.intendedPeerUserId == expectedLocalUserId) {
            "This pairing QR is not addressed to the selected GaGa contact."
        }
        require(payload.conversationId == expectedConversationId) { "This QR belongs to a different conversation." }
        require(payload.transport in setOf("BLUETOOTH", "WIFI_DIRECT")) { "Unsupported nearby transport in QR." }
        require(payload.issuedAtEpochMillis > 0L && payload.expiresAtEpochMillis > payload.issuedAtEpochMillis)
        require(payload.expiresAtEpochMillis - payload.issuedAtEpochMillis <= MAX_PAIRING_TTL_MS)
        require(nowEpochMillis >= payload.issuedAtEpochMillis && nowEpochMillis < payload.expiresAtEpochMillis) {
            "Nearby pairing QR has expired or is not yet valid."
        }
        return DecodedPayload(payload, decodeQrValue(payload.secret))
    }
}
