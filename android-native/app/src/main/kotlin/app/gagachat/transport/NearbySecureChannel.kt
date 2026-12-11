package app.gagachat.transport

import java.io.Closeable
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.Socket
import java.nio.ByteBuffer
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.SecureRandom
import java.security.spec.X509EncodedKeySpec
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Authenticated encrypted framing for an already-connected nearby peer socket.
 * Pairing secret must be a high-entropy value exchanged out-of-band (e.g. QR),
 * not a short numeric PIN. Call handshake() on both peers concurrently.
 */
class NearbySecureChannel(
    inputStream: InputStream,
    outputStream: OutputStream,
    private val closeable: Closeable,
    pairingSecret: ByteArray,
    private val random: SecureRandom = SecureRandom(),
    private val setReadTimeout: (Int) -> Unit = {},
) : Closeable {
    constructor(socket: Socket, pairingSecret: ByteArray, random: SecureRandom = SecureRandom()) : this(
        socket.getInputStream(), socket.getOutputStream(), socket, pairingSecret, random,
        setReadTimeout = { socket.soTimeout = it },
    ) {
        socket.tcpNoDelay = true
    }
    private val secret = pairingSecret.copyOf()
    private val input = DataInputStream(inputStream)
    private val output = DataOutputStream(outputStream)
    @Volatile private var sendKey: ByteArray? = null
    @Volatile private var receiveKey: ByteArray? = null
    @Volatile private var _sessionFingerprint: String? = null
    /** Same short authentication fingerprint is produced by both peers. */
    val sessionFingerprint: String? get() = _sessionFingerprint
    private val handshakeLock = Any()
    private val sendLock = Any()
    private val receiveLock = Any()
    private var sendSequence = 0L
    private var receiveSequence = 0L

    init {
        require(secret.size >= 32) { "Nearby pairing secret must contain at least 256 bits." }
        setReadTimeout(HANDSHAKE_TIMEOUT_MS)
    }

    fun handshake() = synchronized(handshakeLock) {
        check(sendKey == null && receiveKey == null) { "Nearby channel is already paired." }
        val generator = KeyPairGenerator.getInstance("EC").apply {
            initialize(java.security.spec.ECGenParameterSpec("secp256r1"), random)
        }
        val localPair = generator.generateKeyPair()
        val localNonce = ByteArray(NONCE_BYTES).also(random::nextBytes)
        val localPublic = localPair.public.encoded
        require(localPublic.size <= MAX_PUBLIC_KEY_BYTES)

        // Both peers write their hello before reading, avoiding role-dependent deadlocks.
        writeBlob(localPublic)
        output.write(localNonce)
        output.flush()
        val remotePublicBytes = readBlob(MAX_PUBLIC_KEY_BYTES)
        val remoteNonce = ByteArray(NONCE_BYTES).also(input::readFully)
        require(!localPublic.contentEquals(remotePublicBytes)) { "Nearby peers must use distinct ephemeral keys." }
        val remotePublic = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(remotePublicBytes))

        val localProof = hmac(secret, HELLO_LABEL + localPublic + localNonce)
        output.write(localProof)
        output.flush()
        val remoteProof = ByteArray(PROOF_BYTES).also(input::readFully)
        val expectedRemoteProof = hmac(secret, HELLO_LABEL + remotePublicBytes + remoteNonce)
        require(constantTimeEquals(remoteProof, expectedRemoteProof)) { "Nearby peer failed pairing authentication." }

        val agreement = KeyAgreement.getInstance("ECDH")
        agreement.init(localPair.private)
        agreement.doPhase(remotePublic, true)
        val shared = agreement.generateSecret()
        val transcript = if (compareUnsigned(localPublic, remotePublicBytes) <= 0) {
            localPublic + localNonce + remotePublicBytes + remoteNonce
        } else {
            remotePublicBytes + remoteNonce + localPublic + localNonce
        }
        val salt = sha256(transcript)
        _sessionFingerprint = salt.take(FINGERPRINT_BYTES).joinToString("") { "%02x".format(it) }
            .chunked(4).joinToString("-")
        val lowToHigh = hkdfSha256(shared, salt, HKDF_LABEL + DIRECTION_LOW_TO_HIGH, KEY_BYTES)
        val highToLow = hkdfSha256(shared, salt, HKDF_LABEL + DIRECTION_HIGH_TO_LOW, KEY_BYTES)
        val localIsLow = compareUnsigned(localPublic, remotePublicBytes) < 0
        sendKey = if (localIsLow) lowToHigh else highToLow
        receiveKey = if (localIsLow) highToLow else lowToHigh
        shared.fill(0)
        setReadTimeout(0)
    }

    fun send(payload: ByteArray) = synchronized(sendLock) {
        val sessionKey = sendKey ?: error("Pairing handshake has not completed.")
        require(payload.size <= MAX_PAYLOAD_BYTES) { "Nearby payload exceeds the 1 MiB limit." }
        val sequence = sendSequence++
        val nonce = nonce(sequence)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(sessionKey, "AES"), GCMParameterSpec(128, nonce))
        cipher.updateAAD(ByteBuffer.allocate(8).putLong(sequence).array())
        val encrypted = cipher.doFinal(payload)
        output.writeLong(sequence)
        output.writeInt(encrypted.size)
        output.write(encrypted)
        output.flush()
    }

    fun receive(): ByteArray = synchronized(receiveLock) {
        val sessionKey = receiveKey ?: error("Pairing handshake has not completed.")
        val sequence = input.readLong()
        require(sequence == receiveSequence) { "Nearby frame replay or out-of-order delivery detected." }
        val size = input.readInt()
        require(size in TAG_BYTES..(MAX_PAYLOAD_BYTES + TAG_BYTES)) { "Invalid nearby frame size." }
        val encrypted = ByteArray(size).also(input::readFully)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(sessionKey, "AES"), GCMParameterSpec(128, nonce(sequence)))
        cipher.updateAAD(ByteBuffer.allocate(8).putLong(sequence).array())
        val clear = cipher.doFinal(encrypted) // AEAD tag is verified before bytes are returned.
        receiveSequence++
        clear
    }

    private fun nonce(sequence: Long): ByteArray = ByteBuffer.allocate(12)
        .putInt(SESSION_NONCE_PREFIX).putLong(sequence).array()

    private fun writeBlob(bytes: ByteArray) {
        output.writeInt(bytes.size)
        output.write(bytes)
        output.flush()
    }

    private fun readBlob(max: Int): ByteArray {
        val size = input.readInt()
        require(size in 1..max) { "Invalid nearby handshake field." }
        return ByteArray(size).also(input::readFully)
    }

    override fun close() {
        sendKey?.fill(0)
        receiveKey?.fill(0)
        _sessionFingerprint = null
        secret.fill(0)
        closeable.close()
    }

    private fun hmac(key: ByteArray, data: ByteArray): ByteArray = Mac.getInstance("HmacSHA256").run {
        init(SecretKeySpec(key, "HmacSHA256")); doFinal(data)
    }

    /** RFC 5869 HKDF-SHA256; each direction receives an independent 256-bit key. */
    private fun hkdfSha256(ikm: ByteArray, salt: ByteArray, info: ByteArray, length: Int): ByteArray {
        val prk = hmac(salt, ikm)
        try {
            val output = ByteArray(length)
            var previous = ByteArray(0)
            var offset = 0
            var counter = 1
            while (offset < length) {
                val next = hmac(prk, previous + info + byteArrayOf(counter.toByte()))
                previous.fill(0)
                previous = next
                val count = minOf(previous.size, length - offset)
                System.arraycopy(previous, 0, output, offset, count)
                offset += count
                counter++
            }
            previous.fill(0)
            return output
        } finally {
            prk.fill(0)
        }
    }

    private fun sha256(data: ByteArray): ByteArray = java.security.MessageDigest.getInstance("SHA-256").digest(data)
    private fun constantTimeEquals(a: ByteArray, b: ByteArray): Boolean = java.security.MessageDigest.isEqual(a, b)
    private fun compareUnsigned(a: ByteArray, b: ByteArray): Int {
        for (i in 0 until minOf(a.size, b.size)) {
            val diff = (a[i].toInt() and 0xff) - (b[i].toInt() and 0xff)
            if (diff != 0) return diff
        }
        return a.size - b.size
    }

    private companion object {
        const val HANDSHAKE_TIMEOUT_MS = 15_000
        const val NONCE_BYTES = 32
        const val PROOF_BYTES = 32
        const val TAG_BYTES = 16
        const val MAX_PUBLIC_KEY_BYTES = 512
        const val MAX_PAYLOAD_BYTES = 1_048_576
        const val KEY_BYTES = 32
        const val FINGERPRINT_BYTES = 10
        const val SESSION_NONCE_PREFIX = 0x47414741 // "GAGA"
        val HELLO_LABEL = "GaGaNearbyHelloV1".toByteArray(Charsets.UTF_8)
        val HKDF_LABEL = "GaGaNearbySessionKeyV1".toByteArray(Charsets.UTF_8)
        val DIRECTION_LOW_TO_HIGH = "low-to-high".toByteArray(Charsets.UTF_8)
        val DIRECTION_HIGH_TO_LOW = "high-to-low".toByteArray(Charsets.UTF_8)
    }
}
