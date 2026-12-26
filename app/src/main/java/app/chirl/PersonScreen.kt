package app.chirl

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import app.chirl.art.Art
import app.chirl.art.EmptyState
import app.chirl.chat.copyText
import app.chirl.chat.PartMenu
import app.chirl.chat.starred
import app.chirl.data.DeviceContacts
import app.chirl.data.Extra
import app.chirl.look.*
import app.chirl.phone.ASK
import app.chirl.phone.BlockSheet
import app.chirl.phone.VideoSheet
import app.chirl.phone.displayNumber
import app.chirl.phone.placeVoiceCall
import app.chirl.reminders.Reminder
import app.chirl.reminders.birthdayReminder
import app.chirl.reminders.editReminder
import app.chirl.reminders.parseBirthday
import app.chirl.reminders.pendingReminders
import app.chirl.smart.longestTalk
import app.chirl.smart.talkedOften
import java.time.MonthDay
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Everything about one person, or about a number that nobody saved. What was said is in their chat. */
@Composable
fun PersonScreen(route: Screen, state: AppState, model: ConnectModel, go: (Screen) -> Unit, back: () -> Unit) {
    // A number can be saved while its page is open, and then it is a person's.
    val person = if (route.page == Page.Unknown) state.directory.owner(route.id.orEmpty()) else state.directory.person(route.id)
    when {
        person == null && route.page == Page.Unknown -> NumberPage(route.id.orEmpty(), state, model, go, back)
        person == null ->
            Column {
                // This page draws its own top, so it needs a way back also when there is nobody.
                if (route.page == Page.Timeline) Row(Modifier.heightIn(min = 56.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) { BackButton(back) }
                if (state.people == Content.Loading) Loading() else EmptyState(Art.CardFile, "This contact is no longer on your phone")
            }
        route.page == Page.Details && route.item != null -> LookBack(route.item, person, state, model, go)
        route.page == Page.Details -> DetailsScreen(person, state, model, go)
        else -> AboutPage(person, state, model, go, back)
    }
}

/** One thing to know. It lights up across the whole page. */
@Composable
internal fun KnownRow(icon: ImageVector, title: String, detail: String, tint: Color = Color.Unspecified, trail: (@Composable () -> Unit)? = null, tap: (() -> Unit)? = null) =
    Wide { PlainRow(icon, AnnotatedString(title), it, detail, tint, trail = trail, click = tap) }

/** A page about one person that opens from theirs. */
internal fun lookBack(person: Person, what: String) = Screen(Page.Details, person.id, what)

/** What waits for this person or number, the soonest first. */
internal fun AppState.remindersOf(person: Person?, number: String): List<Reminder> =
    pendingReminders.filter { r ->
        if (person == null) r.personId.isEmpty() && matchNumber(r.number, number)
        // One without a person was set before the number was saved.
        else r.personId == person.id || r.personId.isEmpty() && r.number.isNotBlank() && person.numbers.any { matchNumber(it, r.number) }
    }.sortedBy { it.dueAt }

internal fun AppState.recordingsOf(numbers: List<String>) =
    (recordings as? Content.Ready)?.value.orEmpty().filter { r -> numbers.any { matchNumber(it, r.number) } }.sortedByDescending { it.at }

/** Only a number stands where the name should be. */
internal val Person.nameless
    get() = name.isBlank() || name == phone

private const val REMINDERS = 3

@Composable
internal fun ReminderRows(reminders: List<Reminder>, go: (Screen) -> Unit) {
    val now = System.currentTimeMillis()
    reminders.take(REMINDERS).forEach {
        val time = shortDay(dayOf(it.dueAt)) + " at " + localTime(it.dueAt)
        KnownRow(Glyph.Bell, it.text, if (it.dueAt < now) "Due since " + time.replaceFirstChar(Char::lowercase) else time) { go(editReminder(it)) }
    }
    if (reminders.size > REMINDERS) KnownRow(Glyph.List, "All reminders", "${reminders.size} for them", trail = { Onward() }) { go(Screen(Page.Reminders)) }
}

@Composable
private fun AboutPage(person: Person, state: AppState, model: ConnectModel, go: (Screen) -> Unit, back: () -> Unit) {
    val context = LocalContext.current
    val number = person.preferred(state.prefs)
    val star = person.favorite(state.prefs)
    val blocked = state.directory.blocked(number)
    var open by rememberSaveable { mutableStateOf("") }
    when (open) {
        "video" -> VideoSheet(person, number) { open = "" }
        "share" -> ShareSheet(person, state, model, go) { open = "" }
        "block" ->
            BlockSheet(person.name.takeUnless { person.nameless }, number, { open = "" }) {
                model.block(person.numbers, true)
                open = ""
            }
    }
    val extra by
        produceState(Extra(), person) {
            value = withContext(Dispatchers.IO) { runCatching { DeviceContacts(context).extra(person) }.getOrDefault(Extra()) }
        }
    val now = System.currentTimeMillis()
    val zone = ZoneId.systemDefault()
    val events = remember(state.events, person.id) { state.events.filter { it.personId == person.id && it.members.isEmpty() } }
    val notes = remember(state.notes, person.id) { state.allNotes.filter { it.personId == person.id && it.text.isNotBlank() }.sortedByDescending { it.timestamp } }
    val birthday = birthdayReminder(state, person)
    val reminders = remember(state.reminders, person) { state.remindersOf(person, number) }.filter { it.id != birthday?.id }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        AboutHead(
            person,
            listOfNotNull("Blocked".takeIf { blocked }, talkedOften(events, now, zone) ?: "No calls or texts yet").joinToString(". "),
            listOf(
                Part("Call", Glyph.Phone, enabled = number.isNotBlank()) { placeVoiceCall(context, number) },
                Part("Message", Glyph.Message, enabled = number.isNotBlank()) { go(Screen(Page.Chat, number)) },
                Part("Video", Glyph.Video, "Video call", enabled = number.isNotBlank()) { open = "video" },
            ),
        ) {
            if (!LocalPaneRoot.current) SpringIconButton(back) { Icon(Glyph.Back, "Back") }
            Spacer(Modifier.weight(1f))
            SpringIconButton({ model.change { it.copy(favourites = it.favourites + (person.id to !star)) } }) {
                Icon(if (star) Glyph.StarOn else Glyph.Star, if (star) "Remove favourite" else "Add favourite")
            }
            SpringIconButton({ if (person.lookupUri != null) deviceEditor(context, person) else go(Screen(Page.EditContact, person.id)) }) {
                Icon(Glyph.Edit, "Edit contact")
            }
            PartMenu(
                listOf(
                    Part("Add a note", Glyph.Note) { go(Screen(Page.Note, person.id)) },
                    Part("Remind me", Glyph.Bell) { go(Screen(Page.Reminder, person.id)) },
                    Part("Details", Glyph.Sliders) { go(Screen(Page.Details, person.id)) },
                )
            )
        }
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 28.dp)) {
            if (state.notes == Content.Retry) KnownRow(Glyph.Lock, "Your notes couldn’t be opened", "Tap to try again", tap = model::retry)
            notes.firstOrNull()?.let { Box(Modifier.padding(vertical = 8.dp)) { OnlyYou(it.text) { go(noteScreen(it)) } } }
            Numbers(person, number, extra, state)
            ReminderRows(reminders, go)
            Birthday(person, birthday, go)
            if (person.email.isNotBlank())
                KnownRow(Glyph.Mail, person.email, "Email") { launchExternal(context, Intent(Intent.ACTION_SENDTO, Uri.fromParts("mailto", person.email, null))) }
            if (extra.address.isNotBlank())
                KnownRow(Glyph.Place, extra.address.replace('\n', ' '), "Address") { launchExternal(context, Intent(Intent.ACTION_VIEW, ("geo:0,0?q=" + Uri.encode(extra.address)).toUri())) }
            if (person.company.isNotBlank()) KnownRow(Glyph.Shop, person.company, "Company")
            Past(person, state, events, notes, go)
            val foot =
                listOfNotNull(
                    Part("Share", Glyph.Share) { open = "share" },
                    if (state.blocked == null) null
                    else if (blocked) Part("Unblock", Glyph.Block) { model.block(person.numbers, false) }
                    else Part("Block", Glyph.Block, danger = true) { open = "block" },
                )
            Apart(foot)
        }
    }
}

