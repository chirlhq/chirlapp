package app.chirl

import app.chirl.look.*
import androidx.compose.ui.semantics.contentDescription
import android.content.Context
import android.content.Intent
import androidx.core.net.toUri
import android.provider.ContactsContract
import android.widget.Toast
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.chirl.art.Art
import app.chirl.art.EmptyState
import app.chirl.model.byLetter
import app.chirl.phone.LinePicker
import app.chirl.phone.VideoSheet
import app.chirl.phone.placeVoiceCall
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
private fun Favourites(people: List<Person>, held: String?, hold: (Person) -> Unit, tools: @Composable (Person) -> Unit, open: (Person) -> Unit) {
    val across = if (cramped()) 2 else 3
    Column(Modifier.padding(bottom = 6.dp), Arrangement.spacedBy(6.dp)) {
        people.chunked(across).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.forEach { person ->
                    val touches = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
                    Column(
                        Modifier.weight(1f)
                            .squish(touches, .94f)
                            .background(if (person.id == held) MaterialTheme.colorScheme.surfaceContainer else androidx.compose.ui.graphics.Color.Transparent, Corners.Note)
                            .combinedClickable(
                                touches, null, role = Role.Button, onLongClickLabel = "Show actions",
                                onLongClick = { hold(person) },
                            ) { open(person) }
                            .padding(vertical = 6.dp),
                        Arrangement.spacedBy(8.dp),
                        Alignment.CenterHorizontally,
                    ) {
                        BoxWithConstraints(Modifier.fillMaxWidth(), Alignment.Center) { Face(person, minOf(maxWidth - 8.dp, 108.dp)) }
                        Text(
                            person.name.substringBefore(' '),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.titleSmall,
                        )
                    }
                }
                repeat(across - row.size) { Spacer(Modifier.weight(1f)) }
            }
            row.find { it.id == held }?.let { tools(it) }
        }
    }
}

/** What can be done with the contact that is held. They open under it, and the list makes room. */
@Composable
private fun PersonTools(person: Person, state: AppState, go: (Screen) -> Unit, change: ((Preferences) -> Preferences) -> Unit, done: () -> Unit) {
    val number = person.preferred(state.prefs)
    val star = person.favorite(state.prefs)
    val seen = remember { androidx.compose.foundation.relocation.BringIntoViewRequester() }
    // The last contact on the screen opens its actions where they can be seen.
    val above = with(androidx.compose.ui.platform.LocalDensity.current) { 140.dp.toPx() }
    var size by remember { mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }
    LaunchedEffect(size) {
        // With the row above it, clear of the letter that stays at the top.
        if (size.height > 0) seen.bringIntoView(androidx.compose.ui.geometry.Rect(0f, -above, size.width.toFloat(), size.height.toFloat()))
    }
    Box(
        Modifier.bringIntoViewRequester(seen)
            .onSizeChanged { size = it }
            .padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 12.dp),
    ) {
        Joined(
            buildList {
                if (number.isNotBlank())
                    add(Part("Message", Glyph.Message) {
                        done()
                        go(Screen(Page.Chat, number))
                    })
                add(Part("Favourite", if (star) Glyph.StarOn else Glyph.Star, says = if (star) "Remove favourite" else "Add favourite") {
                    done()
                    change { it.copy(favourites = it.favourites + (person.id to !star)) }
                })
                add(Part("Details", Glyph.Note) {
                    done()
                    go(Screen(Page.Details, person.id))
                })
            },
            quiet = MaterialTheme.colorScheme.surfaceContainerLowest,
            main = -1,
            height = 48.dp,
        )
    }
}

