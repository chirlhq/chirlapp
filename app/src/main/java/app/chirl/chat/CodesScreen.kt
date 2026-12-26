package app.chirl.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import app.chirl.*
import app.chirl.art.Art
import app.chirl.art.EmptyState
import app.chirl.look.*
import app.chirl.smart.CodeStand
import app.chirl.smart.codeLife
import app.chirl.smart.codePurpose
import app.chirl.smart.stand
import app.chirl.smart.friendlySender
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
internal fun codeTitle(body: String, number: String, name: String?): String {
    val who = name ?: friendlySender(number, listOf(body))
    val what = codePurpose(body)?.substringBefore(" ₹")?.lowercase()
    return listOfNotNull(who, what, "code").joinToString(" ")
}

/** The code of this moment, as large as the page. Messages has a thin strip for it. */
@Composable
private fun LiveCode(message: Interaction, state: AppState) {
    val code = message.code ?: return
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val left = message.codeExpiry?.let { remaining(it) }
    Column(Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 4.dp, bottom = 6.dp), Arrangement.spacedBy(14.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
            // The page is called Codes already.
            Text(codeTitle(message.label, message.number, state.nameOf(message)).removeSuffix(" code"), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            Text(
                if (left == null) message.time else if (left > 0) clockLeft(left) + " left" else "Expired",
                style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
            )
        }
        // Read out one by one, as a person would say it.
        HugeSum(code.spaced, Modifier.semantics { contentDescription = code.value.toList().joinToString(" ") })
        val whole = message.codeExpiry?.minus(message.timestamp)
        if (left != null && whole != null && whole > 0)
            Box(Modifier.fillMaxWidth().height(8.dp).clip(Corners.Tile).background(colors.surfaceContainerHigh).silent()) {
                Box(Modifier.fillMaxHeight().fillMaxWidth((left.toFloat() / whole).coerceIn(0f, 1f)).background(colors.primary, Corners.Tile))
            }
        CopyButton(Modifier.fillMaxWidth(), "Copy code", 60.dp) { copyCode(context, message) }
        Faint(
            if (codePurpose(message.label) == "Delivery") "Give it only once the parcel is in your hands."
            else "Never read a code out to someone who calls you.",
            14,
        )
    }
}

/** Under a text with a code, in its conversation. */
@Composable
internal fun CopyCode(message: Interaction) {
    val code = message.code ?: return
    val context = LocalContext.current
    val left = timeLeft(message.codeExpiry)
    Row(Modifier.padding(top = 4.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        CopyButton(label = "Copy ${code.spaced}", height = 48.dp) { copyCode(context, message) }
        left?.let { When(it) }
    }
}

@Composable
internal fun ColumnScope.CodesList(state: AppState, go: (Screen) -> Unit, trash: (List<Interaction>, () -> Unit) -> Unit) {
    PageHead { SpringIconButton({ go(Screen(Page.Rules)) }) { Icon(Glyph.Sliders, "Rules for codes") } }
    // Found with the rest of the history, off the main thread.
    val all = state.codes
    // A code that ends while the page is open moves down by itself.
    val now by produceState(System.currentTimeMillis(), all) {
        while (true) {
            value = System.currentTimeMillis()
            delay(5_000)
        }
    }
    val live = liveCode(all, now)
    val (over, open) =
        remember(all, live?.id, state.copied, now) {
            all.filter { it.id != live?.id }
                .map { it to codeLife(it.label, it.timestamp, it.codeExpiry).stand(state.copied[it.starKey], now) }
                .partition { (_, stand) -> stand != CodeStand.Open && stand != CodeStand.Copied }
        }
    // A code from someone you know may be part of a conversation.
    val old = over.map { it.first }.filter { it.timestamp < now - CODE_LIFE && it.personId.isEmpty() && state.prefs?.starred(it) != true }
    LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(top = 6.dp, bottom = 32.dp)) {
        if (state.messages == Content.Loading) item { Loading() }
        else if (all.isEmpty()) item { EmptyState(Art.Wheels, "No codes", "Login and payment codes from your texts wait here, ready to copy.") }
        live?.let { item(key = "live") { LiveCode(it, state) } }
        fun rows(list: List<Pair<Interaction, CodeStand>>) = items(list, key = { it.first.id }) { (code, stand) -> CodeRow(code, stand, state, go) }
        if (open.isNotEmpty()) {
            item(key = "open") { SectionHead("Still useful") }
            rows(open)
        }
        if (over.isNotEmpty()) {
            item(key = "over") { SectionHead("Copied or ended", action = if (old.isEmpty()) null else "Delete old codes") { trash(old) {} } }
            rows(over)
        }
        item(key = "foot") {
            Footnote(
                when (val days = state.prefs?.codesFor ?: 1) {
                    0 -> "Codes stay until you delete them."
                    1 -> "New codes move to Trash after a day, but codes from your contacts stay."
                    else -> "New codes move to Trash after $days days, but codes from your contacts stay."
                } + " The lock screen never shows one."
            )
        }
    }
}

/** What is known about a code, and no more than that. */
internal fun standWords(stand: CodeStand, sent: Long, copied: Long?, until: Long): String =
    when (stand) {
        CodeStand.Open -> whenLabel(sent).removePrefix("at ")
        CodeStand.Copied -> "copied " + whenLabel(copied ?: sent)
        CodeStand.Used -> "copied " + whenLabel(copied ?: sent)
        CodeStand.Ended -> "ended " + whenLabel(until)
        // Its text never said how long it lasts, so only its age is certain.
        CodeStand.Old -> "sent " + whenLabel(sent)
    }

/** A code from before. One that no longer works is struck out, and its words say so too. */
@Composable
private fun CodeRow(message: Interaction, stand: CodeStand, state: AppState, go: (Screen) -> Unit) {
    val code = message.code ?: return
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val open = stand == CodeStand.Open || stand == CodeStand.Copied
    val purpose =
        codePurpose(message.label)?.let {
            when {
                it.startsWith("Payment ₹") -> it.removePrefix("Payment ") + " payment"
                it == "Delivery" -> if ("driver" in message.label.lowercase()) "for the driver" else "for the delivery"
                else -> it.lowercase()
            }
        }
    val digits =
        MaterialTheme.typography.titleLarge
            .copy(fontFeatureSettings = "tnum", textDecoration = if (open) null else Struck, color = if (open) colors.onSurface else colors.onSurfaceVariant)
            .toSpanStyle()
    PlainRow(
        if (stand == CodeStand.Used) Glyph.Check else Glyph.Key,
        AnnotatedString(code.spaced, digits),
        detail =
            listOfNotNull(
                    state.nameOf(message),
                    purpose,
                    standWords(stand, message.timestamp, state.copied[message.starKey], codeLife(message.label, message.timestamp, message.codeExpiry).until),
                )
                .joinToString(", "),
        trail = if (open) ({ CopyDot("Copy " + code.value) { copyCode(context, message) } }) else null,
    ) {
        go(Screen(Page.Chat, message.number, message.id))
    }
}
