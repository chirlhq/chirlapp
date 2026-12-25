package app.chirl

import app.chirl.look.*
import androidx.compose.ui.unit.sp
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.chirl.phone.placeVoiceCall
import app.chirl.reminders.Reminder
import app.chirl.reminders.ReminderKind
import app.chirl.reminders.RemindersRepository
import app.chirl.reminders.clock
import app.chirl.reminders.pendingReminders
import app.chirl.sms.canReply
import app.chirl.smart.bills
import app.chirl.smart.show
import java.time.LocalDate
import java.util.UUID

/** The one thing worth doing next. */
internal sealed interface Nudge {
    data class CallBack(val call: Interaction) : Nudge

    data class Reply(val message: Interaction) : Nudge

    data class Bill(val payment: app.chirl.smart.Payment) : Nudge
}

private const val TWO_DAYS = 2 * 24 * 3_600_000L

/**
 * A missed call comes first. It ends when the two of you are in touch again, because the feed holds
 * only the latest event per person. A dial attempt that nobody answered is also an event, so it
 * counts only when it was answered.
 */
internal fun nudge(state: AppState, now: Long): Nudge? {
    val covered = state.pendingReminders.map { it.sourceId }.toSet()
    val dismissed = state.prefs?.dismissed.orEmpty()
    fun open(event: Interaction) =
        event.id !in covered && event.id !in dismissed && event.number.isNotBlank()
    val seen = HashSet<String>()
    for (event in state.events) {
        if (now - event.timestamp > 7 * 24 * 3_600_000L) break
        val who = event.personId.ifEmpty { event.address.ifEmpty { event.number } }
        if (who.isEmpty() || who in seen) continue
        // A call out that was not answered settles nothing, so look at what came before it.
        if (event.id.startsWith("call-") && event.label.startsWith("Outgoing") && !TALK_TIME.containsMatchIn(event.label))
            continue
        seen += who
        if (event.missed && open(event)) return Nudge.CallBack(event)
    }
    state.conversations
        .firstOrNull {
            val last = it.latest
            last.incoming &&
                last.personId.isNotEmpty() &&
                last.members.isEmpty() &&
                last.code == null &&
                now - last.timestamp < TWO_DAYS &&
                canReply(last.number) &&
                it.address !in state.prefs?.muted.orEmpty() &&
                open(last)
        }
        ?.let {
            return Nudge.Reply(it.latest)
        }
    return state.money
        .bills(LocalDate.now(), dismissed)
        .firstOrNull { it.money.due!! <= LocalDate.now().plusDays(3) && it.id !in covered }
        ?.let { Nudge.Bill(it) }
}

