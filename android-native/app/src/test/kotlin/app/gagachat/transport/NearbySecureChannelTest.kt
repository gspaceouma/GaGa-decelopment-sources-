package app.gagachat.transport

import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import app.gagachat.core.model.Message
import app.gagachat.core.model.MessageStatus
import app.gagachat.core.model.MessageType
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NearbySecureChannelTest {
    @Test fun peersAuthenticateAndExchangeEncryptedPayloads() {
        val secret = ByteArray(32) { (it * 7 + 3).toByte() }
        ServerSocket(0).use { listener ->
            val executor = Executors.newSingleThreadExecutor()
            val clientFuture = executor.submit<Pair<ByteArray, String>> {
                Socket("127.0.0.1", listener.localPort).use { socket ->
                    NearbySecureChannel(socket, secret).use { channel ->
                        channel.handshake()
                        val fingerprint = channel.sessionFingerprint.orEmpty()
                        channel.send("hello-from-client".toByteArray())
                        channel.receive() to fingerprint
                    }
                }
            }
            var serverFingerprint = ""
            listener.accept().use { socket ->
                NearbySecureChannel(socket, secret).use { channel ->
                    channel.handshake()
                    serverFingerprint = channel.sessionFingerprint.orEmpty()
                    assertArrayEquals("hello-from-client".toByteArray(), channel.receive())
                    channel.send("hello-from-server".toByteArray())
                }
            }
            val clientResult = clientFuture.get(5, TimeUnit.SECONDS)
            assertArrayEquals("hello-from-server".toByteArray(), clientResult.first)
            assertTrue(serverFingerprint.isNotBlank())
            assertTrue(serverFingerprint == clientResult.second)
            executor.shutdownNow()
        }
    }

    @Test fun nearbyRelayBindsMessageToPairedUserAndConversation() {
        val secret = ByteArray(32) { (it * 11 + 5).toByte() }
        ServerSocket(0).use { listener ->
            val executor = Executors.newSingleThreadExecutor()
            val clientFuture = executor.submit<String> {
                Socket("127.0.0.1", listener.localPort).use { socket ->
                    NearbySecureChannel(socket, secret).use { secure ->
                        secure.handshake()
                        NearbyMessageRelay(secure, "user-a", "user-b", { it == "conversation-1" }).sendText("conversation-1", "offline hello").clientMessageId
                    }
                }
            }
            listener.accept().use { socket ->
                NearbySecureChannel(socket, secret).use { secure ->
                    secure.handshake()
                    val incoming = NearbyMessageRelay(secure, "user-b", "user-a", { it == "conversation-1" }).receiveText()
                    assertArrayEquals("offline hello".toByteArray(), incoming.text.toByteArray())
                    assertTrue(incoming.conversationId == "conversation-1")
                    assertTrue(incoming.senderUserId == "user-a")
                    assertTrue(incoming.recipientUserId == "user-b")
                    assertTrue(incoming.clientMessageId.isNotBlank())
                }
            }
            assertTrue(clientFuture.get(5, TimeUnit.SECONDS).isNotBlank())
            executor.shutdownNow()
        }
    }

    @Test fun pendingMessageRelayPreservesOriginalClientMessageId() {
        val secret = ByteArray(32) { (it * 13 + 9).toByte() }
        val pending = Message(
            localId = "local-1", clientMessageId = "stable-client-id", conversationId = "conversation-1",
            senderId = "user-a", type = MessageType.TEXT, text = "queued while offline",
            createdAtClient = System.currentTimeMillis(), status = MessageStatus.PENDING,
        )
        ServerSocket(0).use { listener ->
            val executor = Executors.newSingleThreadExecutor()
            val sender = executor.submit<String> {
                Socket("127.0.0.1", listener.localPort).use { socket ->
                    NearbySecureChannel(socket, secret).use { secure ->
                        secure.handshake()
                        NearbyMessageRelay(secure, "user-a", "user-b", { it == "conversation-1" })
                            .sendPendingText(pending).clientMessageId
                    }
                }
            }
            listener.accept().use { socket ->
                NearbySecureChannel(socket, secret).use { secure ->
                    secure.handshake()
                    val received = NearbyMessageRelay(secure, "user-b", "user-a", { it == "conversation-1" }).receiveText()
                    assertTrue(received.clientMessageId == "stable-client-id")
                    assertTrue(received.text == "queued while offline")
                }
            }
            assertTrue(sender.get(5, TimeUnit.SECONDS) == "stable-client-id")
            executor.shutdownNow()
        }
    }

    @Test fun pairingTokenRoundTripsAsUrlSafeQrMaterial() {
        val generated = NearbyPairingToken.generate()
        assertTrue(generated.size == NearbyPairingToken.SECRET_BYTES)
        val qrValue = NearbyPairingToken.encodeForQr(generated)
        assertArrayEquals(generated, NearbyPairingToken.decodeQrValue(qrValue))
    }

    @Test fun pairingPayloadIsBoundToPeerAndConversationAndExpires() {
        val now = System.currentTimeMillis()
        val (payload, secret) = NearbyPairingToken.createPayload(
            hostUserId = "user-a", intendedPeerUserId = "user-b", conversationId = "chat-1", nowEpochMillis = now,
        )
        val encoded = NearbyPairingToken.encodePayload(payload)
        val decoded = NearbyPairingToken.decodePayload(encoded, "user-b", "user-a", "chat-1", now + 1_000L)
        assertArrayEquals(secret, decoded.pairingSecret)
        assertTrue(runCatching { NearbyPairingToken.decodePayload(encoded, "user-c", "user-a", "chat-1", now) }.isFailure)
        assertTrue(runCatching { NearbyPairingToken.decodePayload(encoded, "user-b", "user-a", "chat-1", payload.expiresAtEpochMillis + 1) }.isFailure)
    }

    @Test fun rejectsWeakPairingSecretBeforeOpeningSession() {
        val listener = ServerSocket(0)
        try {
            val socket = Socket("127.0.0.1", listener.localPort)
            listener.accept().close()
            val rejected = runCatching { NearbySecureChannel(socket, ByteArray(8)) }.isFailure
            assertTrue(rejected)
        } finally {
            listener.close()
        }
    }
}
