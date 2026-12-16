package dev.connect.app

import android.content.*
import android.net.Uri
import android.provider.Telephony

fun reviewMessage(context: Context, number: String, body: String, photo: Uri?): Boolean {
    if (number.isBlank() || (body.isBlank() && photo == null)) return false
    return try {
        val intent =
            if (photo == null)
                Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", number, null))
                    .putExtra("sms_body", body)
            else
                Intent(Intent.ACTION_SEND).apply {
                    setPackage(Telephony.Sms.getDefaultSmsPackage(context) ?: return false)
                    type = "image/*"
                    putExtra("address", number)
                    putExtra(Intent.EXTRA_STREAM, photo)
                    putExtra(Intent.EXTRA_TEXT, body)
                    putExtra("sms_body", body)
                    clipData = ClipData.newUri(context.contentResolver, "Photo", photo)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
        context.startActivity(intent)
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }
}