@Composable
internal fun SuggestionCard(
    state: AppState,
    go: (Screen) -> Unit,
    change: ((Preferences) -> Preferences) -> Unit,
    reminders: (suspend RemindersRepository.() -> Unit, (Boolean) -> Unit) -> Unit,
) {
    val context = LocalContext.current
    val next =
        remember(state.events, state.reminders, state.prefs, state.money) {
            nudge(state, System.currentTimeMillis())
        }
    var saved by remember { mutableStateOf<Reminder?>(null) }
    var failed by remember { mutableStateOf(false) }
    // Nothing to say takes no room.
    if (saved == null && next == null) return
    Surface(
        Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(32.dp, 32.dp, 32.dp, 8.dp),
        color = MaterialTheme.colorScheme.primaryContainer,
    ) {
        val done = saved
        if (done != null) {
            CardHead(Pose.Done, "Reminder set", "At " + localTime(done.dueAt)) {
                TextButton({ reminders({ delete(done.id) }) { if (it) saved = null } }) {
                    Text("Undo")
                }
                SpringIconButton({ saved = null }) { Icon(Glyph.Close, "Close") }
            }
            return@Surface
        }
        if (next == null) return@Surface
        val event =
            when (next) {
                is Nudge.CallBack -> next.call
                is Nudge.Reply -> next.message
                is Nudge.Bill -> next.payment.message
            }
        val name = state.directory.person(event.personId)?.name?.substringBefore(' ') ?: event.number
        val (title, detail) =
            when (next) {
                is Nudge.CallBack -> {
                    val spoke =
                        remember(state.events, event.id) {
                            state.events.firstOrNull {
                                it.id.startsWith("call-") &&
                                    it.timestamp < event.timestamp &&
                                    talkSeconds(it.label) != null &&
                                    (if (event.personId.isNotEmpty()) it.personId == event.personId else it.address == event.address)
                            }
                        }
                    "Call $name back?" to
                        "Missed call " + whenLabel(event.timestamp) + "." +
                        (spoke?.let {
                            val day = dayWords(dayOf(it.timestamp))
                            val on = if (day.first().isUpperCase()) "on $day" else day
                            " You last spoke $on, for " + talkLength(talkSeconds(it.label)!!) + "."
                        } ?: "")
                }
                is Nudge.Reply -> "Reply to $name?" to event.summary
                is Nudge.Bill ->
                    next.payment.billName() + " " + (next.payment.money.amount?.show() ?: "") to
                        "Due " + inline(next.payment.money.due!!)
            }
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Column(Modifier.weight(1f).padding(start = 4.dp, top = 2.dp)) {
                    Text(
                        title,
                        style = MaterialTheme.typography.headlineSmall.copy(fontSize = 25.sp, lineHeight = 30.sp),
                    )
                    Text(
                        if (failed) "Couldn’t save the reminder. Try again." else detail,
                        Modifier.padding(top = 6.dp),
                        maxLines = if (cramped()) 5 else 3,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 15.sp, lineHeight = 21.sp),
                    )
                }
                // The bird is the way to say "not now", so the card needs no cross.
                var menu by remember { mutableStateOf(false) }
                Box {
                    Icon(
                        painterResource(R.drawable.ic_bird),
                        "About this suggestion",
                        Modifier.size(54.dp).clip(CircleShape).clickable { menu = true },
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    DropdownMenu(menu, { menu = false }) {
                        DropdownMenuItem(
                            { Text("Dismiss") },
                            {
                                menu = false
                                change { it.copy(dismissed = it.dismissed + event.id) }
                            },
                            leadingIcon = { Icon(Glyph.Close, null) },
                        )
                        DropdownMenuItem(
                            { Text("More from Chirl") },
                            {
                                menu = false
                                go(Screen(Page.Suggestions))
                            },
                            leadingIcon = { Icon(Glyph.Right, null) },
                        )
                    }
                }
            }
            val at = remember(event.id) { System.currentTimeMillis() + 3_600_000 }
            fun remind() {
                val reminder =
                    Reminder(
                        UUID.randomUUID().toString(),
                        if (next is Nudge.CallBack) "Call $name back" else "Reply to $name",
                        System.currentTimeMillis() + 3_600_000,
                        event.personId,
                        if (event.personId.isEmpty()) event.number else "",
                        if (next is Nudge.CallBack) ReminderKind.Call else ReminderKind.Personal,
                        event.id,
                    )
                failed = false
                reminders({ put(reminder) }) { if (it) saved = reminder else failed = true }
            }
            val write = { go(Screen(Page.Chat, event.number)) }
            Joined(
                buildList {
                    when (next) {
                        is Nudge.CallBack -> {
                            add(Part("Call", Glyph.Phone) { placeVoiceCall(context, event.number) })
                            add(Part("Write", Glyph.Message, tap = write))
                        }
                        is Nudge.Reply -> {
                            add(Part("Reply", Glyph.Message, tap = write))
                            add(Part("Call", Glyph.Phone) { placeVoiceCall(context, event.number) })
                        }
                        is Nudge.Bill -> {
                            add(Part("Remind me", Glyph.Bell) { go(billReminder(next.payment)) })
                            add(Part("Open", Glyph.Card) { go(Screen(Page.Transaction, next.payment.id)) })
                        }
                    }
                    if (next !is Nudge.Bill)
                        add(Part(localTime(at), Glyph.Bell, "Remind me at " + localTime(at), 1.15f, tap = ::remind))
                },
                MaterialTheme.colorScheme.surfaceContainerLowest,
            )
        }
    }
}

