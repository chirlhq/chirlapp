package app.chirl.smart

import app.chirl.Interaction

private val NAME = Regex("""\p{Lu}[\p{L}&]*""")
private const val VOWELS = "aeiouy"

/** Endings a word may have. "BK" and "PW" are not one, so NOVABK stays as the sender wrote it. */
private val ENDINGS = setOf("nk", "rt", "st", "nt", "ng", "ck", "ll", "ss", "rd", "nd", "rk", "sh", "ch", "th")

private fun sayable(id: String): Boolean {
    if (id.none { it in VOWELS } || Regex("[^$VOWELS]{3,}").containsMatchIn(id)) return false
    val end = id.takeLast(2)
    return end.any { it in VOWELS } || end in ENDINGS
}

private fun String.spells(id: String): Boolean {
    var i = 0
    for (c in this) if (i < id.length && c == id[i]) i++
    return i == id.length
}

/** Up to three words with a capital, side by side, whose letters contain [id] in order. */
private fun nameIn(text: String, id: String): String? {
    val words = NAME.findAll(text).toList()
    return words.indices
        .flatMap { from ->
            (1..3).mapNotNull { n ->
                val part = words.subList(from, minOf(from + n, words.size)).takeIf { it.size == n } ?: return@mapNotNull null
                val near = part.zipWithNext().all { (a, b) -> b.range.first - a.range.last == 2 && text[a.range.last + 1] == ' ' }
                if (near) text.substring(part.first().range.first, part.last().range.last + 1) else null
            }
        }
        .filter { name ->
            val letters = name.lowercase().filter(Char::isLetter)
            letters.startsWith(id[0]) && letters.length <= id.length * 17 / 10 && letters.spells(id)
        }
        .minByOrNull { it.length }
}

/**
 * "Novabank" for AD-NOVABK-T, as its own texts write it. A name is used only when it spells the
 * sender ID, so a text cannot call itself something else. Without one, FRESHO becomes "Fresho" and
 * what nobody can say stays as it is.
 */
fun friendlySender(number: String, texts: List<String>): String {
    if (!isService(number)) return number
    val sender = senderName(number)
    if (sender.length < 3 || !sender.all(Char::isLetter)) return sender
    val id = sender.lowercase()
    return texts.firstNotNullOfOrNull { nameIn(it, id) }
        ?: if (sayable(id)) id.replaceFirstChar(Char::uppercase) else sender
}

/** Newer texts of one sender that are searched for its name. More would only cost time. */
private const val ENOUGH = 20

/** One name for each sender ID, whichever of its texts writes it. So a bank has the same name everywhere. */
fun senderNames(texts: List<Interaction>): Map<String, String> =
    texts
        .filter { it.incoming && fromService(it) }
        .groupBy { senderName(it.number) }
        .mapValues { (_, own) -> friendlySender(own.first().number, own.take(ENOUGH).map { it.label }) }
