package app.chirl.chat

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.chirl.*
import app.chirl.sms.groupId

/** More people than this makes most carriers refuse a group message. */
private const val MAX_GROUP = 10

@Composable
internal fun ColumnScope.NewMessage(
    start: String,
    state: AppState,
    model: ConnectModel,
    go: (Screen) -> Unit,
) {
    var query by rememberSaveable { mutableStateOf(start) }
    var group by rememberSaveable { mutableStateOf(false) }
    var chosen by rememberSaveable { mutableStateOf(emptyList<String>()) }
    val shared by model.shared.collectAsState()
    fun open(number: String) {
        model.deliverShared(number)
        go(Screen(Page.Chat, number))
    }
    fun pick(number: String) {
        if (!group) open(number)
        else {
            chosen =
                when {
                    number in chosen -> chosen - number
                    chosen.size < MAX_GROUP -> chosen + number
                    else -> chosen
                }
            query = ""
        }
    }
    shared?.let { SharedBanner(it, model::dropShared) }
    ConnectField(query, { query = it }, "Name or number", Modifier.fillMaxWidth())
    if (chosen.isNotEmpty())
        FlowRow(
            Modifier.padding(top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            chosen.forEach { number ->
                InputChip(
                    true,
                    { chosen = chosen - number },
                    { Text(state.owner(number)?.name ?: number) },
                    trailingIcon = { Icon(Icons.Outlined.Close, "Remove", Modifier.size(18.dp)) },
                )
            }
        }
    val address = query.trim()
    val typed =
        address.matches(PHONE_LIKE) && address.count(Char::isDigit) >= 3
    val found =
        remember(address, state.people) {
            state.contacts.filter { it.matches(address) }.flatMap { p -> p.numbers.map { p to it } }
        }
    LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(vertical = 8.dp)) {
        if (!group && address.isEmpty())
            item(key = "group") {
                MenuRow(Icons.Outlined.GroupAdd, "New group", "Everyone sees every reply") {
                    group = true
                }
            }
        if (typed && found.none { matchNumber(it.second, address) })
            item(key = "typed") {
                MenuRow(
                    Icons.Outlined.ChatBubbleOutline,
                    address,
                    if (group) "Add this number" else "Write message",
                ) {
                    pick(address)
                }
            }
        items(found, key = { it.first.id + "/" + it.second }) { (person, number) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { PersonLine(person, number) { pick(number) } }
                if (group) CheckCircle(number in chosen, Modifier.padding(end = 8.dp))
            }
        }
        if (found.isEmpty() && !typed)
            item {
                Text(
                    if (address.isEmpty()) "No contacts yet" else "No matches",
                    Modifier.padding(16.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
    }
    if (group)
        SpringButton(
            { open(if (chosen.size == 1) chosen.single() else groupId(chosen)) },
            Modifier.fillMaxWidth().padding(vertical = 8.dp).heightIn(min = 48.dp),
            enabled = chosen.isNotEmpty(),
        ) {
            Text(if (chosen.size > 1) "Write to ${chosen.size} people" else "Write message")
            Spacer(Modifier.width(8.dp))
            Icon(Icons.AutoMirrored.Outlined.ArrowForward, null)
        }
}

@Composable
private fun SharedBanner(shared: Shared, drop: () -> Unit) {
    Surface(
        Modifier.fillMaxWidth().padding(bottom = 8.dp),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.secondaryContainer,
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
            SpringIconButton(drop) { Icon(Icons.Outlined.Close, "Don’t send this") }
        }
    }
}

/** Who is in a group, and whether it may ring. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun GroupSheet(
    members: List<String>,
    state: AppState,
    muted: Boolean,
    mute: (Boolean) -> Unit,
    go: (Screen) -> Unit,
    dismiss: () -> Unit,
) {
    ModalBottomSheet(dismiss) {
        LazyColumn(Modifier.padding(horizontal = 16.dp)) {
            item {
                Text(
                    "${members.size} people",
                    Modifier.padding(8.dp),
                    style = MaterialTheme.typography.titleLarge,
                )
            }
            items(members) { number ->
                val person = state.owner(number)
                PersonLine(person ?: Person("", number, number, hue = 3), number) {
                    dismiss()
                    go(person?.let { Screen(Page.Timeline, it.id) } ?: Screen(Page.Unknown, number))
                }
            }
            item {
                SwitchRow(
                    Icons.Outlined.NotificationsOff,
                    "Mute",
                    "New messages arrive without an alert.",
                    muted,
                    change = mute,
                )
            }
        }
    }
}

/** Something typed that reads as a phone number. */
private val PHONE_LIKE = Regex("[+]?[0-9 ()-]+")
