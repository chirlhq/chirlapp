package app.chirl.chat

import app.chirl.look.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import app.chirl.*
import app.chirl.art.Art
import app.chirl.art.EmptyState
import app.chirl.smart.codePurpose
import app.chirl.smart.senderName
import app.chirl.sms.CODE_LIFE
import app.chirl.sms.copyCode
import kotlinx.coroutines.delay

/** A code whose text gives no time counts as new for this long. */
private const val FRESH = 10 * 60_000L

private fun Interaction.goodUntil() = codeExpiry ?: (timestamp + FRESH)

/** The newest code that can still be used, if there is one. */
internal fun liveCode(codes: List<Interaction>, now: Long): Interaction? =
    codes.firstOrNull()?.takeIf { it.goodUntil() > now && it.incoming }

/** Milliseconds until [until], a new value every second. */
@Composable
private fun remaining(until: Long): Long {
    val left by
        produceState(until - System.currentTimeMillis(), until) {
            // A new code must not start with the last value of the one before.
            value = until - System.currentTimeMillis()
            while (value > 0) {
                delay(1_000)
                value = until - System.currentTimeMillis()
            }
        }
    return left
}

private fun leftWords(left: Long): String =
    when {
        left <= 0 -> "Expired"
        left < 60_000 -> "${left / 1_000} sec left"
        left < 3_600_000 -> "${(left + 59_999) / 60_000} min left"
        else -> "${(left + 3_599_999) / 3_600_000} hours left"
    }

/** Counts down only when the text said how long the code lasts. */
@Composable
internal fun timeLeft(expiry: Long?): String? = expiry?.let { leftWords(remaining(it)) }

/** "Quikpy login code", with the name as the text itself writes it. */
private fun codeTitle(message: Interaction, name: String?): String = codeTitle(message.label, message.number, name)

internal fun codeTitle(body: String, number: String, name: String?): String {
    val sender = senderName(number)
    val who = name ?: Regex("\\b" + Regex.escape(sender) + "\\b", RegexOption.IGNORE_CASE).find(body)?.value ?: sender
    val what = codePurpose(body)?.substringBefore(" ₹")?.lowercase()
    return listOfNotNull(who, what, "code").joinToString(" ")
}

private val WARNS = Regex("""\b(?:share|disclose|reveal)\b""", RegexOption.IGNORE_CASE)

/** The code of this moment, large enough to read while typing it somewhere else. */
@Composable
internal fun LiveCode(message: Interaction, state: AppState, large: Boolean) {
    val code = message.code ?: return
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val left = message.codeExpiry?.let { remaining(it) }
    val copy = { copyCode(context, code.value) }
    SpeakCard(
        shape = if (large) Corners.Card else Corners.Ask,
        padding = if (large) PaddingValues(20.dp) else PaddingValues(start = 18.dp, end = 18.dp, top = 16.dp, bottom = 18.dp),
        gap = if (large) 14.dp else 12.dp,
    ) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
            Text(codeTitle(message, state.owner(message.number)?.name), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            Text(left?.let(::leftWords) ?: message.time, style = MaterialTheme.typography.titleSmall)
        }
        val digits: @Composable (Int, Modifier) -> Unit = { size, place ->
            Capped {
                Text(
                    code.spaced,
                    // Read out one by one, as a person would say it.
                    place.semantics { contentDescription = code.value.toList().joinToString(" ") },
                    maxLines = 1,
                    style = MaterialTheme.typography.displayMedium.copy(fontSize = size.sp, lineHeight = (size + 5).sp, letterSpacing = (if (large) 0f else .02f).em, fontFeatureSettings = "tnum"),
                )
            }
        }
        if (large) {
            digits(62, Modifier)
            val whole = message.codeExpiry?.minus(message.timestamp)
            if (left != null && whole != null && whole > 0)
                Box(Modifier.fillMaxWidth().height(8.dp).clip(Corners.Tile).background(colors.background).silent()) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth((left.toFloat() / whole).coerceIn(0f, 1f)).background(colors.primary, Corners.Tile))
                }
            CopyButton(Modifier.fillMaxWidth(), height = 60.dp, copy = copy)
            if (WARNS.containsMatchIn(message.label))
                Text("The sender says: never share this code.", style = MaterialTheme.typography.bodyMedium)
        } else if (cramped()) {
            digits(42, Modifier)
            CopyButton(Modifier.fillMaxWidth(), copy = copy)
        } else
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                digits(42, Modifier.weight(1f))
                CopyButton(Modifier.widthIn(min = 112.dp), copy = copy)
            }
    }
}