/** Two buttons that do not belong together, so they stand apart. */
@Composable
private fun Apart(parts: List<Part>) {
    val button: @Composable (Part, Modifier) -> Unit = { part, place ->
        QuietButton(part.label, place.heightIn(min = 52.dp), part.icon, ink = if (part.danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface, tap = part.tap)
    }
    if (cramped()) Column(Modifier.padding(top = 16.dp), Arrangement.spacedBy(8.dp)) { parts.forEach { button(it, Modifier.fillMaxWidth()) } }
    else Row(Modifier.padding(top = 16.dp), Arrangement.spacedBy(8.dp)) { parts.forEach { button(it, Modifier.weight(1f)) } }
}

/** Who it is on a quiet ground, with the ways to reach them on its lower edge. */
@Composable
private fun AboutHead(person: Person, line: String, ways: List<Part>, icons: @Composable RowScope.() -> Unit) {
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    Box(Modifier.fillMaxWidth()) {
        Box(Modifier.matchParentSize().padding(bottom = 32.dp).background(colors.surfaceContainerLow, if (LocalPanes.current) Corners.Dialog else Corners.Who))
        Column(Modifier.padding(horizontal = 16.dp), Arrangement.spacedBy(16.dp)) {
            Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically, content = icons)
            Row(Modifier.padding(horizontal = 4.dp), Arrangement.spacedBy(18.dp), Alignment.CenterVertically) {
                Face(person, if (cramped()) 72.dp else 104.dp, modifier = Modifier.arriving(person.id), number = person.phone, end = true)
                Column(Modifier.weight(1f)) {
                    BigWords(
                        if (person.nameless) displayNumber(person.phone) else person.name.trim(),
                        listOf(type.headlineLarge, type.headlineMedium, type.headlineSmall, type.titleLarge),
                        3,
                    )
                    Text(line, style = type.bodyMedium, color = colors.onSurfaceVariant)
                }
            }
            Joined(ways, height = 64.dp)
        }
    }
}

