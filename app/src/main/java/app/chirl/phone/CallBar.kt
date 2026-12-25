@file:Suppress("DEPRECATION")

package app.chirl.phone

import android.telecom.Call
import android.telecom.VideoProfile
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.chirl.Face
import app.chirl.Person
import app.chirl.look.*
import kotlinx.coroutines.delay

/** What the small bar shows about the call that was put away. */
internal class Away(
    val person: Person?,
    val name: String,
    val number: String,
    /** The clock, or a word such as "On hold". */
    val now: String,
    val ringing: Boolean,
    val muted: Boolean,
)

/** The call that was minimized, folded into a small bar at the top of every page. */
@Composable
fun OngoingCall() {
    val context = LocalContext.current
    CallRegistry.revision
    val call = CallRegistry.current
    var seconds by remember { mutableLongStateOf(0L) }
    val state = call?.state
    LaunchedEffect(call, state) {
        while (call != null && state == Call.STATE_ACTIVE) {
            seconds = ((System.currentTimeMillis() - call.details.connectTimeMillis) / 1000).coerceAtLeast(0)
            delay(1000)
        }
    }
    val service = CallRegistry.service
    // The last words stay while the bar folds away.
    var last by remember { mutableStateOf<Away?>(null) }
    if (call != null) {
        val person = CallRegistry.people[call]
        val away =
            Away(
                person,
                if (person == null) displayNumber(call.title()) else call.title(),
                call.number(),
                when (state) {
                    Call.STATE_HOLDING -> "On hold"
                    Call.STATE_RINGING -> "Ringing"
                    Call.STATE_ACTIVE -> callTime(seconds)
                    else -> "Calling"
                },
                state == Call.STATE_RINGING,
                (CallRegistry.audio ?: service?.callAudioState)?.isMuted == true,
            )
        SideEffect { last = away }
        if (last == null) last = away
    }
    val still = LocalReducedMotion.current
    AnimatedVisibility(
        call != null,
        enter = if (still) EnterTransition.None else expandVertically(Springs.drop()) + scaleIn(Springs.shrink(), .6f) + fadeIn(tween(120)),
        exit = if (still) ExitTransition.None else shrinkVertically(Springs.shrink()) + fadeOut(tween(140)),
    ) {
        last?.let {
            Box(Modifier.fillMaxWidth().padding(horizontal = 8.dp).padding(top = 4.dp, bottom = 8.dp), Alignment.Center) {
                CallBar(
                    it,
                    open = { openCall(context) },
                    first = {
                        if (it.ringing) CallRegistry.current?.answerVoice() else service?.setMuted(!it.muted)
                    },
                    end = {
                        CallRegistry.current?.let { now -> if (now.state == Call.STATE_RINGING) now.reject(false, null) else now.disconnect() }
                    },
                )
            }
        }
    }
}

private fun Call.answerVoice() {
    if (state == Call.STATE_RINGING) answer(VideoProfile.STATE_AUDIO_ONLY)
}

/** The bar itself: tap it to go back. [first] mutes, or answers while it rings. */
@Composable
internal fun CallBar(call: Away, open: () -> Unit, first: () -> Unit, end: () -> Unit) {
    val tone = trayTone()
    Surface(Modifier.widthIn(max = 520.dp).fillMaxWidth(), shape = Corners.Ask, color = tone.back, contentColor = tone.text, shadowElevation = 6.dp) {
        Row(Modifier.padding(8.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
            Row(
                Modifier.weight(1f).clip(Corners.Note)
                    .clickable(role = Role.Button, onClick = open)
                    .heightIn(min = 52.dp)
                    // The clock is left out, or it would be read again every second.
                    .clearAndSetSemantics {
                        contentDescription = "Return to call with ${call.name}"
                        if (call.now.any(Char::isLetter)) stateDescription = call.now
                    },
                Arrangement.spacedBy(12.dp),
                Alignment.CenterVertically,
            ) {
                // In very large text the words need its room.
                if (!cramped()) Face(call.person, 48.dp, number = call.number)
                Column(Modifier.weight(1f)) {
                    Capped {
                        Text(call.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall.copy(fontSize = MaterialTheme.typography.bodyLarge.fontSize))
                        // A word needs no big letters of its own, so it takes the place of the hint.
                        Text(
                            if (call.now.any(Char::isLetter)) call.now else if (call.muted) "You are muted" else "Tap to go back",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
                if (call.now.none(Char::isLetter))
                    Capped { Text(call.now, maxLines = 1, style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum")) }
            }
            if (call.ringing) BarButton(Glyph.Phone, "Answer", tone.strong, tone.onStrong, first)
            else
                BarButton(
                    if (call.muted) Glyph.MicOff else Glyph.Mic, if (call.muted) "Unmute" else "Mute",
                    if (call.muted) tone.strong else tone.button, if (call.muted) tone.onStrong else tone.text, first,
                )
            BarButton(Glyph.HangUp, if (call.ringing) "Decline" else "End call", CallColors.End, CallColors.OnEnd, end)
        }
    }
}

@Composable
private fun BarButton(icon: ImageVector, says: String, back: Color, ink: Color, tap: () -> Unit) {
    val touches = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    Surface(
        tap,
        Modifier.size(48.dp).squish(touches, .85f).semantics { contentDescription = says },
        shape = Corners.button(48.dp),
        color = back,
        contentColor = ink,
        interactionSource = touches,
    ) {
        Box(contentAlignment = Alignment.Center) { Icon(icon, null, Modifier.size(24.dp)) }
    }
}
