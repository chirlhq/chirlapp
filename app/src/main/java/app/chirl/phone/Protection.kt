package app.chirl.phone

import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.chirl.*
import app.chirl.look.*
import kotlinx.coroutines.CancellationException

/** Who does not ring, who might be spam, and who is blocked. */
@Composable
fun ProtectionScreen(state: AppState, model: ConnectModel, go: (Screen) -> Unit) {
    val prefs = state.prefs ?: return
    val context = LocalContext.current
    val ready = state.grants[Access.Phone] == Grant.Ready
    val silenced by
        produceState(emptyList<SilencedCall>(), state.calls) {
            value =
                try {
                    SilencedCalls(context).load()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    emptyList()
                }
        }
    val blocked = state.blocked.orEmpty()
    val suspects =
        remember(state.calls, state.messages, prefs.trusted, blocked) {
            val texted = (state.messages as? Content.Ready)?.value.orEmpty().filter { !it.incoming }.map { it.address }.toSet()
            suspects(
                (state.calls as? Content.Ready)?.value.orEmpty(),
                System.currentTimeMillis(),
                prefs.trusted + blocked.map(::addressKey),
                texted,
            )
        }
    var adding by remember { mutableStateOf(false) }
    var blocking by remember { mutableStateOf<String?>(null) }
    PageBody(0.dp) {
        if (!ready) SettingRow(Glyph.Phone, "Make Chirl your phone app", "Only the phone app may silence and block calls") { go(Screen(Page.Setup)) }
        SectionHead("Don’t ring for")
        SwitchRow(null, "Suspected spam", "Numbers the network reports as forged", prefs.filterSpam, ready) { on -> model.change { it.copy(filterSpam = on) } }
        SwitchRow(null, "Unknown callers", "Anyone not in your contacts", prefs.silenceUnknown, ready) { on -> model.change { it.copy(silenceUnknown = on) } }
        SwitchRow(null, "Hidden numbers", "Callers who don’t show theirs", prefs.silencePrivate, ready) { on -> model.change { it.copy(silencePrivate = on) } }
        Footnote("They still show up in Calls, without a sound.")
        if (suspects.isNotEmpty()) {
            SectionHead("Is this spam?")
            suspects.take(10).forEach { (address, count) ->
                OfferRow(displayNumber(address), "$count calls in two weeks, none answered", { QuietLead(Glyph.Person, face = true) }, open = { go(Screen(Page.Unknown, address)) })
                Box(Modifier.padding(start = 4.dp, end = 4.dp, bottom = 8.dp)) {
                    Joined(
                        listOf(
                            Part("Not spam", Glyph.Check) { model.change { it.copy(trusted = it.trusted + address) } },
                            Part("Block", Glyph.Block, danger = true) { blocking = address },
                        ),
                        main = -1,
                        height = 48.dp,
                    )
                }
            }
        }
        if (silenced.isNotEmpty()) {
            SectionHead("Didn’t ring lately")
            silenced.take(10).forEach { call ->
                OfferRow(
                    call.number.ifBlank { null }?.let { displayNumber(it) } ?: "Private caller",
                    call.why.reason + ", " + inline(dayOf(call.time)) + " at " + localTime(call.time),
                    { QuietLead(Glyph.BellOff, face = true) },
                    open = if (call.number.isBlank()) null else ({ go(Screen(Page.Unknown, call.number)) }),
                )
            }
        }
        SectionHead("Blocked", action = "Add a number".takeIf { state.blocked != null }) { adding = true }
        if (blocked.isEmpty()) Footnote(if (state.blocked == null) "Android shows blocked numbers only to the phone app." else "Nobody. A blocked number can’t call or text you.", Modifier.padding(bottom = 12.dp))
        blocked.forEach { number ->
            val person = state.contacts.find { p -> p.numbers.any { matchNumber(it, number) } }
            OfferRow(person?.name ?: displayNumber(number), if (person == null) "" else displayNumber(number), { if (person != null) Face(person) else QuietLead(Glyph.Block, face = true) }) { place ->
                QuietButton("Unblock", place, says = "Unblock " + (person?.name ?: displayNumber(number))) { model.block(number, false) }
            }
        }
        state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    }
    blocking?.let { number ->
        BlockDialog(displayNumber(number), { blocking = null }) {
            blocking = null
            model.block(number, true)
        }
    }
    if (adding)
        PersonPicker(state, "Block a number", { adding = false }) { _, number ->
            adding = false
            model.block(number, true)
        }
}
