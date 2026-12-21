@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package app.chirl.phone

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Backspace
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.chirl.*
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.draw.drawBehind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.withContext

private const val DIALLABLE = "0123456789+*#,;"

/** What is typed on the keypad, with its cursor. */
@Stable
internal class Dialled(private val value: MutableState<TextFieldValue>) {
    val field
        get() = value.value

    val number
        get() = field.text

    /** Types at the cursor, or replaces what is selected. */
    fun type(text: String) {
        val at = field.selection
        value.value =
            TextFieldValue(
                number.replaceRange(at.min, at.max, text),
                TextRange(at.min + text.length),
            )
    }

    fun erase() {
        val at = field.selection
        val from = if (at.collapsed) maxOf(0, at.min - 1) else at.min
        value.value = TextFieldValue(number.removeRange(from, at.max), TextRange(from))
    }

    fun fill(text: String) {
        val clean = text.filter { it in DIALLABLE }
        value.value = TextFieldValue(clean, TextRange(clean.length))
    }

    fun clear() = fill("")

    /** From the text field, which can also move the cursor or paste. */
    fun edit(new: TextFieldValue) {
        if (new.text.all { it in DIALLABLE }) value.value = new else fill(new.text)
    }
}

@Composable
internal fun rememberDialled(): Dialled {
    val value =
        rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue()) }
    return remember(value) { Dialled(value) }
}