/** Under a text with a code, in its conversation. */
@Composable
internal fun CopyCode(message: Interaction) {
    val code = message.code ?: return
    val context = LocalContext.current
    val left = timeLeft(message.codeExpiry)
    Row(Modifier.padding(top = 4.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        CopyButton(label = "Copy ${code.spaced}", height = 48.dp) { copyCode(context, code.value) }
        left?.let { When(it) }
    }
}

@Composable
internal fun ColumnScope.CodesList(state: AppState, go: (Screen) -> Unit, trash: (List<Interaction>, () -> Unit) -> Unit) {
    // Found with the rest of the history, off the main thread.
    val all = state.codes
    val now = System.currentTimeMillis()
    val live = remember(all) { liveCode(all, now) }
    val earlier = remember(all) { all.filter { it.id != live?.id } }
    // A code from someone you know may be part of a conversation.
    val old = earlier.filter { it.timestamp < now - CODE_LIFE && it.personId.isEmpty() && state.prefs?.starred(it) != true }
    LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(top = 6.dp, bottom = 32.dp)) {
        if (state.messages == Content.Loading) item { Loading() }
        else if (all.isEmpty()) item { EmptyState(Art.Wheels, "No codes", "Login and payment codes from your texts wait here, ready to copy.") }
        live?.let { item(key = "live") { LiveCode(it, state, large = true) } }
        if (earlier.isNotEmpty()) {
            item(key = "earlier") {
                app.chirl.look.SectionHead("Earlier", action = if (old.isEmpty()) null else "Delete old codes") { trash(old) {} }
            }
            itemsIndexed(earlier, key = { _, it -> it.id }) { i, code -> ListRow(i, earlier.size) { CodeRow(code, state, go) } }
        }
        item(key = "foot") {
            Footnote(
                when (val days = state.prefs?.codesFor ?: 1) {
                    0 -> "Codes stay until you delete them."
                    1 -> "New codes move to Trash after 24 hours. Codes from your contacts stay."
                    else -> "New codes move to Trash after $days days. Codes from your contacts stay."
                } + " The lock screen never shows a code."
            )
        }
    }
}

/** A code from before. One that no longer works is struck out, and its words say so too. */
@Composable
private fun CodeRow(message: Interaction, state: AppState, go: (Screen) -> Unit) {
    val code = message.code ?: return
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val purpose = codePurpose(message.label)
    // A delivery code is for the door, so it lasts until the parcel comes.
    val until = message.codeExpiry ?: (message.timestamp + if (purpose == "Delivery") CODE_LIFE else 3_600_000L)
    val over = until <= System.currentTimeMillis()
    Row(
        Modifier.fillMaxWidth()
            .clickable(onClickLabel = "Open message") { go(Screen(Page.Chat, message.number, message.id)) }
            .padding(start = 18.dp, end = 14.dp, top = 14.dp, bottom = 14.dp),
        Arrangement.spacedBy(12.dp),
        Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Faint(state.owner(message.number)?.name ?: message.number, 14)
            Text(
                code.spaced,
                style = MaterialTheme.typography.headlineSmall.copy(fontSize = 27.sp, lineHeight = 34.sp, letterSpacing = .02.em, fontFeatureSettings = "tnum"),
                color = if (over) colors.onSurfaceVariant else colors.onSurface,
                textDecoration = if (over) Struck else null,
            )
            Text(
                listOfNotNull(
                        purpose?.let { if (it.startsWith("Payment ₹")) it.removePrefix("Payment ") + " payment" else it } ?: "Code",
                        dayWords(dayOf(message.timestamp)).let { if (it == "today") message.time else it + " " + message.time },
                        if (over) "no longer works" else null,
                    )
                    .joinToString(", "),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
        }
        if (!over) CopyDot("Copy " + code.value) { copyCode(context, code.value) }
    }
}
