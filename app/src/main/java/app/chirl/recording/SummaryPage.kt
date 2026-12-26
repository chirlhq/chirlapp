package app.chirl.recording

import app.chirl.look.*
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.chirl.*
import app.chirl.chat.owner
import app.chirl.model.AppGraph
import app.chirl.reminders.momentLabel
import app.chirl.smart.Gist
import app.chirl.smart.Line
import app.chirl.smart.Plan
import app.chirl.smart.gist
import app.chirl.smart.saidOnce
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
        QuietPage(
            Glyph.List,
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
        QuietPage(
            Glyph.Mic,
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
            PageBody {
                StateHead(if (recording != null) "Writing down what was said" else "Reading your messages", "It stays on this phone.", Pose.Attentive)
                LinearProgressIndicator(Modifier.fillMaxWidth())
                QuietButton("Cancel", tap = back)
            }
        Outcome.Little ->
            QuietPage(
                Glyph.List,
                "Not enough to summarise",
                if (recording != null) "Chirl heard little or no clear speech."
                else "There’s little text from the last two weeks.",
            )
        is Outcome.Failed -> {
            var asked by remember { mutableStateOf(false) }
            QuietPage(
                Glyph.Warn,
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
        is Outcome.Ready -> Ready(now.gist, recording, person, number, model, go)
    }
}

internal fun same(text: String) =
    text.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() && it != "please" }

@Composable
private fun Ready(
    gist: Gist,
    recording: Recording?,
    person: Person?,
    number: String,
    model: ConnectModel,
    go: (Screen) -> Unit,
) {
    val context = LocalContext.current
    val heard = recording != null
    // "Bring the sketches" and "Bring the sketches please." are one thing to do. The later one stays.
    // Who asked something is not known from a recording, so only a chat has questions for you.
    val split = remember(gist) { if (heard) gist.copy(questions = emptyList()) else gist.saidOnce() }
    val plans = remember(gist) { split.plans.asReversed().distinctBy { same(it.text) }.asReversed() }
    val questions = split.questions
    // What stands below as a plan or a question is not said twice.
    val points = remember(gist) {
        val below = (plans.map { it.text } + questions).map(::same).toSet()
        gist.sentences.distinctBy(::same).filter { same(it) !in below }
    }
    val who = person?.id ?: number
    var kept by remember { mutableStateOf(false) }
    val name = person?.name?.substringBefore(' ') ?: number.ifBlank { "Private caller" }
    PageHead(detail = name + ", " + if (recording != null) inline(dayOf(recording.at)) + " at " + localTime(recording.at) else "the last two weeks")
    FootPage({
        if (person != null) {
            if (kept) BigButton("Open your notes", icon = Glyph.Note, height = 64.dp) { go(Screen(Page.Notes)) }
            else
                BigButton("Save as private note", icon = Glyph.Note, height = 64.dp) {
                    val note = Note(UUID.randomUUID().toString(), person.id, gist.sentences.joinToString("\n"), System.currentTimeMillis())
                    model.saveNote(note, false) { kept = true }
                }
        }
    }) {
        @Composable
        fun Todo(icon: ImageVector, plan: Plan) =
            OfferRow(plan.text, plan.at?.let { momentLabel(context, it) }.orEmpty(), { PlainLead(icon) }) { place ->
                QuietButton("Remind me", place, says = "Remind me: " + plan.text) { go(planReminder(who, plan)) }
            }
        if (points.isNotEmpty()) {
            SectionHead("Main points")
            points.forEach { Text("“$it”", Modifier.padding(horizontal = 4.dp, vertical = 6.dp), style = MaterialTheme.typography.bodyLarge) }
        }
        val (dated, open) = plans.partition { it.at != null }
        if (dated.isNotEmpty()) SectionHead("Plans")
        dated.forEach { Todo(Glyph.Clock, it) }
        if (open.isNotEmpty()) SectionHead("To do")
        open.forEach { Todo(Glyph.Check, it) }
        if (questions.isNotEmpty()) SectionHead("Waiting for you")
        questions.forEach { asked ->
            OfferRow(asked, "", { PlainLead(Glyph.Message) }) { place ->
                QuietButton("Reply", place, says = "Reply to: $asked") { go(Screen(Page.Chat, number)) }
            }
        }
        Footnote(
            if (heard) "Quoted from the recording. Speech can be misheard, so check before you rely on it. Nothing left this phone."
            else "Quoted from your messages. Nothing left this phone."
        )
    }
}
