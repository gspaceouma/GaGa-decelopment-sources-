package app.gagachat.transport

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TransportFallbackPolicyTest {
    @Test fun validatedInternetAlwaysWins() {
        val result = TransportFallbackPolicy.choose(
            TransportAvailability(true, true, true, true),
        )
        assertEquals(TransportPath.INTERNET, result.path)
        assertFalse(result.requiresUserAction)
    }

    @Test fun wifiDirectPrecedesBluetoothWhenInternetIsDown() {
        val result = TransportFallbackPolicy.choose(
            TransportAvailability(false, true, true, true),
        )
        assertEquals(TransportPath.WIFI_DIRECT, result.path)
        assertTrue(result.requiresUserAction)
    }

    @Test fun bluetoothIsUsedWhenWifiDirectIsUnavailable() {
        val result = TransportFallbackPolicy.choose(
            TransportAvailability(false, false, true, true),
        )
        assertEquals(TransportPath.BLUETOOTH, result.path)
    }

    @Test fun simFallbackIsAnExplicitUserSelectedAction() {
        val sms = TransportDecision(TransportPath.SIM_SMS, true, "user selected")
        val call = TransportDecision(TransportPath.SIM_CALL, true, "user selected")
        assertTrue(sms.requiresUserAction)
        assertTrue(call.requiresUserAction)
    }

    @Test fun noNearbyPeerNeverStartsSimActionAutomatically() {
        val result = TransportFallbackPolicy.choose(
            TransportAvailability(false, true, true, false),
        )
        assertEquals(TransportPath.UNAVAILABLE, result.path)
        assertTrue(result.requiresUserAction)
    }
}
