package app.chirl.chat

import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import app.chirl.look.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.chirl.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import app.chirl.art.Art
import app.chirl.art.EmptyState
import app.chirl.smart.writtenMost
import app.chirl.sms.groupId

/** More people than this makes most carriers refuse a group message. */
internal const val MAX_GROUP = 10

@Composable
internal fun ColumnScope.NewMessage(
    start: String,
    state: AppState,
    model: ConnectModel,
    go: (Screen) -> Unit,
) {
    var query by rememberSaveable { mutableStateOf(start) }
    var chosen by rememberSaveable { mutableStateOf(emptyList<String>()) }
    val shared by model.shared.collectAsState()
    fun open(number: String) {
        model.deliverShared(number)
        go(Screen(Page.Chat, number))
    }
    fun pick(number: String) {
        chosen =
            when {
                number in chosen -> chosen - number
                chosen.size < MAX_GROUP -> chosen + number
                else -> {
                    model.notices.fail("A group message can have up to $MAX_GROUP people")
                    chosen
                }
            }
        query = ""
    }
    @Composable fun called(number: String) = state.owner(number)?.first ?: app.chirl.phone.displayNumber(number)
    shared?.let { SharedBanner(it, model::dropShared) }
    FindField(query, "Name or number") { query = it }
    if (chosen.isNotEmpty())
        FlowRow(Modifier.padding(top = 12.dp), Arrangement.spacedBy(6.dp), Arrangement.spacedBy(6.dp)) {
            chosen.forEach { number -> ChosenChip(called(number)) { chosen = chosen - number } }
        }
    val address = query.trim()
    val typed =
        address.matches(PHONE_LIKE) && address.count(Char::isDigit) >= 3
    val found =
        remember(address, state.people) {
            state.contacts.filter { it.matches(address) }.flatMap { p -> p.numbers.map { p to it } }
        }
    // Counting years of texts takes a moment, so it happens off the main thread, and the names wait for it.
    val most by
        produceState<List<Pair<Person, String>>?>(null, state.conversations, state.people) {
            value =
                withContext(Dispatchers.Default) {
                    writtenMost(state.conversations.flatMap { it.messages }, System.currentTimeMillis())
                        .mapNotNull { key -> state.owner(key)?.let { who -> who to (who.numbers.firstOrNull { addressKey(it) == key } ?: who.phone) } }
                }
        }
    fun LazyListScope.people(list: List<Pair<Person, String>>, key: String) =
        items(list, key = { key + it.first.id + "/" + it.second }) { (person, number) ->
            val on = number in chosen
            ChirlRow(
                AnnotatedString(person.name),
                Modifier.semantics { selected = on },
                detail = AnnotatedString(app.chirl.phone.displayNumber(number)),
                lead = { Face(person) },
                trail = { CheckBox(on) },
            ) {
                pick(number)
            }
        }
    LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(vertical = 8.dp)) {
        if (typed && found.none { matchNumber(it.second, address) })
            item(key = "typed") {
                // One number that nobody has saved is almost always one person to write to.
                MenuRow(Glyph.Message, address, if (chosen.isEmpty()) "Write message" else "Add this number") {
                    if (chosen.isEmpty()) open(address) else pick(address)
                }
            }
        val often = most ?: if (address.isEmpty()) return@LazyColumn else emptyList()
        if (address.isEmpty() && often.isNotEmpty()) {
            item(key = "most") { SectionHead("You write to them most") }
            people(often, "most-")
            item(key = "everyone") { SectionHead("Everyone") }
        }
        people(if (address.isEmpty()) found.filter { it !in often } else found, "")
        if (found.isEmpty() && !typed)
            item {
                if (address.isEmpty()) EmptyState(Art.CardFile, "No contacts yet", "You can still type a number.")
                else EmptyState(Art.CardFile, "No matches")
            }
    }
    if (chosen.isNotEmpty())
        BigButton(
            if (chosen.size > 1) "Write to ${chosen.size} people" else "Write to " + called(chosen.single()),
            Modifier.padding(top = 8.dp, bottom = 16.dp),
            icon = Glyph.Message,
        ) {
            open(if (chosen.size == 1) chosen.single() else groupId(chosen))
        }
}

/** Someone who gets the text. A tap takes them out again. */
@Composable
private fun ChosenChip(name: String, remove: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(remove, Modifier.semantics { contentDescription = "Remove $name" }, shape = Corners.button(48.dp), color = colors.primaryContainer, contentColor = colors.onPrimaryContainer) {
        Row(Modifier.heightIn(min = 48.dp).padding(start = 16.dp, end = 12.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Text(name, maxLines = 1, style = MaterialTheme.typography.labelLarge)
            Icon(Glyph.Close, null, Modifier.size(18.dp))
        }
    }
}

@Composable
private fun SharedBanner(shared: Shared, drop: () -> Unit) {
    Surface(
        Modifier.fillMaxWidth().padding(bottom = 8.dp),
        shape = Corners.Note,
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Row(
            Modifier.padding(start = 16.dp, top = 4.dp, bottom = 4.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("Choose who gets this", style = MaterialTheme.typography.titleSmall)
                val files = shared.files.size
                Text(
                    shared.text.ifBlank { if (files == 1) "1 attachment" else "$files attachments" },
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            SpringIconButton(drop) { Icon(Glyph.Close, "Don’t send this") }
        }
    }
}

/** Who is in a group, and whether it may ring. */
@Composable
internal fun GroupSheet(
    members: List<String>,
    state: AppState,
    muted: Boolean,
    mute: (Boolean) -> Unit,
    go: (Screen) -> Unit,
    dismiss: () -> Unit,
) {
    ChirlSheet("${members.size} people", dismiss, "Everyone sees every reply.") {
        Column {
            members.forEach { number ->
                val person = state.owner(number)
                PersonLine(person ?: Person("", number, number, hue = 3)) {
                    dismiss()
                    go(person?.let { Screen(Page.Timeline, it.id) } ?: Screen(Page.Unknown, number))
                }
            }
            SwitchRow(
                Glyph.BellOff,
                "Mute",
                "New messages arrive without an alert.",
                muted,
                change = mute,
            )
        }
    }
}

/** Something typed that reads as a phone number. */
private val PHONE_LIKE = Regex("[+]?[0-9 ()-]+")
