package dev.connect.app

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.net.toUri
import android.provider.ContactsContract
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.connect.app.art.Art
import dev.connect.app.art.EmptyState
import dev.connect.app.phone.placeVoiceCall
import dev.connect.app.reminders.birthdayReminder
import dev.connect.app.reminders.editReminder
import dev.connect.app.reminders.pendingReminders
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

fun launchExternal(context: Context, intent: Intent) {
    try {
        context.startActivity(intent)
    } catch (_: android.content.ActivityNotFoundException) {
        Toast.makeText(context, "No compatible app installed", Toast.LENGTH_SHORT).show()
    } catch (_: SecurityException) {
        Toast.makeText(context, "This action is unavailable", Toast.LENGTH_SHORT).show()
    }
}

fun deviceEditor(context: Context, person: Person? = null) {
    val intent =
        if (person?.lookupUri != null) Intent(Intent.ACTION_EDIT, person.lookupUri.toUri())
        else
            Intent(Intent.ACTION_INSERT, ContactsContract.Contacts.CONTENT_URI).apply {
                putExtra(ContactsContract.Intents.Insert.NAME, person?.name)
                putExtra(ContactsContract.Intents.Insert.PHONE, person?.phone)
                putExtra(ContactsContract.Intents.Insert.EMAIL, person?.email)
                putExtra(ContactsContract.Intents.Insert.COMPANY, person?.company)
            }
    launchExternal(context, intent)
}

fun videoHandoff(context: Context, number: String) {
    val intent =
        Intent(Intent.ACTION_VIEW, ("https://wa.me/" + number.filter(Char::isDigit)).toUri())
            .setPackage("com.whatsapp")
    launchExternal(context, intent)
}

@Composable
fun People(state: AppState, search: Boolean, go: (Screen) -> Unit, retry: () -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    val context = LocalContext.current
    val matches =
        remember(query, state.people) { state.contacts.filter { it.matches(query.trim()) } }
    val (favourites, others) =
        remember(matches, state.prefs) { matches.partition { it.favorite(state.prefs) } }
    val results =
        remember(state.messages, state.calls, query) {
            if (!search || query.isBlank()) emptyList()
            else
                state.events.filter {
                    it.label.contains(query.trim(), true) ||
                        it.number.contains(query.trim()) ||
                        (it.missed && query.trim().equals("missed calls", true))
                }
        }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        OutlinedTextField(
            query,
            { query = it },
            Modifier.fillMaxWidth(),
            singleLine = true,
            shape = CircleShape,
            placeholder = {
                Text(if (search) "Search people, calls, messages" else "Search contacts")
            },
            leadingIcon = { Icon(Icons.Outlined.Search, "Search") },
            trailingIcon = {
                if (query.isNotEmpty())
                    SpringIconButton({ query = "" }) { Icon(Icons.Outlined.Close, "Clear search") }
            },
        )
        ListWithAction(
            "Add contact",
            Icons.Outlined.PersonAdd,
            { go(Screen(Page.AddContact)) },
            show = !search,
        ) { room ->
        LazyColumn(Modifier.fillMaxSize(), contentPadding = room) {
            if (state.grants[Access.Contacts] != Grant.Ready)
                item {
                    TextButton({ go(Screen(Page.Setup)) }) {
                        Icon(Icons.Outlined.PeopleOutline, null)
                        Spacer(Modifier.width(8.dp))
                        Text("Show device contacts")
                    }
                }
            when (state.people) {
                Content.Loading -> item { CircularProgressIndicator() }
                Content.Retry ->
                    item {
                        EmptyState(Art.Unplugged, "Couldn’t load contacts") {
                            SpringButton(retry) { Text("Retry") }
                        }
                    }
                else ->
                    if (matches.isEmpty() && results.isEmpty())
                        item {
                            EmptyState(
                                Art.CardFile,
                                if (query.isBlank()) "No contacts yet" else "No matches",
                            )
                        }
            }
            for ((star, group) in listOf(true to favourites, false to others)) {
                if (group.isNotEmpty())
                    item { SectionTitle(if (star) "Favourites" else "All contacts") }
                items(group, key = { it.id }) { person ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) {
                            PersonLine(person, person.preferred(state.prefs)) {
                                go(Screen(Page.Timeline, person.id))
                            }
                        }
                        RowCall("Call " + person.name) {
                            placeVoiceCall(context, person.preferred(state.prefs))
                        }
                    }
                }
            }
            if (results.isNotEmpty()) item { SectionTitle("Matching activity") }
            items(results, key = { it.id }) { EventRow(it, state, go) }
        }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        Modifier.padding(top = 16.dp, bottom = 8.dp),
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

