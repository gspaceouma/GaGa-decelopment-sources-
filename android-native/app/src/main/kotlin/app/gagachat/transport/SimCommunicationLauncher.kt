package app.gagachat.transport

import android.content.Context
import android.content.Intent
import android.net.Uri

/** Opens Android's native composer/dialer. GaGa never sends an SMS or places a call itself. */
class SimCommunicationLauncher(private val context: Context) {
    fun openSmsComposer(phoneNumber: String, message: String) {
        require(phoneNumber.isNotBlank()) { "A destination phone number is required." }
        val intent = Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", phoneNumber, null)).apply {
            putExtra("sms_body", message)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        check(intent.resolveActivity(context.packageManager) != null) { "No SMS application is available." }
        context.startActivity(intent)
    }

    fun openDialer(phoneNumber: String) {
        require(phoneNumber.isNotBlank()) { "A destination phone number is required." }
        val intent = Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", phoneNumber, null)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        check(intent.resolveActivity(context.packageManager) != null) { "No dialer application is available." }
        context.startActivity(intent)
    }
}
