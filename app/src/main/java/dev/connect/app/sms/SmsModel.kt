package dev.connect.app.sms

import dev.connect.app.Interaction
import dev.connect.app.addressKey
import kotlinx.serialization.Serializable

/** Stored in the provider's error_code when Android never reported a result. */
const val UNCONFIRMED = 9001

/** One attempt to send a message row. Callbacks from an earlier attempt are ignored. */
@Serializable
data class SendAttempt(
    val row: Long,
    val attempt: Int,
    val parts: Int,
    val startedAt: Long,
    val sent: Set<Int> = emptySet(),
    val delivered: Set<Int> = emptySet(),
    val failed: Boolean = false,
    val undelivered: Boolean = false,
) {
    val allSent
        get() = !failed && sent.size == parts

    val allDelivered
        get() = allSent && delivered.size == parts

    fun sentPart(part: Int, ok: Boolean) =
        when {
            part !in 0 until parts || failed || part in sent -> this
            ok -> copy(sent = sent + part)
            else -> copy(failed = true)
        }

    fun deliveredPart(part: Int) =
        if (part in 0 until parts) copy(delivered = delivered + part) else this

    /** No result can still be on its way after a restart or a long wait. */
    fun lost(now: Long, restarted: Boolean) =
        !failed && !allSent && (restarted || now - startedAt > 10 * 60_000)
}

enum class Delivery {
    Delivered,
    Pending,
    Failed,
}

/** TP-Status from a GSM 03.40 status report. */
fun deliveryStatus(status: Int): Delivery =
    when (status) {
        in 0x00..0x1F -> Delivery.Delivered
        in 0x20..0x3F -> Delivery.Pending
        else -> Delivery.Failed
    }

sealed interface LineChoice {
    data class Ready(val id: Int) : LineChoice

    /** More than one SIM and no default. */
    data object Ask : LineChoice

    /** The chosen SIM, or any SIM, is missing. Never fall back to another line. */
    data object Missing : LineChoice
}

fun chooseLine(active: List<Int>, default: Int, chosen: Int?): LineChoice =
    when {
        chosen != null -> if (chosen in active) LineChoice.Ready(chosen) else LineChoice.Missing
        active.isEmpty() -> LineChoice.Missing
        active.size == 1 -> LineChoice.Ready(active.single())
        default in active -> LineChoice.Ready(default)
        else -> LineChoice.Ask
    }

data class Conversation(val address: String, val messages: List<Interaction>) {
    val latest
        get() = messages.first()

    val unread = messages.count { it.unread }
}

/** Expects newest first and keeps that order. */
fun conversations(messages: List<Interaction>): List<Conversation> =
    messages.groupBy { it.address }.map { (address, list) -> Conversation(address, list) }

private const val GROUP = "Group "

/** Letters in this name keep it from being dialled. The order of the members does not matter. */
fun groupId(members: List<String>) =
    GROUP + members.map(::addressKey).distinct().sorted().joinToString(", ")

/** Null for a conversation with one person. */
fun groupMembers(number: String): List<String>? =
    if (number.startsWith(GROUP)) number.removePrefix(GROUP).split(", ") else null

/** Names such as VM-HDFCBK identify a sender but cannot receive a text. */
fun canReply(number: String) = number.any(Char::isDigit) && number.none(Char::isLetter)

/** One to three emoji and nothing else. These are drawn large. */
fun emojiOnly(text: String): Boolean {
    var count = 0
    var joined = false
    var flag = false
    val value = text.trim()
    var at = 0
    while (at < value.length) {
        val code = value.codePointAt(at)
        at += Character.charCount(code)
        when (code) {
            0x200D -> joined = true
            // Colour form, skin tones and the hidden letters of regional flags.
            0xFE0F, in 0x1F3FB..0x1F3FF, in 0xE0020..0xE007F -> if (count == 0) return false
            in 0x1F1E6..0x1F1FF -> {
                // Two letters make one flag.
                if (!flag) count++
                flag = !flag
                continue
            }
            in 0x1F000..0x1FAFF, in 0x2600..0x27BF, in 0x2B00..0x2BFF, in 0x2300..0x23FF -> {
                if (!joined) count++
                joined = false
            }
            else -> {
                // Signs such as the one for male or female only follow a joiner.
                if (!joined) return false
                joined = false
            }
        }
        flag = false
    }
    return count in 1..3
}

data class ComposeRequest(val number: String, val body: String)

/** Reads the part after `sms:` or `smsto:`. Returns null unless there is exactly one recipient. */
fun composeRequest(address: String, extraBody: String?): ComposeRequest? {
    val recipients =
        address.substringBefore('?').split(',', ';').map(String::trim).filter(String::isNotEmpty)
    val number = recipients.singleOrNull()?.takeIf { it.length <= 80 } ?: return null
    val query =
        address.substringAfter('?', "").split('&').firstOrNull { it.startsWith("body=") }
    val body = extraBody ?: query?.removePrefix("body=").orEmpty()
    return ComposeRequest(number, body.take(5000))
}
