package app.gagachat.transport

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.wifi.p2p.WifiP2pConfig
import android.net.wifi.p2p.WifiP2pDevice
import android.net.wifi.p2p.WifiP2pManager
import android.os.Build
import androidx.core.content.ContextCompat

/** Platform discovery only. A discovered peer is NOT trusted until the app-level pairing handshake succeeds. */
class NearbyDiscoveryController(private val context: Context) {
    private val wifiManager = context.getSystemService(Context.WIFI_P2P_SERVICE) as? WifiP2pManager
    private val wifiChannel: WifiP2pManager.Channel? = wifiManager?.initialize(context, context.mainLooper, null)
    private val bluetoothManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
    private val bluetoothAdapter: BluetoothAdapter? get() = bluetoothManager?.adapter

    fun requiredBluetoothPermissions(): Array<String> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
    } else {
        arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
    }

    fun requiredBluetoothHostPermissions(): Array<String> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_ADVERTISE)
    } else {
        emptyArray()
    }

    fun requiredWifiDirectPermissions(): Array<String> = if (Build.VERSION.SDK_INT >= 33) {
        arrayOf(Manifest.permission.NEARBY_WIFI_DEVICES)
    } else {
        arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
    }

    fun hasBluetoothPermissions(): Boolean = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
    } else {
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
    }

    fun hasBluetoothHostPermissions(): Boolean = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_ADVERTISE) == PackageManager.PERMISSION_GRANTED
    } else {
        true
    }

    fun hasWifiDirectPermissions(): Boolean = if (Build.VERSION.SDK_INT >= 33) {
        ContextCompat.checkSelfPermission(context, Manifest.permission.NEARBY_WIFI_DEVICES) == PackageManager.PERMISSION_GRANTED
    } else {
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
    }

    @SuppressLint("MissingPermission")
    fun startBluetoothDiscovery(): Boolean {
        check(hasBluetoothPermissions()) { "Bluetooth scan/connect permissions are required." }
        val adapter = bluetoothAdapter ?: return false
        if (!adapter.isEnabled || adapter.isDiscovering) return false
        return adapter.startDiscovery()
    }

    fun createBluetoothReceiver(
        onDeviceFound: (BluetoothDevice) -> Unit,
        onDiscoveryFinished: () -> Unit,
    ): BroadcastReceiver = object : BroadcastReceiver() {
        @Suppress("DEPRECATION")
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                BluetoothDevice.ACTION_FOUND -> {
                    val device = if (Build.VERSION.SDK_INT >= 33) {
                        intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
                    } else {
                        intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
                    }
                    device?.let(onDeviceFound)
                }
                BluetoothAdapter.ACTION_DISCOVERY_FINISHED -> onDiscoveryFinished()
            }
        }
    }

    fun bluetoothDiscoverableIntent(durationSeconds: Int = 120): Intent {
        require(durationSeconds in 1..300) { "Discoverability duration must be between 1 and 300 seconds." }
        check(hasBluetoothHostPermissions()) { "Bluetooth connect and advertise permissions are required." }
        return Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE).apply {
            putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, durationSeconds)
        }
    }

    fun bluetoothIntentFilter(): IntentFilter = IntentFilter().apply {
        addAction(BluetoothDevice.ACTION_FOUND)
        addAction(BluetoothAdapter.ACTION_DISCOVERY_FINISHED)
    }

    @SuppressLint("MissingPermission")
    fun stopBluetoothDiscovery() {
        if (hasBluetoothPermissions()) bluetoothAdapter?.takeIf { it.isDiscovering }?.cancelDiscovery()
    }

    @SuppressLint("MissingPermission")
    fun discoverWifiDirectPeers(onStarted: () -> Unit, onFailure: (Int) -> Unit) {
        check(hasWifiDirectPermissions()) { "Nearby Wi-Fi devices permission is required." }
        val manager = wifiManager ?: return onFailure(-1)
        val channel = wifiChannel ?: return onFailure(-1)
        manager.discoverPeers(channel, object : WifiP2pManager.ActionListener {
            override fun onSuccess() = onStarted()
            override fun onFailure(reason: Int) = onFailure(reason)
        })
    }

    @SuppressLint("MissingPermission")
    fun requestWifiDirectPeers(onPeers: (Collection<WifiP2pDevice>) -> Unit) {
        check(hasWifiDirectPermissions()) { "Nearby Wi-Fi devices permission is required." }
        val manager = wifiManager ?: return
        val channel = wifiChannel ?: return
        manager.requestPeers(channel) { peers -> onPeers(peers.deviceList) }
    }

    @SuppressLint("MissingPermission")
    fun createWifiDirectGroup(onCreated: () -> Unit, onFailure: (Int) -> Unit) {
        check(hasWifiDirectPermissions()) { "Nearby Wi-Fi devices permission is required." }
        val manager = wifiManager ?: return onFailure(-1)
        val channel = wifiChannel ?: return onFailure(-1)
        manager.createGroup(channel, object : WifiP2pManager.ActionListener {
            override fun onSuccess() = onCreated()
            override fun onFailure(reason: Int) = onFailure(reason)
        })
    }

    @SuppressLint("MissingPermission")
    fun requestWifiDirectConnectionInfo(onInfo: (android.net.wifi.p2p.WifiP2pInfo) -> Unit) {
        check(hasWifiDirectPermissions()) { "Nearby Wi-Fi devices permission is required." }
        val manager = wifiManager ?: return
        val channel = wifiChannel ?: return
        manager.requestConnectionInfo(channel, onInfo)
    }

    @SuppressLint("MissingPermission")
    fun connectWifiDirectPeer(device: WifiP2pDevice, onConnected: () -> Unit, onFailure: (Int) -> Unit) {
        check(hasWifiDirectPermissions()) { "Nearby Wi-Fi devices permission is required." }
        val manager = wifiManager ?: return onFailure(-1)
        val channel = wifiChannel ?: return onFailure(-1)
        manager.connect(channel, WifiP2pConfig().apply { deviceAddress = device.deviceAddress },
            object : WifiP2pManager.ActionListener {
                override fun onSuccess() = onConnected()
                override fun onFailure(reason: Int) = onFailure(reason)
            })
    }

    fun createWifiP2pReceiver(onPeersChanged: () -> Unit, onConnectionChanged: () -> Unit): BroadcastReceiver =
        object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                when (intent?.action) {
                    WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION -> onPeersChanged()
                    WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION -> onConnectionChanged()
                }
            }
        }

    fun wifiP2pIntentFilter(): IntentFilter = IntentFilter().apply {
        addAction(WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION)
        addAction(WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION)
        addAction(WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION)
        addAction(WifiP2pManager.WIFI_P2P_THIS_DEVICE_CHANGED_ACTION)
    }
}
