package app.chirl.model

import android.content.ContentResolver
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.CallLog
import android.provider.ContactsContract
import android.provider.Telephony
import app.chirl.Access
import app.chirl.Grant

/** Reports which part of the phone's own data changed. */
internal class ProviderChanges(
    private val resolver: ContentResolver,
    private val changed: (Change) -> Unit,
) {
    private inner class Observer(val part: Part) : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) = changed(Change.Whole(part))

        // Android names the one text that changed, so only that text is read again.
        override fun onChange(selfChange: Boolean, uri: Uri?) =
            if (part == Part.Messages && uri != null) changed(messageChange(uri.authority, uri.pathSegments))
            else onChange(selfChange)
    }

    private val observers = Part.entries.associateWith(::Observer)
    private var watched = emptySet<Access>()

    fun watch(grants: Map<Access, Grant>) {
        val allowed = grants.filterValues { it == Grant.Ready }.keys
        if (allowed == watched) return
        stop()
        watched = allowed
        if (Access.Contacts in allowed)
            observe(Part.People, ContactsContract.Contacts.CONTENT_URI)
        if (Access.Phone in allowed) observe(Part.Calls, CallLog.Calls.CONTENT_URI)
        if (Access.Sms in allowed)
            observe(
                Part.Messages,
                Telephony.Sms.CONTENT_URI,
                Telephony.Mms.CONTENT_URI,
                Telephony.MmsSms.CONTENT_URI,
            )
    }

    private fun observe(part: Part, vararg uris: Uri) =
        uris.forEach {
            try {
                resolver.registerContentObserver(it, true, observers.getValue(part))
            } catch (_: SecurityException) {
                /* revoked between check and registration */
            }
        }

    fun stop() = observers.values.forEach(resolver::unregisterContentObserver)
}