@Composable
fun People(state: AppState, go: (Screen) -> Unit, retry: () -> Unit, change: ((Preferences) -> Preferences) -> Unit) {
    val active = LocalPageActive.current
    // The contact that shows its actions. One at a time, and none on a tab out of sight.
    var held by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(active) { if (!active) held = null }
    androidx.activity.compose.BackHandler(held != null && active) { held = null }
    val tools: @Composable (Person) -> Unit = { PersonTools(it, state, go, change) { held = null } }
    val hold = { it: Person -> held = if (held == it.id) null else it.id }
    val open = { it: Person ->
        held = null
        go(Screen(Page.Timeline, it.id))
    }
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
    val latest = remember(state.feed) { state.feed.flatMap { it.second }.filter { it.personId.isNotEmpty() }.associateBy { it.personId } }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        SearchField(query, { query = it }, "Search contacts", Modifier.fillMaxWidth())
        ListWithAction(
            "Add contact",
            Glyph.AddPerson,
            { go(Screen(Page.AddContact)) },
            // The button beside the tabs does this.
            show = false,
        ) { room ->
        val list = rememberLazyListState()
        // Worth its space only when the list is longer than a few screens.
        val strip = query.isBlank() && groups.size > 4 && matches.size > 20
        val notice = state.grants[Access.Contacts] != Grant.Ready
        LazyColumn(
            Modifier.fillMaxSize(),
            list,
            PaddingValues(
                end = if (strip) 26.dp else 0.dp,
                bottom = room.calculateBottomPadding(),
            ),
        ) {
            if (notice)
                item {
                    TextButton({ go(Screen(Page.Setup)) }) {
                        Icon(Glyph.People, null)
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
                // Three large faces to a row: the people you call most are the easiest to hit.
                if (title == "Favourites" && query.isBlank()) {
                    item(key = "title-$title", contentType = "favourites") {
                        Column {
                            SectionHead(title)
                            Favourites(group, held, hold, tools, open)
                        }
                    }
                    continue
                }
                stickyHeader(key = "title-$title", contentType = "title") {
                    Box(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background)) {
                        SectionHead(title)
                    }
                }
                itemsIndexed(group, { _, it -> it.id }, { _, _ -> "person" }) { i, person ->
                    val on = person.id == held
                    val back by androidx.compose.animation.animateColorAsState(
                        if (on) MaterialTheme.colorScheme.surfaceContainer else MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0f),
                        Springs.chip<androidx.compose.ui.graphics.Color>().orCut(),
                        label = "held",
                    )
                    Column(
                        moving().bleed().background(back, if (on) Corners.Note else Corners.Row)
                            .semantics { selected = on },
                    ) {
                        // A number is what was searched for, so then it stays in view.
                        val last = latest[person.id].takeIf { query.none(Char::isDigit) }
                        PersonLine(
                            person,
                            last?.let { lastWords(it) } ?: app.chirl.phone.displayNumber(person.preferred(state.prefs)),
                            modifier = Modifier.padding(horizontal = Bleed),
                            trail = {
                                RowCall("Call " + person.name) { placeVoiceCall(context, person.preferred(state.prefs)) }
                            },
                            hold = { hold(person) },
                        ) {
                            // A second tap puts the actions away.
                            if (on) held = null else open(person)
                        }
                        if (on) tools(person)
                    }
                }
            }
        }
        if (strip)
            LetterStrip(
                groups.map { it.first },
                remember(groups, notice) {
                    groups.runningFold(if (notice) 1 else 0) { at, group ->
                        at + 1 + if (group.first == "Favourites") 0 else group.second.size
                    }
                },
                list,
                Modifier.align(Alignment.TopEnd)
                    .offset(x = 13.dp)
                    .padding(top = 8.dp, bottom = room.calculateBottomPadding()),
            )
        }
    }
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
        else ->
            date.format(
                java.time.format.DateTimeFormatter.ofPattern(
                    when {
                        date < LocalDate.now() && date > LocalDate.now().minusDays(7) -> "EEEE"
                        date.year == LocalDate.now().year -> "d MMMM"
                        else -> "d MMMM yyyy"
                    }
                )
            )
    }
}

