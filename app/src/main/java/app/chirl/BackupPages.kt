package app.chirl

import app.chirl.look.*
import androidx.compose.runtime.saveable.rememberSaveable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import app.chirl.art.Art
import app.chirl.art.EmptyState
import app.chirl.art.Illustration
import app.chirl.data.ArchiveException
import app.chirl.data.Merged
import app.chirl.data.Every

private const val SHORTEST = 10

@Composable
private fun Passphrase(
    value: String,
    label: String,
    error: String?,
    enabled: Boolean,
    change: (String) -> Unit,
) {
    var visible by remember { mutableStateOf(false) }
    OutlinedTextField(
        value,
        change,
        Modifier.fillMaxWidth(),
        enabled = enabled,
        label = { Text(label) },
        singleLine = true,
        isError = error != null,
        supportingText = error?.let { { Text(it) } },
        visualTransformation =
            if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions =
            KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
        shape = RoundedCornerShape(16.dp),
        trailingIcon = {
            SpringIconButton({ visible = !visible }) {
                Icon(
                    if (visible) Glyph.EyeOff else Glyph.Eye,
                    if (visible) "Hide passphrase" else "Show passphrase",
                )
            }
        },
    )
}

@Composable
private fun VaultPage(
    title: String,
    button: String,
    busy: String?,
    ready: Boolean,
    act: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Illustration(Art.Safe, Modifier.size(160.dp, 122.dp))
            Text(
                title,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
            )
            content()
        }
        if (busy != null) {
            LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp))
            Text(busy, style = MaterialTheme.typography.bodySmall)
        }
        SpringButton(
            act,
            Modifier.fillMaxWidth().padding(vertical = 8.dp).heightIn(min = 48.dp),
            enabled = busy == null && ready,
        ) {
            Text(button)
        }
    }
}

