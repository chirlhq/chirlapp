package dev.connect.app.model

import dev.connect.app.Person
import java.text.Normalizer

private val accents = Regex("\\p{InCombiningDiacriticalMarks}+")

private class Filed(val person: Person, val sort: String) {
    val letter = sort.firstOrNull(Char::isLetterOrDigit)?.takeIf(Char::isLetter)
    val title = letter?.toString()?.uppercase() ?: "Numbers"
    /** A to Z, then letters of other scripts, then contacts saved under a number. */
    val rank =
        when (letter) {
            null -> 2
            in 'a'..'z' -> 0
            else -> 1
        }
}

/** Contacts under their first letter. Accents and leading signs don't count: "É" is under E. */
fun List<Person>.byLetter(): List<Pair<String, List<Person>>> =
    map {
            val plain = Normalizer.normalize(it.name, Normalizer.Form.NFD).replace(accents, "")
            Filed(it, plain.lowercase().dropWhile { c -> !c.isLetterOrDigit() })
        }
        .sortedWith(compareBy({ it.rank }, { it.sort }))
        .groupBy({ it.title }, { it.person })
        .toList()
