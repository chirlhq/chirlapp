package app.chirl

import app.chirl.look.*
import android.content.Context
import android.content.Intent
import androidx.core.net.toUri
import android.provider.ContactsContract
import android.widget.Toast
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.chirl.art.Art
import app.chirl.art.EmptyState
import app.chirl.model.byLetter
import app.chirl.phone.placeVoiceCall
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

fun launchExternal(context: Context, intent: Intent) {
    try {
        context.startActivity(intent)
    } catch (_: android.content.ActivityNotFoundException) {
        Toast.makeText(context, "No compatible app installed", Toast.LENGTH_SHORT).show()
    } catch (_: SecurityException) {
        Toast.makeText(context, "This action is unavailable", Toast.LENGTH_SHORT).show()
    }
}

/** [add] is one more number for them, which the contacts app fills in. It saves nothing by itself. */
fun deviceEditor(context: Context, person: Person? = null, add: String = "") {
    val intent =
        if (person?.lookupUri != null)
            Intent(Intent.ACTION_EDIT, person.lookupUri.toUri()).apply {
                if (add.isNotBlank()) putExtra(ContactsContract.Intents.Insert.PHONE, add)
            }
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
private fun Favourites(people: List<Person>, last: Map<String, Interaction>, held: String?, hold: (Person) -> Unit, tools: @Composable (Person) -> Unit, open: (Person) -> Unit) {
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
                        BoxWithConstraints(Modifier.fillMaxWidth(), Alignment.Center) { Face(person, minOf(maxWidth - 8.dp, 88.dp)) }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                person.name.substringBefore(' '),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.titleMedium,
                            )
                            last[person.id]?.let {
                                Text(
                                    lastWords(it),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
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
    val beside = LocalBeside.current?.takeIf { it.page == Page.Timeline || it.page == Page.Details }?.id
    val context = LocalContext.current
    // Grouping runs off the main thread. The first frame is worked out at once, so the tab never opens empty.
    fun sort(): List<Pair<String, List<Person>>> {
        val (favourites, others) = state.contacts.partition { it.favorite(state.prefs) }
        return listOfNotNull(favourites.takeIf { it.isNotEmpty() }?.let { "Favourites" to it }) + others.byLetter()
    }
    var groups by remember { mutableStateOf(sort()) }
    LaunchedEffect(state.people, state.prefs) { groups = withContext(Dispatchers.Default) { sort() } }
    val count = groups.sumOf { it.second.size }
    PageHead { ContactsMenu(go) }
    val latest = remember(state.feed) { state.feed.flatMap { it.second }.filter { it.personId.isNotEmpty() }.associateBy { it.personId } }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Box(Modifier.weight(1f)) {
        val list = rememberLazyListState()
        // Worth its space only when the list is longer than a few screens.
        val strip = groups.size > 4 && count > 20
        val notice = state.grants[Access.Contacts] != Grant.Ready
        LazyColumn(
            Modifier.fillMaxSize(),
            list,
            PaddingValues(
                end = if (strip) 26.dp else 0.dp,
                bottom = 28.dp,
            ),
        ) {
            if (notice)
                item {
                    LinkRow(Glyph.People, "Show the contacts of this phone") { go(Screen(Page.Setup)) }
                }
            when (state.people) {
                Content.Loading -> item { WaitingRows() }
                Content.Retry -> item { Failed("Couldn’t load contacts", retry) }
                else -> if (count == 0) item { EmptyState(Art.CardFile, "No contacts yet") }
            }
            for ((title, group) in groups) {
                // Three large faces to a row: the people you call most are the easiest to hit.
                if (title == "Favourites") {
                    item(key = "title-$title", contentType = "favourites") { Favourites(group, latest, held, hold, tools, open) }
                    continue
                }
                if (title == groups.firstOrNull { it.first != "Favourites" }?.first)
                    item(key = "count", contentType = "count") { SectionHead(if (count == 1) "1 person" else "$count people") }
                stickyHeader(key = "title-$title", contentType = "title") {
                    Text(
                        title,
                        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background)
                            .padding(start = 4.dp, top = 10.dp, bottom = 2.dp).semantics { heading() },
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Bold),
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                itemsIndexed(group, { _, it -> it.id }, { _, _ -> "person" }) { i, person ->
                    val on = person.id == held
                    val here = person.id == beside
                    val back by androidx.compose.animation.animateColorAsState(
                        if (on) MaterialTheme.colorScheme.surfaceContainer else if (here) lit(true) else MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0f),
                        Springs.chip<androidx.compose.ui.graphics.Color>().orCut(),
                        label = "held",
                    )
                    Column(
                        moving().bleed().background(back, if (on) Corners.Note else Corners.Row)
                            .semantics { selected = on || here },
                    ) {
                        val last = latest[person.id]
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
                    // The line that counts everyone stands before the first letter.
                    val loved = groups.firstOrNull()?.first == "Favourites"
                    groups.runningFold((if (notice) 1 else 0) + if (loved) 0 else 1) { at, group ->
                        if (group.first == "Favourites") at + 2 else at + 1 + group.second.size
                    }
                },
                list,
                Modifier.align(Alignment.TopEnd)
                    .offset(x = 13.dp)
                    .padding(top = 8.dp, bottom = 28.dp),
            )
        }
    }
}

@Composable
private fun ContactsMenu(go: (Screen) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        SpringIconButton({ open = true }) { Icon(Glyph.More, "More") }
        DropdownMenu(open, { open = false }) {
            listOf(
                    Triple("Manage contacts", Glyph.People, Page.ContactTools),
                    Triple("Reminders", Glyph.Bell, Page.Reminders),
                    Triple("Notes", Glyph.Note, Page.Notes),
                    Triple("Settings", Glyph.Sliders, Page.Settings),
                )
                .forEach { (label, icon, page) ->
                    DropdownMenuItem(
                        { Text(label) },
                        {
                            open = false
                            go(Screen(page))
                        },
                        leadingIcon = { Icon(icon, null) },
                    )
                }
        }
    }
}

fun Interaction.destination() =
    if (personId.isNotBlank()) Screen(Page.Timeline, personId) else Screen(Page.Unknown, number)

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

/** Rows slide to their new place when a list changes, as they do in Messages and Calls. */
@Composable
internal fun androidx.compose.foundation.lazy.LazyItemScope.moving(): Modifier =
    if (LocalReducedMotion.current) Modifier else Modifier.animateItem()
