package app.chirl

import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import app.chirl.data.ArchiveException
import app.chirl.data.Every
import app.chirl.data.Merged
import app.chirl.look.*
import java.text.NumberFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val SHORTEST = 10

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
        if (plan?.ready != true) model.changeBackup { it.copy(every = Every.Off) }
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
    val since = dayWords(dayOf(plan.last)).removePrefix("on ")
    PageBody(0.dp) {
        when {
            busy -> StateHead("Locking and checking", "Chirl opens the file again to make sure it works.", Pose.Attentive)
            plan.broken && plan.texts && !texts && plan.count > 0 ->
                StateHead("Chirl can’t read your texts", "Turn on the SMS app under Access, or switch off Texts and photos here.", Pose.Quiet)
            plan.broken -> StateHead("The last backup didn’t work", "Choose another place, or back up now to try again.", Pose.Quiet)
            plan.last > 0 ->
                StateHead(
                    "Safe since $since",
                    (if (plan.count > 0) textCount(plan.count) + " and your" else "Your") + " notes, reminders and Chirl contacts. Chirl opened the file to check it.",
                    icon = Glyph.Done,
                )
            else -> StateHead("No backup yet", "If this phone is lost, what only Chirl knows is lost with it.")
        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 8.dp))
        BigButton("Back up now", Modifier.padding(top = 8.dp), enabled = !busy, icon = Glyph.Save, height = 56.dp) { wanted = true }
        SectionHead("By itself")
        Segments(listOf(Every.Off to "Off", Every.Daily to "Every day", Every.Weekly to "Every week"), plan.every, height = 52.dp) { every ->
            model.changeBackup { it.copy(every = every) }
            // A schedule without a place or a passphrase would never run.
            if (every != Every.Off && !plan.ready) wanted = true
        }
        Footnote(if (plan.locked) "While charging and not in use." else "While charging. The first time asks for a passphrase.", Modifier.padding(bottom = 8.dp))
        SettingRow(Glyph.File, "Where it goes", plan.place.ifEmpty { "Choose a place" }) { place() }
        SettingRow(Glyph.Lock, "Passphrase", if (plan.locked) "Set. Tap to choose another" else "Not set") { locking = true }
        SettingRow(Glyph.Restore, "Bring back a backup", "From a file on this phone or Drive", click = if (busy) null else ({ go(Screen(Page.Restore)) }))
        SwitchRow(
            null,
            "Texts and photos",
            if (texts) "Every conversation, stars and lanes" else "Left out while SMS is off",
            plan.texts && (texts || plan.count > 0),
            !busy && (texts || plan.count > 0),
        ) { on ->
            model.changeBackup { it.copy(texts = on) }
        }
        IconLine(
            Glyph.Warn,
            "Chirl can’t open a backup without your passphrase. Write it down somewhere.",
            Modifier.padding(horizontal = 4.dp, vertical = 12.dp),
            ink = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Footnote("The backup is one locked file. If you keep it in Drive, the Drive app uploads it. Chirl itself never goes online.", Modifier.padding(top = 0.dp))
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
    val colors = MaterialTheme.colorScheme
    var first by remember { mutableStateOf("") }
    var second by remember { mutableStateOf("") }
    var tried by remember { mutableStateOf(false) }
    val long = first.length >= SHORTEST
    ChirlSheet("Choose a passphrase", cancel, "It locks the backup file.") {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            SecretField("Passphrase", first, { first = it }, problem = if (tried && !long) "Use at least $SHORTEST characters" else null)
            SecretField("Once more", second, { second = it }, problem = if (tried && long && first != second) "The two are different" else null)
        }
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            IconLine(
                if (long) Glyph.Check else Glyph.Key,
                when {
                    !long -> "Four words are easy to remember. At least $SHORTEST characters."
                    first.trim().split(Regex("\\s+")).size >= 4 -> "Four words, easy to remember"
                    else -> "Long enough"
                },
                tint = if (long) colors.primary else colors.onSurfaceVariant,
            )
            IconLine(Glyph.Warn, "Write it down. Nobody can recover it, not even Chirl.", tint = colors.onSurfaceVariant)
        }
        Joined(
            listOf(
                Part("Cancel", tap = cancel),
                Part("Set passphrase", Glyph.Lock, share = 1.6f) {
                    tried = true
                    if (long && first == second) lock(first.toCharArray())
                },
            ),
            main = 1,
            height = 56.dp,
        )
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
        QuietPage(
            Glyph.Done,
            "Your backup is restored",
            if ((found?.change?.scheduled ?: 0) > 0)
                "Scheduled texts are paused. Review them in Messages before they can go out."
            else "",
        ) {
            SpringButton(back) { Text("Done") }
        }
        return
    }
    if (file == null && found == null) {
        Column(Modifier.fillMaxSize().padding(start = 16.dp, end = 16.dp, bottom = 12.dp)) {
            QuietPage(Glyph.Restore, "Bring back a backup", "Choose the locked file. You see what it adds before anything changes, and nothing on this phone is replaced.", Modifier.weight(1f))
            BigButton("Choose file", icon = Glyph.File, height = 64.dp) { picker.launch(arrayOf("*/*")) }
        }
        return
    }
    if (found != null) Preview(found, model.ui.collectAsState().value.contacts, busy, problem, model::restoreBackup)
    else {
        PageHead(detail = "You see what it adds first")
        VaultPage(
            "Unlock",
            Glyph.Lock,
            busy,
            passphrase.isNotEmpty(),
            { model.openBackup(passphrase.toCharArray()) },
        ) {
            StateHead("Unlock your backup", "Nothing on this phone is replaced.", icon = Glyph.Restore)
            if (file != null) {
                // A file in the cloud can take a moment to say its name.
                val name by
                    produceState("Selected file", file) {
                        value =
                            withContext(Dispatchers.IO) {
                                runCatching {
                                        context.contentResolver
                                            .query(file, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                                            ?.use { if (it.moveToFirst()) it.getString(0) else null }
                                    }
                                    .getOrNull() ?: "Selected file"
                            }
                    }
                SettingRow(Glyph.File, name, "Choose another file") { picker.launch(arrayOf("*/*")) }
                SecretField("Passphrase", passphrase, {
                    passphrase = it
                    model.restoreFresh()
                }, Modifier.padding(top = 8.dp), problem, busy == null)
            }
        }
    }
}

