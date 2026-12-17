@file:Suppress("DEPRECATION")

package dev.connect.app.phone

import android.content.Context
import android.os.Build
import android.telecom.PhoneAccount
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import dev.connect.app.Preferences
import dev.connect.app.data.PrivateStore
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

fun lineLabel(context: Context, line: PhoneAccountHandle): String =
    context.getSystemService(TelecomManager::class.java).getPhoneAccount(line)?.label?.toString()
        ?: "SIM"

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
    val manager = context.getSystemService(TelecomManager::class.java)
    return accounts(context).filter {
        manager.getPhoneAccount(it)?.hasCapabilities(PhoneAccount.CAPABILITY_VIDEO_CALLING) == true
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

    fun of(context: Context): Preferences =
        known
            ?: try {
                (PrivateStore(context).read("preferences.v1")?.let {
                        json.decodeFromString<Preferences>(it)
                    } ?: Preferences())
                    .also { known = it }
            } catch (_: Exception) {
                // Locked storage must not stop a call.
                Preferences()
            }
}
