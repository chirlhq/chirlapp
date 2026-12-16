package dev.connect.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.connect.app.art.Art
import dev.connect.app.art.EmptyState
import dev.connect.app.reminders.dueLabel
import dev.connect.app.reminders.pendingReminders

@Composable
fun BrandMark() {
    val color = MaterialTheme.colorScheme.onSurface
    val red = MaterialTheme.colorScheme.error
    Canvas(Modifier.size(24.dp)) {
        for (i in listOf(1, 2, 3, 4, 6, 7, 8)) {
            drawCircle(
                if (i == 4) red else color,
                2.dp.toPx(),
                Offset((4 + i % 3 * 7).dp.toPx(), (5 + i / 3 * 7).dp.toPx()),
            )
        }
    }
}

@Composable
fun CenterMessage(message: String?, retry: () -> Unit) {
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        if (message == null) CircularProgressIndicator()
        else
            EmptyState(Art.Unplugged, message) { SpringButton(retry) { Text("Retry") } }
    }
}

@Composable
internal fun Panel(text: String) {
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.primaryContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(text, Modifier.padding(20.dp), style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
internal fun MenuRow(
    icon: ImageVector,
    title: String,
    detail: String,
    click: (() -> Unit)? = null,
) {
    Row(
        Modifier.fillMaxWidth()
            .heightIn(min = 56.dp)
            .then(if (click != null) Modifier.clickable(onClick = click) else Modifier)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(icon, null)
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.Medium)
            if (detail.isNotEmpty())
                Text(
                    detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
        }
        if (click != null)
            Icon(
                Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                null,
                Modifier.size(20.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
    }
}

@Composable
internal fun Group(content: @Composable ColumnScope.() -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        shape = RoundedCornerShape(24.dp),
    ) {
        Column(content = content)
    }
}

@Composable
internal fun PageColumn(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        content = content,
    )
}

@Composable
fun Setup(state: AppState, request: (Access) -> Unit, finish: () -> Unit) {
    PageColumn {
        Panel(
            "Use Chirl without an account. Choose what to allow now, or continue and set it up later."
        )
        Group {
            Access.entries.forEach { item ->
                val grant = state.grants[item] ?: Grant.Unavailable
                val icon =
                    when (item) {
                        Access.Phone -> Icons.Outlined.Phone
                        Access.Sms -> Icons.Outlined.ChatBubbleOutline
                        Access.Contacts -> Icons.Outlined.PeopleOutline
                        Access.Notifications -> Icons.Outlined.Notifications
                    }
                val reason =
                    when (grant) {
                        Grant.Ready -> "Allowed"
                        Grant.Unavailable -> "Unavailable on this device"
                        Grant.NeedsHandler -> "Default app support isn’t available in this build."
                        Grant.Ask -> item.why
                        Grant.Settings -> "Enable alerts in Android settings."
                    }
                MenuRow(
                    icon,
                    item.title,
                    reason,
                    if (grant == Grant.Ask || grant == Grant.Settings) {
                        { request(item) }
                    } else null,
                )
            }
        }
        state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        SpringButton(finish, Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Continue") }
    }
}

@Composable
fun ContentScreen(
    route: Screen,
    state: AppState,
    go: (Screen) -> Unit,
    retry: () -> Unit,
    change: ((Preferences) -> Preferences) -> Unit,
) {
    val prefs = state.prefs ?: return
    fun open(page: Page) = go(Screen(page))
    when (route.page) {
        Page.Activity -> ActivityFeed(state, go, retry)
        Page.Search,
        Page.Contacts -> People(state, route.page == Page.Search, go, retry)
        Page.Settings ->
            PageColumn {
                Group {
                    MenuRow(Icons.Outlined.Palette, "Appearance", "System theme and motion") {
                        open(Page.Appearance)
                    }
                    MenuRow(Icons.Outlined.Spa, "Pip", "Companion visibility") { open(Page.Pip) }
                    MenuRow(Icons.Outlined.Smartphone, "Default apps & access", "") {
                        open(Page.Setup)
                    }
                    MenuRow(Icons.Outlined.Phone, "Calls", "SIM, speed dial and voicemail") {
                        open(Page.Calling)
                    }
                    MenuRow(Icons.Outlined.Notifications, "Reminders", "") { open(Page.Reminders) }
                    MenuRow(Icons.Outlined.Shield, "Spam & blocking", "") { open(Page.Protection) }
                    MenuRow(Icons.Outlined.Lock, "Privacy", "Local storage and permissions") {
                        open(Page.Privacy)
                    }
                }
            }
        Page.Appearance ->
            PageColumn {
                Group {
                    listOf("System", "Light", "Dark").forEach { option ->
                        ChoiceRow(option, prefs.theme == option) {
                            change { it.copy(theme = option) }
                        }
                    }
                }
                Toggle("Reduce motion", prefs.reducedMotion) { value ->
                    change { it.copy(reducedMotion = value) }
                }
                state.error?.let { Text(it) }
            }
        Page.Pip ->
            PageColumn {
                Panel(
                    "Pip is a quiet shortcut to your contacts. You can hide the companion at any time."
                )
                Toggle("Show Pip", prefs.pip) { value -> change { it.copy(pip = value) } }
                state.error?.let { Text(it) }
            }
        Page.Privacy ->
            PageColumn {
                Panel(
                    "Chirl saves your local contacts and preferences encrypted on this device. No account, contact uploads or ads."
                )
                Group {
                    MenuRow(
                        Icons.Outlined.Lock,
                        "Private storage",
                        "Device-backed keys. App data is excluded from Android backup.",
                    )
                    MenuRow(
                        Icons.Outlined.PeopleOutline,
                        "Device contacts",
                        "Read only while access is allowed. Device contacts are not copied into Chirl storage.",
                    ) {
                        open(Page.Setup)
                    }
                }
            }
        Page.Notifications ->
            PageColumn {
                if (state.grants[Access.Notifications] != Grant.Ready) {
                    MenuRow(
                        Icons.Outlined.Notifications,
                        "Set up notifications",
                        "Choose access in Setup",
                    ) {
                        open(Page.Setup)
                    }
                }
                val context = androidx.compose.ui.platform.LocalContext.current
                val now = System.currentTimeMillis()
                val due = state.pendingReminders.filter { it.dueAt <= now }
                val alerts =
                    state.events.filter { (it.missed || it.unread) && it.id !in prefs.dismissed }
                due.forEach { reminder ->
                    MenuRow(Icons.Outlined.Alarm, reminder.text, dueLabel(context, reminder)) {
                        open(Page.Reminders)
                    }
                }
                alerts.forEach { event ->
                    EventRow(event, state, go)
                    TextButton({ change { it.copy(dismissed = it.dismissed + event.id) } }) {
                        Text("Dismiss")
                    }
                }
                if (state.reminders == Content.Retry)
                    EmptyState(Art.Unplugged, "Couldn’t load reminders") {
                        SpringButton(retry) { Text("Retry") }
                    }
                else if (alerts.isEmpty() && due.isEmpty())
                    EmptyState(Art.Bell, "You’re all caught up")
            }
        else -> Unit
    }
}

@Composable
private fun Toggle(label: String, selected: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Switch(selected, onCheckedChange = onChange)
    }
}

@Composable
internal fun PersonLine(
    person: Person,
    detail: String = person.phone,
    time: String = "",
    initials: String = initials(person.name),
    click: (() -> Unit)? = null,
) {
    Row(
        Modifier.fillMaxWidth()
            .then(if (click == null) Modifier else Modifier.clickable(onClick = click))
            .padding(vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val colors = listOf(0xffc7e5ce, 0xffffe1be, 0xffbceadf, 0xffffd6dc, 0xffcbe4ff)
        Box(
            Modifier.size(48.dp)
                .background(Color(colors[person.hue.mod(colors.size)]), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                initials,
                color = Color(0xff193c30),
                fontWeight = FontWeight.SemiBold,
            )
        }
        Column(Modifier.weight(1f)) {
            Text(person.name, fontWeight = FontWeight.Medium)
            Text(
                detail,
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        if (time.isNotBlank()) Text(time, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
fun PipFace(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.minDimension
        val ink = Color(0xff193c30)
        fun at(x: Float, y: Float) = Offset(x * w, y * w)
        drawLine(ink, at(.5f, .33f), at(.5f, .13f), w * .05f)
        drawCircle(Color(0xff69ad68), .105f * w, at(.61f, .12f))
        drawCircle(Color(0xff69ad68), .085f * w, at(.41f, .15f))
        drawCircle(ink, w * .398f, at(.5f, .59f))
        drawCircle(Color(0xffffd968), w * .36f, at(.5f, .59f))
        listOf(.36f, .64f).forEach { drawCircle(ink, .043f * w, at(it, .54f)) }
        drawCircle(Color(0xffdd7a26), .065f * w, at(.5f, .67f))
    }
}