/** What a backup would add, before anything changes. */
@Composable
private fun Preview(found: Merged, contacts: List<Person>, busy: String?, problem: String?, restore: () -> Unit) {
    val change = found.change
    val adds =
        listOf(
                Adds(change.texts, "text", Glyph.Message),
                Adds(change.pictures, "photo message", Glyph.Image),
                Adds(change.people, "contact", Glyph.People, "With their numbers and photos"),
                Adds(change.notes, "note", Glyph.Note, "Only you see them"),
                Adds(change.reminders, "reminder", Glyph.Bell),
                Adds(change.scheduled, "scheduled text", Glyph.Clock, "Paused until you look at " + if (change.scheduled == 1) "it" else "them"),
            )
            .filter { it.count > 0 }
    PageHead(detail = "Nothing has changed yet")
    VaultPage("Restore", Glyph.Restore, busy, true, restore) {
        SectionHead("What this adds")
        adds.forEach { SettingRow(it.icon, NumberFormat.getIntegerInstance().format(it.count) + " " + it.word + if (it.count == 1) "" else "s", it.detail, trail = { Tick() }) }
        SettingRow(Glyph.Sliders, "Settings", "Favourites, speed dial and other choices", trail = { Tick() })
        if (adds.isEmpty()) Footnote("Everything else in this backup is already here.")
        if (change.held > 0)
            IconLine(
                Glyph.Warn,
                "The ${change.held} texts in this backup need Chirl to be your SMS app. Make it that first, then restore again to add them.",
                Modifier.padding(horizontal = 4.dp, vertical = 12.dp),
            )
        if (change.conflicts.isNotEmpty()) {
            SectionHead("Different on this phone")
            change.conflicts.take(20).forEach { line ->
                val name = line.substringBeforeLast(": kept the ")
                val kind = line.substringAfterLast(": kept the ", "")
                ChirlRow(
                    AnnotatedString(name),
                    detail = AnnotatedString("This phone’s version stays"),
                    lead = {
                        if (kind.startsWith("contact")) Face(contacts.find { it.name == name } ?: Person("", name, ""))
                        else Lead(if (kind.startsWith("reminder")) Glyph.Bell else Glyph.Note)
                    },
                )
            }
            if (change.conflicts.size > 20) Footnote("And ${change.conflicts.size - 20} more")
        }
        Footnote("Nothing on this phone is replaced.")
        problem?.let { Text(it, Modifier.padding(4.dp), color = MaterialTheme.colorScheme.error) }
    }
}

private class Adds(val count: Int, val word: String, val icon: ImageVector, val detail: String = "")

/** A page about the locked file, with its one action at the foot. */
@Composable
private fun VaultPage(button: String, icon: ImageVector, busy: String?, ready: Boolean, act: () -> Unit, content: @Composable ColumnScope.() -> Unit) =
    FootPage({
        if (busy != null) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            Text(busy, style = MaterialTheme.typography.bodyMedium)
        }
        BigButton(button, enabled = busy == null && ready, icon = icon, height = 64.dp, tap = act)
    }, content)
