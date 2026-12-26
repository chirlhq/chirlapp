@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package app.chirl.phone

import app.chirl.look.*
import kotlinx.coroutines.delay
import androidx.compose.ui.platform.LocalWindowInfo
import android.widget.Toast
import android.content.ClipboardManager
import androidx.compose.animation.core.spring
import androidx.compose.animation.scaleOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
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
        // Two numbers on two lines must not become one long number.
        val line = text.lines().firstOrNull { part -> part.any { it in DIALLABLE } }.orEmpty()
        val clean = line.filter { it in DIALLABLE }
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
    // A whole number that is somebody's: there is nothing left to choose, so the row opens them.
    val exact = found.singleOrNull()?.takeIf { shown == number && number.count(Char::isDigit) >= 7 && matchNumber(it.number, number) }?.person
    val list = rememberLazyListState()
    LaunchedEffect(shown) { list.scrollToItem(0) }
    LazyColumn(Modifier.fillMaxSize(), list) {
        itemsIndexed(found, key = { _, it -> (it.person?.id ?: "") + "/" + it.number }) { i, match ->
            SuggestionRow(match, exact != null, { if (exact != null) profile(exact) else typed.fill(match.number) }) {
                placeVoiceCall(context, match.number)
            }
        }
        // What is typed may be a new number. One that someone has already is never offered again.
        if (shown == number && number.count(Char::isDigit) >= 3 && found.none { it.person != null && matchNumber(it.number, number) })
            item(key = "save") {
                Wide {
                    ChirlRow(AnnotatedString("Save " + displayNumber(number)), it, AnnotatedString("New contact, or add to one"), lead = { Lead(Glyph.AddPerson) }) {
                        save(number)
                    }
                }
            }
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
        val keys = @Composable {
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
        }
        val calls = @Composable {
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
                        if (placeVoiceCall(context, number, line)) typed.clear()
                    } else last?.let { typed.fill(it.number) }
                }
            else Row(Modifier.padding(top = 12.dp).height(64.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (lines.size > 2)
                    Box(Modifier.width(56.dp).fillMaxHeight(), contentAlignment = Alignment.Center) {
                        LinePicker(state, change)
                    }
                CallPart(
                    if (number.isEmpty() && last != null) "Redial" else "Call",
                    null,
                    main = true,
                    first = true,
                    enabled = number.isNotEmpty() || last != null,
                    Modifier.weight(1f),
                ) {
                    // As on other phones, the first tap brings back the last number.
                    if (number.isNotEmpty()) {
                        if (placeVoiceCall(context, number)) typed.clear()
                    } else last?.let { typed.fill(it.number) }
                }
                WritePart(
                    if (number.any(Char::isDigit) && number.all { it in "0123456789+" }) ({ openChat(context, number) })
                    else null
                )
            }
        }
        if (lying())
            // Too low for one below the other, so the keys stand beside the number and its buttons.
            Row(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp), Arrangement.spacedBy(16.dp)) {
                Column(Modifier.weight(1f)) {
                    NumberField(typed)
                    calls()
                }
                Column(Modifier.weight(1f)) { keys() }
            }
        else
            Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 24.dp)) {
                NumberField(typed)
                keys()
                calls()
            }
    }
}