@Composable
fun EventRow(event: Interaction, state: AppState, go: (Screen) -> Unit) {
    val person = state.directory.person(event.personId)
    val label = event.number.ifBlank { "Private caller" }
    val target = event.destination()
    PersonLine(person ?: Person("unknown", label, event.number, hue = 3), eventWords(event), event.time) {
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
        val coming = comingUp(state)
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 28.dp)) {
            if (state.prefs?.suggestions == true) item(key = "suggestion") { SuggestionCard(state, go, change, reminders) }
            // Says why texts are missing, which would otherwise look like an empty or lost history.
            if (state.grants[Access.Sms] == Grant.Ask)
                item {
                    MenuRow(
                        Glyph.Message,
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
                        MenuRow(Glyph.Phone, "Call someone", "Open keypad") {
                            go(Screen(Page.Dial))
                        }
                        MenuRow(
                            Glyph.Message,
                            "Write a message",
                            "Choose a recipient",
                        ) {
                            go(Screen(Page.NewMessage))
                        }
                        if (state.contacts.isEmpty())
                            MenuRow(
                                Glyph.AddPerson,
                                "Add contact",
                                "Save on this device",
                            ) {
                                go(Screen(Page.AddContact))
                            }
                    }
                else ->
                    state.feed.forEachIndexed { place, (date, list) ->
                        // After today, or first when nothing has happened today.
                        if (place == (if (state.feed.first().first == LocalDate.now()) 1 else 0) && coming.isNotEmpty())
                            item(key = "coming") { ComingPanel(coming, go) }
                        item(key = "day-$date", contentType = "day") { SectionHead(day(date)) }
                        itemsIndexed(list, { _, it -> it.id }, { _, _ -> "event" }) { i, event ->
                            Box(moving()) { EventRow(event, state, go) }
                        }
                        if (state.feed.size == 1 && date == LocalDate.now() && coming.isNotEmpty())
                            item(key = "coming") { ComingPanel(coming, go) }
                    }
            }
        }
    }
}

