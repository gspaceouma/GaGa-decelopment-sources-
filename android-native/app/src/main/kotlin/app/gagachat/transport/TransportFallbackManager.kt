package app.gagachat.transport

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.bluetooth.BluetoothManager
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import android.net.wifi.p2p.WifiP2pManager
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import java.net.Socket

/**
 * Selects a safe delivery path; it does not silently switch networks, send SMS,
 * or place calls. Actual message delivery remains owned by the relevant adapter.
 */
@Singleton
class TransportFallbackManager @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    fun availability(pairedNearbyPeerAvailable: Boolean = false): TransportAvailability {
        val connectivity = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val network = connectivity.activeNetwork
        val caps = network?.let(connectivity::getNetworkCapabilities)
        val validatedInternet = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)

        val wifiP2p = context.getSystemService(Context.WIFI_P2P_SERVICE) as? WifiP2pManager
        val bluetooth = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        return TransportAvailability(
            internetValidated = validatedInternet,
            wifiDirectSupported = wifiP2p != null,
            bluetoothEnabled = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED
            ) false else bluetooth?.adapter?.isEnabled == true,
            pairedNearbyPeerAvailable = pairedNearbyPeerAvailable,
        )
    }

    fun choose(availability: TransportAvailability): TransportDecision = TransportFallbackPolicy.choose(availability)

    fun selectSmsFallback(): TransportDecision = TransportFallbackPolicy.selectSmsFallback()

    fun selectCallFallback(): TransportDecision = TransportFallbackPolicy.selectCallFallback()

    /**
     * Authenticates and encrypts an already-connected nearby socket. Run from
     * Dispatchers.IO; the pairing secret must be a 32-byte QR/shared-key value.
     */
    fun establishNearbySecureChannel(socket: Socket, pairingSecret: ByteArray): NearbySecureChannel =
        NearbySecureChannel(socket, pairingSecret).also { it.handshake() }
}