fun Interaction.destination() =
    if (personId.isNotBlank()) Screen(Page.Timeline, personId) else Screen(Page.Unknown, number)

private fun day(time: Long): String =
    day(Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault()).toLocalDate())

private fun day(date: LocalDate): String {
    return when (date) {
        LocalDate.now() -> "Today"
        LocalDate.now().plusDays(1) -> "Tomorrow"
        LocalDate.now().minusDays(1) -> "Yesterday"
        else -> date.format(java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy"))
    }
}

@Composable
fun EventRow(event: Interaction, state: AppState, go: (Screen) -> Unit) {
    val person = state.contacts.firstOrNull { it.id == event.personId }
    val label = event.number.ifBlank { "Private caller" }
    val target = event.destination()
    PersonLine(person ?: Person("unknown", label, event.number, hue = 3), event.summary, event.time) {
        if (event.number.isNotBlank() || person != null) go(target)
    }
}

@Composable
fun ActivityFeed(state: AppState, go: (Screen) -> Unit, retry: () -> Unit) {
    val missed =
        remember(state.feed, state.reminders, state.prefs) {
            // A saved reminder already covers its call.
            val covered = state.pendingReminders.map { it.sourceId }.toSet()
            val dismissed = state.prefs?.dismissed.orEmpty()
            state.feed.firstNotNullOfOrNull { (_, events) ->
                events.firstOrNull {
                    it.missed &&
                        it.number.isNotBlank() &&
                        it.id !in dismissed &&
                        it.id !in covered
                }
            }
        }
    val context = LocalContext.current
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        LazyColumn(Modifier.weight(1f)) {
            // Says why texts are missing, which would otherwise look like an empty or lost history.
            if (state.grants[Access.Sms] == Grant.Ask)
                item {
                    MenuRow(
                        Icons.Outlined.ChatBubbleOutline,
                        "Turn on SMS access",
                        "Your texts aren’t shown here until you do.",
                    ) {
                        go(Screen(Page.Setup))
                    }
                }
            when {
                state.calls == Content.Loading || state.messages == Content.Loading ->
                    item { CircularProgressIndicator() }
                state.calls == Content.Retry || state.messages == Content.Retry ->
                    item {
                        EmptyState(Art.Unplugged, "Couldn’t load activity") {
                            SpringButton(retry) { Text("Retry") }
                        }
                    }
                state.feed.isEmpty() ->
                    item {
                        EmptyState(
                            Art.Cradle,
                            "No recent activity",
                            "Your recent calls and texts will appear here when available.",
                        )
                        MenuRow(Icons.Outlined.Phone, "Call someone", "Open keypad") {
                            go(Screen(Page.Dial))
                        }
                        MenuRow(
                            Icons.Outlined.ChatBubbleOutline,
                            "Write a message",
                            "Choose a recipient",
                        ) {
                            go(Screen(Page.NewMessage))
                        }
                        if (state.contacts.isEmpty())
                            MenuRow(
                                Icons.Outlined.PersonAdd,
                                "Add contact",
                                "Save on this device",
                            ) {
                                go(Screen(Page.AddContact))
                            }
                    }
                else ->
                    state.feed.forEach { (date, list) ->
                        item(contentType = "day") { SectionTitle(day(date)) }
                        items(list, key = { it.id }, contentType = { "event" }) {
                            EventRow(it, state, go)
                        }
                    }
            }
        }
        if (state.prefs?.pip == true) {
            Surface(
                Modifier.fillMaxWidth().padding(vertical = 12.dp),
                shape = RoundedCornerShape(28.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
            ) {
                Row(
                    Modifier.clickable { go(missed?.destination() ?: Screen(Page.Contacts)) }
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    PipFace(Modifier.size(56.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            if (missed == null) "Find someone" else "Missed call",
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text(
                            missed?.let { m ->
                                state.contacts.find { it.id == m.personId }?.name ?: m.number
                            } ?: "Open contacts",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                    if (missed != null) {
                        SpringIconButton({
                            go(
                                Screen(
                                    Page.Reminder,
                                    missed.personId.ifEmpty { missed.number },
                                    "call:" + missed.id,
                                )
                            )
                        }) {
                            Icon(Icons.Outlined.Schedule, "Remind me later")
                        }
                        SpringIconButton({ go(Screen(Page.Chat, missed.number)) }) {
                            Icon(Icons.Outlined.ChatBubbleOutline, "Reply")
                        }
                        SpringFilledIconButton({ placeVoiceCall(context, missed.number) }) {
                            Icon(Icons.Outlined.Phone, "Call back")
                        }
                    } else Icon(Icons.Outlined.PeopleOutline, null)
                }
            }
        }
    }
}

@Composable
fun PersonScreen(
    route: Screen,
    state: AppState,
    go: (Screen) -> Unit,
    change: ((Preferences) -> Preferences) -> Unit,
) {
    val context = LocalContext.current
    val unknown = route.page == Page.Unknown
    val person =
        if (unknown) Person("", route.id.orEmpty(), route.id.orEmpty(), hue = 3)
        else state.contacts.find { it.id == route.id }
    if (person == null) {
        if (state.people == Content.Loading) CircularProgressIndicator()
        else EmptyState(Art.CardFile, "Contact unavailable")
        return
    }
    val number = person.preferred(state.prefs)
    val star = person.favorite(state.prefs)
    var filter by rememberSaveable { mutableStateOf("All") }
    var video by rememberSaveable { mutableStateOf(false) }
    if (video)
        AlertDialog(
            onDismissRequest = { video = false },
            title = { Text("Open WhatsApp?") },
            text = { Text("Start a video call from the conversation in WhatsApp.") },
            confirmButton = {
                TextButton({
                    video = false
                    videoHandoff(context, number)
                }) {
                    Text("Continue")
                }
            },
            dismissButton = { TextButton({ video = false }) { Text("Cancel") } },
        )
    if (route.page == Page.Details) {
        PageColumn {
            PersonLine(person)
            Group {
                person.numbers.forEach { n ->
                    MenuRow(
                        Icons.Outlined.Phone,
                        n,
                        if (person.numbers.size == 1) "Mobile"
                        else if (n == number) "Preferred number" else "Set as preferred",
                    ) {
                        if (person.numbers.size == 1) placeVoiceCall(context, n)
                        else change { it.copy(preferred = it.preferred + (person.id to n)) }
                    }
                }
                dev.connect.app.phone.LinePicker()
                MenuRow(Icons.Outlined.ChatBubbleOutline, "Text message", number) {
                    go(Screen(Page.Chat, number))
                }
                if (person.email.isNotBlank())
                    MenuRow(Icons.Outlined.Email, "Email", person.email) {
                        launchExternal(
                            context,
                            Intent(
                                Intent.ACTION_SENDTO,
                                Uri.fromParts("mailto", person.email, null),
                            ),
                        )
                    }
                if (person.company.isNotBlank())
                    MenuRow(Icons.Outlined.Business, "Company", person.company)
                if (person.birthday.isNotBlank())
                    MenuRow(
                        Icons.Outlined.Cake,
                        "Birthday",
                        person.birthday +
                            if (birthdayReminder(state, person) == null) " / Set a reminder"
                            else " / Reminder on",
                    ) {
                        go(
                            birthdayReminder(state, person)?.let { editReminder(it) }
                                ?: Screen(Page.Reminder, person.id, "birthday")
                        )
                    }
                MenuRow(Icons.AutoMirrored.Outlined.OpenInNew, "Open WhatsApp", "External app") {
                    videoHandoff(context, number)
                }
                if (person.lookupUri == null)
                    MenuRow(
                        Icons.Outlined.PersonAdd,
                        "Copy to device contacts",
                        "Choose an account in Contacts",
                    ) {
                        deviceEditor(context, person)
                    }
            }
            SpringTonalButton(
                {
                    if (person.lookupUri != null) deviceEditor(context, person)
                    else go(Screen(Page.EditContact, person.id))
                },
                Modifier.heightIn(min = ACTION),
            ) {
                Text("Edit contact")
            }
        }
        return
    }
    val history =
        remember(state.calls, state.messages, state.notes, state.reminders, person) {
            val address = addressKey(number)
            val events =
                state.events.filter {
                    if (unknown)
                        it.personId.isEmpty() && address.isNotEmpty() && it.address == address
                    else it.personId == person.id
                }
            val notes =
                (state.notes as? Content.Ready)?.value.orEmpty().filter {
                    !unknown && it.personId == person.id
                }
            val reminders =
                (state.reminders as? Content.Ready)?.value.orEmpty().filter {
                    if (unknown) it.personId.isEmpty() && matchNumber(it.number, number)
                    else it.personId == person.id
                }
            (events +
                    reminders.map {
                        Interaction(
                            "reminder-" + it.id,
                            person.id,
                            it.text,
                            localTime(it.dueAt),
                            timestamp = it.dueAt,
                            pending = it.pending,
                        )
                    } +
                    notes.map {
                        Interaction(
                            "note-" + it.id,
                            person.id,
                            it.text,
                            localTime(it.timestamp),
                            timestamp = it.timestamp,
                        )
                    })
                .sortedByDescending { it.timestamp }
        }
    val shown =
        history.filter {
            when (filter) {
                "All" -> true
                "Calls" -> it.id.startsWith("call-")
                "Notes" -> it.id.startsWith("note-")
                else -> it.id.startsWith("sms-") || it.id.startsWith("mms-")
            }
        }
    var selected by remember { mutableStateOf<Interaction?>(null) }
    selected?.let { e ->
        AlertDialog(
            onDismissRequest = { selected = null },
            title = { Text(e.label) },
            text = { Text(e.number + "\n" + localTime(e.timestamp, "d MMM yyyy, HH:mm")) },
            confirmButton = { TextButton({ selected = null }) { Text("Done") } },
        )
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        LazyColumn(Modifier.weight(1f)) {
            item {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.padding(vertical = 12.dp),
                ) {
                    Box(
                        Modifier.size(68.dp)
                            .background(
                                if (unknown) Color(0xffffd6dc)
                                else avatarPalette[person.hue.mod(5)],
                                RoundedCornerShape(24.dp),
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            if (unknown) "?" else initials(person.name),
                            fontSize = 25.sp,
                            color = Color(0xff173729),
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    Column(Modifier.weight(1f)) {
                        Text(
                            person.name,
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            if (unknown) "Unsaved number" else number,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (!unknown)
                        SpringIconButton({
                            change { it.copy(favourites = it.favourites + (person.id to !star)) }
                        }) {
                            Icon(
                                if (star) Icons.Filled.Star else Icons.Outlined.StarOutline,
                                if (star) "Remove favourite" else "Add favourite",
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    SpringButton(
                        { placeVoiceCall(context, number) },
                        Modifier.weight(1f).heightIn(min = ACTION),
                        shape = RoundedCornerShape(28.dp, 8.dp, 8.dp, 28.dp),
                        contentPadding = PaddingValues(8.dp),
                    ) {
                        Icon(Icons.Outlined.Phone, null)
                        Spacer(Modifier.width(6.dp))
                        Text("Call")
                    }
                    SpringTonalButton(
                        { go(Screen(Page.Chat, number)) },
                        Modifier.weight(1.35f).heightIn(min = ACTION),
                        shape = RoundedCornerShape(8.dp),
                        contentPadding = PaddingValues(8.dp),
                    ) {
                        Icon(Icons.Outlined.ChatBubbleOutline, null)
                        Spacer(Modifier.width(6.dp))
                        Text("Message")
                    }
                    SpringTonalButton(
                        { video = true },
                        Modifier.heightIn(min = ACTION),
                        shape = RoundedCornerShape(8.dp, 28.dp, 28.dp, 8.dp),
                        contentPadding = PaddingValues(horizontal = 16.dp),
                    ) {
                        Icon(Icons.Outlined.Videocam, "Video call")
                    }
                }
                TextButton({
                    go(
                        if (unknown) Screen(Page.NewNumber, number)
                        else Screen(Page.Details, person.id)
                    )
                }) {
                    Icon(
                        if (unknown) Icons.Outlined.PersonAdd else Icons.Outlined.ContactPage,
                        null,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(if (unknown) "Add contact" else "Contact details")
                }
                Row(Modifier.fillMaxWidth()) {
                    listOf("All", "Calls", "Texts", "Notes").forEach { f ->
                        Column(
                            Modifier.weight(1f).clickable { filter = f },
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Box(
                                Modifier.heightIn(min = 48.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    f,
                                    color =
                                        if (filter == f) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.onSurfaceVariant,
                                    style = MaterialTheme.typography.labelLarge,
                                )
                            }
                            HorizontalDivider(
                                thickness = if (filter == f) 3.dp else 1.dp,
                                color =
                                    if (filter == f) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.outlineVariant,
                            )
                        }
                    }
                }
            }
            if (shown.isEmpty())
                item {
                    EmptyState(
                        if (filter == "Calls") Art.Cradle else Art.Trays,
                        if (filter == "All") "No activity yet"
                        else "No " + filter.lowercase() + " yet",
                    )
                }
            if (state.notes == Content.Retry) item { Text("Private notes couldn’t be opened.") }
            shown
                .groupBy { day(it.timestamp) }
                .forEach { (date, rows) ->
                    item { SectionTitle(date) }
                    items(rows, key = { it.id }) { e ->
                        val note = e.id.startsWith("note-")
                        val call = e.id.startsWith("call-")
                        val reminder = e.id.startsWith("reminder-")
                        Row(
                            Modifier.fillMaxWidth()
                                .clickable {
                                    when {
                                        note ->
                                            go(
                                                Screen(
                                                    Page.Note,
                                                    person.id,
                                                    e.id.removePrefix("note-"),
                                                )
                                            )
                                        call -> selected = e
                                        reminder ->
                                            go(
                                                Screen(
                                                    Page.Reminder,
                                                    route.id,
                                                    "edit:" + e.id.removePrefix("reminder-"),
                                                )
                                            )
                                        else -> go(Screen(Page.Chat, e.number))
                                    }
                                }
                                .padding(vertical = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Box(
                                Modifier.size(38.dp)
                                    .background(
                                        MaterialTheme.colorScheme.surfaceContainer,
                                        CircleShape,
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    when {
                                        note -> Icons.Outlined.Description
                                        call -> Icons.Outlined.Phone
                                        reminder -> Icons.Outlined.Notifications
                                        else -> Icons.Outlined.ChatBubbleOutline
                                    },
                                    null,
                                    Modifier.size(19.dp),
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            }
                            Column(Modifier.weight(1f)) {
                                Text(
                                    when {
                                        note -> "Private note"
                                        call -> e.label
                                        reminder -> if (e.pending) "Reminder" else "Reminder done"
                                        e.incoming -> person.name
                                        else -> "You"
                                    },
                                    fontWeight = FontWeight.Medium,
                                )
                                Text(
                                    if (call) e.number else e.label,
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Text(e.time, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
        }
        ActionTray {
            if (!unknown)
                SpringTonalButton(
                    { go(Screen(Page.Note, person.id)) },
                ) {
                    Icon(Icons.Outlined.Description, null)
                    Spacer(Modifier.width(8.dp))
                    Text("Add note")
                }
            SpringTonalButton(
                { go(Screen(Page.Reminder, route.id)) },
            ) {
                Icon(Icons.Outlined.Notifications, null)
                Spacer(Modifier.width(8.dp))
                Text("Remind me")
            }
        }
    }
}

@Composable
fun NoteScreen(
    route: Screen,
    state: AppState,
    model: ConnectModel,
    go: (Screen) -> Unit,
    back: () -> Unit,
) {
    val person = state.contacts.find { it.id == route.id } ?: return
    val existing =
        (state.notes as? Content.Ready)?.value?.find {
            it.id == route.item && it.personId == person.id
        }
    if (route.item != null && existing == null) return
    val original = existing?.text.orEmpty()
    var text by rememberSaveable { mutableStateOf(original) }
    var confirm by remember { mutableStateOf("") }
    // Only intercept unsaved text, so an unchanged note still follows the back gesture.
    BackHandler(text != original) { confirm = "Discard" }
    if (confirm.isNotEmpty())
        AlertDialog(
            onDismissRequest = { confirm = "" },
            title = { Text(confirm + " note?") },
            confirmButton = {
                TextButton({
                    if (confirm == "Delete" && existing != null)
                        model.saveNote(existing, true, back)
                    else back()
                    confirm = ""
                }) {
                    Text(confirm)
                }
            },
            dismissButton = { TextButton({ confirm = "" }) { Text("Cancel") } },
        )
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        PersonLine(person, "Only visible to you")
        OutlinedTextField(
            text,
            { text = it },
            Modifier.fillMaxWidth().weight(1f),
            label = { Text("Private note") },
            shape = RoundedCornerShape(20.dp),
        )
        state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        ActionTray {
            if (existing != null)
                SpringIconButton({ confirm = "Delete" }) { Icon(Icons.Outlined.Delete, "Delete note") }
            if (existing != null && text == original)
                SpringIconButton({ go(Screen(Page.Reminder, person.id, "note:" + existing.id)) }) {
                    Icon(Icons.Outlined.Notifications, "Remind me about this note")
                }
            SpringButton(
                {
                    model.saveNote(
                        Note(
                            existing?.id ?: UUID.randomUUID().toString(),
                            person.id,
                            text.trim(),
                            existing?.timestamp ?: System.currentTimeMillis(),
                        ),
                        false,
                        back,
                    )
                },
                Modifier.heightIn(min = ACTION),
                enabled = text.isNotBlank() && !state.saving,
            ) {
                Text("Save note")
            }
        }
    }
}
