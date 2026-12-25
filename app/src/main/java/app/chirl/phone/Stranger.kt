package app.chirl.phone

import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.chirl.look.*
import app.chirl.smart.writtenTitle
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

/** What stands at the end of the card. */
internal enum class Scene { Door, Lit, Parcel, Letter, Back, Warn }

/** Everything the ringing screen says about a caller who is not saved, or whose number may be faked. */
internal data class Say(
    /** Beside the number: where it is from and what happened before. */
    val about: String?,
    val words: String,
    val under: String?,
    val scene: Scene,
    /** Asking makes sense, because nothing says yet who it is. */
    val ask: Boolean = false,
    /** Their answer waits behind the lock. */
    val locked: Boolean = false,
) {
    val warn
        get() = scene == Scene.Warn
}

private const val RECENT = 24 * 60 * 60 * 1000L

/** Says a moment the way a sentence needs it. */
internal class Clock(private val now: Long, private val zone: ZoneId) {
    private fun time(at: Long) = Instant.ofEpochMilli(at).atZone(zone)

    private fun days(at: Long) = ChronoUnit.DAYS.between(time(at).toLocalDate(), time(now).toLocalDate())

    fun clock(at: Long): String = time(at).format(DateTimeFormatter.ofPattern("HH:mm"))

    fun date(at: Long): String =
        when (days(at)) {
            0L -> "today"
            1L -> "yesterday"
            in 2L..6L -> time(at).format(DateTimeFormatter.ofPattern("EEEE"))
            else -> time(at).format(DateTimeFormatter.ofPattern("d MMM yyyy"))
        }

    /** "at 12:32", or "yesterday, 21:10". */
    fun spot(at: Long): String = if (days(at) == 0L) "at " + clock(at) else date(at) + ", " + clock(at)

    fun recent(at: Long) = now - at in 0..RECENT
}

/** Why they call, when the last day says so: "Trying again, missed at 12:32". */
internal fun lately(story: Story, clock: Clock): String? {
    val talk = story.talk?.takeIf { clock.recent(it.at) } ?: return null
    return when (talk.end) {
        End.Missed -> "Trying again, " + if (story.missed > 1) "missed ${story.missed} times" else "missed " + clock.spot(talk.at)
        End.Tried -> "Calling you back"
        End.Other -> null
    }
}

/** What the call history knows, after the country. Nothing is claimed while it could not be read. */
private fun before(story: Story, clock: Clock): String? {
    val talk = story.talk
    return when {
        talk == null -> if (!story.known) null else if (story.text == null) "Never called or texted you" else "Never called you"
        clock.recent(talk.at) && talk.end == End.Tried -> "You called them " + clock.spot(talk.at)
        else -> lately(story, clock) ?: (talk.words + ", " + if (talk.end == End.Other) clock.date(talk.at) else clock.spot(talk.at))
    }
}

/**
 * The likely reason first. Fixed rules only, so it never says more than the phone knows. On a
 * locked phone nothing private shows: no history, and no words from a text.
 */
internal fun say(
    /** They hide their number. */
    hidden: Boolean,
    faked: Boolean,
    unlocked: Boolean,
    origin: String?,
    /** Null while it is being read. */
    story: Story?,
    ask: Ask?,
    clock: Clock,
): Say {
    fun about(vararg more: String?) = (listOf(origin) + more).filterNotNull().joinToString(". ").ifEmpty { null }?.let { "$it." }
    val seen = story?.takeIf { unlocked }
    val text = seen?.text
    val scam = seen?.scam?.let { "It sent you a text ${clock.date(it)} that looks like a scam." }
    if (faked) return Say("Your network couldn’t confirm this number.", "Careful, it may be a fake", scam, Scene.Warn)
    if (hidden) return Say(null, "Who’s this?", "They hide their number.", Scene.Door)
    if (ask?.reply != null)
        return if (unlocked) Say("You asked who it is. They just wrote back:", "“${ask.reply}”", "Still ringing.", Scene.Lit)
        else Say("You asked who it is.", "They wrote back", "Unlock to read it.", Scene.Lit, locked = true)
    val past = if (unlocked) seen?.let { before(it, clock) } else "Unlock to see more"
    if (ask != null)
        return Say(
            about(past), "Who’s this?",
            when (ask.sent) {
                Sent.No, Sent.Going -> "Sending your question."
                Sent.Yes -> "You asked them. Still ringing."
                Sent.Unsure -> "Your question may not have gone. See Messages."
                Sent.Failed -> "Couldn’t send your question."
            },
            Scene.Door, ask = ask.sent == Sent.Failed,
        )
    val found = seen?.found
    // Someone you already talked to needs no guess from a text.
    if (found != null && scam == null && seen.talk?.end != End.Other) {
        val quote = found.quote?.let { ", “$it”" }.orEmpty()
        return Say(
            about(if (seen.talk == null && seen.known) "First time they call" else past),
            writtenTitle(found),
            (if (found.from != null) "This number is in their text from " else "This number is in it, from ") +
                clock.clock(found.text.at) + " " + clock.date(found.text.at) + quote + ".",
            if (found.driver) Scene.Parcel else Scene.Letter,
        )
    }
    val said =
        scam?.replace("It sent", "They sent")
            ?: text?.let { (if (it.mine) "You texted " else "Texted ") + clock.spot(it.at) + if (it.body == HIDDEN) ", a code." else ": “${it.body}”" }
    val back = seen?.talk?.let { it.end == End.Tried && clock.recent(it.at) } == true
    return Say(about(past), if (back) "Calling you back" else "Who’s this?", said, if (back) Scene.Back else Scene.Door, ask = !back)
}

/** The card itself. [ask] is null when a text cannot be sent. */
@Composable
internal fun StrangerCard(number: String, say: Say, modifier: Modifier, ask: (() -> Unit)?, unlock: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val door = say.scene == Scene.Door || say.scene == Scene.Lit
    SayCard(
        number, say.about, say.words, modifier,
        under = say.under,
        warn = say.warn,
        short = say.scene == Scene.Door,
        most = if (say.scene == Scene.Door) 236.dp else if (door) 196.dp else 150.dp,
        picture = { size ->
            when (say.scene) {
                Scene.Door, Scene.Lit -> Doorway(say.scene == Scene.Lit, Modifier.size(size))
                Scene.Parcel -> BigGlyph(Glyph.Box, colors.primary, Modifier.size(size))
                Scene.Letter -> BigGlyph(Glyph.Message, colors.primary, Modifier.size(size))
                Scene.Back -> BigGlyph(Glyph.Phone, colors.primary, Modifier.size(size))
                Scene.Warn -> BigGlyph(Glyph.Warn, colors.onErrorContainer, Modifier.size(size))
            }
        },
    ) {
        if (say.ask && ask != null) BigButton("Ask them", Modifier.padding(top = 16.dp), icon = Glyph.Message, tap = ask)
        if (say.locked) BigButton("Unlock", Modifier.padding(top = 16.dp), icon = Glyph.Lock, tap = unlock)
    }
}
