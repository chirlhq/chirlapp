package app.chirl.chat

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.chirl.*
import app.chirl.look.*
import app.chirl.phone.displayNumber
import app.chirl.smart.Channel
import app.chirl.smart.Lane
import app.chirl.smart.MoneyKind
import app.chirl.smart.Payment
import app.chirl.smart.codeLine
import app.chirl.smart.friendlySender
import app.chirl.smart.isService
import app.chirl.smart.moneyLine
import app.chirl.smart.senderName
import androidx.compose.material3.*
import app.chirl.sms.Conversation

/* How Messages names who wrote, and what stands in front of the name. */

/** "Kabir and Priya", or "Kabir, Priya and Mum". */
internal fun joinNames(names: List<String>): String =
    if (names.size < 2) names.joinToString() else names.dropLast(1).joinToString(", ") + " and " + names.last()

internal val Person.first
    get() = name.substringBefore(' ')

/** First names are enough where everyone stands together. */
@Composable
internal fun AppState.groupName(members: List<String>) = joinNames(members.map { owner(it)?.first ?: displayNumber(it) })

/** What the sender calls itself in its own texts. */
@Composable
internal fun senderTitle(number: String, texts: List<Interaction>): String =
    if (number.isBlank()) "Unknown sender"
    else if (!isService(number)) displayNumber(number)
    else remember(number, texts.firstOrNull()?.id) { friendlySender(number, texts.filter { it.incoming }.take(6).map { it.label }) }

/** The saved name, or what the sender calls itself. */
internal fun AppState.nameOf(message: Interaction): String =
    owner(message.number)?.name
        ?: names[senderName(message.number)]
        ?: friendlySender(message.number, listOf(message.label))

/** The picture of a business says what it sends. A person keeps their face. */
@Composable
internal fun SenderFace(conversation: Conversation, person: Person?, lane: Lane, payment: Payment?, state: AppState) {
    val latest = conversation.latest
    if (person != null || latest.members.isNotEmpty() || !isService(latest.number)) {
        if (latest.members.isNotEmpty()) GroupFace(latest.members, state) else Face(person, number = latest.number)
        return
    }
    if (lane == Lane.Offers) Lead(Glyph.Tag, MaterialTheme.colorScheme.surfaceContainer, MaterialTheme.colorScheme.onSurface)
    else Lead(senderIcon(conversation, lane, payment, state))
}

private fun senderIcon(conversation: Conversation, lane: Lane, payment: Payment?, state: AppState): ImageVector {
    val address = conversation.address
    return when {
        payment != null || lane == Lane.Money ->
            when {
                payment?.money?.channel == Channel.Card -> Glyph.Card
                payment?.money?.kind == MoneyKind.Bill -> Glyph.Receipt
                else -> Glyph.Bank
            }
        state.parcels.any { it.message.address == address } -> Glyph.Box
        state.journeys.any { it.message.address == address } -> state.journeys.first { it.message.address == address }.trip.kind.icon()
        conversation.latest.code != null -> Glyph.Key
        else -> Glyph.Shop
    }
}

/** Two of the people, one a little over the other. */
@Composable
internal fun GroupFace(members: List<String>, state: AppState, size: Dp = 52.dp) {
    if (members.size < 2) return Face(null, size, group = true)
    Box(Modifier.size(size)) {
        val each = size * .7f
        Face(state.owner(members[0]), each, number = members[0])
        Box(Modifier.align(Alignment.BottomEnd)) { Face(state.owner(members[1]), each, number = members[1]) }
    }
}

/** The newest text in one line. A bank and a code say it shorter than the text does. */
internal fun rowWords(latest: Interaction, payment: Payment?): String {
    val code = latest.code
    return when {
        latest.failed -> "Not sent: " + latest.label
        !latest.incoming -> "You: " + latest.label
        code != null -> codeLine(code, latest.label)
        else -> payment?.let { moneyLine(it.money) } ?: latest.label
    }
}
