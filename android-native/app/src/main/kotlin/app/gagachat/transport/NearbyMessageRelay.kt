package app.gagachat.transport

import app.gagachat.core.data.repository.MessageRepository
import app.gagachat.core.model.Message
import app.gagachat.core.model.MessageStatus
import app.gagachat.core.model.MessageType
import app.gagachat.core.common.result.AppResult
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import java.util.UUID

/** Only direct, text-only messages are supported by this first nearby relay protocol. */
@Serializable
data class NearbyMessageEnvelope(
    val protocolVersion: Int = 1,
    val clientMessageId: String,
    val conversationId: String,
    val senderUserId: String,
    val recipientUserId: String,
    val sentAtEpochMillis: Long,
    val contentType: String = "text/plain",
    val text: String,
)

/**
 * Adds GaGa message identity and recipient validation on top of NearbySecureChannel.
 * The caller must persist received IDs and route accepted messages into the normal
 * local message store; this relay intentionally does not bypass MessageRepository.
 */
class NearbyMessageRelay(
    private val channel: NearbySecureChannel,
    private val localUserId: String,
    private val pairedPeerUserId: String,
    private val isConversationAllowed: (String) -> Boolean,
    private val json: Json = Json { ignoreUnknownKeys = false; encodeDefaults = true },
) {
    init {
        require(localUserId.isNotBlank() && pairedPeerUserId.isNotBlank())
        require(localUserId != pairedPeerUserId)
    }

    fun sendText(conversationId: String, text: String, nowEpochMillis: Long = System.currentTimeMillis()): NearbyMessageEnvelope {
        require(conversationId.isNotBlank() && isConversationAllowed(conversationId)) { "This peer is not authorized for the selected conversation." }
        require(text.isNotBlank() && text.length <= MAX_TEXT_CHARS)
        val envelope = NearbyMessageEnvelope(
            clientMessageId = UUID.randomUUID().toString(),
            conversationId = conversationId,
            senderUserId = localUserId,
            recipientUserId = pairedPeerUserId,
            sentAtEpochMillis = nowEpochMillis,
            text = text,
        )
        val encoded = json.encodeToString(envelope).toByteArray(Charsets.UTF_8)
        require(encoded.size <= MAX_ENVELOPE_BYTES)
        channel.send(encoded)
        return envelope
    }

    /**
     * Sends an already-persisted pending GaGa text message without generating a
     * new clientMessageId. The normal online outbox remains responsible for
     * eventual server delivery when internet connectivity returns.
     */
    fun sendPendingText(message: Message): NearbyMessageEnvelope {
        require(message.type == MessageType.TEXT) { "Nearby relay currently supports text messages only." }
        require(message.status == MessageStatus.PENDING) { "Only queued messages can use the nearby fallback." }
        require(message.senderId == localUserId) { "Cannot relay another user's message." }
        val text = message.text?.trim().orEmpty()
        require(text.isNotEmpty() && text.length <= MAX_TEXT_CHARS)
        require(message.conversationId.isNotBlank() && isConversationAllowed(message.conversationId))
        val envelope = NearbyMessageEnvelope(
            clientMessageId = message.clientMessageId,
            conversationId = message.conversationId,
            senderUserId = localUserId,
            recipientUserId = pairedPeerUserId,
            sentAtEpochMillis = message.createdAtClient,
            text = text,
        )
        val encoded = json.encodeToString(envelope).toByteArray(Charsets.UTF_8)
        require(encoded.size <= MAX_ENVELOPE_BYTES)
        channel.send(encoded)
        return envelope
    }

    /** Receives, validates and persists an incoming message through the app repository. */
    suspend fun receiveAndPersist(repository: MessageRepository): AppResult<app.gagachat.core.model.Message> {
        val envelope = receiveText()
        return repository.acceptNearbyText(
            conversationId = envelope.conversationId,
            clientMessageId = envelope.clientMessageId,
            senderId = envelope.senderUserId,
            recipientId = envelope.recipientUserId,
            text = envelope.text,
            sentAtEpochMillis = envelope.sentAtEpochMillis,
        )
    }

    fun receiveText(): NearbyMessageEnvelope {
        val bytes = channel.receive()
        require(bytes.size <= MAX_ENVELOPE_BYTES) { "Nearby message envelope is too large." }
        val envelope = json.decodeFromString<NearbyMessageEnvelope>(bytes.toString(Charsets.UTF_8))
        require(envelope.protocolVersion == 1) { "Unsupported nearby message protocol." }
        require(envelope.contentType == "text/plain") { "Unsupported nearby content type." }
        require(envelope.senderUserId == pairedPeerUserId && envelope.recipientUserId == localUserId) {
            "Nearby message identity does not match the authenticated peer."
        }
        require(envelope.clientMessageId.isNotBlank() && envelope.clientMessageId.length <= 128 && envelope.conversationId.isNotBlank())
        require(envelope.sentAtEpochMillis > 0L && envelope.sentAtEpochMillis <= System.currentTimeMillis() + 5 * 60_000L) {
            "Nearby message timestamp is invalid."
        }
        require(isConversationAllowed(envelope.conversationId)) { "The paired peer is not a member of this conversation." }
        require(envelope.text.isNotBlank() && envelope.text.length <= MAX_TEXT_CHARS)
        return envelope
    }

    companion object {
        const val MAX_TEXT_CHARS = 16_000
        const val MAX_ENVELOPE_BYTES = 64 * 1024
    }
}