@Composable
fun PersonScreen(
    route: Screen,
    state: AppState,
    model: ConnectModel,
    go: (Screen) -> Unit,
    back: () -> Unit,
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
    val hue = hueOf(person)
    val lastTalk = remember(history) { history.firstOrNull { it.id.startsWith("call-") && talkSeconds(it.label) != null } }
    val next =
        remember(history) {
            val now = System.currentTimeMillis()
            history.filter { it.id.startsWith("reminder-") && it.pending && it.timestamp > now }.minByOrNull { it.timestamp }
        }
    val who: @Composable () -> Unit = {
        CompositionLocalProvider(LocalContentColor provides hue.ink) {
            Column(
                Modifier.fillMaxWidth()
                    .background(hue.shape, if (LocalPanes.current) RoundedCornerShape(32.dp) else RoundedCornerShape(bottomStart = 36.dp, bottomEnd = 36.dp))
                    .padding(start = 16.dp, end = 16.dp, bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 56.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (!LocalPaneRoot.current) SpringIconButton(back) { Icon(Glyph.Back, "Back", tint = hue.ink) }
                    Spacer(Modifier.weight(1f))
                    if (!unknown)
                        SpringIconButton({
                            change { it.copy(favourites = it.favourites + (person.id to !star)) }
                        }) {
                            Icon(
                                if (star) Glyph.StarOn else Glyph.Star,
                                if (star) "Remove favourite" else "Add favourite",
                                tint = hue.ink,
                            )
                        }
                    SpringIconButton({
                        go(if (unknown) Screen(Page.NewNumber, number) else Screen(Page.Details, person.id))
                    }) {
                        Icon(
                            if (unknown) Glyph.AddPerson else Glyph.Note,
                            if (unknown) "Add contact" else "Contact details",
                            tint = hue.ink,
                        )
                    }
                }
                Row(
                    Modifier.padding(horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Column(Modifier.weight(1f)) {
                        // The longest word decides the size, so a name never breaks inside a word.
                        val longest = person.name.split(' ').maxOf { it.length }
                        val size = if (unknown || cramped()) 26 else if (longest <= 7) 46 else if (longest <= 9) 36 else 28
                        val words = person.name.trim().split(' ')
                        Text(
                            // The first name has its own line, as on a card.
                            if (words.size == 2) words.joinToString("\n") else person.name,
                            Modifier.semantics {
                                contentDescription = person.name
                                heading()
                            },
                            style =
                                MaterialTheme.typography.displayMedium.copy(
                                    fontSize = size.sp,
                                    lineHeight = (if (size == 46) 46 else size + 4).sp,
                                ),
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            if (unknown) "Not in your contacts" else app.chirl.phone.displayNumber(number),
                            Modifier.padding(top = 10.dp),
                            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 15.sp),
                        )
                        // Only a SIM kept for this person is worth a line here. Details can choose one.
                        if (person.numbers.any { state.prefs?.callLines?.containsKey(addressKey(it)) == true })
                            LinePicker(state, change, person.numbers, ink = hue.ink)
                    }
                    Face(person, if (cramped()) 72.dp else 112.dp, modifier = Modifier.arriving(person.id), flip = true)
                }
                if (!cramped())
                    Row(
                        Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Fact(
                            "Last talked",
                            lastTalk?.let { dayWords(dayOf(it.timestamp)).removePrefix("on ").replaceFirstChar(Char::uppercase) }
                                ?: "Not yet",
                            lastTalk?.let { "For " + talkLength(talkSeconds(it.label)!!) } ?: "No answered calls",
                            RoundedCornerShape(26.dp, 8.dp, 8.dp, 26.dp),
                            Modifier.weight(1f).fillMaxHeight(),
                        ) {
                            chosen = lastTalk?.id
                        }
                        Fact(
                            "Next",
                            next?.label ?: "Nothing planned",
                            next?.let {
                                shortDay(dayOf(it.timestamp)) + " at " + localTime(it.timestamp)
                            } ?: "Add a reminder",
                            RoundedCornerShape(8.dp, 26.dp, 26.dp, 8.dp),
                            Modifier.weight(1.45f).fillMaxHeight(),
                        ) {
                            go(Screen(Page.Reminder, route.id, next?.let { "edit:" + it.id.removePrefix("reminder-") }))
                        }
                    }
                Joined(
                    listOf(
                        Part("Call", Glyph.Phone) { placeVoiceCall(context, number) },
                        Part("Message", Glyph.Message, share = 1.2f) { go(Screen(Page.Chat, number)) },
                        Part(if (cramped()) "Video" else "", Glyph.Video, "Video call", 0f) { video = true },
                    ),
                    MaterialTheme.colorScheme.background,
                )
            }
        }
    }
    val events: @Composable ColumnScope.() -> Unit = {
        HistoryTabs(pager)
        ListWithAction(
            "Remind me",
            Glyph.Bell,
            { go(Screen(Page.Reminder, route.id)) },
            side = 16.dp,
            also = {
                if (!unknown)
                    FloatingAction("Add note", Glyph.Note, color = MaterialTheme.colorScheme.secondaryContainer) {
                        go(Screen(Page.Note, person.id))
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

/** One thing to know about a person at a glance. Tapping it opens where it came from. */
@Composable
private fun Fact(title: String, value: String, detail: String, shape: androidx.compose.ui.graphics.Shape, modifier: Modifier, tap: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(tap, modifier, shape = shape, color = colors.background, contentColor = colors.onBackground) {
        Column(
            Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(title, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            Text(
                value,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.titleMedium.copy(fontSize = 18.sp, lineHeight = 24.sp),
            )
            Text(
                detail,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant,
            )
        }
    }
}

private val HISTORY_TABS = listOf("All", "Calls", "Texts", "Notes")

/** The same chips as in Messages and Calls. Swiping the pages moves the choice. */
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
    PickRow(Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp).selectableGroup()) {
        HISTORY_TABS.forEachIndexed { index, name ->
            PickChip(name, pager.targetPage == index) {
                scope.launch {
                    if (still) pager.scrollToPage(index) else pager.animateScrollToPage(index)
                }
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
    // Your own notes stay on top. The rest is newest day first, and each day reads downwards.
    val notes = if (filter == "All") shown.filter { it.id.startsWith("note-") } else emptyList()
    val days =
        remember(shown) {
            (shown - notes.toSet()).groupBy { day(it.timestamp) }.map { (date, rows) -> date to rows.asReversed() }
        }
    val lines = callLineNames(state)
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
        (listOf("" to notes) + days).forEach { (date, rows) ->
                // Keyed, so a new event slides the list instead of making it jump. Today needs no title.
                if (date.isNotEmpty() && date != "Today") item(key = "day-$date", contentType = "day") { SectionHead(date) }
                items(rows, key = { it.id }, contentType = { "event" }) { e ->
                    val note = e.id.startsWith("note-")
                    val call = e.id.startsWith("call-")
                    val reminder = e.id.startsWith("reminder-")
                    val recording = e.id.startsWith("rec-")
                    val open = {
                        when {
                            note -> go(Screen(Page.Note, person.id, e.id.removePrefix("note-")))
                            call -> select(e)
                            recording -> go(Screen(Page.Recording, e.id.removePrefix("rec-")))
                            reminder ->
                                go(Screen(Page.Reminder, route.id, "edit:" + e.id.removePrefix("reminder-")))
                            else -> go(Screen(Page.Chat, e.number))
                        }
                    }
                    val colors = MaterialTheme.colorScheme
                    val hue = hueOf(person)
                    val mine = !call && !note && !reminder && !recording && !e.incoming
                    Column(
                        moving().fillMaxWidth().padding(vertical = 7.dp),
                        horizontalAlignment = if (mine) Alignment.End else Alignment.Start,
                    ) {
                        when {
                            call -> CallPill(e, hue, open)
                            note || reminder || recording ->
                                Surface(
                                    open,
                                    Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(22.dp),
                                    color = if (recording) colors.secondaryContainer else colors.tertiaryContainer,
                                    contentColor =
                                        if (recording) colors.onSecondaryContainer else colors.onTertiaryContainer,
                                ) {
                                    Row(
                                        Modifier.padding(horizontal = 17.dp, vertical = 15.dp),
                                        horizontalArrangement = Arrangement.spacedBy(13.dp),
                                    ) {
                                        Icon(
                                            when {
                                                note -> Glyph.Note
                                                recording -> Glyph.Mic
                                                else -> Glyph.Bell
                                            },
                                            null,
                                            Modifier.size(22.dp),
                                        )
                                        Column(Modifier.weight(1f)) {
                                            Text(
                                                when {
                                                    note -> "Only you see this"
                                                    recording -> "Recording"
                                                    e.pending -> "Reminder"
                                                    else -> "Reminder done"
                                                },
                                                style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp),
                                            )
                                            Text(e.label, maxLines = 6, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                }
                            else ->
                                Surface(
                                    open,
                                    Modifier.widthIn(max = 300.dp),
                                    shape =
                                        if (mine) RoundedCornerShape(22.dp, 22.dp, 5.dp, 22.dp)
                                        else RoundedCornerShape(22.dp, 22.dp, 22.dp, 5.dp),
                                    color = if (mine) colors.primary else colors.surfaceContainerHigh,
                                    contentColor = if (mine) colors.onPrimary else colors.onSurface,
                                ) {
                                    Text(
                                        e.label,
                                        Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                                        maxLines = 6,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                        }
                        // A missed call has its time beside it, and a note does not need one.
                        if (!(call && e.missed) && !note) Text(
                            if (call) callFoot(e, lines) else e.time,
                            Modifier.padding(start = if (call) 16.dp else 4.dp, end = 4.dp, top = 6.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                        )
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
    // A sync can give the contact a new id while someone writes. The words must not go with the old one.
    val current = state.directory.person(route.id)
    var known by remember { mutableStateOf(current) }
    if (current != null) known = current
    val person =
        known?.let { old -> current ?: old.numbers.firstNotNullOfOrNull(state.directory::owner) ?: old }
    if (person == null) {
        if (state.people == Content.Loading) Loading()
        else CenterMessage("This contact is no longer on your phone.", model::retry)
        return
    }
    val found =
        (state.notes as? Content.Ready)?.value?.find {
            it.id == route.item
        }
    // A deleted note stays on screen for the moment it takes to go back.
    var last by remember { mutableStateOf(found) }
    if (found != null) last = found
    val existing = found ?: last
    if (route.item != null && existing == null) return
    val original = existing?.text.orEmpty()
    var text by rememberSaveable { mutableStateOf(original) }
    // One id for this page, so a second tap on Save changes the same note.
    val fresh = rememberSaveable { UUID.randomUUID().toString() }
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
                SpringIconButton({ confirm = "Delete" }) { Icon(Glyph.Bin, "Delete note") }
            if (existing != null && text == original)
                SpringIconButton({ go(Screen(Page.Reminder, person.id, "note:" + existing.id)) }) {
                    Icon(Glyph.Bell, "Remind me about this note")
                }
            SpringButton(
                {
                    model.saveNote(
                        Note(
                            existing?.id ?: fresh,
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
                else
                    it.personId == person.id ||
                        // Set before this number was saved.
                        it.personId.isEmpty() && it.number.isNotBlank() && person.numbers.any { n -> matchNumber(n, it.number) }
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
