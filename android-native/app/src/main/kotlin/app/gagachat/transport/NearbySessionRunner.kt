package app.gagachat.transport

import app.gagachat.core.common.di.ApplicationScope
import app.gagachat.core.common.result.AppResult
import app.gagachat.core.data.repository.AuthRepository
import app.gagachat.core.data.repository.MessageRepository
import app.gagachat.core.data.repository.NearbyMessageTransport
import app.gagachat.core.data.repository.NearbyPairingQr
import app.gagachat.core.data.repository.NearbyPeerDevice
import app.gagachat.core.data.repository.NearbyTransportKind
import app.gagachat.core.data.repository.NearbyTransportSessionState
import app.gagachat.core.database.dao.ConversationDao
import app.gagachat.core.model.Message
import app.gagachat.core.model.MessageStatus
import app.gagachat.core.model.MessageType
import android.bluetooth.BluetoothSocket
import android.bluetooth.BluetoothServerSocket
import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.Closeable
import java.io.InputStream
import java.io.OutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.net.Socket
import java.net.ServerSocket
import java.net.InetAddress
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.IntentFilter
import android.net.wifi.p2p.WifiP2pDevice
import androidx.core.content.ContextCompat
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Owns one authenticated nearby socket session and routes received messages
 * through MessageRepository. The socket must already have been established by
 * Wi-Fi Direct or Bluetooth discovery. The secure handshake produces a shared
 * fingerprint; no message is accepted until the user confirms that fingerprint.
 */
