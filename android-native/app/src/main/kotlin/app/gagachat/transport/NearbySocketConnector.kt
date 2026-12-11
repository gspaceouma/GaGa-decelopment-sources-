package app.gagachat.transport

import android.Manifest
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothServerSocket
import android.bluetooth.BluetoothSocket
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.UUID

/** Blocking socket helpers. Invoke only from Dispatchers.IO / a dedicated worker thread. */
class NearbySocketConnector(context: Context) {
    private val appContext = context.applicationContext
    private val bluetoothManager = appContext.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager

    fun connectWifiDirect(groupOwner: InetAddress, port: Int = DEFAULT_WIFI_PORT, timeoutMs: Int = 12_000): Socket =
        Socket().apply {
            tcpNoDelay = true
            connect(java.net.InetSocketAddress(groupOwner, port), timeoutMs)
        }

    fun openWifiDirectServer(port: Int = DEFAULT_WIFI_PORT): ServerSocket = ServerSocket().apply {
        reuseAddress = true
        bind(InetSocketAddress(port))
    }

    fun acceptWifiDirect(server: ServerSocket): Socket = server.accept().apply { tcpNoDelay = true }

    fun connectBluetooth(device: BluetoothDevice): BluetoothSocket {
        requireBluetoothConnectPermission()
        val adapter = bluetoothManager?.adapter ?: error("Bluetooth is not available on this device.")
        if (adapter.isDiscovering) adapter.cancelDiscovery()
        return device.createRfcommSocketToServiceRecord(SERVICE_UUID).also { it.connect() }
    }

    fun acceptBluetooth(server: BluetoothServerSocket): BluetoothSocket = server.accept()

    fun secureBluetoothSocket(socket: BluetoothSocket, pairingSecret: ByteArray): NearbySecureChannel =
        NearbySecureChannel(socket.inputStream, socket.outputStream, socket, pairingSecret)

    fun openBluetoothServer(name: String = "GaGa Nearby"): BluetoothServerSocket {
        requireBluetoothHostPermission()
        val adapter = bluetoothManager?.adapter ?: error("Bluetooth is not available on this device.")
        return adapter.listenUsingRfcommWithServiceRecord(name, SERVICE_UUID)
    }

    private fun requireBluetoothHostPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            check(ContextCompat.checkSelfPermission(appContext, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED) {
                "Bluetooth connect permission is required."
            }
            check(ContextCompat.checkSelfPermission(appContext, Manifest.permission.BLUETOOTH_ADVERTISE) == PackageManager.PERMISSION_GRANTED) {
                "Bluetooth advertise permission is required."
            }
        }
    }

    private fun requireBluetoothConnectPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            check(ContextCompat.checkSelfPermission(appContext, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED) {
                "Bluetooth connect permission is required."
            }
            check(ContextCompat.checkSelfPermission(appContext, Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED) {
                "Bluetooth scan permission is required to stop discovery before connecting."
            }
        }
    }

    companion object {
        const val DEFAULT_WIFI_PORT = 38_417
        val SERVICE_UUID: UUID = UUID.fromString("2c7a8b5e-8f5a-4e9d-9a31-474147414741")
    }
}
