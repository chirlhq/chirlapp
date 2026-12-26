package app.chirl.model

import app.chirl.Person
import app.chirl.addressKey
import app.chirl.numbers

/** The people of a file, before anything is saved. */
internal data class Incoming(val fresh: List<Person>, val known: List<Pair<Person, String>>)

/** Sorts the people of a file into new ones and ones that need no saving. Each of those says why. */
internal fun incoming(file: List<Person>, contacts: List<Person>, key: (String) -> String = ::addressKey): Incoming {
    val saved = contacts.flatMap { it.numbers }.map(key).toSet()
    val listed = HashSet<String>()
    val fresh = ArrayList<Person>()
    val known = ArrayList<Pair<Person, String>>()
    for (person in file) {
        val numbers = person.numbers.map(key).filter(String::isNotEmpty)
        when {
            numbers.any(saved::contains) -> known += person to "Same number"
            // A file can also list the same person twice.
            numbers.any(listed::contains) -> known += person to "Twice in this file"
            else -> {
                fresh += person
                listed += numbers
            }
        }
    }
    return Incoming(fresh, known)
}

/** The numbers of one card, each once. A phone often writes the same one with and without its country. */
internal fun cardNumbers(phones: List<String>, key: (String) -> String = ::addressKey): List<String> =
    phones.map(String::trim).filter { it.any(Char::isDigit) }.distinctBy { key(it).ifEmpty { it } }