/** Every number, the main one first. A tap calls it. */
@Composable
private fun Numbers(person: Person, main: String, extra: Extra, state: AppState) {
    val context = LocalContext.current
    val lines = callLineNames(state)
    (listOf(main) + person.numbers).distinct().filter(String::isNotBlank).forEach { number ->
        val kind = extra.labels[addressKey(number)] ?: "Mobile"
        val line = state.prefs?.callLines?.get(addressKey(number)).orEmpty()
        val from =
            when {
                lines.isEmpty() || line.isEmpty() -> null
                line == ASK -> "Asks which SIM to use"
                else -> lines[line]?.let { "Calls go out on $it" } ?: "Its SIM is missing"
            }
        val words = displayNumber(number)
        val onWhatsApp = addressKey(number) in extra.whatsapp
        // The title says the number already when there is no name.
        val titled = person.nameless && number == person.phone
        KnownRow(
            Glyph.Phone,
            if (titled) kind else words,
            listOfNotNull(
                kind.takeUnless { titled },
                "Main number".takeIf { person.numbers.size > 1 && number == main },
                "On WhatsApp".takeIf { onWhatsApp },
                from,
            ).joinToString(". "),
            trail = { CopyDot("Copy $words", Color.Transparent) { copyText(context, number) } },
        ) {
            placeVoiceCall(context, number)
        }
    }
}

@Composable
private fun Birthday(person: Person, reminder: Reminder?, go: (Screen) -> Unit) {
    if (person.birthday.isBlank()) return
    val date = remember(person.birthday) { parseBirthday(person.birthday) }
    val rings = reminder?.let { dayOf(it.dueAt) }
    KnownRow(
        Glyph.Cake,
        date?.format(DateTimeFormatter.ofPattern("d MMMM")) ?: person.birthday,
        "Birthday, " +
            when {
                rings == null -> "no reminder yet"
                MonthDay.from(rings) == date -> "reminds you on the day"
                date != null && MonthDay.from(rings.plusDays(1)) == date -> "reminds you a day before"
                else -> "reminds you on " + rings.format(DateTimeFormatter.ofPattern("d MMMM"))
            },
    ) {
        go(reminder?.let(::editReminder) ?: Screen(Page.Reminder, person.id, "birthday"))
    }
}

/** The way back into what was: one row for each kind, and nothing for a kind that never was. */
@Composable
private fun Past(person: Person, state: AppState, events: List<Interaction>, notes: List<Note>, go: (Screen) -> Unit) {
    val calls = remember(events) { events.filter { it.id.startsWith("call-") } }
    val photos = remember(events) { events.flatMap { e -> e.media.filter { it.image }.map { e.timestamp } } }
    val stars = remember(events, state.prefs?.stars) { events.filter { state.prefs?.starred(it) == true } }
    val recordings = remember(state.recordings, person) { state.recordingsOf(person.numbers) }
    if (calls.isEmpty() && photos.isEmpty() && stars.isEmpty() && recordings.isEmpty() && notes.size < 2) return
    SectionHead("Look back", Modifier.padding(top = 8.dp))
    @Composable
    fun Row(icon: ImageVector, title: String, detail: String, what: String) = KnownRow(icon, title, detail) { go(lookBack(person, what)) }
    fun many(count: Int, one: String) = if (count == 1) "1 $one" else "$count ${one}s"
    fun last(time: Long) = onDay(dayOf(time))
    if (calls.isNotEmpty()) {
        val longest = longestTalk(calls, System.currentTimeMillis(), ZoneId.systemDefault())
        Row(Glyph.Phone, many(calls.size, "call"), if (longest == null) "Nobody answered yet" else if (calls.size == 1) longest.replaceFirstChar(Char::uppercase) else "Longest, $longest", "calls")
    }
    if (photos.isNotEmpty()) Row(Glyph.Image, many(photos.size, "photo"), (if (photos.size == 1) "It came " else "Last one ") + last(photos.max()), "photos")
    if (stars.isNotEmpty()) Row(Glyph.Star, "Starred texts", "${stars.size} kept", "starred")
    if (notes.size > 1) Row(Glyph.Note, "${notes.size} notes", "Only you see them", "notes")
    if (recordings.isNotEmpty()) Row(Glyph.Mic, many(recordings.size, "recording"), (if (recordings.size == 1) "Made " else "Last one ") + last(recordings.first().at), "recordings")
}
