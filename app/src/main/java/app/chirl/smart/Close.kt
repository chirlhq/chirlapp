package app.chirl.smart

import app.chirl.Interaction
import java.time.ZoneId

/** Words that were not found, and what the nearest ones found. [word] is the one that was meant. */
data class Near(val word: String, val found: Found)

private val gap = Regex("""[^\p{L}\p{M}]+""")

/** How many letters may be wrong. Short words have too many neighbours. */
private fun slack(length: Int) = if (length < 4) 0 else if (length < 7) 1 else 2

/** Letters to add, drop, change or swap to get from one word to the other, or null when it is more than [most]. */
internal fun apart(a: String, b: String, most: Int): Int? {
    if (kotlin.math.abs(a.length - b.length) > most) return null
    var before = IntArray(0)
    var last = IntArray(b.length + 1) { it }
    for (i in 1..a.length) {
        val row = IntArray(b.length + 1)
        row[0] = i
        for (j in 1..b.length) {
            row[j] = minOf(row[j - 1] + 1, last[j] + 1, last[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
            if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) row[j] = minOf(row[j], before[j - 2] + 1)
        }
        if (row.min() > most) return null
        before = last
        last = row
    }
    return last[b.length].takeIf { it <= most }
}

/** Words that people wrote. Names come first, because they are what is searched for most. */
private fun words(all: Library): Set<String> {
    val said = LinkedHashSet<String>()
    fun add(text: String) = text.split(gap).forEach { if (it.length > 3) said += it.lowercase() }
    all.people.forEach { add(it.name) }
    all.notes.forEach { add(it.text) }
    all.reminders.forEach { add(it.text) }
    all.events.forEach { e: Interaction -> if (!e.id.startsWith("call-")) add(e.label) }
    return said
}

/** For a search that found nothing: the same with the words that were probably meant. */
fun near(text: String, all: Library, now: Long, zone: ZoneId): Near? {
    val typed = text.trim().lowercase().split(Regex("\\s+")).filter(String::isNotEmpty)
    if (typed.isEmpty() || typed.size > 6 || typed.none { slack(it.length) > 0 }) return null
    val known = words(all)
    var meant: String? = null
    val fixed =
        typed.map { word ->
            val most = slack(word.length)
            if (most == 0 || word in known) return@map word
            val best =
                known.mapNotNull { it to (apart(word, it, most) ?: return@mapNotNull null) }.minByOrNull { it.second }?.first
                    ?: return@map word
            meant = best
            best
        }
    val word = meant ?: return null
    val found = find(fixed.joinToString(" "), all, now, zone)
    return Near(word, found).takeIf { !found.empty }
}

/** The part of a long text around [word], so the reason it was found is in sight. */
fun around(text: String, word: String, before: Int = 16): String {
    val at = text.indexOf(word, ignoreCase = true)
    if (at <= before) return text
    val from = text.lastIndexOf(' ', at - before).coerceAtLeast(0)
    return "…" + text.substring(from).trimStart()
}
