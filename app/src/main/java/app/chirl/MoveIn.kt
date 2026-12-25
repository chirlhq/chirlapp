package app.chirl

import app.chirl.look.*
import android.content.Context
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import app.chirl.chat.lane
import app.chirl.smart.Lane
import java.text.NumberFormat
import kotlinx.coroutines.delay

private const val SMS_ORGANIZER = "com.microsoft.android.smsorganizer"

private fun installed(context: Context) =
    runCatching { context.packageManager.getPackageInfo(SMS_ORGANIZER, 0) }.isSuccess

/** How many texts each lane holds. */
internal fun laneCounts(state: AppState): Map<Lane, Int> {
    val prefs = state.prefs ?: Preferences()
    val counts = Lane.entries.associateWith { 0 }.toMutableMap()
    state.conversations.forEach { c ->
        val lane = prefs.lanes[c.address]?.let { name -> Lane.entries.find { it.name == name } }
            ?: state.lanes[c.address] ?: c.lane(prefs)
        counts[lane] = counts.getValue(lane) + c.messages.size
    }
    return counts
}

/** Shown once, when Chirl first reads the phone's texts: what it found and where it put it. */
@Composable
internal fun MoveIn(state: AppState, retry: () -> Unit, finish: () -> Unit) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val switching = remember { installed(context) }
    val counts = remember(state.conversations, state.lanes) { laneCounts(state) }
    val total = counts.values.sum()
    val number = remember { NumberFormat.getIntegerInstance() }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
    ) {
        Row(
            Modifier.heightIn(min = 72.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Bird(Modifier.size(46.dp), if (total > 0) Pose.Done else Pose.Attentive)
            Text(
                if (switching) "Coming from SMS Organizer" else "Your messages",
                style = MaterialTheme.typography.titleSmall,
                color = colors.onSurfaceVariant,
            )
        }
        when {
            state.messages == Content.Loading -> {
                Title("Reading your texts")
                Loading()
            }
            state.messages == Content.Retry -> Failed("Couldn’t read your messages", retry)
            total == 0 -> {
                Title("Ready for your texts")
                Detail("New texts will be sorted into Personal, Money, Updates and Offers.")
            }
            else -> {
                Title("Your texts are already here")
                Detail(
                    "They live on your phone, not in one app. Chirl found " +
                        (if (total == 1) "1 text" else "${number.format(total)} texts") +
                        " and sorted " + (if (total == 1) "it." else "them.")
                )
                val most = counts.values.max()
                Column(
                    Modifier.padding(vertical = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Lane.entries.forEachIndexed { i, lane ->
                        val n = counts.getValue(lane)
                        LaneBar(i, lane, number.format(n), n.toFloat() / most)
                    }
                }
            }
        }
        if (switching)
            Surface(Modifier.fillMaxWidth(), shape = Corners.SmallCard, color = colors.surfaceContainer) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Check SMS Organizer first", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Its stars and reminders can’t be moved. Texts that are only in its Google Drive backup need to be restored there before Chirl can show them.",
                        style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp, lineHeight = 22.sp),
                        color = colors.onSurfaceVariant,
                    )
                    context.packageManager.getLaunchIntentForPackage(SMS_ORGANIZER)?.let { open ->
                        SpringTonalButton({ launchExternal(context, open) }, Modifier.heightIn(min = 48.dp)) {
                            Text("Open SMS Organizer")
                        }
                    }
                }
            }
        Spacer(Modifier.height(20.dp))
        Spacer(Modifier.weight(1f))
        BigButton("Open Messages", tap = finish)
        Spacer(Modifier.height(20.dp))
    }
}

@Composable
private fun Title(text: String) =
    Text(
        text,
        Modifier.padding(top = 14.dp),
        style = MaterialTheme.typography.displaySmall.copy(fontSize = 42.sp, lineHeight = 43.sp, letterSpacing = (-.03).em),
    )

@Composable
private fun Detail(text: String) =
    Text(
        text,
        Modifier.padding(top = 14.dp),
        style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 24.sp),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )

/** Grows to its share of the longest lane, but always leaves room for its words. */
@Composable
private fun LaneBar(index: Int, lane: Lane, count: String, share: Float) {
    val colors = MaterialTheme.colorScheme
    val still = LocalReducedMotion.current
    val grown = remember { Animatable(if (still) 1f else 0f) }
    LaunchedEffect(Unit) {
        if (still) return@LaunchedEffect
        delay(120L + index * 90)
        grown.animateTo(1f, spring(.8f, 170f))
    }
    val (color, ink) =
        when (lane) {
            Lane.Personal -> colors.primary to colors.onPrimary
            Lane.Money -> colors.secondaryContainer to colors.onSecondaryContainer
            Lane.Updates -> colors.primaryContainer to colors.onPrimaryContainer
            Lane.Offers -> colors.tertiaryContainer to colors.onTertiaryContainer
        }
    val floor = if (cramped()) .8f else .46f
    Row(
        Modifier.fillMaxWidth(((floor + (1 - floor) * share) * grown.value).coerceIn(.02f, 1f))
            .heightIn(min = 54.dp)
            .background(color, RoundedCornerShape(18.dp))
            .semantics(mergeDescendants = true) {}
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(lane.title, Modifier.weight(1f), ink, maxLines = 1, softWrap = false, style = MaterialTheme.typography.titleMedium)
        Text(count, color = ink, maxLines = 1, softWrap = false, textAlign = TextAlign.End, style = MaterialTheme.typography.titleMedium)
    }
}