/** One locked file, made by hand or by Android at night. */
@Composable
internal fun BackupScreen(model: ConnectModel, go: (Screen) -> Unit) {
    val plan = model.backup.collectAsState().value
    val state by model.ui.collectAsState()
    val texts = state.grants[Access.Sms] == Grant.Ready
    // Also true while Android's own backup runs, or one that was started before leaving this page.
    val busy by app.chirl.data.BackupPlans.running.collectAsState()
    var locking by remember { mutableStateOf(false) }
    // Set while the person answers what a backup still needs, so it starts once that is known.
    var wanted by rememberSaveable { mutableStateOf(false) }
    var placing by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(busy) { if (!busy) model.readBackupPlan() }
    // A schedule without a place or a passphrase would never run, so it is not left switched on.
    fun giveUp() {
        wanted = false
        if (plan?.ready != true) model.changeBackup { it.copy(every = app.chirl.data.Every.Off) }
    }
    val picker =
        rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { target ->
            placing = false
            if (target == null) giveUp() else model.chooseBackup(target, ::giveUp)
        }
    fun place() {
        placing = true
        picker.launch("Chirl backup.chirl")
    }
    LaunchedEffect(plan, wanted) {
        if (wanted && plan != null && !busy && !placing)
            when {
                !plan.locked -> locking = true
                plan.target.isEmpty() -> place()
                else -> {
                    wanted = false
                    model.backUpNow()
                }
            }
    }
    if (plan == null) {
        Loading()
        return
    }
    PageBody {
        when {
            busy -> BirdCard("Locking and checking", "Chirl opens the file again to make sure it works.", Pose.Attentive)
            plan.broken && plan.texts && !texts && plan.count > 0 ->
                BirdCard("Chirl can’t read your texts", "Turn on SMS in Default apps, or switch off Texts and photos here.", Pose.Quiet)
            plan.broken -> BirdCard("The last backup didn’t work", "Choose another place, or back up now to try again.", Pose.Quiet)
            plan.last > 0 ->
                BirdCard(
                    "Saved and checked",
                    lastDay(dayOf(plan.last)).let { if (it[0].isDigit()) it else fullDay(dayOf(plan.last)) } +
                        if (plan.count > 0) ", " + java.text.NumberFormat.getIntegerInstance().format(plan.count) + " texts" else "",
                    Pose.Done,
                )
            else -> BirdCard("No backup yet", "If this phone is lost, what only Chirl knows is lost with it.")
        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        Group {
            SwitchRow(
                Glyph.Message,
                "Texts and photos",
                if (texts) "Every conversation, stars and lanes" else "Left out while SMS is off",
                plan.texts && (texts || plan.count > 0),
                !busy && (texts || plan.count > 0),
            ) { on ->
                model.changeBackup { it.copy(texts = on) }
            }
            MenuRow(Glyph.People, "Contacts, notes and reminders", "Always included", trail = { Icon(Glyph.Check, null, Modifier.size(24.dp), MaterialTheme.colorScheme.primary) })
        }
        Column {
            SectionHead("Do it for me")
            Group {
                SegmentRow("Back up", "While charging and not in use", Every.entries.map { it to it.title }, plan.every) { every ->
                    model.changeBackup { it.copy(every = every) }
                    // A schedule without a place or a passphrase would never run.
                    if (every != Every.Off && !plan.ready) wanted = true
                }
                MenuRow(Glyph.File, "Save to", plan.place.ifEmpty { "Choose a place" }) { place() }
                MenuRow(Glyph.Key, "Passphrase", if (plan.locked) "Set. Nobody can recover it" else "Not set") { locking = true }
            }
        }
        Footnote(
            "Chirl writes one locked file to a place you choose. If that place is in Drive, the Drive app uploads it. Chirl itself never goes online.",
            Modifier.padding(top = 0.dp),
        )
        Joined(
            listOf(
                Part("Restore", Glyph.Restore, enabled = !busy) { go(Screen(Page.Restore)) },
                Part("Back up now", Glyph.Lock, share = 1.3f, enabled = !busy) { wanted = true },
            ),
            main = 1,
            height = 60.dp,
            round = 28.dp,
        )
    }
    if (locking)
        LockSheet({
            locking = false
            giveUp()
        }) {
            locking = false
            model.lockBackup(it, ::giveUp)
        }
}

/** Twice, because a typing mistake here would lock the person out of their own backup. */
// The passphrase is never kept in saved state, because Android writes that to disk.
@Composable
private fun LockSheet(cancel: () -> Unit, lock: (CharArray) -> Unit) {
    var first by remember { mutableStateOf("") }
    var second by remember { mutableStateOf("") }
    var tried by remember { mutableStateOf(false) }
    ChirlSheet("Passphrase", cancel, "It locks the backup file. Keep it somewhere safe, because nobody can recover it.") {
        Passphrase(first, "Passphrase", if (tried && first.length < SHORTEST) "Use at least $SHORTEST characters" else null, true) { first = it }
        Passphrase(second, "Passphrase again", if (tried && first != second) "The two passphrases are different" else null, true) { second = it }
        BigButton("Set passphrase", height = 60.dp) {
            tried = true
            if (first.length >= SHORTEST && first == second) lock(first.toCharArray())
        }
    }
}

internal fun ArchiveException?.words() =
    when (this?.reason) {
        ArchiveException.Reason.NotABackup -> "This isn’t a Chirl backup."
        ArchiveException.Reason.NewerVersion -> "This backup is from a newer Chirl. Update first."
        ArchiveException.Reason.WrongPassphraseOrDamaged ->
            "The passphrase is wrong, or the file is damaged."
        ArchiveException.Reason.TooLarge -> "This file is too large to be a backup."
        null -> "Couldn’t read this file."
    }

@Composable
internal fun RestoreScreen(model: ConnectModel, back: () -> Unit) {
    val context = LocalContext.current
    val now by model.restoring.collectAsState()
    val (file, busy, problem, found, done) = now
    var passphrase by remember { mutableStateOf("") }
    val picker =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
            if (it != null) model.restoreFrom(it)
        }
    if (done) {
        EmptyState(
            Art.Safe,
            "Your backup is restored",
            if ((found?.change?.scheduled ?: 0) > 0)
                "Scheduled texts are paused. Review them in Messages before they can go out."
            else "",
        ) {
            SpringButton(back) { Text("Done") }
        }
        return
    }
    val preview = found
    if (preview != null) {
        val change = preview.change
        val counts =
            listOf(
                    change.people to "contact",
                    change.notes to "note",
                    change.reminders to "reminder",
                    change.scheduled to "scheduled text",
                    change.texts to "text",
                    change.pictures to "photo message",
                )
                .filter { it.first > 0 }
        VaultPage(
            "What this adds",
            "Restore",
            busy,
            true,
            model::restoreBackup,
        ) {
            Group {
                counts.forEach { (count, word) ->
                    MenuRow(
                        when (word) {
                            "contact" -> Glyph.AddPerson
                            "note" -> Glyph.Note
                            "reminder" -> Glyph.Bell
                            "text" -> Glyph.Message
                            "photo message" -> Glyph.Image
                            else -> Glyph.Clock
                        },
                        "$count $word" + if (count == 1) "" else "s",
                        if (word == "scheduled text") "Paused until you review them" else "",
                    )
                }
                MenuRow(Glyph.Sliders, "Settings", "Favourites, speed dial and other choices")
            }
            if (counts.isEmpty()) Text("Everything else in this backup is already here.")
            if (change.held > 0)
                Text("The ${change.held} texts in this backup need Chirl to be your SMS app. Make it that first, then restore again to add them.")
            if (change.conflicts.isNotEmpty()) {
                SectionHead("Different on this device")
                change.conflicts.take(20).forEach {
                    Text(it, style = MaterialTheme.typography.bodyMedium)
                }
                if (change.conflicts.size > 20) Text("And ${change.conflicts.size - 20} more")
            }
            problem?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
        return
    }
    VaultPage(
        "Unlock your backup",
        if (file == null) "Choose file" else "Unlock",
        busy,
        file == null || passphrase.isNotEmpty(),
        {
            val source = file
            if (source == null) picker.launch(arrayOf("*/*"))
            else {
                model.openBackup(passphrase.toCharArray())
            }
        },
    ) {
        val source = file
        Text(
            "You’ll see what it adds before anything changes. Nothing on this device is replaced.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (source != null) {
            MenuRow(
                Glyph.Note,
                // A file in the cloud can take a moment to say its name.
                produceState("Selected file", source) {
                    value =
                        withContext(Dispatchers.IO) {
                            runCatching {
                                    context.contentResolver
                                        .query(source, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                                        ?.use { if (it.moveToFirst()) it.getString(0) else null }
                                }
                                .getOrNull() ?: "Selected file"
                        }
                }.value,
                "Choose another file",
            ) {
                picker.launch(arrayOf("*/*"))
            }
            Passphrase(passphrase, "Passphrase", problem, busy == null) {
                passphrase = it
                model.restoreFresh()
            }
        }
    }
}
