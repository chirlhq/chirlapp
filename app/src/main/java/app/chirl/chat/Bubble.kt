package app.chirl.chat

import app.chirl.look.*
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import app.chirl.smart.findLinks
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.chirl.*
import app.chirl.sms.*
import androidx.compose.ui.semantics.heading

/** One text, with its photo, its code and what became of it. */
@Composable
internal fun Bubble(
    message: Interaction,
    download: () -> Unit,
    report: (String) -> Unit,
    go: (Screen) -> Unit,
    busy: Boolean,
    starred: Boolean,
    /** Its links stay off. */
    suspicious: Boolean,
    /** More follows at once, so the tail and the time wait for the last one. */
    goesOn: Boolean,
    /** How many people get what you write. */
    readers: Int,
    retry: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val mine = !message.incoming
    val failed = message.failed || message.undelivered
    Column(
        Modifier.fillMaxWidth().padding(top = 3.dp, bottom = if (goesOn) 0.dp else 6.dp),
        horizontalAlignment = if (mine) Alignment.End else Alignment.Start,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        val shape = if (goesOn) Corners.Note else if (mine) Corners.Mine else Corners.Theirs
        val text = message.written
        message.media.forEach { MediaTile(it, shape, go, report) }
        message.download?.let { DownloadCard(message, it, shape, download) }
        // A photo without text has no caption, and a waiting one has nothing to show yet.
        if (text.isNotBlank() && emojiOnly(text))
            Text(text, Modifier.padding(horizontal = 8.dp), style = MaterialTheme.typography.displayMedium)
        else if (text.isNotBlank() || (message.media.isEmpty() && message.download == null))
            Said(mine, tail = !goesOn, failed = failed) {
                Text(
                    // A suspicious link stays off until the person says that the sender is fine.
                    if (suspicious) struckLinks(text)
                    // A link in your own bubble keeps the colour of the words, which is easy to read there.
                    else linked(text, if (failed) colors.onErrorContainer else if (mine) colors.onPrimary else colors.primary),
                    Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                )
            }
        if (message.code != null) CopyCode(message)
        if (failed) Unsent(message, busy, retry)
        else if (!goesOn || starred)
            Row(
                Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (starred) Icon(Glyph.StarOn, "Starred", Modifier.size(14.dp), colors.primary)
                Text(
                    message.time +
                        when {
                            suspicious && findLinks(text).isNotEmpty() -> ". The link is off"
                            !mine -> ""
                            message.pending -> ", sending"
                            message.delivered && readers > 1 -> if (readers == 2) ", delivered to both" else ", delivered to all"
                            message.delivered -> ", delivered"
                            else -> ", sent"
                        },
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
            }
    }
}

/** What went wrong, and the way out of it beside it. */
@Composable
private fun Unsent(message: Interaction, busy: Boolean, retry: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            when {
                message.undelivered -> "Not delivered"
                message.unconfirmed -> "May not have gone out"
                else -> "Not sent"
            },
            style = MaterialTheme.typography.labelLarge,
            color = colors.error,
        )
        TextButton(retry, Modifier.heightIn(min = 48.dp), enabled = !busy, contentPadding = PaddingValues(horizontal = 10.dp)) {
            Text(if (busy) "Trying" else "Try again", style = MaterialTheme.typography.labelLarge)
        }
    }
}

/** A scam that talks about a bill can be checked against the real one. */
internal val BILLS = Regex("""\b(?:bill|electric\w*|power|gas|water)\b""", RegexOption.IGNORE_CASE)

/** Says why, so the person can judge. It stands above the texts, to be read before them. */
@Composable
internal fun ScamCard(signs: List<String>, honest: String?, block: () -> Unit, trust: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    SpeakCard(Modifier.padding(top = 8.dp, bottom = 8.dp), colors.errorContainer, colors.onErrorContainer, padding = PaddingValues(20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(Glyph.Warn, null, Modifier.size(28.dp))
            Text("This may be a scam", Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
        }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            signs.forEachIndexed { i, sign ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("${i + 1}", Modifier.widthIn(min = 12.dp), style = MaterialTheme.typography.titleSmall)
                    Text(sign, style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
        honest?.let { Text("Your real bills come from $it.", style = MaterialTheme.typography.titleSmall) }
        Joined(
            listOf(
                Part("Block and delete", Glyph.Block, share = 1.4f, tap = block),
                Part("Not a scam", tap = trust),
            ),
            quiet = colors.surfaceContainerLowest,
            main = 0,
            height = 52.dp,
            strong = colors.error,
            onStrong = colors.onError,
        )
    }
}

/** The words as they came, with each link struck out and not tappable. */
@Composable
private fun struckLinks(text: String): AnnotatedString {
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    return remember(text, quiet) {
        buildAnnotatedString {
            append(text)
            findLinks(text).forEach { addStyle(SpanStyle(color = quiet, textDecoration = TextDecoration.LineThrough), it.range.first, it.range.last + 1) }
        }
    }
}

/** Web and mail addresses underlined in the link colour. Tapping one opens it. */
@Composable
internal fun linked(text: String, color: Color = MaterialTheme.colorScheme.primary): AnnotatedString {
    return remember(text, color) {
        val links = findLinks(text)
        if (links.isEmpty()) AnnotatedString(text)
        else
            buildAnnotatedString {
                append(text)
                val style = TextLinkStyles(SpanStyle(color = color, textDecoration = TextDecoration.Underline))
                links.forEach { addLink(LinkAnnotation.Url(it.target, style), it.range.first, it.range.last + 1) }
            }
    }
}
