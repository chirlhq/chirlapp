package app.chirl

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
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.chirl.art.Art
import app.chirl.art.EmptyState
import app.chirl.model.byLetter
import app.chirl.phone.LinePicker
import app.chirl.phone.placeVoiceCall
import app.chirl.reminders.birthdayReminder
import app.chirl.reminders.editReminder
import app.chirl.reminders.pendingReminders
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch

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
fun People(state: AppState, go: (Screen) -> Unit, retry: () -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    val context = LocalContext.current
    // Filtering and grouping run off the main thread as the person types. The first frame is
    // worked out at once, so the tab never opens empty.
    fun sort(q: String): Pair<List<Person>, List<Pair<String, List<Person>>>> {
        val matches = state.contacts.filter { it.matches(q) }
        val (favourites, others) = matches.partition { it.favorite(state.prefs) }
        return matches to
            listOfNotNull(favourites.takeIf { it.isNotEmpty() }?.let { "Favourites" to it }) + others.byLetter()
    }
    var sorted by remember { mutableStateOf(sort(query.trim())) }
    LaunchedEffect(query, state.people, state.prefs) {
        val q = query.trim()
        sorted = withContext(Dispatchers.Default) { sort(q) }
    }
    val (matches, groups) = sorted
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        SearchField(query, { query = it }, "Search contacts", Modifier.fillMaxWidth())
        ListWithAction(
            "Add contact",
            Icons.Outlined.PersonAdd,
            { go(Screen(Page.AddContact)) },
        ) { room ->
        val list = rememberLazyListState()
        // Worth its space only when the list is longer than a few screens.
        val strip = query.isBlank() && groups.size > 4 && matches.size > 20
        val notice = state.grants[Access.Contacts] != Grant.Ready
        LazyColumn(
            Modifier.fillMaxSize(),
            list,
            PaddingValues(
                end = if (strip) 12.dp else 0.dp,
                bottom = room.calculateBottomPadding(),
            ),
        ) {
            if (notice)
                item {
                    TextButton({ go(Screen(Page.Setup)) }) {
                        Icon(Icons.Outlined.PeopleOutline, null)
                        Spacer(Modifier.width(8.dp))
                        Text("Show device contacts")
                    }
                }
            when (state.people) {
                Content.Loading -> item { Loading() }
                Content.Retry -> item { Failed("Couldn’t load contacts", retry) }
                else ->
                    if (matches.isEmpty())
                        item {
                            EmptyState(
                                Art.CardFile,
                                if (query.isBlank()) "No contacts yet" else "No matches",
                            )
                        }
            }
            for ((title, group) in groups) {
                stickyHeader(key = "title-$title", contentType = "title") {
                    Box(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background)) {
                        SectionTitle(title, Modifier.semantics { heading() })
                    }
                }
                items(group, key = { it.id }, contentType = { "person" }) { person ->
                    Row(moving(), verticalAlignment = Alignment.CenterVertically) {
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
        }
        if (strip)
            LetterStrip(
                groups.map { it.first },
                remember(groups, notice) {
                    groups.runningFold(if (notice) 1 else 0) { at, group ->
                        at + 1 + group.second.size
                    }
                },
                list,
                Modifier.align(Alignment.TopEnd)
                    .offset(x = 16.dp)
                    .padding(top = 8.dp, bottom = room.calculateBottomPadding()),
            )
        }
    }
}

@Composable
private fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier.padding(top = 16.dp, bottom = 8.dp),
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

fun Interaction.destination() =
    if (personId.isNotBlank()) Screen(Page.Timeline, personId) else Screen(Page.Unknown, number)

private fun day(time: Long): String =
    day(Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault()).toLocalDate())

