package app.chirl

import android.Manifest
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.chirl.look.AnswerRow
import app.chirl.look.ChirlSheet
import app.chirl.look.Glyph
import app.chirl.look.Onward
import app.chirl.model.AccountOptions
import app.chirl.model.ContactTarget
import app.chirl.model.chooseContactTarget

internal fun ContactTarget.title(): String =
    when (this) {
        is ContactTarget.Synced -> name
        ContactTarget.Device -> "This device"
        ContactTarget.Chirl -> "Only in Chirl"
    }

internal fun ContactTarget.detail(): String =
    when (this) {
        is ContactTarget.Synced ->
            if (label.isNotBlank()) "$label · Syncs across devices" else "Syncs across devices"
        ContactTarget.Device -> "Stays if you uninstall · Doesn’t sync"
        ContactTarget.Chirl -> "Lost if you uninstall unless backed up"
    }

internal fun ContactTarget.shortSummary(): String =
    when (this) {
        is ContactTarget.Synced ->
            if (label.isNotBlank()) "$name ($label)" else name
        ContactTarget.Device -> "This device · Stays if you uninstall"
        ContactTarget.Chirl -> "Only in Chirl · Lost if you uninstall"
    }

internal fun ContactTarget.footnote(withNotes: Boolean = false): String =
    when (this) {
        is ContactTarget.Synced ->
            if (withNotes) "Saved in $name. Notes stay only in Chirl."
            else "Saved in $name. Syncs with your phone."
        ContactTarget.Device ->
            if (withNotes) "Saved on this device. Notes stay only in Chirl."
            else "Saved on this device. Stays if you uninstall."
        ContactTarget.Chirl -> "Saved only in Chirl. Lost if you uninstall unless backed up."
    }

internal data class SaveTargetState(
    val target: ContactTarget,
    val options: AccountOptions,
    val canWrite: Boolean,
    val choose: (ContactTarget) -> Unit,
)

/**
 * Holds the chosen save destination for a screen, defaulting to the user's preferred synced account
 * when write access is available and prompting for [Manifest.permission.WRITE_CONTACTS] on demand.
 */
@Composable
internal fun rememberSaveTarget(state: AppState, model: ConnectModel): SaveTargetState {
    val context = LocalContext.current
    val options by model.accounts.collectAsStateWithLifecycle()
    var canWrite by remember { mutableStateOf(context.canWriteContacts()) }
    var picked by remember { mutableStateOf<ContactTarget?>(null) }
    val requestWrite = rememberPermission(Manifest.permission.WRITE_CONTACTS)

    LaunchedEffect(state.grants[Access.Contacts], canWrite) {
        canWrite = context.canWriteContacts()
        if (state.grants[Access.Contacts] == Grant.Ready || canWrite) model.loadAccounts()
    }

    val effective =
        picked?.takeIf { it is ContactTarget.Chirl || canWrite }
            ?: chooseContactTarget(state.prefs?.saveAccount.orEmpty(), options, canWrite)

    return SaveTargetState(
        target = effective,
        options = options,
        canWrite = canWrite,
        choose = { chosen ->
            if (chosen is ContactTarget.Chirl || canWrite) {
                picked = chosen
            } else {
                requestWrite { granted ->
                    if (granted) {
                        canWrite = true
                        model.refresh()
                        model.loadAccounts()
                        // If accounts were hidden before permission was granted, let the user's
                        // synced default take over rather than pinning to local Device storage.
                        picked = if (chosen is ContactTarget.Device && options.synced.isEmpty()) null else chosen
                    } else {
                        model.notices.fail("Allow Chirl to change contacts in Android settings first.")
                    }
                }
            }
        },
    )
}

@Composable
internal fun SaveToRow(target: ContactTarget, click: () -> Unit) {
    val icon =
        when (target) {
            is ContactTarget.Synced -> Glyph.People
            ContactTarget.Device -> Glyph.Handset
            ContactTarget.Chirl -> Glyph.Lock
        }
    KnownRow(icon, "Save to", target.shortSummary(), trail = { Onward() }, tap = click)
}

@Composable
internal fun SaveToSheet(
    selected: ContactTarget?,
    options: AccountOptions,
    includeChirl: Boolean,
    title: String = "Save contact to",
    close: () -> Unit,
    choose: (ContactTarget) -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    fun pick(target: ContactTarget) {
        haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
        choose(target)
    }
    ChirlSheet(title, close) {
        Column(Modifier.selectableGroup()) {
            options.synced.forEach { account ->
                AnswerRow(account.name, account.detail(), chosen = selected == account) {
                    pick(account)
                }
            }
            AnswerRow(
                ContactTarget.Device.title(),
                ContactTarget.Device.detail(),
                chosen = selected == ContactTarget.Device,
            ) {
                pick(ContactTarget.Device)
            }
            if (includeChirl) {
                AnswerRow(
                    ContactTarget.Chirl.title(),
                    ContactTarget.Chirl.detail(),
                    chosen = selected == ContactTarget.Chirl,
                ) {
                    pick(ContactTarget.Chirl)
                }
            }
        }
    }
}
