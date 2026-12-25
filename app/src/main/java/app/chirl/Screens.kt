package app.chirl

import app.chirl.look.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.chirl.art.Art
import app.chirl.art.EmptyState
import app.chirl.reminders.RemindersRepository

@Composable
fun BrandMark() {
    Icon(
        painterResource(R.drawable.ic_bird),
        null,
        Modifier.padding(start = 4.dp).size(33.dp),
        tint = MaterialTheme.colorScheme.primary,
    )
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
internal fun Panel(text: String) =
    SpeakCard(shape = Corners.SmallCard, padding = PaddingValues(20.dp)) { Text(text, style = MaterialTheme.typography.bodyLarge) }

/** A row that opens something. [warm] marks what is a reminder or needs the person. */
@Composable
internal fun MenuRow(
    icon: ImageVector,
    title: String,
    detail: String,
    warm: Boolean = false,
    alert: Boolean = false,
    quiet: Boolean = false,
    trail: (@Composable () -> Unit)? = null,
    click: (() -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    ChirlRow(
        AnnotatedString(title),
        detail = AnnotatedString(detail),
        lead = {
            when {
                alert -> Lead(icon, colors.errorContainer, colors.onErrorContainer)
                warm -> Lead(icon, colors.tertiaryContainer, colors.onTertiaryContainer)
                quiet -> Lead(icon, colors.surfaceContainerHigh, colors.onSurface)
                else -> Lead(icon)
            }
        },
        trail = trail ?: if (click != null) ({ Onward() }) else null,
        lines = 3,
        alert = alert,
        click = click,
    )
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
fun ContentScreen(
    route: Screen,
    state: AppState,
    go: (Screen) -> Unit,
    retry: () -> Unit,
    change: ((Preferences) -> Preferences) -> Unit,
    dismiss: (List<Interaction>) -> Unit,
    reminders: (suspend RemindersRepository.() -> Unit, (Boolean) -> Unit) -> Unit,
    back: () -> Unit,
) {
    val prefs = state.prefs ?: return
    fun open(page: Page) = go(Screen(page))
    when (route.page) {
        Page.Activity -> ActivityFeed(state, go, retry, change, reminders)
        Page.Search -> SearchScreen(route.id.orEmpty(), state, go, retry, back)
        Page.Contacts -> People(state, go, retry)
        Page.Settings -> SettingsScreen(state, go)
        Page.Appearance -> AppearanceScreen(prefs, change)
        Page.Suggestions -> SuggestionScreen(state, go, change)
        Page.Privacy ->
            PageColumn {
                Group {
                    MenuRow(Glyph.Lock, "Back up", "An encrypted file that you keep") {
                        open(Page.Backup)
                    }
                    MenuRow(Glyph.Restore, "Restore", "From a backup file") {
                        open(Page.Restore)
                    }
                }
                Panel(
                    "Chirl saves your local contacts and preferences encrypted on this device. No account, contact uploads or ads."
                )
                Group {
                    MenuRow(
                        Glyph.Lock,
                        "Private storage",
                        "Device-backed keys. App data is excluded from Android backup.",
                    )
                    MenuRow(
                        Glyph.People,
                        "Device contacts",
                        "Read only while access is allowed. They are not copied into Chirl.",
                    ) {
                        open(Page.Setup)
                    }
                }
            }
        Page.Notifications -> NotificationsScreen(state, go, retry, dismiss, change)
        Page.Alerts -> AlertsScreen()
        else -> Unit
    }
}

@Composable
internal fun PersonLine(
    person: Person,
    detail: String = app.chirl.phone.displayNumber(person.phone),
    time: String = "",
    title: String = person.name,
    click: (() -> Unit)? = null,
) {
    ChirlRow(
        AnnotatedString(title),
        detail = AnnotatedString(detail),
        lead = { Face(person) },
        trail = if (time.isNotBlank()) ({ When(time) }) else null,
        lines = 1,
        click = click,
    )
}
