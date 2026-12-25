package app.chirl

import android.content.*
import android.net.Uri
import android.provider.Telephony

fun reviewMessage(context: Context, number: String, body: String, photo: Uri?): Boolean {
    if (number.isBlank() || (body.isBlank() && photo == null)) return false
    // A group is several people, not a name another app would know.
    val to = app.chirl.sms.groupMembers(number)?.joinToString(";") ?: number
    return try {
        val intent =
            if (photo == null)
                Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", to, null))
                    .putExtra("sms_body", body)
            else
                Intent(Intent.ACTION_SEND).apply {
                    setPackage(Telephony.Sms.getDefaultSmsPackage(context) ?: return false)
                    type = context.contentResolver.getType(photo)?.takeIf { "vcard" in it } ?: "image/*"
                    putExtra("address", to)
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
