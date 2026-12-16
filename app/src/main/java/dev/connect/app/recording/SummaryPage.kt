package dev.connect.app.recording

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.connect.app.*
import dev.connect.app.art.Art
import dev.connect.app.art.EmptyState
import dev.connect.app.chat.owner
import dev.connect.app.model.AppGraph
import dev.connect.app.reminders.momentLabel
import dev.connect.app.smart.Gist
import dev.connect.app.smart.Line
import dev.connect.app.smart.Plan
import dev.connect.app.smart.gist
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private sealed interface Outcome {
    data object Working : Outcome

    data class Ready(val gist: Gist) : Outcome

    data object Little : Outcome

    data class Failed(val why: String, val model: Boolean = false) : Outcome
}

/** The last two weeks, at most 60 texts. Older ones are no longer something to catch up on. */
internal fun lines(messages: List<Interaction>, now: Long): List<Line> =
    messages
        .takeWhile { now - it.timestamp < 14 * 24 * 3_600_000L }
        .take(60)
        .filter { it.code == null && it.label.isNotBlank() }
        .map { Line(!it.incoming, it.label, it.timestamp) }
        .reversed()

internal fun planReminder(person: String, plan: Plan) =
    Screen(Page.Reminder, person, "plan:" + (plan.at ?: "") + ":" + plan.text)

/**
 * [Screen.id] is "rec:ID" or "chat:NUMBER". The summary quotes what was said and adds nothing. It
 * makes no reminder or message by itself.
 */