internal fun day(date: LocalDate): String {
    return when (date) {
        LocalDate.now() -> "Today"
        LocalDate.now().plusDays(1) -> "Tomorrow"
        LocalDate.now().minusDays(1) -> "Yesterday"
        else -> date.format(java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy"))
    }
}

@Composable
fun EventRow(event: Interaction, state: AppState, go: (Screen) -> Unit) {
    val person = state.directory.person(event.personId)
    val label = event.number.ifBlank { "Private caller" }
    val target = event.destination()
    PersonLine(person ?: Person("unknown", label, event.number, hue = 3), event.summary, event.time) {
        if (event.number.isNotBlank() || person != null) go(target)
    }
}

@Composable
fun ActivityFeed(
    state: AppState,
    go: (Screen) -> Unit,
    retry: () -> Unit,
    change: ((Preferences) -> Preferences) -> Unit,
    reminders: (suspend app.chirl.reminders.RemindersRepository.() -> Unit, (Boolean) -> Unit) -> Unit,
) {
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        // With large text the card would cover the history, so it scrolls with it.
        val inside = cramped()
        LazyColumn(Modifier.weight(1f)) {
            if (inside && state.prefs?.suggestions == true)
                item { SuggestionCard(state, go, change, reminders) }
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
                state.calls == Content.Loading || state.messages == Content.Loading -> item { Loading() }
                state.calls == Content.Retry || state.messages == Content.Retry ->
                    item { Failed("Couldn’t load activity", retry) }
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
                        item(key = "day-$date", contentType = "day") { SectionTitle(day(date)) }
                        items(list, key = { it.id }, contentType = { "event" }) {
                            Box(moving()) { EventRow(it, state, go) }
                        }
                    }
            }
        }
        if (!inside && state.prefs?.suggestions == true) SuggestionCard(state, go, change, reminders)
    }
}