/** One Call button at the foot of the keypad. */
@Composable
private fun CallPart(
    label: String,
    says: String?,
    main: Boolean,
    first: Boolean,
    enabled: Boolean,
    modifier: Modifier,
    tap: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val touches = remember { MutableInteractionSource() }
    Surface(
        tap,
        modifier.fillMaxHeight().squish(touches, .95f).semantics { says?.let { contentDescription = it } },
        enabled = enabled,
        shape = Corners.beside(if (first) 0 else 1, 3, Corners.round(64.dp)),
        color = (if (main) colors.primary else colors.secondaryContainer),
        contentColor = (if (main) colors.onPrimary else colors.onSecondaryContainer).copy(alpha = if (enabled) 1f else .5f),
        interactionSource = touches,
    ) {
        Row(
            Modifier.padding(horizontal = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(9.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Large text needs the room, and the names of the SIMs tell the buttons apart.
            if (!cramped()) Icon(Glyph.Phone, null, Modifier.size(20.dp))
            Capped { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium) }
        }
    }
}

/** Always in place, so the Call buttons keep their size while typing. */
@Composable
private fun WritePart(chat: (() -> Unit)?) {
    val colors = MaterialTheme.colorScheme
    Surface(
        { chat?.invoke() },
        Modifier.width(76.dp).fillMaxHeight(),
        enabled = chat != null,
        shape = Corners.beside(2, 3, Corners.round(64.dp)),
        color = colors.surfaceContainer,
        contentColor = colors.onSurface.copy(alpha = if (chat != null) 1f else .4f),
    ) {
        Box(contentAlignment = Alignment.Center) { Icon(Glyph.Message, "Message this number") }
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
    val chosen = lines.any { it.handle.key == usual }
    Row(Modifier.padding(top = 12.dp).height(64.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        lines.forEachIndexed { i, line ->
            CallPart(
                if (plain(line.label)) "SIM ${line.slot}" else line.label,
                "Call with SIM ${line.slot}" + if (plain(line.label)) "" else ", ${line.label}",
                main = if (chosen) line.handle.key == usual else i == 0,
                first = i == 0,
                enabled = ready,
                Modifier.weight(1f),
            ) {
                call(line.handle)
            }
        }
        WritePart(chat)
    }
}

@Composable
internal fun displayNumber(raw: String): String {
    val context = LocalContext.current
    return remember(raw, context) { displayNumber(context, raw) }
}

/** Making a number readable asks Android twice, and a list that scrolls shows the same few numbers again and again. */
private val readable = android.util.LruCache<String, String>(1000)

// Only introduce separators. Never add, drop or substitute a dialled character.
internal fun displayNumber(context: android.content.Context, raw: String): String {
    if (raw.length !in 7..16 || raw.any { it !in "0123456789+" }) return raw
    // An international number reads the same everywhere, so the country is not asked for.
    val region =
        if (raw.startsWith("+")) ""
        else context.getSystemService(android.telephony.TelephonyManager::class.java)?.networkCountryIso.orEmpty().uppercase(java.util.Locale.ROOT)
    val key = "$region $raw"
    readable.get(key)?.let { return it }
    val shown = android.telephony.PhoneNumberUtils.formatNumber(raw, region)?.takeIf { formatted -> formatted.filter { it in DIALLABLE } == raw } ?: raw
    readable.put(key, shown)
    return shown
}

/** Keep selection, paste and backspace in raw digit positions. */
internal class DialOffsets(private val display: String) : androidx.compose.ui.text.input.OffsetMapping {
    private val digits = display.indices.filter { display[it] in DIALLABLE }
    override fun originalToTransformed(offset: Int) = digits.getOrElse(offset) { display.length }
    override fun transformedToOriginal(offset: Int) = digits.count { it < offset }
}

/** The bird waits on an empty keypad, with a number that was just copied. The first digit moves both away. */
@Composable
private fun Waiting(empty: Boolean, paste: (String) -> Unit) {
    val still = LocalReducedMotion.current
    val context = LocalContext.current
    val copied = recentCopy()
    var used by rememberSaveable { mutableLongStateOf(0L) }
    AnimatedVisibility(
        empty,
        enter = if (still) EnterTransition.None else fadeIn() + scaleIn(spring(.6f, 420f), .6f),
        exit = if (still) ExitTransition.None else fadeOut(tween(90)) + scaleOut(tween(90), .6f),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Bird(Modifier.size(52.dp).silent(), Pose.Attentive)
            if (copied != null && copied != used)
                Surface(
                    {
                        used = copied
                        // Read only now, because Android tells the person each time an app does.
                        val text =
                            context.getSystemService(ClipboardManager::class.java).primaryClip
                                ?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
                        copiedNumber(text)?.let(paste)
                            ?: Toast.makeText(context, "No phone number in what you copied", Toast.LENGTH_SHORT).show()
                    },
                    Modifier.heightIn(min = 48.dp),
                    shape = Corners.button(48.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                ) {
                    Row(
                        Modifier.padding(horizontal = 18.dp),
                        Arrangement.spacedBy(9.dp),
                        Alignment.CenterVertically,
                    ) {
                        Icon(Glyph.Copy, null, Modifier.size(20.dp))
                        Text("Paste", style = MaterialTheme.typography.titleMedium)
                    }
                }
        }
    }
}

/** How long a copy is offered. After that it is rarely what the keypad was opened for. */
private const val FRESH = 10 * 60_000L

/**
 * When the text on the clipboard was copied, if that was just now. Looks only at its label, never at
 * the words, and skips what an app marked as private.
 */
@Composable
private fun recentCopy(): Long? {
    val clipboard = LocalContext.current.getSystemService(ClipboardManager::class.java)
    // Android shows the clipboard only to the window in front.
    val front = LocalWindowInfo.current.isWindowFocused
    return produceState<Long?>(null, front) {
            if (!front) return@produceState
            fun look(): Long? {
                val about = clipboard.primaryClipDescription ?: return null
                val private = about.extras?.getBoolean("android.content.extra.IS_SENSITIVE") == true
                return about.timestamp.takeIf { !private && about.hasMimeType("text/*") && System.currentTimeMillis() - it < FRESH }
            }
            val heard = ClipboardManager.OnPrimaryClipChangedListener { value = look() }
            clipboard.addPrimaryClipChangedListener(heard)
            try {
                value = look()
                while (true) {
                    delay(30_000)
                    value = look()
                }
            } finally {
                clipboard.removePrimaryClipChangedListener(heard)
            }
        }
        .value
}

private val COPIED = Regex("""\+?\d[\d\s().\-]{1,24}\d|[*#][\d*#]{1,20}#""")

/** The longest number in copied words, such as "Ravi, +91 98765 43210". Null when there is none. */
internal fun copiedNumber(text: String): String? =
    text.lineSequence().flatMap { COPIED.findAll(it) }.map { found -> found.value.filter { it in DIALLABLE } }
        .filter { it.count(Char::isDigit) in 3..15 }
        .maxByOrNull { it.length }

/** The field stays at a fixed height so the keypad never moves while typing. */
@Composable
private fun NumberField(typed: Dialled) {
    val colors = MaterialTheme.colorScheme
    val still = LocalReducedMotion.current
    val number = typed.number
    val shown = displayNumber(number)
    Row(
        Modifier.fillMaxWidth()
            .height(76.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Spacer(Modifier.width(48.dp))
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(contentAlignment = Alignment.Center) {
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
                        textStyle = textStyleFor(shown.length).copy(color = colors.onSurface, textAlign = TextAlign.Center),
                        // Nothing to move through yet, so no line blinks beside the bird.
                        cursorBrush = SolidColor(if (number.isEmpty()) Color.Transparent else colors.primary),
                    )
                }
                Waiting(number.isEmpty(), typed::fill)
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
                        Glyph.Erase,
                        "Delete digit",
                        Modifier.size(24.dp),
                        tint = colors.onSurface,
                    )
                }
        }
    }
}