@Composable
private fun CardHead(
    pose: Pose,
    title: String,
    detail: String,
    end: @Composable RowScope.() -> Unit,
) {
    Row(
        Modifier.padding(start = 16.dp, top = 12.dp, end = 8.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Bird(Modifier.size(52.dp), pose)
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(title, maxLines = if (cramped()) 4 else 2, style = MaterialTheme.typography.titleLarge)
            Text(
                detail,
                maxLines = if (cramped()) 3 else 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        end()
    }
}

@Composable
internal fun SuggestionScreen(
    state: AppState,
    go: (Screen) -> Unit,
    change: ((Preferences) -> Preferences) -> Unit,
) {
    val prefs = state.prefs ?: return
    val recent =
        state.conversations
            .firstOrNull {
                it.latest.incoming && it.latest.personId.isNotEmpty() && it.latest.members.isEmpty()
            }
            ?.latest
    // The one with the most from the last two weeks is the hardest to catch up on.
    val busiest =
        remember(state.conversations) {
            val now = System.currentTimeMillis()
            state.conversations
                .filter { it.latest.personId.isNotEmpty() && it.latest.members.isEmpty() }
                .maxByOrNull { chat ->
                    app.chirl.recording.lines(chat.messages, now).count { !it.mine }
                }
                ?.latest
        }
    val missed = state.events.count { it.missed && it.unread }
    PageColumn {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.primaryContainer,
        ) {
            Row(
                Modifier.fillMaxWidth().padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Bird(Modifier.size(72.dp), if (prefs.suggestions) Pose.Attentive else Pose.Quiet)
                Column {
                    Text("Hi, I’m Chirl!", style = MaterialTheme.typography.titleLarge)
                    Text(
                        "I can help you catch up. You choose what gets sent.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        }
        SectionHead("How can I help?")
        Group {
            if (recent != null) {
                val name = state.directory.person(recent.personId)?.name ?: recent.number
                MenuRow(
                    Glyph.Message,
                    "Reply to " + name.substringBefore(' '),
                    "Review before sending",
                ) {
                    go(Screen(Page.Chat, recent.number))
                }
            }
            busiest?.let { chat ->
                val name = state.directory.person(chat.personId)?.name ?: chat.number
                MenuRow(
                    Glyph.Note,
                    "Sum up messages from " + name.substringBefore(' '),
                    "Made on this phone",
                ) {
                    go(Screen(Page.Summary, "chat:" + chat.number))
                }
            }
            MenuRow(
                Glyph.Missed,
                "Who called while I was away?",
                if (missed > 0) "$missed missed" else "",
            ) {
                go(Screen(Page.Search, "missed calls"))
            }
            MenuRow(Glyph.Wallet, "Show my payments", "") {
                go(Screen(Page.Finance))
            }
            MenuRow(Glyph.Bell, "Check my reminders", "") {
                go(Screen(Page.Reminders))
            }
        }
        SpringTonalButton(
            { change { it.copy(suggestions = !it.suggestions) } },
            Modifier.fillMaxWidth().heightIn(min = 48.dp),
        ) {
            Text(if (prefs.suggestions) "Hide suggestions on Activity" else "Show suggestions on Activity")
        }
        Group {
            SwitchRow(
                Glyph.Note,
                "Summaries",
                "Quotes the main points. Nothing leaves this phone.",
                prefs.summaries,
            ) { on ->
                change { it.copy(summaries = on) }
            }
        }
        if (!prefs.suggestions)
            Text(
                "Missed calls, messages and bills stay in Notifications.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
    }
}

/** The talk time a call label ends with when someone answered. */
private val TALK_TIME = Regex(""", \d+m \d+s$""")
