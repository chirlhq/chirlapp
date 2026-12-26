package app.chirl

import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.chirl.chat.PartMenu
import app.chirl.chat.copyText
import app.chirl.chat.senderTitle
import app.chirl.chat.signsOf
import app.chirl.chat.strangerLine
import app.chirl.look.*
import app.chirl.phone.BlockSheet
import app.chirl.phone.CallMenu
import app.chirl.phone.VideoSheet
import app.chirl.phone.placeVoiceCall
import app.chirl.smart.Written
import app.chirl.smart.findWritten
import app.chirl.smart.isService
import app.chirl.smart.knownCalls
import app.chirl.smart.knownText
import app.chirl.smart.knownWritten
import app.chirl.smart.textsNaming
import app.chirl.sms.canReply
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A number that nobody saved gets the same page as a person, with what the phone knows in place of what you do. */
@Composable
internal fun NumberPage(number: String, state: AppState, model: ConnectModel, go: (Screen) -> Unit, back: () -> Unit) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val address = remember(number) { addressKey(number) }
    val hidden = address.isEmpty()
    val service = isService(number)
    val events =
        remember(state.events, address) {
            state.events.filter { it.personId.isEmpty() && it.address == address && it.members.isEmpty() && (!hidden || it.id.startsWith("call-")) }
        }
    val (calls, texts) = remember(events) { events.partition { it.id.startsWith("call-") } }
    val blocked = state.directory.blocked(number)
    var open by rememberSaveable { mutableStateOf("") }
    // Saved by id, so turning the phone keeps the sheet open.
    var held by rememberSaveable { mutableStateOf<String?>(null) }
    calls.find { it.id == held }?.let { CallMenu(listOf(it), state, model, go) { held = null } }
    when (open) {
        "save" -> SaveSheet(number, state, go) { open = "" }
        "video" -> VideoSheet(Person("", number, number, hue = 3), number) { open = "" }
        "block" ->
            BlockSheet(null, number, { open = "" }) {
                model.block(number, true)
                open = ""
            }
    }
    val now = System.currentTimeMillis()
    val zone = ZoneId.systemDefault()
    // Every text of the last months is looked through, so this stays off the main thread.
    val found by
        produceState<Written?>(null, state.messages, state.people, address) {
            val all = (state.messages as? Content.Ready)?.value.orEmpty()
            value =
                if (hidden || service) null
                else withContext(Dispatchers.Default) { findWritten(number, textsNaming(number, address, all, now) { state.directory.owner(it)?.name }, now) }
        }
    val scam = remember(state.messages, state.people, state.prefs?.trusted, address) { !hidden && state.signsOf(number, texts) != null }
    val shared = remember(state.people, address) { !hidden && state.contacts.count { p -> p.numbers.any { matchNumber(it, number) } } > 1 }
    val lines = callLineNames(state)
    val title = if (hidden) "Private caller" else senderTitle(number, texts)
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 16.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
            BackButton(back)
            Spacer(Modifier.weight(1f))
            if (!hidden) {
                CopyDot("Copy number", Color.Transparent) { copyText(context, number) }
                PartMenu(
                    listOfNotNull(
                        Part("Remind me", Glyph.Bell) { go(Screen(Page.Reminder, number)) },
                        Part("Video call", Glyph.Video) { open = "video" }.takeIf { canReply(number) && !scam },
                    )
                )
            }
        }
        val foot: (@Composable ColumnScope.() -> Unit)? =
            if (hidden || state.blocked == null) null
            else
                ({
                    if (blocked) BigButton("Unblock this number", color = colors.surfaceContainer, ink = colors.onSurface, icon = Glyph.Block, height = 56.dp) { model.block(number, false) }
                    else BigButton("Block this number", color = colors.surfaceContainer, ink = colors.error, icon = Glyph.Block, height = 56.dp) { open = "block" }
                })
        Box(Modifier.weight(1f)) {
            FootList(foot) {
                item(key = "who") {
                    val sub =
                        when {
                            hidden -> "They hide their number"
                            shared -> "More than one contact has it"
                            else -> strangerLine(number, title)
                        }
                    Row(Modifier.padding(start = 4.dp, end = 4.dp, top = 4.dp, bottom = 18.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
                        Face(null, if (cramped()) 64.dp else 84.dp, number = number)
                        Column(Modifier.weight(1f)) {
                            val type = MaterialTheme.typography
                            BigWords(title, listOf(type.headlineSmall, type.titleLarge, type.titleMedium), 2)
                            Text(if (blocked) "Blocked. $sub" else sub, style = type.bodyMedium, color = colors.onSurfaceVariant)
                        }
                    }
                }
                if (!hidden)
                    item(key = "ways") {
                        val message = Part(if (canReply(number)) "Message" else "Open texts", Glyph.Message) { go(Screen(Page.Chat, number)) }
                        val ways =
                            listOfNotNull(
                                // Calling back is what a scam wants, so its page has no button for it.
                                Part("Call", Glyph.Phone) { placeVoiceCall(context, number) }.takeIf { canReply(number) && !scam },
                                message,
                                Part("Save", Glyph.AddPerson) { open = "save" }.takeIf { canReply(number) },
                            )
                        Joined(ways, main = if (ways.first() === message) -1 else 0, height = 56.dp)
                    }
                item(key = "known") {
                    val call = remember(calls) { knownCalls(calls, now, zone) }
                    val text = remember(texts) { knownText(texts, now, zone) }
                    SectionHead("What your phone knows", Modifier.padding(top = 4.dp))
                    if (scam) KnownRow(Glyph.Warn, "This may be a scam", "It sent you a text that looks like one", colors.error) { go(Screen(Page.Chat, number)) }
                    if (state.calls is Content.Denied) KnownRow(Glyph.Lock, "Chirl can’t see your calls", "Tap to turn on call access", tap = { go(Screen(Page.Setup)) })
                    if (call != null) KnownRow(callIcon(calls.first()), call.title, call.detail)
                    found?.let { written ->
                        val says = knownWritten(written, now, zone)
                        KnownRow(if (written.driver) Glyph.Box else Glyph.Message, says.title, says.detail) { go(Screen(Page.Chat, written.text.sender)) }
                    }
                    if (text != null && !scam) KnownRow(Glyph.Message, text.title, text.detail) { go(Screen(Page.Chat, number)) }
                    if (call == null && text == null && found == null && !scam && state.calls !is Content.Denied)
                        KnownRow(Glyph.Phone, "Nothing yet", if (hidden) "Hidden numbers can’t be told apart" else "No calls or texts with this number")
                    ReminderRows(remember(state.reminders, address) { if (hidden) emptyList() else state.remindersOf(null, number) }, go)
                    val recordings = remember(state.recordings, address) { if (hidden) emptyList() else state.recordingsOf(listOf(number)) }
                    recordings.forEach { KnownRow(Glyph.Mic, "Recording", shortDay(dayOf(it.at)) + " at " + localTime(it.at)) { go(Screen(Page.Recording, it.id)) } }
                }
                callHistory(calls, lines) { held = it.id }
            }
        }
    }
}
