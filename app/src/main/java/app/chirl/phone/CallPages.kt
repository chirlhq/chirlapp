package app.chirl.phone

import app.chirl.look.*
import android.content.Context
import android.net.Uri
import android.provider.CallLog.Calls
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import app.chirl.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Removes calls from Android's shared history, or all of them when [ids] is null. */
suspend fun deleteCalls(context: Context, ids: List<Long>?): Boolean =
    withContext(Dispatchers.IO) {
        try {
            if (ids == null) context.contentResolver.delete(Calls.CONTENT_URI, null, null)
            else
                // Android limits how long one request can be.
                ids.chunked(200).forEach {
                    context.contentResolver.delete(
                        Calls.CONTENT_URI,
                        Calls._ID + " IN (" + it.joinToString(",") + ")",
                        null,
                    )
                }
            true
        } catch (_: SecurityException) {
            false
        }
    }

fun callVoicemail(context: Context) =
    try {
        context
            .getSystemService(android.telecom.TelecomManager::class.java)
            .placeCall(Uri.fromParts("voicemail", "", null), android.os.Bundle())
    } catch (_: SecurityException) {
        launchExternal(
            context,
            android.content.Intent(
                android.content.Intent.ACTION_DIAL,
                Uri.fromParts("voicemail", "", null),
            ),
        )
    }

/** Choosing a SIM, as a list where the current choice is marked. */
@Composable
internal fun LineChoices(
    current: String,
    first: Pair<String, String>,
    choose: (String) -> Unit,
) {
    val context = LocalContext.current
    val lines = remember { accounts(context).map { it.key to lineLabel(context, it) } }
    Column {
        (listOf(first) + lines + (ASK to "Ask each time")).forEach { (key, label) ->
            ChoiceRow(label, current == key) { choose(key) }
        }
    }
}

/** Asks before blocking, because texts from the number are lost and not only hidden. */
@Composable
internal fun BlockDialog(name: String, dismiss: () -> Unit, block: () -> Unit) =
    ChirlDialog(
        "Block $name?", "Block", danger = true, cancel = dismiss,
        text = { Text("Calls and texts from this number won’t reach you. You can unblock it later.") },
        act = block,
    )
