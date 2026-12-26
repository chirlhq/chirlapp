package app.chirl

import app.chirl.look.*
import android.content.Context
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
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
    val switching = remember { installed(context) }
    val counts = remember(state.conversations, state.lanes) { laneCounts(state) }
    val total = counts.values.sum()
    val number = remember { NumberFormat.getIntegerInstance() }
    FootPage({ BigButton("Open Messages", height = 64.dp, tap = finish) }) {
        Bird(Modifier.padding(start = 4.dp, top = 24.dp).size(56.dp), if (total > 0) Pose.Done else Pose.Attentive)
        when {
            state.messages == Content.Loading -> {
                BigWords("Reading your texts", "")
                Loading()
            }
            state.messages == Content.Retry -> Failed("Couldn’t read your messages", retry)
            total == 0 -> BigWords("Ready for your texts", "New ones are sorted into Personal, Money, Updates and Offers.")
            else -> {
                BigWords(
                    "Your texts are already here",
                    "Android keeps them on the phone. Chirl found " + number.format(total) + " and sorted " + (if (total == 1) "it." else "them."),
                )
                val most = counts.values.max()
                Column(Modifier.padding(top = 20.dp), Arrangement.spacedBy(4.dp)) {
                    Lane.entries.forEachIndexed { i, lane ->
                        val n = counts.getValue(lane)
                        LaneBar(i, lane, number.format(n), n.toFloat() / most)
                    }
                }
            }
        }
        if (switching) {
            Footnote(
                "Coming from SMS Organizer? Its stars and reminders stay there. If your texts are only in its Drive backup, restore them there first.",
                Modifier.padding(top = 8.dp, bottom = 12.dp),
            )
            context.packageManager.getLaunchIntentForPackage(SMS_ORGANIZER)?.let { open ->
                QuietButton("Open SMS Organizer", icon = Glyph.Open) { launchExternal(context, open) }
            }
        }
    }
}

/** Grows to its share of the longest lane, but always leaves room for its words. */
@Composable
private fun LaneBar(index: Int, lane: Lane, count: String, share: Float) {
    val still = LocalReducedMotion.current
    val grown = remember { Animatable(if (still) 1f else 0f) }
    LaunchedEffect(Unit) {
        if (still) return@LaunchedEffect
        delay(120L + index * 90)
        grown.animateTo(1f, spring(.8f, 170f))
    }
    val floor = if (cramped()) .8f else .42f
    CountBar(lane.title, count, maxOf(floor, share) * grown.value, lane == Lane.Personal)
}