@Composable
fun PersonScreen(
    route: Screen,
    state: AppState,
    model: ConnectModel,
    go: (Screen) -> Unit,
) {
    val change = model::change
    val context = LocalContext.current
    val unknown = route.page == Page.Unknown
    val person =
        if (unknown) Person("", route.id.orEmpty(), route.id.orEmpty(), hue = 3)
        else state.directory.person(route.id)
    if (person == null) {
        if (state.people == Content.Loading) Loading()
        else EmptyState(Art.CardFile, "Contact unavailable")
        return
    }
    val number = person.preferred(state.prefs)
    val star = person.favorite(state.prefs)
    val pager = rememberPagerState { HISTORY_TABS.size }
    var video by rememberSaveable { mutableStateOf(false) }
    if (video) VideoSheet(person, number) { video = false }
    if (route.page == Page.Details) {
        DetailsScreen(person, state, model, go)
        return
    }
    // Gathered off the main thread when anything changes. The first frame is worked out at once.
    var history by remember(person.id, unknown) { mutableStateOf(personHistory(state, person, number, unknown)) }
    LaunchedEffect(state.events, state.notes, state.reminders, state.recordings, person, number) {
        history = withContext(Dispatchers.Default) { personHistory(state, person, number, unknown) }
    }
    // Saved by id, so turning the phone keeps the details open.
    var chosen by rememberSaveable { mutableStateOf<String?>(null) }
    val selected = chosen?.let { id -> history.find { it.id == id } }
    selected?.let { e ->
        AlertDialog(
            onDismissRequest = { chosen = null },
            title = { Text(e.label) },
            text = { Text(e.number + "\n" + localTime(e.timestamp, "d MMM yyyy, HH:mm")) },
            confirmButton = { TextButton({ chosen = null }) { Text("Done") } },
        )
    }
    val who: @Composable () -> Unit = {
        Column(Modifier.padding(horizontal = 16.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.padding(vertical = 12.dp),
            ) {
                Face(person, 68.dp, shape = RoundedCornerShape(24.dp))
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
                    if (!cramped()) {
                        Icon(Icons.Outlined.Phone, null)
                        Spacer(Modifier.width(6.dp))
                    }
                    Text("Call", maxLines = 1)
                }
                SpringTonalButton(
                    { go(Screen(Page.Chat, number)) },
                    Modifier.weight(1.35f).heightIn(min = ACTION),
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(8.dp),
                ) {
                    if (!cramped()) {
                        Icon(Icons.Outlined.ChatBubbleOutline, null)
                        Spacer(Modifier.width(6.dp))
                    }
                    Text("Message", maxLines = 1)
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
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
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
                LinePicker(state, change, person.numbers)
            }
        }
    }
    val events: @Composable ColumnScope.() -> Unit = {
        HistoryTabs(pager)
        ListWithAction(
            "Remind me",
            Icons.Outlined.Notifications,
            { go(Screen(Page.Reminder, route.id)) },
            side = 16.dp,
            also = {
                if (!unknown)
                    SpringTonalButton(
                        { go(Screen(Page.Note, person.id)) },
                        Modifier.heightIn(min = 48.dp),
                    ) {
                        Icon(Icons.Outlined.Description, null, Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Add note")
                    }
            },
        ) { room ->
            HorizontalPager(pager, Modifier.fillMaxSize()) { page ->
                HistoryList(HISTORY_TABS[page], history, person, route, state, room, go, model::retry) {
                    chosen = it.id
                }
            }
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        if (!cramped() && maxHeight >= 480.dp)
            Column {
                who()
                events()
            }
        else {
            // Too little height to keep the person in view, so that part scrolls away first.
            val room = maxHeight
            val outer = rememberScrollState()
            val first =
                remember(outer) {
                    object : NestedScrollConnection {
                        override fun onPreScroll(available: Offset, source: NestedScrollSource) =
                            if (available.y < 0)
                                Offset(0f, -outer.dispatchRawDelta(-available.y))
                            else Offset.Zero
                    }
                }
            Column(Modifier.nestedScroll(first).verticalScroll(outer)) {
                who()
                Column(Modifier.height(room)) { events() }
            }
        }
    }
}

private val HISTORY_TABS = listOf("All", "Calls", "Texts", "Notes")

/** The line under the tabs follows the finger while the pages are swiped. */
@Composable
private fun HistoryTabs(pager: PagerState) {
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    LaunchedEffect(pager) {
        // One tick per change, for a tap and for a swipe.
        snapshotFlow { pager.targetPage }
            .drop(1)
            .collect { haptics.performHapticFeedback(HapticFeedbackType.ContextClick) }
    }
    val still = LocalReducedMotion.current
    val line = MaterialTheme.colorScheme.primary
    val rail = MaterialTheme.colorScheme.outlineVariant
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp).selectableGroup().drawBehind {
            val tab = size.width / HISTORY_TABS.size
            val at = pager.currentPage + pager.currentPageOffsetFraction
            val left = (if (layoutDirection == LayoutDirection.Ltr) at else HISTORY_TABS.size - 1 - at) * tab
            drawRect(rail, Offset(0f, size.height - 1.dp.toPx()), Size(size.width, 1.dp.toPx()))
            drawRect(line, Offset(left, size.height - 3.dp.toPx()), Size(tab, 3.dp.toPx()))
        }
    ) {
        HISTORY_TABS.forEachIndexed { index, name ->
            val on = pager.targetPage == index
            Box(
                Modifier.weight(1f)
                    .heightIn(min = 48.dp)
                    .selectable(on, role = Role.Tab) {
                        scope.launch {
                            if (still) pager.scrollToPage(index)
                            else pager.animateScrollToPage(index)
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    name,
                    color = if (on) line else MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        }
    }
}

@Composable
private fun HistoryList(
    filter: String,
    history: List<Interaction>,
    person: Person,
    route: Screen,
    state: AppState,
    room: PaddingValues,
    go: (Screen) -> Unit,
    retry: () -> Unit,
    select: (Interaction) -> Unit,
) {
    val shown =
        remember(filter, history) {
            history.filter {
                when (filter) {
                    "All" -> true
                    "Calls" -> it.id.startsWith("call-") || it.id.startsWith("rec-")
                    "Notes" -> it.id.startsWith("note-")
                    else -> it.id.startsWith("sms-") || it.id.startsWith("mms-")
                }
            }
        }
    val days = remember(shown) { shown.groupBy { day(it.timestamp) }.toList() }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding =
            PaddingValues(start = 16.dp, end = 16.dp, bottom = room.calculateBottomPadding()),
    ) {
        if (shown.isEmpty())
            item {
                EmptyState(
                    if (filter == "Calls") Art.Cradle else Art.Trays,
                    if (filter == "All") "No activity yet"
                    else "No " + filter.lowercase() + " yet",
                )
            }
        if (state.notes == Content.Retry)
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Private notes couldn’t be opened.", Modifier.weight(1f))
                    TextButton(retry) { Text("Retry") }
                }
            }
        days.forEach { (date, rows) ->
                // Keyed, so a new event slides the list instead of making it jump.
                item(key = "day-$date", contentType = "day") { SectionTitle(date) }
                items(rows, key = { it.id }, contentType = { "event" }) { e ->
                    val note = e.id.startsWith("note-")
                    val call = e.id.startsWith("call-")
                    val reminder = e.id.startsWith("reminder-")
                    val recording = e.id.startsWith("rec-")
                    val rail = MaterialTheme.colorScheme.secondaryContainer
                    val last = e.id == rows.last().id
                    Row(
                        moving()
                            .fillMaxWidth()
                            // Joins the events of one day.
                            .drawBehind {
                                if (!last)
                                    drawLine(
                                        rail,
                                        Offset(19.dp.toPx(), 52.dp.toPx()),
                                        Offset(19.dp.toPx(), size.height + 10.dp.toPx()),
                                        2.dp.toPx(),
                                    )
                            }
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
                                    call -> select(e)
                                    recording ->
                                        go(Screen(Page.Recording, e.id.removePrefix("rec-")))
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
                                    recording -> Icons.Outlined.Mic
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
                                    recording -> "Recording"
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
}

@Composable
fun NoteScreen(
    route: Screen,
    state: AppState,
    model: ConnectModel,
    go: (Screen) -> Unit,
    back: () -> Unit,
) {
    val person = state.directory.person(route.id) ?: return
    val found =
        (state.notes as? Content.Ready)?.value?.find {
            it.id == route.item && it.personId == person.id
        }
    // A deleted note stays on screen for the moment it takes to go back.
    var last by remember { mutableStateOf(found) }
    if (found != null) last = found
    val existing = found ?: last
    if (route.item != null && existing == null) return
    val original = existing?.text.orEmpty()
    var text by rememberSaveable { mutableStateOf(original) }
    var confirm by rememberSaveable { mutableStateOf("") }
    val guard = LocalLeaveGuard.current
    // Only intercept unsaved text, so an unchanged note still follows the back gesture.
    UnsavedEdits(text != original) { confirm = "Discard" }
    if (confirm.isNotEmpty())
        AlertDialog(
            onDismissRequest = {
                confirm = ""
                guard.stay()
            },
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
            dismissButton = {
                TextButton({
                    confirm = ""
                    guard.stay()
                }) {
                    Text(if (confirm == "Discard") "Keep editing" else "Cancel")
                }
            },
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

/** Everything with one person, newest first: calls, texts, reminders, recordings and notes. */
private fun personHistory(state: AppState, person: Person, number: String, unknown: Boolean): List<Interaction> {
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
        val recorded =
            (state.recordings as? Content.Ready)?.value.orEmpty().filter { item ->
                if (unknown) matchNumber(item.number, number)
                else person.numbers.any { matchNumber(it, item.number) }
            }
        return (events +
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
                recorded.map {
                    Interaction(
                        "rec-" + it.id,
                        person.id,
                        app.chirl.phone.callTime(it.length / 1000),
                        localTime(it.at),
                        timestamp = it.at,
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

/** Rows slide to their new place when a list changes, as they do in Messages and Calls. */
@Composable
private fun androidx.compose.foundation.lazy.LazyItemScope.moving(): Modifier =
    if (LocalReducedMotion.current) Modifier else Modifier.animateItem()