/** People and recent numbers for what is typed. */
@Composable
internal fun Matches(state: AppState, typed: Dialled, profile: (Person) -> Unit, save: (String) -> Unit) {
    val context = LocalContext.current
    val number = typed.number
    // Searching takes longer than one frame with many contacts, so the keys never wait for it.
    val result by
        produceState<Pair<String, List<Suggestion>>?>(
            null,
            number,
            state.people,
            state.calls,
            state.prefs,
        ) {
            value =
                withContext(Dispatchers.Default) {
                    val calls = (state.calls as? Content.Ready)?.value.orEmpty()
                    number to
                        suggestions(number, state.contacts, calls, { it.favorite(state.prefs) })
                }
        }
    val shown = result?.first
    val found = result?.second.orEmpty()
    val exact = found.singleOrNull()?.takeIf {
        shown == number && number.count(Char::isDigit) >= 7 && matchNumber(it.number, number)
    }?.person
    if (exact != null) {
        Box(Modifier.fillMaxSize().padding(bottom = 4.dp), Alignment.BottomCenter) {
            Row(
                Modifier.clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer)
                    .clickable(onClickLabel = "Open contact") { profile(exact) }
                    .heightIn(min = 48.dp).padding(start = 6.dp, end = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Face(exact, 34.dp)
                Text(exact.name, style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        return
    }
    val list = rememberLazyListState()
    LaunchedEffect(shown) { list.scrollToItem(0) }
    LazyColumn(Modifier.fillMaxSize(), list) {
        items(found, key = { (it.person?.id ?: "") + "/" + it.number }) { match ->
            SuggestionRow(match, { typed.fill(match.number) }) {
                placeVoiceCall(context, match.number)
            }
        }
        // A full number that is nobody's yet can be saved, also when it is in the call history.
        if (
            shown == number &&
                (found.isEmpty() || (number.length > 6 && found.all { it.person == null }))
        )
            item { MenuRow(Icons.Outlined.PersonAdd, "Save number", number) { save(number) } }
    }
}

/**
 * The keypad slides up inside Calls, under the list that it filters.
 */
@Composable
internal fun DialPanel(
    state: AppState,
    typed: Dialled,
    key: Dp,
    go: (Screen) -> Unit,
    change: ((Preferences) -> Preferences) -> Unit,
    close: () -> Unit,
) {
    val context = LocalContext.current
    val number = typed.number
    var pulled by remember { mutableFloatStateOf(0f) }
    val far = with(LocalDensity.current) { 56.dp.toPx() }
    Column(
        Modifier.fillMaxWidth()
            .background(MaterialTheme.colorScheme.background)
            .draggable(
                rememberDraggableState { pulled += it },
                Orientation.Vertical,
                onDragStarted = { pulled = 0f },
                onDragStopped = { speed -> if (pulled > far && speed >= 0f) close() },
            )
    ) {

        Column(
            Modifier.padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            NumberField(typed, close)
            DialKeys(
                key,
                // Once a number has been started, a held key is more likely a slow finger.
                hold =
                    if (number.isNotEmpty()) null
                    else {
                        { digit ->
                            val saved = state.prefs?.speedDial?.get(digit.toString())
                            when {
                                digit == '1' -> callVoicemail(context)
                                saved != null -> placeVoiceCall(context, saved)
                                else -> go(Screen(Page.SpeedDial))
                            }
                        }
                    },
            ) {
                typed.type(it.toString())
            }
            val last =
                (state.calls as? Content.Ready)?.value?.firstOrNull {
                    it.label.startsWith("Outgoing") && it.number.isNotBlank()
                }
            val lines = remember(state.grants) { callLines(context) }
            if (lines.size == 2)
                TwoLines(
                    lines,
                    // The SIM kept for this person, or else the usual one, stands out.
                    state.prefs?.callLines?.get(addressKey(number)) ?: state.prefs?.callLine.orEmpty(),
                    ready = number.isNotEmpty() || last != null,
                    chat =
                        if (number.any(Char::isDigit) && number.all { it in "0123456789+" })
                            ({ openChat(context, number) })
                        else null,
                ) { line ->
                    // A placed call is done with the digits. Closing the keypad keeps them.
                    if (number.isNotEmpty()) {
                        placeVoiceCall(context, number, line)
                        typed.clear()
                    } else last?.let { typed.fill(it.number) }
                }
            else Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(Modifier.weight(.72f), contentAlignment = Alignment.Center) {
                    LinePicker(state, change, compact = true)
                }
                SpringButton(
                    {
                        // As on other phones, the first tap brings back the last number.
                        if (number.isNotEmpty()) {
                            placeVoiceCall(context, number)
                            typed.clear()
                        } else last?.let { typed.fill(it.number) }
                    },
                    Modifier.weight(1f).heightIn(min = 52.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp),
                    enabled = number.isNotEmpty() || last != null,
                ) {
                    Icon(Icons.Outlined.Phone, null, Modifier.size(22.dp))
                    Spacer(Modifier.width(10.dp))
                    Text(
                        if (number.isEmpty() && last != null) "Redial" else "Call",
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
                Box(Modifier.weight(.72f), contentAlignment = Alignment.Center) {
                    if (number.any(Char::isDigit) && number.all { it in "0123456789+" })
                        FilledTonalIconButton({ openChat(context, number) }) {
                            Icon(Icons.Outlined.ChatBubbleOutline, "Message this number")
                        }
                }
            }
        }
    }
}

/**
 * One Call button per SIM. They never move or swap, because a habit formed on one side must not
 * start using the other SIM.
 */
@Composable
private fun TwoLines(
    lines: List<CallLine>,
    usual: String,
    ready: Boolean,
    chat: (() -> Unit)?,
    call: (android.telecom.PhoneAccountHandle) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val chosen = lines.any { it.handle.key == usual }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        lines.forEach { line ->
            val main = !chosen || line.handle.key == usual
            val touches = remember { MutableInteractionSource() }
            Button(
                { call(line.handle) },
                Modifier.weight(1f)
                    .heightIn(min = 60.dp)
                    .squish(touches, .95f)
                    .semantics { contentDescription =
                            "Call with SIM ${line.slot}" + if (plain(line.label)) "" else ", ${line.label}" },
                enabled = ready,
                colors =
                    if (main) ButtonDefaults.buttonColors()
                    else
                        ButtonDefaults.buttonColors(colors.primaryContainer, colors.onPrimaryContainer),
                contentPadding = PaddingValues(horizontal = 12.dp),
                interactionSource = touches,
            ) {
                Icon(Icons.Outlined.Phone, null, Modifier.size(26.dp))
                Spacer(Modifier.width(10.dp))
                Capped {
                    Column(Modifier.weight(1f, fill = false)) {
                        Text(
                            if (plain(line.label)) "SIM ${line.slot}" else line.label,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.titleMedium,
                        )
                        if (!plain(line.label))
                            Text("SIM ${line.slot}", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
        // Always in place, so the Call buttons keep their size while typing.
        FilledTonalIconButton({ chat?.invoke() }, Modifier.size(52.dp), enabled = chat != null) {
            Icon(Icons.Outlined.ChatBubbleOutline, "Message this number", Modifier.size(24.dp))
        }
    }
}

// Only introduce separators. Never add, drop or substitute a dialled character.
@Composable
internal fun displayNumber(raw: String): String {
    val context = LocalContext.current
    return remember(raw, context) {
        if (raw.length !in 7..16 || raw.any { it !in "0123456789+" }) return@remember raw
        val region = context.getSystemService(android.telephony.TelephonyManager::class.java)
            ?.networkCountryIso.orEmpty().uppercase(java.util.Locale.ROOT)
        android.telephony.PhoneNumberUtils.formatNumber(raw, region)
            ?.takeIf { formatted -> formatted.filter { it in DIALLABLE } == raw } ?: raw
    }
}

/** Keep selection, paste and backspace in raw digit positions. */
internal class DialOffsets(private val display: String) : androidx.compose.ui.text.input.OffsetMapping {
    private val digits = display.indices.filter { display[it] in DIALLABLE }
    override fun originalToTransformed(offset: Int) = digits.getOrElse(offset) { display.length }
    override fun transformedToOriginal(offset: Int) = digits.count { it < offset }
}

/** The field stays at a fixed height so the keypad never moves while typing. */
@Composable
private fun NumberField(typed: Dialled, close: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val number = typed.number
    val shown = displayNumber(number)
    Row(
        Modifier.fillMaxWidth()
            .height(64.dp)

            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SpringIconButton(close) {
            Icon(Icons.Outlined.KeyboardArrowDown, "Hide keypad", tint = colors.onSurfaceVariant)
        }
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
            // Keeps the cursor and paste, without opening the keyboard over the keys.
            InterceptPlatformTextInput({ _, _ -> awaitCancellation() }) {
                BasicTextField(
                    typed.field,
                    typed::edit,
                    Modifier.fillMaxWidth().semantics { contentDescription = "Phone number" },
                    singleLine = true,
                    visualTransformation = {
                        androidx.compose.ui.text.input.TransformedText(AnnotatedString(shown), DialOffsets(shown))
                    },
                    textStyle =
                        textStyleFor(shown.length)
                            .copy(color = colors.onSurface, textAlign = TextAlign.Center),
                    cursorBrush = SolidColor(colors.primary),
                    decorationBox = { text ->
                        Box(contentAlignment = Alignment.Center) {
                            if (number.isEmpty())
                                Text(
                                    "Name or number",
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = colors.onSurfaceVariant,
                                )
                            text()
                        }
                    },
                )
            }
        }
        Box(Modifier.size(48.dp)) {
            if (number.isNotEmpty())
                Box(
                    Modifier.fillMaxSize()
                        .clip(CircleShape)
                        .combinedClickable(
                            onLongClickLabel = "Clear number",
                            onLongClick = typed::clear,
                            onClick = typed::erase,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.AutoMirrored.Outlined.Backspace,
                        "Delete digit",
                        Modifier.size(22.dp),
                        tint = colors.onSurfaceVariant,
                    )
                }
        }
    }
}

@Composable
private fun textStyleFor(length: Int) =
    MaterialTheme.typography.headlineSmall.copy(
        fontSize = if (length <= 11) 36.sp else if (length <= 14) 31.sp else if (length <= 18) 22.sp else 17.sp,
        fontWeight = FontWeight.Medium,
    )

private fun marked(text: String, places: List<Int>, color: Color): AnnotatedString =
    buildAnnotatedString {
        append(text)
        places.forEach { addStyle(SpanStyle(color, fontWeight = FontWeight.Bold), it, it + 1) }
    }

@Composable
private fun SuggestionRow(match: Suggestion, pick: () -> Unit, call: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .clickable(onClickLabel = "Use this number", onClick = pick)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Face(match.person)
        Column(Modifier.weight(1f)) {
            Text(
                if (match.person == null) marked(match.number, match.inNumber, colors.primary)
                else marked(match.name, match.inName, colors.primary),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                fontWeight = FontWeight.Medium,
            )
            Text(
                if (match.person == null) AnnotatedString("Not saved")
                else marked(match.number, match.inNumber, colors.primary),
                maxLines = 1,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant,
            )
        }
        RowCall("Call " + match.name, call)
    }
}

/** Used for dialling and during a call. Holding 0 types +, and [hold] takes the keys 1 to 9. */
@Composable
internal fun DialKeys(
    height: Dp,
    hold: ((Char) -> Unit)? = null,
    press: (Char) -> Unit,
) {
    Column(
        Modifier.fillMaxWidth()
            .background(androidx.compose.ui.graphics.lerp(MaterialTheme.colorScheme.background,
                MaterialTheme.colorScheme.primaryContainer, .58f), RoundedCornerShape(40.dp))
            .padding(horizontal = 9.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        listOf("123", "456", "789", "*0#").forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { DialKey(it, height, hold, press) }
            }
        }
    }
}

@Composable
private fun RowScope.DialKey(
    key: Char,
    height: Dp,
    hold: ((Char) -> Unit)?,
    press: (Char) -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    val colors = MaterialTheme.colorScheme
    val touches = remember { MutableInteractionSource() }
    val down by touches.collectIsPressedAsState()
    val color by
        animateColorAsState(
            if (down) colors.primary.copy(alpha = .18f) else Color.Transparent,
            tween(if (down || LocalReducedMotion.current) 0 else 230),
            label = "key",
        )
    Column(
        Modifier.weight(1f)
            .height(height)
            .squish(touches, .94f, feel = null)
            .clip(CircleShape)
            .drawBehind { drawCircle(color, radius = size.minDimension * .49f) }
            .combinedClickable(
                touches,
                null,
                onLongClick =
                    if (key in '1'..'9' && hold != null) {
                        {
                            hold(key)
                        }
                    } else if (key != '0') null
                    else {
                        {
                            press('+')
                        }
                    },
                onLongClickLabel =
                    when {
                        key == '0' -> "Plus"
                        hold == null || key !in '1'..'9' -> null
                        key == '1' -> "Voicemail"
                        else -> "Speed dial"
                    },
            ) {
                haptics.performHapticFeedback(HapticFeedbackType.VirtualKey)
                press(key)
            }
            .semantics(mergeDescendants = true) {},
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            key.toString(),
            fontSize = if (height >= 58.dp) 30.sp else 24.sp,
            lineHeight = if (height >= 58.dp) 32.sp else 28.sp,
            fontWeight = FontWeight.Medium,
            color = colors.onSurface,
        )
        val letters = keyLetters(key)
        if (key == '1' && height >= 52.dp) {
            if (hold != null) Icon(Icons.Outlined.Voicemail, null, Modifier.size(14.dp), tint = colors.onSurfaceVariant)
            else Spacer(Modifier.height(12.dp))
        }
        if (letters.isNotEmpty() && height >= 52.dp)
            Text(
                letters,
                fontSize = 10.sp,
                lineHeight = 12.sp,
                letterSpacing = 1.2.sp,
                fontWeight = FontWeight.Medium,
                color = colors.onSurfaceVariant,
            )
    }
}
