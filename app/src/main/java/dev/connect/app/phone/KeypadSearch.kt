package dev.connect.app.phone

import dev.connect.app.Interaction
import dev.connect.app.Person
import dev.connect.app.addressKey
import dev.connect.app.numbers
import java.text.Normalizer

private val LETTERS = listOf("", "", "ABC", "DEF", "GHI", "JKL", "MNO", "PQRS", "TUV", "WXYZ")

internal fun keyLetters(key: Char): String =
    if (key == '0') "+" else key.digitToIntOrNull()?.let { LETTERS[it] }.orEmpty()

/** The key that types [char]. Accents are ignored, so É is on 3. */
internal fun keyFor(char: Char): Char? {
    if (char in '0'..'9') return char
    val plain =
        if (char.code < 128) char.uppercaseChar()
        else Normalizer.normalize(char.toString(), Normalizer.Form.NFD).first().uppercaseChar()
    val key = LETTERS.indexOfFirst { plain in it }
    return if (key < 0) null else '0' + key
}

/**
 * Where [digits] spell part of [name], or null. A match starts at a word and may jump to the next
 * one, so 26 finds both "Anil" and "Akash Mehta".
 */
internal fun matchName(name: String, digits: String): List<Int>? {
    if (digits.isEmpty()) return null
    val keys = name.map(::keyFor)
    fun starts(i: Int) = keys[i] != null && (i == 0 || keys[i - 1] == null)
    val words = name.indices.filter(::starts)
    fun rest(from: Int, done: Int): List<Int>? {
        if (done == digits.length) return emptyList()
        val options = listOfNotNull(from.takeIf { it < keys.size && keys[it] != null }) +
            words.filter { it > from || (it == from && from < keys.size) }
        for (at in options.distinct()) {
            if (keys[at] != digits[done]) continue
            rest(at + 1, done + 1)?.let { return listOf(at) + it }
        }
        return null
    }
    return words.firstNotNullOfOrNull { start ->
        if (keys[start] != digits[0]) null else rest(start + 1, 1)?.let { listOf(start) + it }
    }
}

/** Where the typed digits appear in [number], ignoring spaces and other marks. */
internal fun matchDigits(number: String, digits: String): List<Int>? {
    if (digits.isEmpty()) return null
    val places = number.indices.filter { number[it].isDigit() }
    val plain = places.map { number[it] }.joinToString("")
    val at = plain.indexOf(digits)
    return if (at < 0) null else places.subList(at, at + digits.length)
}

internal data class Suggestion(
    val person: Person?,
    val number: String,
    val inName: List<Int> = emptyList(),
    val inNumber: List<Int> = emptyList(),
) {
    val name
        get() = person?.name ?: number
}

/** People and recent numbers for what is typed. With nothing typed, the latest calls. */
internal fun suggestions(
    typed: String,
    people: List<Person>,
    calls: List<Interaction>,
    starred: (Person) -> Boolean = { it.starred },
    limit: Int = 20,
    key: (String) -> String = ::addressKey,
): List<Suggestion> {
    val recent = calls.filter { it.number.isNotBlank() }.distinctBy { it.address.ifEmpty { it.number } }
    val byId = people.associateBy { it.id }
    if (typed.isBlank())
        return recent.take(8).map { Suggestion(byId[it.personId], it.number) }
    val digits = typed.filter(Char::isDigit)
    val whole by lazy { key(typed) }
    val order = recent.withIndex().associate { (i, call) -> call.personId.ifEmpty { call.address } to i }

    fun number(value: String): List<Int>? =
        matchDigits(value, digits)?.takeIf { digits.length > 1 || value.trimStart('+').startsWith(digits) }
            // "09876543210" and "+91 98765 43210" are the same number.
            ?: value.indices.toList().takeIf { digits.length > 6 && key(value) == whole }

    val found = ArrayList<Pair<Int, Suggestion>>()
    for (person in people) {
        val spelled = if (typed.all { it in '0'..'9' }) matchName(person.name, digits) else null
        val hits = person.numbers.mapNotNull { n -> number(n)?.let { n to it } }
        if (spelled != null && hits.isEmpty())
            found += (if (spelled.first() == 0) 0 else 1) to
                Suggestion(person, person.numbers.firstOrNull() ?: continue, spelled)
        hits.forEach { (n, at) ->
            val rank = if (spelled?.first() == 0) 0 else if (spelled != null) 1 else if (at.first() <= 1) 2 else 3
            found += rank to Suggestion(person, n, spelled.orEmpty(), at)
        }
    }
    recent.filter { it.personId.isEmpty() }.forEach { call ->
        number(call.number)?.let { found += (if (it.first() <= 1) 2 else 3) to Suggestion(null, call.number, inNumber = it) }
    }
    return found
        .sortedWith(
            compareBy<Pair<Int, Suggestion>> { it.first }
                .thenBy { (_, s) -> if (s.person?.let(starred) == true) 0 else 1 }
                .thenBy { (_, s) -> order[s.person?.id ?: key(s.number)] ?: Int.MAX_VALUE }
                .thenBy { (_, s) -> s.name.lowercase() }
        )
        .map { it.second }
        .take(limit)
}
