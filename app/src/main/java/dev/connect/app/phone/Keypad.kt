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

@Composable
internal fun Keypad(state: AppState, go: (Screen) -> Unit, initial: String) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    var field by
        rememberSaveable(stateSaver = TextFieldValue.Saver) {
            mutableStateOf(TextFieldValue(initial, TextRange(initial.length)))
        }
    val number = field.text
    val calls = (state.calls as? Content.Ready)?.value.orEmpty()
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
                    number to
                        suggestions(number, state.contacts, calls, { it.favorite(state.prefs) })
                }
        }
    val shown = result?.first
    val found = result?.second.orEmpty()
    val list = rememberLazyListState()
    LaunchedEffect(shown) { list.scrollToItem(0) }

    /** Types at the cursor, or replaces what is selected. */
    fun type(text: String) {
        val at = field.selection
        field =
            TextFieldValue(
                field.text.replaceRange(at.min, at.max, text),
                TextRange(at.min + text.length),
            )
    }
    fun erase() {
        val at = field.selection
        val from = if (at.collapsed) maxOf(0, at.min - 1) else at.min
        field = TextFieldValue(field.text.removeRange(from, at.max), TextRange(from))
    }
    fun fill(value: String) {
        val clean = value.filter { it in DIALLABLE }
        field = TextFieldValue(clean, TextRange(clean.length))
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        // Short screens keep every key on screen by using smaller ones.
        val key = ((maxHeight - 250.dp) / 6).coerceIn(44.dp, 68.dp)
        Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), list) {
                if (shown == "" && found.isNotEmpty())
                    item {
                        Text(
                            "Recent",
                            Modifier.padding(vertical = 8.dp),
                            style = MaterialTheme.typography.titleSmall,
                            color = colors.onSurfaceVariant,
                        )
                    }
                items(found, key = { (it.person?.id ?: "") + "/" + it.number }) { match ->
                    SuggestionRow(match, { fill(match.number) }) {
                        placeVoiceCall(context, match.number)
                    }
                }
                if (number.isNotEmpty() && shown == number && found.isEmpty())
                    item {
                        Row(
                            Modifier.fillMaxWidth()
                                .clip(RoundedCornerShape(20.dp))
                                .clickable { go(Screen(Page.NewNumber, number)) }
                                .padding(16.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Icon(Icons.Outlined.PersonAdd, null, tint = colors.primary)
                            Text("Add to contacts", color = colors.primary)
                        }
                    }
            }
            Row(
                Modifier.fillMaxWidth().height(64.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Spacer(Modifier.width(48.dp))
                // Keeps the cursor and paste, without opening the keyboard over the keys.
                InterceptPlatformTextInput({ _, _ -> awaitCancellation() }) {
                    BasicTextField(
                        field,
                        { new ->
                            val clean = new.text.filter { it in DIALLABLE }
                            field =
                                if (clean == new.text) new
                                else TextFieldValue(clean, TextRange(clean.length))
                        },
                        Modifier.weight(1f).semantics { contentDescription = "Phone number" },
                        singleLine = true,
                        textStyle =
                            TextStyleFor(number.length)
                                .copy(color = colors.onSurface, textAlign = TextAlign.Center),
                        cursorBrush = SolidColor(colors.primary),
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
                                    onLongClick = { field = TextFieldValue() },
                                    onClick = ::erase,
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                Icons.AutoMirrored.Outlined.Backspace,
                                "Delete digit",
                                tint = colors.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
            DialKeys(key, colors.surfaceContainer) { type(it.toString()) }
            Row(
                Modifier.fillMaxWidth().padding(vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                LinePicker()
                val last = calls.firstOrNull { it.label.startsWith("Outgoing") && it.number.isNotBlank() }
                SpringButton(
                    {
                        // As on other phones, the first tap brings back the last number.
                        if (number.isNotEmpty()) placeVoiceCall(context, number)
                        else last?.let { fill(it.number) }
                    },
                    Modifier.weight(1f).height(60.dp),
                    enabled = number.isNotEmpty() || last != null,
                ) {
                    Icon(Icons.Outlined.Phone, null)
                    Spacer(Modifier.width(8.dp))
                    Text(if (number.isEmpty() && last != null) "Redial" else "Call")
                }
            }
        }
    }
}

@Composable
private fun TextStyleFor(length: Int) =
    MaterialTheme.typography.headlineLarge.copy(
        fontSize = if (length <= 13) 34.sp else if (length <= 18) 26.sp else 20.sp,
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
        SpringTonalIconButton(call) { Icon(Icons.Outlined.Phone, "Call " + match.name) }
    }
}

/** Used for dialling and during a call. Holding 0 types +. */
@Composable
internal fun DialKeys(height: Dp, color: Color, press: (Char) -> Unit) {
    val haptics = LocalHapticFeedback.current
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf("123", "456", "789", "*0#").forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { key ->
                    val touches = remember { MutableInteractionSource() }
                    Column(
                        Modifier.weight(1f)
                            .height(height)
                            .squish(touches, .92f)
                            .clip(RoundedCornerShape(24.dp))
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
                            fontSize = 26.sp,
                            lineHeight = 30.sp,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        val letters = keyLetters(key)
                        if (letters.isNotEmpty() && height >= 52.dp)
                            Text(
                                letters,
                                fontSize = 11.sp,
                                lineHeight = 13.sp,
                                letterSpacing = 1.5.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                    }
                }
            }
        }
    }
}
