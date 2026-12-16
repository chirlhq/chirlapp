package dev.connect.app

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import dev.connect.app.art.Art
import dev.connect.app.art.EmptyState
import dev.connect.app.art.Illustration
import dev.connect.app.data.ArchiveException
import dev.connect.app.data.Merged
import java.time.LocalDate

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
                    if (visible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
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

// The passphrase is never kept in saved state, because Android writes that to disk.
@Composable
internal fun BackupScreen(model: ConnectModel, back: () -> Unit) {
    var first by remember { mutableStateOf("") }
    var second by remember { mutableStateOf("") }
    var tried by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var saved by remember { mutableStateOf(false) }
    val picker =
        rememberLauncherForActivityResult(
            ActivityResultContracts.CreateDocument("application/octet-stream")
        ) { target ->
            if (target != null) {
                busy = true
                failed = false
                model.saveBackup(target, first.toCharArray()) {
                    busy = false
                    if (it) {
                        saved = true
                        first = ""
                        second = ""
                    } else failed = true
                }
            }
        }
    if (saved) {
        EmptyState(
            Art.Safe,
            "Backup saved and checked",
            "Chirl opened the file again to make sure it works. Keep the passphrase, because nobody can recover it.",
        ) {
            SpringButton(back) { Text("Done") }
        }
        return
    }
    VaultPage(
        "Protect your backup",
        "Choose folder",
        if (busy) "Encrypting and checking" else null,
        first.isNotEmpty(),
        {
            tried = true
            if (first.length >= SHORTEST && first == second)
                picker.launch("Chirl ${LocalDate.now()}.chirl")
        },
    ) {
        Text(
            "Includes contacts saved in Chirl, private notes, reminders, scheduled texts and settings. Your calls, texts and phone contacts stay with Android and aren’t included. Neither are recordings.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            "Keep your passphrase somewhere safe. You’ll need it to restore your data.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Passphrase(
            first,
            "Passphrase",
            if (tried && first.length < SHORTEST) "Use at least $SHORTEST characters" else null,
            !busy,
        ) {
            first = it
        }
        Passphrase(
            second,
            "Passphrase again",
            if (tried && first != second) "The two passphrases are different" else null,
            !busy,
        ) {
            second = it
        }
        if (failed)
            Text(
                "Couldn’t save the backup. Try another folder. Nothing in Chirl changed.",
                color = MaterialTheme.colorScheme.error,
            )
    }
}

private fun ArchiveException?.words() =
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
    var file by remember { mutableStateOf<Uri?>(null) }
    var passphrase by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf<String?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    var found by remember { mutableStateOf<Merged?>(null) }
    var done by remember { mutableStateOf(false) }
    val picker =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
            if (it != null) {
                file = it
                problem = null
            }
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
                )
                .filter { it.first > 0 }
        VaultPage(
            "What this adds",
            "Restore",
            busy,
            true,
            {
                busy = "Restoring"
                problem = null
                model.restoreBackup(preview) {
                    busy = null
                    if (it) done = true
                    else problem = "Couldn’t restore. Everything is as it was before."
                }
            },
        ) {
            Group {
                counts.forEach { (count, word) ->
                    MenuRow(
                        when (word) {
                            "contact" -> Icons.Outlined.PersonAdd
                            "note" -> Icons.Outlined.EditNote
                            "reminder" -> Icons.Outlined.Notifications
                            else -> Icons.Outlined.Schedule
                        },
                        "$count $word" + if (count == 1) "" else "s",
                        if (word == "scheduled text") "Paused until you review them" else "",
                    )
                }
                MenuRow(Icons.Outlined.Tune, "Settings", "Favourites, speed dial and other choices")
            }
            if (counts.isEmpty()) Text("Everything else in this backup is already here.")
            if (change.conflicts.isNotEmpty()) {
                SmallTitle("Different on this device")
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
                busy = "Checking the backup"
                problem = null
                model.openBackup(source, passphrase.toCharArray()) { merged, error ->
                    busy = null
                    if (merged != null) {
                        found = merged
                        passphrase = ""
                    } else problem = error.words()
                }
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
                Icons.Outlined.Description,
                remember(source) {
                    runCatching {
                            context.contentResolver
                                .query(source, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                                ?.use { if (it.moveToFirst()) it.getString(0) else null }
                        }
                        .getOrNull() ?: "Selected file"
                },
                "Choose another file",
            ) {
                picker.launch(arrayOf("*/*"))
            }
            Passphrase(passphrase, "Passphrase", problem, busy == null) {
                passphrase = it
                problem = null
            }
        }
    }
}
