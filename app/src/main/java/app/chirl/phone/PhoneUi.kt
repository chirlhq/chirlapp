package app.chirl.phone

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import app.chirl.*
import app.chirl.look.*

/** The SIM for calls, kept until it is changed. Hidden with one SIM. */
@Composable
internal fun LinePicker(
    state: AppState,
    change: ((Preferences) -> Preferences) -> Unit,
) {
    val context = LocalContext.current
    val lines = remember(state.grants) { accounts(context).map { it.key to lineLabel(context, it) } }
    if (lines.size < 2) return
    var expanded by remember { mutableStateOf(false) }
    val current = state.prefs?.callLine.orEmpty()
    val options = listOf("" to "Auto SIM") + lines + (ASK to "Ask")
    Box {
        val label = options.find { it.first == current }?.second ?: "Choose SIM"
        FilledTonalIconButton({ expanded = true }) { Icon(Glyph.Sim, "Choose SIM, $label") }
        DropdownMenu(expanded, { expanded = false }) {
            options.forEach { (key, label) ->
                DropdownMenuItem(
                    { Text(if (key == ASK) "Ask each time" else if (key == "") "Android’s choice" else label) },
                    {
                        change { it.copy(callLine = key) }
                        expanded = false
                    },
                    trailingIcon = { if (key == current) Icon(Glyph.Check, "Selected") },
                )
            }
        }
    }
}
