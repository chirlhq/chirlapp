package app.chirl.phone

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.chirl.*
import app.chirl.look.*

/**
 * The SIM for calls, kept until it is changed. Hidden with one SIM. With [numbers] it is the choice
 * for that person only.
 */
@Composable
internal fun LinePicker(
    state: AppState,
    change: ((Preferences) -> Preferences) -> Unit,
    numbers: List<String> = emptyList(),
    compact: Boolean = false,
    ink: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.primary,
) {
    val context = LocalContext.current
    val lines = remember(state.grants) { accounts(context).map { it.key to lineLabel(context, it) } }
    if (lines.size < 2) return
    var expanded by remember { mutableStateOf(false) }
    val keys = numbers.map(::addressKey)
    val current =
        if (keys.isEmpty()) state.prefs?.callLine.orEmpty()
        else keys.firstNotNullOfOrNull { state.prefs?.callLines?.get(it) }.orEmpty()
    val automatic = if (keys.isEmpty()) "Android’s choice" else "Same as other calls"
    val options = listOf("" to "Auto SIM") + lines + (ASK to "Ask")
    Box {
        if (compact) {
            val label = options.find { it.first == current }?.second ?: "Choose SIM"
            FilledTonalIconButton({ expanded = true }) {
                Icon(Glyph.Sim, "Choose SIM, $label")
            }
        } else TextButton({ expanded = true }, contentPadding = PaddingValues(0.dp), colors = ButtonDefaults.textButtonColors(contentColor = ink)) {
            Text(
                options.find { it.first == current }?.second ?: "Choose SIM",
                Modifier.widthIn(max = 88.dp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Icon(Glyph.Down, "Choose SIM")
        }
        DropdownMenu(expanded, { expanded = false }) {
            options.forEach { (key, label) ->
                DropdownMenuItem(
                    { Text(if (key == ASK) "Ask each time" else if (key == "") automatic else label) },
                    {
                        change {
                            when {
                                keys.isEmpty() -> it.copy(callLine = key)
                                key.isEmpty() -> it.copy(callLines = it.callLines - keys.toSet())
                                else -> it.copy(callLines = it.callLines + keys.map { k -> k to key })
                            }
                        }
                        expanded = false
                    },
                    trailingIcon = { if (key == current) Icon(Glyph.Check, "Selected") },
                )
            }
        }
    }
}
