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
internal fun Matches(state: AppState, typed: Dialled, go: (Screen) -> Unit) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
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
        // A full number that is nobody's yet can be saved, also when it is in the call history.
        if (shown == number && (found.isEmpty() || (number.length > 6 && found.all { it.person == null })))
            item {
                Row(
                    Modifier.fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .clickable { go(Screen(Page.NewNumber, number)) }
                        .padding(vertical = 12.dp, horizontal = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(Icons.Outlined.PersonAdd, null, tint = colors.primary)
                    Text("Add to contacts", color = colors.primary)
                }
            }
    }
}

/** The keypad. It slides up inside Calls, under the list that it filters. */
@Composable
internal fun DialPanel(
    state: AppState,
    typed: Dialled,
    key: Dp,
    close: () -> Unit,
) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val number = typed.number
    Surface(
        Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        color = colors.surfaceContainer,
    ) {
        Column(
            Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                SpringIconButton(close) {
                    Icon(Icons.Outlined.KeyboardArrowDown, "Hide keypad", tint = colors.onSurfaceVariant)
                }
                // Keeps the cursor and paste, without opening the keyboard over the keys.
                InterceptPlatformTextInput({ _, _ -> awaitCancellation() }) {
                    BasicTextField(
                        typed.field,
                        typed::edit,
                        Modifier.weight(1f).semantics { contentDescription = "Phone number" },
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
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = colors.onSurfaceVariant,
                                    )
                                text()
                            }
                        },
                    )
                }
                Box(Modifier.size(48.dp)) {
                    androidx.compose.animation.AnimatedVisibility(
                        number.isNotEmpty(),
                        enter = fadeIn(),
                        exit = fadeOut(),
                    ) {
                        Box(
                            Modifier.size(48.dp)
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
            DialKeys(key, colors.raised) { typed.type(it.toString()) }
            Row(
                Modifier.fillMaxWidth().padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.weight(1f)) { LinePicker() }
                val last =
                    (state.calls as? Content.Ready)?.value?.firstOrNull {
                        it.label.startsWith("Outgoing") && it.number.isNotBlank()
                    }
                SpringButton(
                    {
                        // As on other phones, the first tap brings back the last number.
                        if (number.isNotEmpty()) placeVoiceCall(context, number)
                        else last?.let { typed.fill(it.number) }
                    },
                    Modifier.heightIn(min = 48.dp).widthIn(min = 128.dp),
                    enabled = number.isNotEmpty() || last != null,
                ) {
                    Icon(Icons.Outlined.Phone, null, Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(if (number.isEmpty() && last != null) "Redial" else "Call")
                }
                Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun TextStyleFor(length: Int) =
    MaterialTheme.typography.headlineLarge.copy(
        fontSize = if (length <= 13) 28.sp else if (length <= 18) 22.sp else 18.sp,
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
internal fun DialKeys(height: Dp, color: Color, press: (Char) -> Unit) {
    val haptics = LocalHapticFeedback.current
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf("123", "456", "789", "*0#").forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.forEach { key ->
                    val touches = remember { MutableInteractionSource() }
                    Column(
                        Modifier.weight(1f)
                            .height(height)
                            .squish(touches, .92f)
                            .clip(RoundedCornerShape(18.dp))
                            .background(color)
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
                        Text(
                            key.toString(),
                            fontSize = 22.sp,
                            lineHeight = 25.sp,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        val letters = keyLetters(key)
                        if (letters.isNotEmpty() && height >= 46.dp)
                            Text(
                                letters,
                                fontSize = 10.sp,
                                lineHeight = 12.sp,
                                letterSpacing = 1.5.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                    }
                }
            }
        }
    }
}
