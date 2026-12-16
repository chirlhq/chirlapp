@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package dev.connect.app.phone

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
import dev.connect.app.*
import dev.connect.app.chat.Avatar
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.material.icons.filled.Call
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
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
internal fun Matches(state: AppState, typed: Dialled) {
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
    val list = rememberLazyListState()
    LaunchedEffect(shown) { list.scrollToItem(0) }
    LazyColumn(Modifier.fillMaxSize(), list) {
        items(found, key = { (it.person?.id ?: "") + "/" + it.number }) { match ->
            SuggestionRow(match, { typed.fill(match.number) }) {
                placeVoiceCall(context, match.number)
            }
        }
        if (shown == number && found.isEmpty())
            item {
                Text(
                    "No matching people",
                    Modifier.padding(vertical = 16.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
    }
}

/**
 * The keypad. It slides up inside Calls, under the list that it filters. From top to bottom: the
 * number, whose it is, quiet keys, and one clear Call button.
 */
@Composable
internal fun DialPanel(
    state: AppState,
    typed: Dialled,
    key: Dp,
    go: (Screen) -> Unit,
    close: () -> Unit,
) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val number = typed.number
    val sheet = colors.raised
    var pulled by remember { mutableFloatStateOf(0f) }
    val far = with(LocalDensity.current) { 56.dp.toPx() }
    Surface(
        // The same colour continues under the system bar below.
        Modifier.fillMaxWidth()
            .drawBehind {
                drawRect(sheet, Offset(0f, size.height), Size(size.width, 120.dp.toPx()))
            }
            .draggable(
                rememberDraggableState { pulled += it },
                Orientation.Vertical,
                onDragStarted = { pulled = 0f },
                onDragStopped = { speed -> if (pulled > far && speed >= 0f) close() },
            ),
        shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp),
        color = sheet,
        shadowElevation = 12.dp,
    ) {
        Column(
            Modifier.padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(Modifier.height(16.dp), Alignment.BottomCenter) {
                Box(Modifier.size(36.dp, 4.dp).background(colors.outlineVariant, CircleShape))
            }
            // Keeps the cursor and paste, without opening the keyboard over the keys.
            InterceptPlatformTextInput({ _, _ -> awaitCancellation() }) {
                BasicTextField(
                    typed.field,
                    typed::edit,
                    Modifier.fillMaxWidth().height(56.dp).semantics {
                        contentDescription = "Phone number"
                    },
                    singleLine = true,
                    textStyle =
                        TextStyleFor(number.length)
                            .copy(color = colors.onSurface, textAlign = TextAlign.Center),
                    cursorBrush = SolidColor(colors.primary),
                    decorationBox = { text ->
                        Box(contentAlignment = Alignment.Center) {
                            if (number.isEmpty())
                                Text(
                                    "Name or number",
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Normal,
                                    color = colors.onSurfaceVariant,
                                )
                            text()
                        }
                    },
                )
            }
            Owner(state, number) { go(Screen(Page.NewNumber, number)) }
            DialKeys(key) { typed.type(it.toString()) }
            Row(
                Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.weight(1f), Alignment.Center) { LinePicker() }
                Box(Modifier.weight(1f), Alignment.Center) {
                    val last =
                        (state.calls as? Content.Ready)?.value?.firstOrNull {
                            it.label.startsWith("Outgoing") && it.number.isNotBlank()
                        }
                    SpringFilledIconButton(
                        {
                            // As on other phones, the first tap brings back the last number.
                            if (number.isNotEmpty()) placeVoiceCall(context, number)
                            else last?.let { typed.fill(it.number) }
                        },
                        Modifier.size(72.dp),
                        enabled = number.isNotEmpty() || last != null,
                    ) {
                        Icon(
                            Icons.Filled.Call,
                            if (number.isEmpty() && last != null) "Redial" else "Call",
                            Modifier.size(30.dp),
                        )
                    }
                }
                Box(Modifier.weight(1f), Alignment.Center) {
                    val empty = number.isEmpty()
                    Box(
                        Modifier.size(56.dp)
                            .clip(CircleShape)
                            .combinedClickable(
                                onLongClickLabel = if (empty) null else "Clear number",
                                onLongClick = if (empty) null else typed::clear,
                                onClick = if (empty) close else typed::erase,
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            if (empty) Icons.Outlined.KeyboardArrowDown
                            else Icons.AutoMirrored.Outlined.Backspace,
                            if (empty) "Hide keypad" else "Delete digit",
                            Modifier.size(26.dp),
                            tint = colors.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

/** Says whose number this is, or offers to save it. Its height is fixed, so the keys stay still. */
@Composable
private fun Owner(state: AppState, number: String, save: () -> Unit) {
    val full = number.count(Char::isDigit) > 6
    val person =
        remember(number, state.people) {
            if (!full) null
            else state.contacts.find { p -> p.numbers.any { matchNumber(it, number) } }
        }
    Box(Modifier.height(40.dp), Alignment.TopCenter) {
        if (person != null)
            Text(
                person.name,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        else if (full)
            Text(
                "Add to contacts",
                Modifier.clip(CircleShape)
                    .clickable(onClick = save)
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
    }
}

@Composable
private fun TextStyleFor(length: Int) =
    MaterialTheme.typography.headlineLarge.copy(
        fontSize = if (length <= 11) 40.sp else if (length <= 14) 34.sp else if (length <= 18) 26.sp else 20.sp,
        fontWeight = FontWeight.Normal,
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
        Avatar(match.person)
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

/** Used for dialling and during a call. Holding 0 types +. */
@Composable
internal fun DialKeys(height: Dp, press: (Char) -> Unit) {
    Column {
        listOf("123", "456", "789", "*0#").forEach { row ->
            Row(Modifier.fillMaxWidth()) { row.forEach { DialKey(it, height, press) } }
        }
    }
}

/** A plain key. The circle only shows while it is pressed, so the digits stand out. */
@Composable
private fun RowScope.DialKey(key: Char, height: Dp, press: (Char) -> Unit) {
    val haptics = LocalHapticFeedback.current
    val colors = MaterialTheme.colorScheme
    val touches = remember { MutableInteractionSource() }
    val down by touches.collectIsPressedAsState()
    val shade by
        animateFloatAsState(if (down) 1f else 0f, tween(if (down) 0 else 260), label = "key")
    Column(
        Modifier.weight(1f)
            .height(height)
            .drawBehind {
                drawCircle(colors.primary.copy(alpha = .16f * shade), size.height / 2)
            }
            .squish(touches, .92f)
            .combinedClickable(
                touches,
                null,
                onLongClick =
                    if (key != '0') null
                    else {
                        {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            press('+')
                        }
                    },
                onLongClickLabel = if (key == '0') "Plus" else null,
            ) {
                haptics.performHapticFeedback(HapticFeedbackType.VirtualKey)
                press(key)
            }
            .semantics(mergeDescendants = true) {},
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        val digit = key.isDigit()
        Text(
            key.toString(),
            fontSize = if (digit) 32.sp else 28.sp,
            lineHeight = 36.sp,
            color = if (digit) colors.onSurface else colors.onSurfaceVariant,
        )
        // Rows line up because every digit keeps the space for letters.
        if (digit && height >= 56.dp)
            Text(
                keyLetters(key),
                fontSize = 11.sp,
                lineHeight = 13.sp,
                letterSpacing = 1.5.sp,
                color = colors.onSurfaceVariant,
            )
    }
}
