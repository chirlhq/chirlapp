package app.chirl

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import app.chirl.look.*
import app.chirl.model.mergePlan
import app.chirl.phone.displayNumber

private const val SHOWN = 5

/** Shows everyone in a merge, who stays and what is lost. Nothing changes before the last tap. */
@Composable
internal fun MergeSheet(
    people: List<Person>,
    model: ConnectModel,
    /** Asks for write access when a device contact changes. */
    changing: (() -> Unit) -> Unit,
    close: () -> Unit,
    done: (Person) -> Unit,
) {
    val plan = remember(people) { mergePlan(people) }
    val two = people.size == 2
    val all = if (two) "both" else "all of them"
    ChirlSheet(
        if (two) "Merge these two?" else "Merge these ${people.size}?",
        close,
        if (plan.byAndroid) "Android shows them as one contact and picks the name." else "Chirl keeps one, with the numbers of $all.",
    ) {
        Column {
            (listOf(plan.keep) + plan.others).take(SHOWN).forEach { person ->
                ChirlRow(
                    AnnotatedString(person.title()),
                    detail = AnnotatedString(person.holds()),
                    lead = { Face(person, 48.dp) },
                    trail = if (person.id == plan.keep.id && !plan.byAndroid) ({ Keeps() }) else null,
                )
            }
            if (people.size > SHOWN) Footnote("And ${people.size - SHOWN} more")
        }
        val quiet = MaterialTheme.typography.bodyMedium
        Text("Notes and reminders of $all stay.", style = quiet, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (plan.lost.isNotEmpty())
            Text(
                plan.lost.map { (person, parts) ->
                    val what = if (parts.size == 1) parts.single() else parts.dropLast(1).joinToString(", ") + " and " + parts.last()
                    "The $what of ${person.title()} ${if (parts.size == 1) "is" else "are"} not kept."
                }.joinToString(" ") + if (plan.keep.lookupUri != null) " Add it in Contacts first if you need it." else "",
                style = quiet,
                // Stronger than the line above, because this cannot come back.
                color = MaterialTheme.colorScheme.onSurface,
            )
        Joined(
            listOf(
                Part("Cancel", tap = close),
                Part("Merge", Glyph.Merge) {
                    val work = { model.merge(plan.keep, plan.others, done) }
                    close()
                    if (people.any { it.lookupUri != null }) changing(work) else work()
                },
            ),
            main = 1,
            height = 56.dp,
        )
    }
}

@Composable
private fun Person.title() = if (nameless) displayNumber(phone) else name

/** "415 555 0123 and priya@example.com". */
@Composable
private fun Person.holds(): String {
    val first = displayNumber(phone).takeUnless { nameless }
    val more = if (otherNumbers.size > 1) "${otherNumbers.size} more numbers" else otherNumbers.firstOrNull()?.let { displayNumber(it) }
    val parts = listOfNotNull(first, more, email.ifBlank { null })
    return when (parts.size) {
        0 -> "Only a number"
        1 -> parts.single()
        else -> parts.dropLast(1).joinToString(", ") + " and " + parts.last()
    }
}

@Composable
private fun Keeps() =
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Glyph.Check, null, Modifier.size(20.dp), MaterialTheme.colorScheme.primary)
        Text("Keeps", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
    }
