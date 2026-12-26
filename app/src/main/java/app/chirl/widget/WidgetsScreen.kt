package app.chirl.widget

import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Context
import android.graphics.drawable.Icon
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.chirl.*
import app.chirl.R
import app.chirl.look.*
import app.chirl.phone.KeypadTile
import app.chirl.phone.SilenceTile
import app.chirl.reminders.dueLabel
import app.chirl.reminders.pendingReminders

/** What Chirl can put outside its own window, each as it would look there. */
@Composable
internal fun WidgetsScreen(state: AppState, go: (Screen) -> Unit) {
    val context = LocalContext.current
    var manual by remember { mutableStateOf(false) }
    fun add(dial: Boolean) {
        manual = !Widgets.pin(context, dial)
    }
    PageHead(detail = "For your Home screen")
    PageBody(0.dp) {
        val stars = state.contacts.filter { it.favorite(state.prefs) }.take(3)
        if (stars.isNotEmpty()) WidgetStage { DialSample(stars) }
        if (stars.isEmpty()) SettingRow(Glyph.Star, "Star a contact first", "Quick dial shows your first three favourites") { go(Screen(Page.Contacts)) }
        else OfferRow("Quick dial", "Your first three favourites", low = true) { place -> Add("Quick dial", place) { add(true) } }
        Spacer(Modifier.height(12.dp))
        WidgetStage { ReminderSample(state) }
        OfferRow("Next reminder", "With a button to finish it", low = true) { place -> Add("Next reminder", place) { add(false) } }
        if (manual) Footnote("Your Home screen doesn’t let apps add widgets. Hold an empty spot there, choose Widgets, then Chirl.")
        Footnote("Anyone who sees your Home screen can read them.")
        if (Build.VERSION.SDK_INT >= 33) {
            SectionHead("Quick Settings", Modifier.padding(top = 8.dp))
            OfferRow("Keypad", "Opens from the top of the screen", low = true) { place -> Add("Keypad", place) { addTile(context, true) } }
            OfferRow("Silence unknown", "Keeps unknown callers quiet", low = true) { place -> Add("Silence unknown", place) { addTile(context, false) } }
        }
    }
}

@Composable
private fun Add(what: String, modifier: Modifier, tap: () -> Unit) = QuietButton("Add", modifier, Glyph.Plus, "Add $what", tap = tap)

/** Android asks the person itself before it adds the tile. */
@RequiresApi(33)
private fun addTile(context: Context, keypad: Boolean) =
    context.getSystemService(StatusBarManager::class.java).requestAddTileService(
        ComponentName(context, if (keypad) KeypadTile::class.java else SilenceTile::class.java),
        context.getString(if (keypad) R.string.widget_keypad else R.string.tile_silence),
        Icon.createWithResource(context, if (keypad) R.drawable.ic_stat_keypad else R.drawable.ic_stat_bell_off),
        context.mainExecutor,
    ) { result ->
        // Android shows nothing for a tile that is there already, so a tap would seem to do nothing.
        if (result == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED)
            android.widget.Toast.makeText(context, "Already in your quick settings", android.widget.Toast.LENGTH_SHORT).show()
    }

@Composable
private fun DialSample(stars: List<Person>) =
    Row(Modifier.padding(horizontal = 8.dp, vertical = 12.dp), Arrangement.spacedBy(8.dp)) {
        stars.forEach {
            Column(Modifier.weight(1f), Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally) {
                Face(it, 56.dp)
                Text(it.name.substringBefore(' '), maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
            }
        }
        repeat(3 - stars.size) { Spacer(Modifier.weight(1f)) }
    }

@Composable
private fun ReminderSample(state: AppState) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val next = state.pendingReminders.minByOrNull { it.dueAt }
    Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        state.directory.person(next?.personId.orEmpty())?.let { Face(it, 44.dp) }
        Column(Modifier.weight(1f)) {
            Text(next?.text ?: "No reminders", maxLines = 2, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyLarge)
            if (next != null) Text(dueLabel(context, next), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
        }
        Surface(Modifier.size(48.dp), Corners.button(48.dp), colors.secondaryContainer, colors.onSecondaryContainer) {
            Box(contentAlignment = Alignment.Center) { androidx.compose.material3.Icon(if (next == null) Glyph.Plus else Glyph.Check, null, Modifier.size(24.dp)) }
        }
    }
}