@Composable
internal fun SummaryScreen(
    route: Screen,
    state: AppState,
    model: ConnectModel,
    go: (Screen) -> Unit,
    back: () -> Unit,
) {
    val prefs = state.prefs ?: return
    if (!prefs.summaries) {
        EmptyState(
            if (route.id.orEmpty().startsWith("rec:")) Art.Reel else Art.Trays,
            "Turn on summaries?",
            "Chirl picks out the main points, plans and open questions. It works on this phone and sends nothing anywhere. Each one waits for your review.",
        ) {
            SpringButton({ model.change { it.copy(summaries = true) } }) { Text("Turn on") }
        }
        return
    }
    val context = LocalContext.current
    val id = route.id.orEmpty()
    val recording = state.recorded.find { id == "rec:" + it.id }
    val number = recording?.number ?: id.removePrefix("chat:")
    val person = state.owner(number)
    val chat =
        if (recording != null || id.startsWith("rec:")) null
        else state.conversations.find { it.address == addressKey(number) }
    // Android asks for this before it turns any speech into text, even from a file.
    val ask = rememberPermission(Manifest.permission.RECORD_AUDIO)
    var allowed by remember {
        mutableStateOf(
            context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    if (recording != null && recording.text == null && !allowed && Speech.available(context)) {
        EmptyState(
            Art.Reel,
            "Allow the microphone?",
            "Android asks for this before it turns speech into text. Chirl reads only this recording and doesn’t listen.",
        ) {
            SpringButton({ ask { allowed = it } }) { Text("Continue") }
        }
        return
    }
    var attempt by remember { mutableIntStateOf(0) }
    var outcome by remember { mutableStateOf<Outcome>(Outcome.Working) }
    LaunchedEffect(id, attempt, recording == null, chat == null) {
        outcome = Outcome.Working
        outcome =
            try {
                val lines =
                    if (recording != null) {
                        val text =
                            recording.text
                                ?: if (Build.VERSION.SDK_INT < 33 || !Speech.available(context))
                                    throw Speech.Failed(
                                        "This phone has no speech recognition that works offline. Chirl won’t send your recording anywhere else."
                                    )
                                else {
                                    val recordings = AppGraph.of(context).recordings
                                    recordings.open(recording).use { Speech.write(context, it) }
                                        .also { said ->
                                            recordings.change(recording.id) { it.copy(text = said) }
                                        }
                                }
                        text.map { Line(false, it, recording.at) }
                    } else lines(chat?.messages.orEmpty(), System.currentTimeMillis())
                withContext(Dispatchers.Default) { gist(lines, ZoneId.systemDefault()) }
                    ?.let { Outcome.Ready(it) } ?: Outcome.Little
            } catch (e: CancellationException) {
                throw e
            } catch (e: Speech.Failed) {
                Outcome.Failed(e.reason, e.model)
            } catch (_: Exception) {
                Outcome.Failed("Couldn’t read this recording.")
            }
    }
    when (val now = outcome) {
        Outcome.Working ->
            PageColumn {
                Text(if (recording != null) "Writing down what was said" else "Reading your messages")
                LinearProgressIndicator(Modifier.fillMaxWidth())
                SpringTonalButton(back, Modifier.heightIn(min = 48.dp)) { Text("Cancel") }
            }
        Outcome.Little ->
            EmptyState(
                if (recording != null) Art.Reel else Art.Trays,
                "Not enough to summarise",
                if (recording != null) "Chirl heard little or no clear speech."
                else "There’s little text from the last two weeks.",
            )
        is Outcome.Failed -> {
            var asked by remember { mutableStateOf(false) }
            EmptyState(
                Art.Unplugged,
                "No summary",
                if (asked) "Your phone is getting the model. Try again later." else now.why,
            ) {
                if (now.model && !asked && Build.VERSION.SDK_INT >= 33)
                    SpringButton({
                        Speech.getModel(context)
                        asked = true
                    }) {
                        Text("Get speech model")
                    }
                else if (Speech.available(context))
                    SpringTonalButton({ attempt++ }) { Text("Try again") }
            }
        }
        is Outcome.Ready -> Ready(now.gist, recording != null, person, number, model, go)
    }
}

internal fun same(text: String) =
    text.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() && it != "please" }

@Composable
private fun Ready(
    gist: Gist,
    heard: Boolean,
    person: Person?,
    number: String,
    model: ConnectModel,
    go: (Screen) -> Unit,
) {
    val context = LocalContext.current
    // "Bring the sketches" and "Bring the sketches please." are one thing to do. The later one stays.
    val plans = remember(gist) { gist.plans.asReversed().distinctBy { same(it.text) }.asReversed() }
    val who = person?.id ?: number
    var kept by remember { mutableStateOf(false) }
    PageColumn {
        Surface(
            Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.primaryContainer,
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                gist.sentences.distinctBy(::same).forEach { Text(it, style = MaterialTheme.typography.bodyLarge) }
            }
        }
        Text(
            if (heard) "Quoted from the recording / Speech can be misheard"
            else "Quoted from your messages / On this device",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (plans.size == 1)
            SpringButton(
                { go(planReminder(who, plans[0])) },
                Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) {
                Text("Set reminder" + (plans[0].at?.let { " / " + momentLabel(context, it) } ?: ""))
            }
        else if (plans.isNotEmpty()) {
            SmallTitle("Plans")
            Group {
                plans.forEach { plan ->
                    MenuRow(
                        Icons.Outlined.NotificationAdd,
                        plan.text,
                        plan.at?.let { momentLabel(context, it) } ?: "No time given",
                    ) {
                        go(planReminder(who, plan))
                    }
                }
            }
        }
        if (!heard && gist.questions.isNotEmpty()) {
            SmallTitle("Waiting for your answer")
            Group {
                gist.questions.forEach {
                    MenuRow(Icons.Outlined.ChatBubbleOutline, it, "Reply") { go(Screen(Page.Chat, number)) }
                }
            }
        }
        if (person != null)
            SpringTonalButton(
                {
                    model.saveNote(
                        Note(
                            UUID.randomUUID().toString(),
                            person.id,
                            gist.sentences.joinToString("\n"),
                            System.currentTimeMillis(),
                        ),
                        false,
                    ) {
                        kept = true
                    }
                },
                Modifier.fillMaxWidth().heightIn(min = 48.dp),
                enabled = !kept,
            ) {
                Text(if (kept) "Saved in private notes" else "Save as private note")
            }
    }
}