/** Smaller as the number grows, so that all of it stays in sight. */
@Composable
private fun textStyleFor(length: Int): TextStyle {
    val type = MaterialTheme.typography
    val size = if (length <= 11) type.displaySmall else if (length <= 14) type.headlineMedium else if (length <= 18) type.titleLarge else type.titleMedium
    return size.copy(fontWeight = FontWeight.Medium)
}

@Composable
private fun SuggestionRow(match: Suggestion, whole: Boolean, pick: () -> Unit, call: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val shown = displayNumber(match.number)
    // The spaces move the digits along, so the marks move with them.
    val places = remember(shown, match) { DialOffsets(shown).let { at -> match.inNumber.map(at::originalToTransformed) } }
    val number = marked(shown, places, colors.primaryContainer, colors.onPrimaryContainer)
    val name = match.person?.let { marked(it.name, match.inName, colors.primaryContainer, colors.onPrimaryContainer) }
    Wide {
        ChirlRow(
            name ?: number,
            it.semantics { onClick(if (whole) "Open contact" else "Use this number", null) },
            if (name == null) AnnotatedString("Not saved") else number,
            lead = { Face(match.person, number = match.number) },
            trail = { RowCall("Call " + match.name, call) },
            lines = 1,
            click = pick,
        )
    }
}

/** Used for dialling and during a call. Holding 0 types +, and [hold] takes the keys 1 to 9. */
@Composable
internal fun DialKeys(
    height: Dp,
    hold: ((Char) -> Unit)? = null,
    press: (Char) -> Unit,
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        val rows = listOf("123", "456", "789", "*0#")
        rows.forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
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
            if (down) colors.secondaryContainer else colors.surfaceContainerLow,
            tween(if (down || LocalReducedMotion.current) 0 else 230),
            label = "key",
        )
    Column(
        Modifier.weight(1f)
            .height(height)
            .squish(touches, .94f, feel = null)
            .clip(Corners.Note)
            .drawBehind { drawRect(color) }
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
        // The keys never grow with the text, so their digits are measured by the key and not by the page.
        val type = MaterialTheme.typography
        Capped { Text(key.toString(), style = if (height >= 58.dp) type.headlineMedium else type.headlineSmall, color = colors.onSurface) }
        val letters = keyLetters(key)
        if (height >= 52.dp) {
            if (key == '1' && hold != null) Icon(Glyph.Voicemail, null, Modifier.size(14.dp), tint = colors.onSurfaceVariant)
            if (letters.isNotEmpty()) Capped { Text(letters, style = type.labelSmall, color = colors.onSurfaceVariant) }
        }
    }
}
