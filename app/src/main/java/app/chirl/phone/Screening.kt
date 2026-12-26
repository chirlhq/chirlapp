package app.chirl.phone

import android.content.Context
import android.os.Build
import android.provider.BlockedNumberContract
import android.provider.BlockedNumberContract.BlockedNumbers
import android.telecom.Call
import android.telecom.CallScreeningService
import android.telecom.Connection
import android.telecom.TelecomManager
import app.chirl.Interaction
import app.chirl.Preferences
import app.chirl.addressKey
import app.chirl.data.PrivateStore
import app.chirl.deviceRepositories
import app.chirl.initRegion
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
enum class Silenced(val reason: String) {
    Private("Hidden number"),
    Forged("The network couldn’t confirm this number"),
    Unknown("Not in your contacts"),
}

/** A call that arrived without ringing. It stays in the call history as a missed call. */
@Serializable data class SilencedCall(val number: String, val time: Long, val why: Silenced)

/** Decides whether a call may ring. Nothing is ever rejected here, only silenced. */
internal fun screen(
    number: String,
    saved: Boolean,
    forged: Boolean,
    prefs: Preferences,
): Silenced? =
    when {
        saved -> null
        number.isBlank() -> if (prefs.silencePrivate) Silenced.Private else null
        forged && prefs.filterSpam -> Silenced.Forged
        prefs.silenceUnknown -> Silenced.Unknown
        else -> null
    }

/** The two records of one call are made a moment apart. */
private const val APART = 60_000L

/** Whether this is the call that was kept quiet. The same caller may ring aloud a little later. */
internal fun SilencedCall.near(time: Long) = kotlin.math.abs(this.time - time) <= APART

/**
 * [events] without the calls that Chirl kept quiet. They are listed under "Silenced for you", so they never
 * also ask to be called back. Every list of missed calls starts from here, so that all of them agree.
 */
internal fun heard(events: List<Interaction>, silenced: List<SilencedCall>, key: (String) -> String = ::addressKey): List<Interaction> {
    if (silenced.isEmpty()) return events
    val missed = events.filter { it.missed }.groupBy { it.address }
    // Each record stands for one call, the nearest one.
    val quiet =
        silenced.mapNotNullTo(HashSet()) { one ->
            missed[key(one.number)]?.filter { one.near(it.timestamp) }?.minByOrNull { kotlin.math.abs(it.timestamp - one.time) }?.id
        }
    return if (quiet.isEmpty()) events else events.filterNot { it.id in quiet }
}

/**
 * Unsaved numbers that keep calling without ever being answered or called back. This is a hint for
 * the person to review, so it never blocks or silences by itself.
 */
internal fun suspects(
    calls: List<Interaction>,
    now: Long,
    trusted: Set<String>,
    texted: Set<String> = emptySet(),
): List<Pair<String, Int>> {
    val since = now - 14 * 86_400_000L
    return calls
        .filter { it.personId.isEmpty() && it.address.isNotEmpty() && it.address !in trusted }
        .groupBy { it.address }
        .mapNotNull { (address, list) ->
            val recent = list.filter { it.timestamp >= since }
            val ignored =
                list.all { it.missed || it.label.startsWith("Declined") || it.label.startsWith("Blocked") }
            if (ignored && recent.size >= 3 && address !in texted) address to recent.size else null
        }
        .sortedByDescending { it.second }
}

/** The list that Android itself enforces for calls and texts. Other phone apps use it too. */
class BlockList(private val context: Context) {
    fun available(): Boolean =
        try {
            BlockedNumberContract.canCurrentUserBlockNumbers(context) &&
                context.contentResolver
                    .query(
                        BlockedNumbers.CONTENT_URI,
                        arrayOf(BlockedNumbers.COLUMN_ID),
                        null,
                        null,
                        null,
                    )
                    ?.use { true } == true
        } catch (_: SecurityException) {
            false
        }

