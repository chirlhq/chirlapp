@file:Suppress("DEPRECATION")

package app.chirl.phone

import android.content.Context
import android.os.Build
import android.telecom.PhoneAccount
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import app.chirl.Preferences
import app.chirl.data.PrivateStore
import kotlinx.serialization.json.Json

/** Saved in place of a SIM when the person wants to choose for each call. */
const val ASK = "ask"

internal sealed interface LineUse {
    /** There is nothing to choose, or the choice is left to Android. */
    data object Auto : LineUse

    data class Line(val key: String) : LineUse

    data object Ask : LineUse

    /** The chosen SIM is gone. Another one could cost more, so it is never used without asking. */
    data object Missing : LineUse
}

/** [person] is the choice for one contact and comes before [general]. Empty means no choice. */
internal fun chooseLine(general: String, person: String, available: List<String>): LineUse {
    val choice = person.ifEmpty { general }
    return when {
        choice.isEmpty() -> LineUse.Auto
        choice == ASK -> if (available.size > 1) LineUse.Ask else LineUse.Auto
        choice in available -> LineUse.Line(choice)
        // Without any SIM the call itself explains what is wrong.
        available.isEmpty() -> LineUse.Auto
        else -> LineUse.Missing
    }
}

val PhoneAccountHandle.key: String
    get() = componentName.flattenToShortString() + "/" + id

/** Newer Android tells only the phone app about a SIM. Anyone else gets no details instead of a crash. */
private fun account(context: Context, line: PhoneAccountHandle): PhoneAccount? =
    try {
        context.getSystemService(TelecomManager::class.java).getPhoneAccount(line)
    } catch (_: SecurityException) {
        null
    }

/** Some phones only say "SIM1", and the carrier is easier to recognise. A name someone typed is kept. */
fun lineLabel(context: Context, line: PhoneAccountHandle): String {
    val label = account(context, line)?.label?.toString()
    return if (plain(label)) carrier(context, line) ?: label?.ifBlank { null } ?: "SIM" else label!!
}

/** Whether a SIM's name says no more than its number. */
internal fun plain(label: String?) =
    label.isNullOrBlank() || Regex("(?i)sim( ?card)?[ -]?\\d*").matches(label.trim())

/** The name stored on the SIM, which stays the same without a signal or while roaming. */
private fun carrier(context: Context, line: PhoneAccountHandle): String? {
    if (Build.VERSION.SDK_INT < 30) return null
    return try {
        val phone = context.getSystemService(TelephonyManager::class.java)
        phone.createForSubscriptionId(phone.getSubscriptionId(line)).simOperatorName?.ifBlank { null }
    } catch (_: SecurityException) {
        null
    }
}

internal class CallLine(val handle: PhoneAccountHandle, val slot: Int, val label: String)

/** SIMs in the order of their slots. Two SIMs can have the same name, so the slot tells them apart. */
internal fun callLines(context: Context): List<CallLine> {
    val lines = accounts(context)
    val slots =
        lines.map {
            if (Build.VERSION.SDK_INT < 30) -1
            else
                try {
                    SubscriptionManager.getSlotIndex(
                        context.getSystemService(TelephonyManager::class.java).getSubscriptionId(it)
                    )
                } catch (_: SecurityException) {
                    -1
                }
        }
    val known = slots.all { it >= 0 } && slots.toSet().size == slots.size
    return lines
        .mapIndexed { i, line ->
            CallLine(line, (if (known) slots[i] else i) + 1, lineLabel(context, line))
        }
        .sortedBy { it.slot }
}

/** Whether a SIM can make video calls over the mobile network. Most carriers do not offer it. */
fun videoLines(context: Context): List<PhoneAccountHandle> {
    return accounts(context).filter {
        account(context, it)?.hasCapabilities(PhoneAccount.CAPABILITY_VIDEO_CALLING) == true
    }
}

/**
 * The saved choices for calls made outside the main screen, such as from an alert or a widget.
 * The main screen sets them, and otherwise they are read when first needed.
 */
object CallSettings {
    @Volatile private var known: Preferences? = null
    private val json = Json { ignoreUnknownKeys = true }

    fun set(prefs: Preferences) {
        known = prefs
    }

    /** Also keeps who is muted as hashes, so a muted chat stays quiet if the settings can't be read. */
    fun set(context: Context, prefs: Preferences) {
        set(prefs)
        runCatching {
            backup(context).edit().putStringSet(MUTED, prefs.muted.mapTo(HashSet(), ::mutedHash)).apply()
        }
    }

    /** Counts changes made outside the open app, such as from a Quick Settings tile. */
    val outside = kotlinx.coroutines.flow.MutableStateFlow(0)

    fun of(context: Context): Preferences =
        try {
            read(context)
        } catch (_: Exception) {
            // Locked storage must not stop a call.
            Preferences()
        }

    /** Null while the settings cannot be read, for a rule that must not guess. */
    fun orNull(context: Context): Preferences? = runCatching { read(context) }.getOrNull()

    /** Whether the chat at [key] is muted. Without the settings, the hashed copy answers. */
    fun muted(context: Context, key: String): Boolean =
        try {
            key in read(context).muted
        } catch (_: Exception) {
            mutedHash(key) in runCatching { backup(context).getStringSet(MUTED, null) }.getOrNull().orEmpty()
        }

    private fun read(context: Context): Preferences =
        known
            ?: (PrivateStore(context).read("preferences.v1")?.let { json.decodeFromString<Preferences>(it) }
                    ?: Preferences())
                .also { known = it }

    private fun backup(context: Context) = context.getSharedPreferences("chirl.muted", Context.MODE_PRIVATE)

    private const val MUTED = "muted.hashes"
}

/** A muted chat's address, hashed, so the copy names no numbers. */
internal fun mutedHash(key: String): String =
    java.security.MessageDigest.getInstance("SHA-256")
        .digest(("chirl.muted:" + key).toByteArray())
        .joinToString("") { "%02x".format(it) }
