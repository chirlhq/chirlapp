package app.chirl

import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.chirl.look.*

/** The first page with [first], and later the page in Settings. Nothing on either is required to go on. */
@Composable
fun Setup(state: AppState, request: (Access) -> Unit, first: Boolean = false, finish: () -> Unit) =
    if (first) Welcome(state, request, finish) else AccessPage(state, request, finish)

/** What one kind of access gives, and why Chirl wants it. */
private class Ask(val icon: ImageVector, val title: String, val why: String, vararg val needs: Access)

@Composable
private fun Welcome(state: AppState, request: (Access) -> Unit, finish: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    FootPage({
        state.error?.let { Text(it, color = colors.error) }
        BigButton("Continue", height = 64.dp, tap = finish)
        Text(
            "You can turn these on later in Settings.",
            Modifier.fillMaxWidth(),
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.bodyMedium,
            color = colors.onSurfaceVariant,
        )
    }) {
        Bird(Modifier.padding(start = 4.dp, top = 24.dp).size(112.dp, 105.dp), Pose.Attentive)
        BigWords("Everyone you talk to, in one place", "Calls, texts and notes sit together under each person. Nothing leaves this phone.")
        Spacer(Modifier.height(20.dp))
        listOf(
                Ask(Glyph.Phone, "Calls", "To ring, answer and block spam", Access.Phone),
                Ask(Glyph.Message, "Texts", "To send them and sort your inbox", Access.Sms),
                Ask(Glyph.People, "Contacts", "To show names, not numbers", Access.Contacts),
                // Android asks about these two one after the other.
                Ask(Glyph.Bell, "Reminders and alerts", "To tell you on time", Access.Notifications, Access.Alarms),
            )
            .forEach { AskFor(it, state, request) }
    }
}

/** The large words at the top of a page that is seen once. */
@Composable
internal fun BigWords(title: String, detail: String) {
    Text(title, Modifier.padding(start = 4.dp, top = 24.dp).semantics { heading() }, style = MaterialTheme.typography.displayMedium)
    if (detail.isNotEmpty())
        Text(
            detail,
            Modifier.padding(start = 4.dp, top = 12.dp),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
}

@Composable
private fun AccessPage(state: AppState, request: (Access) -> Unit, finish: () -> Unit) {
    PageBody(0.dp) {
        SectionHead("Make Chirl your")
        AskFor(Ask(Glyph.Phone, "Phone app", "To ring, answer and block", Access.Phone), state, request)
        AskFor(Ask(Glyph.Message, "SMS app", "To send texts and keep them in order", Access.Sms), state, request)
        // The page that shows where the texts went comes once, also when they are allowed only now.
        if (state.grants[Access.Sms] == Grant.Ready && state.prefs?.movedIn == false)
            SettingRow(Glyph.Done, "Your texts are sorted", "See where they went", click = finish)
        SectionHead("Let Chirl use")
        AskFor(Ask(Glyph.People, "Contacts", "To show names, not numbers", Access.Contacts), state, request)
        AskFor(Ask(Glyph.Bell, "Notifications", "To tell you about calls and texts", Access.Notifications), state, request)
        AskFor(Ask(Glyph.Clock, "Alarms and reminders", "So reminders come on the minute", Access.Alarms), state, request)
        SectionHead("Never asked for")
        SettingRow(Glyph.Shield, "Internet", "Chirl can’t go online, so nothing can leave")
        state.error?.let { Text(it, Modifier.padding(top = 8.dp), color = MaterialTheme.colorScheme.error) }
        Footnote("Said no twice? Android then hides its question. Turn on opens the right settings page instead.")
    }
}

@Composable
private fun AskFor(ask: Ask, state: AppState, request: (Access) -> Unit) {
    val grants = ask.needs.map { it to (state.grants[it] ?: Grant.Unavailable) }
    val open = grants.firstOrNull { it.second == Grant.Ask || it.second == Grant.Settings }?.first
    OfferRow(
        ask.title,
        when {
            open != null || grants.all { it.second == Grant.Ready } -> ask.why
            grants.any { it.second == Grant.NeedsHandler } -> "This version can’t do it"
            else -> "Not on this phone"
        },
        { Lead(ask.icon) },
    ) { place ->
        if (open != null)
            SpringButton({ request(open) }, place.heightIn(min = 48.dp).semantics { contentDescription = "Turn on " + ask.title }, contentPadding = PaddingValues(horizontal = 14.dp)) {
                Text("Turn on")
            }
        else if (grants.all { it.second == Grant.Ready }) OnMark()
    }
}