    /** Null when Android does not allow Connect to manage the list. */
    suspend fun load(): List<String>? =
        withContext(Dispatchers.IO) {
            try {
                context.contentResolver
                    .query(
                        BlockedNumbers.CONTENT_URI,
                        arrayOf(BlockedNumbers.COLUMN_ORIGINAL_NUMBER),
                        null,
                        null,
                        BlockedNumbers.COLUMN_ID + " DESC",
                    )
                    ?.use {
                        buildList { while (it.moveToNext()) it.getString(0)?.let { n -> add(n) } }
                    }
            } catch (_: SecurityException) {
                null
            }
        }

    suspend fun block(number: String) =
        withContext(Dispatchers.IO) {
            val values =
                android.content.ContentValues().apply {
                    put(BlockedNumbers.COLUMN_ORIGINAL_NUMBER, number)
                }
            checkNotNull(context.contentResolver.insert(BlockedNumbers.CONTENT_URI, values))
            Unit
        }

    suspend fun unblock(number: String) =
        withContext(Dispatchers.IO) {
            BlockedNumberContract.unblock(context, number)
            Unit
        }
}

class SilencedCalls(context: Context) {
    private val store = PrivateStore(context.applicationContext)

    suspend fun load(): List<SilencedCall> =
        withContext(Dispatchers.IO) {
            store.read(KEY)?.let { Json.decodeFromString<List<SilencedCall>>(it) }.orEmpty()
        }

    suspend fun add(call: SilencedCall) =
        withContext(Dispatchers.IO) {
            store.write(KEY, Json.encodeToString((listOf(call) + load()).take(50)))
        }

    private companion object {
        const val KEY = "silenced.v1"
    }
}

/** Android asks this before a call rings. It must answer quickly, or the call simply rings. */
class ScreeningService : CallScreeningService() {
    override fun onScreenCall(details: Call.Details) {
        val ring = CallResponse.Builder().build()
        if (details.callDirection != Call.Details.DIRECTION_INCOMING) {
            respondToCall(details, ring)
            return
        }
        scope.launch {
            val prefs = CallSettings.of(applicationContext)
            // The last call from this number may have been silenced. This one is judged anew.
            quiet.remove(details.handle?.schemeSpecificPart.orEmpty())
            if (details.handlePresentation != TelecomManager.PRESENTATION_ALLOWED) quiet.remove("")
            if (!prefs.filterSpam && !prefs.silenceUnknown && !prefs.silencePrivate) {
                respondToCall(details, ring)
                return@launch
            }
            val shown = details.handlePresentation == TelecomManager.PRESENTATION_ALLOWED
            val number = if (shown) details.handle?.schemeSpecificPart.orEmpty() else ""
            val forged =
                Build.VERSION.SDK_INT >= 30 &&
                    details.callerNumberVerificationStatus == Connection.VERIFICATION_STATUS_FAILED
            // When contacts cannot be read in time, the call rings. A friend must get through.
            val saved =
                number.isNotBlank() &&
                    withTimeoutOrNull(2_500) {
                        try {
                            initRegion(applicationContext)
                            deviceRepositories(applicationContext).contacts.known(number)
                        } catch (e: kotlinx.coroutines.CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            true
                        }
                    } != false
            val why = screen(number, saved, forged, prefs)
            if (why != null) quiet[number] = System.currentTimeMillis()
            respondToCall(
                details,
                if (why == null) ring else CallResponse.Builder().setSilenceCall(true).build(),
            )
            if (why != null)
                try {
                    SilencedCalls(applicationContext)
                        .add(SilencedCall(number, System.currentTimeMillis(), why))
                } catch (_: java.io.IOException) {
                    // The call is in the history either way.
                }
        }
    }

    companion object {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private val quiet = java.util.concurrent.ConcurrentHashMap<String, Long>()

        /** Whether a call from this number, ringing now, was silenced. */
        internal fun silenced(number: String): Boolean =
            quiet[number].let { it != null && System.currentTimeMillis() - it < 120_000 }
    }
}
