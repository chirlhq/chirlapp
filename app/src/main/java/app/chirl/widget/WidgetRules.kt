package app.chirl.widget

import app.chirl.Person
import app.chirl.numbers
import app.chirl.reminders.Reminder

internal fun canCall(
    people: List<Person>,
    id: String,
    number: String,
    matches: (String, String) -> Boolean,
): Boolean {
    if (id.isBlank() || number.isBlank()) return false
    // A shared number no longer identifies just the person shown on the widget.
    val owner = people.singleOrNull { person -> person.numbers.any { matches(it, number) } }
    return owner?.id == id
}

/** Under a face there is room for a name only when the face itself stays large enough to know. */
internal fun namesFit(height: Int, fontScale: Float): Boolean = height - 28 - 6 - 18 * fontScale >= 40

/** On a narrow widget the words need the room of the face. */
internal fun faceFits(width: Int): Boolean = width >= 250

internal fun nextReminder(items: List<Reminder>) =
    items.filter { it.pending }.minByOrNull { it.dueAt }