@Singleton
class NearbySessionRunner @Inject constructor(
    @ApplicationContext private val context: Context,
    private val authRepository: AuthRepository,
    private val conversationDao: ConversationDao,
    private val messageRepository: MessageRepository,
    @ApplicationScope private val applicationScope: CoroutineScope,
) : NearbyMessageTransport {
    private val lock = Mutex()
    private val _state = MutableStateFlow<NearbyTransportSessionState>(NearbyTransportSessionState.Disconnected)
    override val state: StateFlow<NearbyTransportSessionState> = _state.asStateFlow()

    @Volatile private var relay: NearbyMessageRelay? = null
    @Volatile private var channel: NearbySecureChannel? = null
    private var receiveJob: Job? = null
    private var confirmationTimeoutJob: Job? = null
    private var sessionScope: CoroutineScope? = null
    private val socketConnector by lazy(LazyThreadSafetyMode.SYNCHRONIZED) { NearbySocketConnector(context) }
    private val discovery by lazy(LazyThreadSafetyMode.SYNCHRONIZED) { NearbyDiscoveryController(context) }
    private val bluetoothManager by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
    }
    private val _discoveredPeers = MutableStateFlow<List<NearbyPeerDevice>>(emptyList())
    override val discoveredPeers: StateFlow<List<NearbyPeerDevice>> = _discoveredPeers.asStateFlow()
    private val _pairingQr = MutableStateFlow<NearbyPairingQr?>(null)
    override val pairingQr: StateFlow<NearbyPairingQr?> = _pairingQr.asStateFlow()
    private var discoveryReceiver: BroadcastReceiver? = null
    private var hostAcceptJob: Job? = null
    private var hostServer: Closeable? = null
    private var pendingPairing: PendingPairing? = null
    private val wifiPeers = mutableMapOf<String, WifiP2pDevice>()

    private data class PendingPairing(
        val secret: ByteArray,
        val conversationId: String,
        val peerUserId: String,
        val transport: NearbyTransportKind,
        val expiresAtEpochMillis: Long,
    )

    override suspend fun createPairingQr(
        conversationId: String,
        peerUserId: String,
        transport: NearbyTransportKind,
    ): Result<NearbyPairingQr> = try {
        val localUserId = authRepository.sessionFlow.value?.userId
            ?: error("Sign in before creating a nearby pairing code.")
        require(localUserId.isNotBlank() && peerUserId.isNotBlank() && localUserId != peerUserId)
        val members = conversationDao.getMembers(conversationId).map { it.userId }.toSet()
        require(localUserId in members && peerUserId in members) {
            "Both accounts must belong to this conversation."
        }
        stopDiscovery()
        cancelHostAccept()
        pendingPairing?.secret?.fill(0)
        pendingPairing = null
        val (payload, secret) = NearbyPairingToken.createPayload(
            hostUserId = localUserId,
            intendedPeerUserId = peerUserId,
            conversationId = conversationId,
            transport = transport.name,
        )
        val acceptSecret = secret.copyOf()
        val server: Closeable
        when (transport) {
            NearbyTransportKind.BLUETOOTH -> {
                check(discovery.hasBluetoothHostPermissions()) {
                    "Allow Bluetooth connect and advertise permissions first."
                }
                server = openBluetoothServer()
                hostAcceptJob = applicationScope.launch {
                    try {
                        withTimeout(120_000L) {
                            acceptBluetooth(server as android.bluetooth.BluetoothServerSocket,
                                acceptSecret, conversationId, peerUserId)
                        }
                    } catch (cancelled: CancellationException) {
                        acceptSecret.fill(0)
                        throw cancelled
                    } catch (failure: Exception) {
                        acceptSecret.fill(0)
                        if (_state.value == NearbyTransportSessionState.Disconnected) {
                            _state.value = NearbyTransportSessionState.Failed(
                                failure.message?.take(180) ?: "Nearby pairing expired.",
                            )
                        }
                    } finally {
                        runCatching { server.close() }
                        if (hostServer === server) hostServer = null
                        _pairingQr.value = null
                    }
                }
            }
            NearbyTransportKind.WIFI_DIRECT -> {
                check(discovery.hasWifiDirectPermissions()) {
                    "Allow Nearby Wi-Fi devices permission first."
                }
                awaitWifiGroupCreated()
                server = openWifiDirectServer()
                hostAcceptJob = applicationScope.launch {
                    try {
                        withTimeout(120_000L) {
                            acceptWifiDirect(server as ServerSocket, acceptSecret, conversationId, peerUserId)
                        }
                    } catch (cancelled: CancellationException) {
                        acceptSecret.fill(0)
                        throw cancelled
                    } catch (failure: Exception) {
                        acceptSecret.fill(0)
                        if (_state.value == NearbyTransportSessionState.Disconnected) {
                            _state.value = NearbyTransportSessionState.Failed(
                                failure.message?.take(180) ?: "Nearby pairing expired.",
                            )
                        }
                    } finally {
                        runCatching { server.close() }
                        if (hostServer === server) hostServer = null
                        _pairingQr.value = null
                    }
                }
            }
        }
        hostServer = server
        secret.fill(0)
        val qr = NearbyPairingQr(
            value = NearbyPairingToken.encodePayload(payload),
            expiresAtEpochMillis = payload.expiresAtEpochMillis,
            transport = transport,
        )
        _pairingQr.value = qr
        Result.success(qr)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failure: Exception) {
        Result.failure(failure)
    }

    override suspend fun consumePairingQr(
        value: String,
        conversationId: String,
        peerUserId: String,
    ): Result<Unit> = try {
        val localUserId = authRepository.sessionFlow.value?.userId
            ?: error("Sign in before scanning a nearby pairing code.")
        val decoded = NearbyPairingToken.decodePayload(
            encoded = value.trim(),
            expectedLocalUserId = localUserId,
            expectedPeerUserId = peerUserId,
            expectedConversationId = conversationId,
        )
        val members = conversationDao.getMembers(conversationId).map { it.userId }.toSet()
        require(localUserId in members && peerUserId in members) {
            "Both accounts must belong to this conversation."
        }
        pendingPairing?.secret?.fill(0)
        val decodedTransport = runCatching { NearbyTransportKind.valueOf(decoded.payload.transport) }
            .getOrElse { error("Unsupported nearby transport in QR.") }
        pendingPairing = PendingPairing(
            secret = decoded.pairingSecret,
            conversationId = conversationId,
            peerUserId = peerUserId,
            transport = decodedTransport,
            expiresAtEpochMillis = decoded.payload.expiresAtEpochMillis,
        )
        _pairingQr.value = null
        Result.success(Unit)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failure: Exception) {
        Result.failure(failure)
    }

    override suspend fun startDiscovery(transport: NearbyTransportKind): Result<Unit> = try {
        stopDiscovery()
        _discoveredPeers.value = emptyList()
        val selectedTransport = pendingPairing?.transport ?: transport
        when (selectedTransport) {
            NearbyTransportKind.BLUETOOTH -> {
                check(discovery.hasBluetoothPermissions()) { "Allow Bluetooth scan and connect permissions first." }
                val receiver = discovery.createBluetoothReceiver(
                    onDeviceFound = { device ->
                        runCatching {
                            val name = device.name?.takeIf { it.isNotBlank() } ?: "Nearby Bluetooth device"
                            _discoveredPeers.update { old ->
                                (old.filterNot { it.id == device.address } + NearbyPeerDevice(
                                    id = device.address, name = name, transport = NearbyTransportKind.BLUETOOTH,
                                )).sortedBy { it.name.lowercase() }
                            }
                        }
                    },
                    onDiscoveryFinished = { /* Keep the results visible; the user can rescan. */ },
                )
                registerDiscoveryReceiver(receiver, discovery.bluetoothIntentFilter())
                check(discovery.startBluetoothDiscovery()) { "Bluetooth discovery could not start. Check Bluetooth is on." }
            }
            NearbyTransportKind.WIFI_DIRECT -> {
                check(discovery.hasWifiDirectPermissions()) { "Allow Nearby Wi-Fi devices permission first." }
                val receiver = discovery.createWifiP2pReceiver(
                    onPeersChanged = {
                        discovery.requestWifiDirectPeers { peers -> updateWifiPeers(peers) }
                    },
                    onConnectionChanged = {
                        discovery.requestWifiDirectPeers { peers -> updateWifiPeers(peers) }
                    },
                )
                registerDiscoveryReceiver(receiver, discovery.wifiP2pIntentFilter())
                discovery.discoverWifiDirectPeers(
                    onStarted = { discovery.requestWifiDirectPeers { peers -> updateWifiPeers(peers) } },
                    onFailure = { reason -> _state.value = NearbyTransportSessionState.Failed("Wi-Fi Direct discovery failed ($reason).") },
                )
            }
        }
        Result.success(Unit)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failure: Exception) {
        Result.failure(failure)
    }

    override suspend fun connectToPeer(deviceId: String): Result<Unit> = try {
        val pairing = pendingPairing ?: error("Scan the other phone's GaGa nearby QR code first.")
        if (System.currentTimeMillis() >= pairing.expiresAtEpochMillis) {
            pairing.secret.fill(0)
            pendingPairing = null
            error("Nearby pairing code expired. Scan a new QR code.")
        }
        require(deviceId.isNotBlank())
        val result = when (pairing.transport) {
            NearbyTransportKind.BLUETOOTH -> {
                val device = bluetoothManager?.adapter?.getRemoteDevice(deviceId)
                    ?: error("Bluetooth device is unavailable.")
                connectBluetooth(device, pairing.secret.copyOf(), pairing.conversationId, pairing.peerUserId)
            }
            NearbyTransportKind.WIFI_DIRECT -> {
                val peer = wifiPeers[deviceId] ?: error("Wi-Fi Direct peer is no longer available. Rescan nearby devices.")
                val connected = awaitWifiPeerConnection(peer)
                if (!connected.groupFormed || connected.groupOwnerAddress == null) {
                    error("Wi-Fi Direct connection did not form a group.")
                }
                connectWifiDirect(
                    connected.groupOwnerAddress,
                    pairing.secret.copyOf(),
                    pairing.conversationId,
                    pairing.peerUserId,
                )
            }
        }
        if (result.isSuccess) {
            pairing.secret.fill(0)
            pendingPairing = null
            stopDiscovery()
        }
        result
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failure: Exception) {
        Result.failure(failure)
    }

    override suspend fun stopDiscovery() {
        discovery.stopBluetoothDiscovery()
        discoveryReceiver?.let { receiver -> runCatching { context.unregisterReceiver(receiver) } }
        discoveryReceiver = null
        wifiPeers.clear()
    }

    private fun registerDiscoveryReceiver(receiver: BroadcastReceiver, filter: IntentFilter) {
        discoveryReceiver?.let { old -> runCatching { context.unregisterReceiver(old) } }
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
        discoveryReceiver = receiver
    }

    private fun updateWifiPeers(peers: Collection<WifiP2pDevice>) {
        wifiPeers.clear()
        peers.forEach { peer -> wifiPeers[peer.deviceAddress] = peer }
        _discoveredPeers.value = peers.map { peer ->
            NearbyPeerDevice(
                id = peer.deviceAddress,
                name = peer.deviceName?.takeIf { it.isNotBlank() } ?: "Nearby Wi-Fi device",
                transport = NearbyTransportKind.WIFI_DIRECT,
            )
        }.sortedBy { it.name.lowercase() }
    }

    private suspend fun awaitWifiGroupCreated() = withTimeout(15_000L) {
        suspendCancellableCoroutine<Unit> { continuation ->
            discovery.createWifiDirectGroup(
                onCreated = { if (continuation.isActive) continuation.resume(Unit) },
                onFailure = { reason -> if (continuation.isActive) continuation.resumeWithException(
                    IllegalStateException("Wi-Fi Direct group creation failed ($reason)."),
                ) },
            )
        }
    }

    private suspend fun awaitWifiPeerConnection(peer: WifiP2pDevice) = withTimeout(25_000L) {
        suspendCancellableCoroutine<Unit> { continuation ->
            discovery.connectWifiDirectPeer(
                peer,
                onConnected = { if (continuation.isActive) continuation.resume(Unit) },
                onFailure = { reason -> if (continuation.isActive) continuation.resumeWithException(
                    IllegalStateException("Could not connect to Wi-Fi Direct peer ($reason)."),
                ) },
            )
        }
        while (true) {
            val info = suspendCancellableCoroutine<android.net.wifi.p2p.WifiP2pInfo> { continuation ->
                discovery.requestWifiDirectConnectionInfo { result ->
                    if (continuation.isActive) continuation.resume(result)
                }
            }
            if (info.groupFormed && info.groupOwnerAddress != null) return@withTimeout info
            delay(350L)
        }
        @Suppress("UNREACHABLE_CODE") error("Wi-Fi Direct connection timed out.")
    }

    private suspend fun cancelHostAccept() {
        // Close the blocking accept socket before joining its coroutine so
        // cancellation cannot hang while Bluetooth/Wi-Fi accept is blocked.
        runCatching { hostServer?.close() }
        hostServer = null
        hostAcceptJob?.cancelAndJoin()
        hostAcceptJob = null
        _pairingQr.value = null
    }

    fun bluetoothDiscoverableIntent(): android.content.Intent = discovery.bluetoothDiscoverableIntent(120)

    fun openWifiDirectServer(): ServerSocket = socketConnector.openWifiDirectServer()

    fun openBluetoothServer(serviceName: String = "GaGa Nearby"): BluetoothServerSocket =
        socketConnector.openBluetoothServer(serviceName)

    suspend fun connectWifiDirect(
        groupOwner: InetAddress, pairingSecret: ByteArray, conversationId: String,
        peerUserId: String,
    ): Result<Unit> = try {
        val socket = withContext(Dispatchers.IO) { socketConnector.connectWifiDirect(groupOwner) }
        attach(socket, pairingSecret, conversationId, peerUserId, "WIFI_DIRECT_TCP")
    } catch (cancelled: CancellationException) {
        pairingSecret.fill(0)
        throw cancelled
    } catch (failure: Exception) {
        pairingSecret.fill(0)
        Result.failure(failure)
    }

    suspend fun acceptWifiDirect(
        server: ServerSocket, pairingSecret: ByteArray, conversationId: String,
        peerUserId: String,
    ): Result<Unit> = try {
        val socket = withContext(Dispatchers.IO) { server.use { socketConnector.acceptWifiDirect(it) } }
        attach(socket, pairingSecret, conversationId, peerUserId, "WIFI_DIRECT_TCP")
    } catch (cancelled: CancellationException) {
        pairingSecret.fill(0)
        throw cancelled
    } catch (failure: Exception) {
        pairingSecret.fill(0)
        Result.failure(failure)
    }

    suspend fun connectBluetooth(
        device: BluetoothDevice, pairingSecret: ByteArray, conversationId: String,
        peerUserId: String,
    ): Result<Unit> = try {
        val socket = withContext(Dispatchers.IO) { socketConnector.connectBluetooth(device) }
        attachBluetooth(socket, pairingSecret, conversationId, peerUserId)
    } catch (cancelled: CancellationException) {
        pairingSecret.fill(0)
        throw cancelled
    } catch (failure: Exception) {
        pairingSecret.fill(0)
        Result.failure(failure)
    }

    suspend fun acceptBluetooth(
        server: BluetoothServerSocket, pairingSecret: ByteArray, conversationId: String,
        peerUserId: String,
    ): Result<Unit> = try {
        val socket = withContext(Dispatchers.IO) { server.use { socketConnector.acceptBluetooth(it) } }
        attachBluetooth(socket, pairingSecret, conversationId, peerUserId)
    } catch (cancelled: CancellationException) {
        pairingSecret.fill(0)
        throw cancelled
    } catch (failure: Exception) {
        pairingSecret.fill(0)
        Result.failure(failure)
    }

    /**
     * Attaches an already-connected socket and pauses at fingerprint confirmation.
     */
    suspend fun attach(
        socket: Socket,
        pairingSecret: ByteArray,
        conversationId: String,
        peerUserId: String,
        transport: String,
    ): Result<Unit> = attachStreams(
        input = socket.getInputStream(),
        output = socket.getOutputStream(),
        closeable = socket,
        pairingSecret = pairingSecret,
        conversationId = conversationId,
        peerUserId = peerUserId,
        transport = transport,
    )

    suspend fun attachBluetooth(
        socket: BluetoothSocket,
        pairingSecret: ByteArray,
        conversationId: String,
        peerUserId: String,
    ): Result<Unit> = attachStreams(
        input = socket.inputStream,
        output = socket.outputStream,
        closeable = socket,
        pairingSecret = pairingSecret,
        conversationId = conversationId,
        peerUserId = peerUserId,
        transport = "BLUETOOTH_RFCOMM",
    )

    private suspend fun attachStreams(
        input: InputStream,
        output: OutputStream,
        closeable: Closeable,
        pairingSecret: ByteArray,
        conversationId: String,
        peerUserId: String,
        transport: String,
    ): Result<Unit> = lock.withLock {
        try {
            val localUserId = authRepository.sessionFlow.value?.userId
            if (localUserId.isNullOrBlank() || peerUserId.isBlank() || localUserId == peerUserId) {
                closeable.close()
                return@withLock Result.failure(SecurityException("A valid signed-in account and peer are required."))
            }
            val members = conversationDao.getMembers(conversationId).map { it.userId }.toSet()
            if (localUserId !in members || peerUserId !in members) {
                closeable.close()
                return@withLock Result.failure(SecurityException("Both accounts must belong to this conversation."))
            }

            closeLocked()
            _state.value = NearbyTransportSessionState.Connecting(peerUserId, conversationId)
            val secure = withContext(Dispatchers.IO) {
                NearbySecureChannel(input, output, closeable, pairingSecret).also { it.handshake() }
            }
            val messageRelay = NearbyMessageRelay(
                channel = secure,
                localUserId = localUserId,
                pairedPeerUserId = peerUserId,
                isConversationAllowed = { it == conversationId },
            )
            channel = secure
            relay = messageRelay
            val scope = CoroutineScope(
                applicationScope.coroutineContext + SupervisorJob(applicationScope.coroutineContext[Job]),
            )
            sessionScope = scope
            val fingerprint = secure.sessionFingerprint
                ?: throw SecurityException("Secure session fingerprint was not created.")
            _state.value = NearbyTransportSessionState.AwaitingConfirmation(
                peerUserId = peerUserId,
                conversationId = conversationId,
                transport = transport,
                sessionFingerprint = fingerprint,
            )
            confirmationTimeoutJob = scope.launch {
                delay(60_000L)
                lock.withLock {
                    if (_state.value is NearbyTransportSessionState.AwaitingConfirmation && channel === secure) {
                        _state.value = NearbyTransportSessionState.Failed("Peer fingerprint confirmation timed out.")
                        relay = null
                        runCatching { channel?.close() }
                        channel = null
                        receiveJob = null
                        sessionScope?.cancel()
                        sessionScope = null
                        confirmationTimeoutJob = null
                    }
                }
            }
            Result.success(Unit)
        } catch (cancelled: CancellationException) {
            runCatching { closeable.close() }
            throw cancelled
        } catch (failure: Exception) {
            runCatching { closeable.close() }
            _state.value = NearbyTransportSessionState.Failed(
                failure.message?.take(180) ?: "Could not establish a secure nearby connection.",
            )
            Result.failure(failure)
        } finally {
            pairingSecret.fill(0)
        }
    }

    /** Starts receiving only after the user compares and confirms the shared fingerprint. */
    override suspend fun confirmPeerIdentity(): Result<Unit> = lock.withLock {
        val awaiting = _state.value as? NearbyTransportSessionState.AwaitingConfirmation
            ?: return@withLock Result.failure(IllegalStateException("No nearby peer is awaiting identity confirmation."))
        val activeRelay = relay
            ?: return@withLock Result.failure(IllegalStateException("Nearby secure channel is no longer active."))
        val scope = sessionScope
            ?: return@withLock Result.failure(IllegalStateException("Nearby session scope is unavailable."))
        confirmationTimeoutJob?.cancel()
        confirmationTimeoutJob = null
        _state.value = NearbyTransportSessionState.Connected(
            awaiting.peerUserId, awaiting.conversationId, awaiting.transport,
        )
        receiveJob = scope.launch(Dispatchers.IO) {
            try {
                while (true) {
                    when (val result = activeRelay.receiveAndPersist(messageRepository)) {
                        is AppResult.Success -> Unit
                        is AppResult.Failure -> throw SecurityException(
                            result.error.message ?: "Incoming nearby message failed validation.",
                        )
                        AppResult.Loading -> Unit
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                if (relay === activeRelay) {
                    _state.value = NearbyTransportSessionState.Failed(
                        failure.message?.take(180) ?: "Nearby connection ended unexpectedly.",
                    )
                    relay = null
                    runCatching { channel?.close() }
                    channel = null
                    sessionScope?.cancel()
                    sessionScope = null
                    receiveJob = null
                }
            }
        }
        Result.success(Unit)
    }

    /** Sends an existing queued text message; it never creates a second message ID. */
    override suspend fun sendPendingText(message: Message): Result<String> = lock.withLock {
        val active = _state.value as? NearbyTransportSessionState.Connected
            ?: return@withLock Result.failure(IllegalStateException("No authenticated nearby peer is connected."))
        if (message.conversationId != active.conversationId ||
            message.senderId != authRepository.sessionFlow.value?.userId ||
            message.type != MessageType.TEXT || message.status != MessageStatus.PENDING
        ) {
            return@withLock Result.failure(IllegalArgumentException("Only this account's pending text messages in the connected conversation can be relayed."))
        }
        try {
            val sent = withContext(Dispatchers.IO) {
                relay?.sendPendingText(message)
                    ?: error("Nearby connection is no longer active.")
            }
            Result.success(sent.clientMessageId)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            Result.failure(failure)
        }
    }

    override suspend fun disconnect() {
        stopDiscovery()
        cancelHostAccept()
        pendingPairing?.secret?.fill(0)
        pendingPairing = null
        lock.withLock {
            closeLocked()
            _state.value = NearbyTransportSessionState.Disconnected
        }
    }

    private suspend fun closeLocked() {
        confirmationTimeoutJob?.cancel()
        confirmationTimeoutJob = null
        val job = receiveJob
        receiveJob = null
        job?.cancelAndJoin()
        sessionScope?.cancel()
        sessionScope = null
        relay = null
        runCatching { channel?.close() }
        channel = null
        if (_state.value !is NearbyTransportSessionState.Failed) {
            _state.value = NearbyTransportSessionState.Disconnected
        }
    }
}
