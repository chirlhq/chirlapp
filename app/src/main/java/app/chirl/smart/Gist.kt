package app.chirl.smart

import java.time.Instant
import java.time.LocalDate
import java.time.Month
import java.time.MonthDay
import java.time.ZoneId
import java.time.ZonedDateTime

data class Line(val mine: Boolean, val text: String, val time: Long)

data class Plan(val text: String, val at: Long?, val source: Int)

data class Gist(val sentences: List<String>, val plans: List<Plan>, val questions: List<String>)

private val weekdays = "monday tuesday wednesday thursday friday saturday sunday".split(" ")
private val months = "january february march april may june july august september october november december".split(" ")
private val hours = "zero one two three four five six seven eight nine ten eleven twelve".split(" ")
private val dayWord = Regex("""\b(today|tomorrow|kal|aaj|mon(?:day)?|tue(?:s(?:day)?)?|wed(?:nesday)?|thu(?:rs(?:day)?)?|fri(?:day)?|sat(?:urday)?|sun(?:day)?)\b""")
private val calendar = Regex("""(?<![₹$£€.+/-])\b(\d{1,2}) (\w{3,9})\b(?: (\d{4})\b)?""")
private val delay = Regex("""\bin (\d{1,8}) (minutes?|mins?|hours?|hrs?|days?)\b""")
private val past = Regex("""\b(yesterday|last night|last week|ago|last (?:mon|tue|wed|thu|fri|sat|sun)\w*)\b""")
private val clock = Regex(
    """(?<![\w.:₹$£€+/-])(?:(at|half past) )?(midnight|noon|\d{1,2}|""" +
        hours.drop(1).joinToString("|") + """)(?::([0-5]\d))?(?: (?:o'clock)| ?(am|pm|baje))?\b(?![.:]\d|[-/]| (?:rs|inr|rupees|dollars)\b)""",
)
private val spaces = Regex("""\s+""")

/** A named day pins the clock to that day. A bare clock can roll over to tomorrow. */
fun whenSaid(text: String, sent: Long, zone: ZoneId): Long? {
    val s = text.calm()
    if (past.containsMatchIn(s)) return null
    val now = Instant.ofEpochMilli(sent).atZone(zone)
    delay.find(s)?.let {
        val (count, unit) = it.destructured
        val n = count.toLong()
        if (n == 0L) return null
        return when (unit.first()) {
            'm' -> now.plusMinutes(n)
            'h' -> now.plusHours(n)
            else -> now.plusDays(n)
        }.toInstant().toEpochMilli()
    }

    val day = dayWord.find(s)?.value
    val time = readClock(s, day)
    val date = calendar.findAll(s).firstOrNull { monthNumber(it.groupValues[2]) > 0 }
    val today = now.toLocalDate()
    if (date != null) {
        val (number, month, year) = date.destructured
        val m = monthNumber(month)
        val d = number.toInt()
        if (d !in 1..31 || d > Month.of(m).maxLength()) return null
        val md = MonthDay.of(m, d)
        val years = year.toIntOrNull()?.let { it..it } ?: (today.year..today.year + 8)
        for (y in years) {
            if (md.isValidYear(y)) moment(md.atYear(y), time, now)?.let { return it }
        }
        return null
    }
    return when (day) {
        "today", "aaj" -> moment(today, time, now)
        "tomorrow", "kal" -> moment(today.plusDays(1), time, now)
        null -> if (time == null) null else moment(today, time, now) ?: moment(today.plusDays(1), time, now)
        else -> {
            val index = weekdays.indexOfFirst { it.startsWith(day) }
            val next = today.plusDays((index + 8 - today.dayOfWeek.value) % 7L)
            moment(next, time, now) ?: moment(next.plusWeeks(1), time, now)
        }
    }
}

private fun String.calm() = spaces.replace(lowercase().trim(), " ")

/** True when [text] says a time of day, and not only which day. */
internal fun namesTime(text: String): Boolean {
    val s = text.calm()
    delay.find(s)?.let { return !it.groupValues[2].startsWith("day") }
    return readClock(s, dayWord.find(s)?.value) != null
}

// "Sat" and "sun" are also plain words, so a short name counts only where a day would stand.
private val fullDay = Regex(
    """\b(?:today|tomorrow|kal|aaj|(?:mon|tues|wednes|thurs|fri|satur|sun)day)\b""" +
        """|(?<=\b(?:on|this|next|by|till|until|coming) )(?:mon|tues?|wed|thu(?:rs)?|fri|sat|sun)\b""" +
        """|\b(?:mon|tues?|wed|thu(?:rs)?|fri|sat|sun)\b(?= (?:at |\d))""",
    RegexOption.IGNORE_CASE,
)
private val anyDate = Regex(calendar.pattern, RegexOption.IGNORE_CASE)
private val anyDelay = Regex(delay.pattern, RegexOption.IGNORE_CASE)

/** Where [text] names a day or a moment, in the order of the text. A clock alone is not a day. */
internal fun daysSaid(text: String): List<IntRange> =
    (fullDay.findAll(text).map { it.range } +
            anyDate.findAll(text).filter { monthNumber(it.groupValues[2].lowercase()) > 0 }.map { it.range } +
            anyDelay.findAll(text).map { it.range })
        .sortedBy { it.first }
        .toList()

private fun monthNumber(name: String) =
    months.indexOfFirst { it == name || it.take(3) == name } + 1

private data class ClockTime(val hour: Int, val minute: Int, val ambiguous: Boolean = false)

private fun readClock(s: String, day: String?): ClockTime? {
    for (match in clock.findAll(s)) {
        val (prefix, word, minutes, suffix) = match.destructured
        if (word == "midnight") return ClockTime(0, 0)
        if (word == "noon") return ClockTime(12, 0)
        val h = word.toIntOrNull() ?: hours.indexOf(word)
        if (h !in 0..23) continue
        val minute = if (prefix == "half past") 30 else minutes.toIntOrNull() ?: 0
        if (suffix == "am" || suffix == "pm") {
            if (h in 1..12) return ClockTime(h % 12 + if (suffix == "pm") 12 else 0, minute)
            continue
        }
        val start = match.range.first
        val afterDay = day != null && s.regionMatches(start - day.length - 1, "$day ", 0, day.length + 1)
        if (prefix.isEmpty() && minutes.isEmpty() && suffix.isEmpty() && !afterDay &&
            !match.value.endsWith("o'clock") && match.value.length != s.length
        ) continue
        if (minutes.isNotEmpty() && word.startsWith('0')) return ClockTime(h, minute)
        return ClockTime(if (h in 1..7) h + 12 else h, minute, h in 8..11)
    }
    return null
}

/** When clocks go back, the second occurrence may still be ahead. */
private fun moment(date: LocalDate, time: ClockTime?, now: ZonedDateTime): Long? {
    val t = time ?: ClockTime(9, 0)
    for (hour in t.hour..(if (t.ambiguous) t.hour + 12 else t.hour) step 12) {
        val first = date.atTime(hour, t.minute).atZone(now.zone)
        if (first.isAfter(now)) return first.toInstant().toEpochMilli()
        val second = first.withLaterOffsetAtOverlap()
        if (second.isAfter(now)) return second.toInstant().toEpochMilli()
    }
    return null
}

private val words = Regex("""[a-z0-9]+""")
private val stop = ("a an the to of on in for and or but is are was were be it this that i me my we our you your " +
    "he she they with at from will can do have has please hai hain ka ki ke ko se aur mein main tum").split(" ").toSet()
private val action = Regex("""\b(?:meet|bring|call|send|pay|reach|pick up|come|milte|bhejna|lana)\b""")
private val verb = Regex(
    """\b(?:go|going|leave|leaving|arrive|arrives|start|starts|finish|join|see|visit|book|buy|get|take|""" +
        """submit|review|discuss|remind|return|collect|drop|work|talk|check|deliver|travel|have|is|are|""" +
        """meeting|coming|bring|aana|jana|aunga|aaunga|karna|karo|chalo|milna|hai)\b""",
)
private val cancel = Regex("""\b(?:cancel(?:led|ed)?|can['’]t make it|nahi ho payega)\b""")
private val greeting = Regex("""(?:hi+|hey+|hello|namaste|good (?:morning|evening|night|afternoon)|how are you)[ !?.,]*""")
private val link = Regex("""https?://|www\.|\b[a-z0-9-]{1,63}\.(?:com|org|net|in|io|co)\b""")
private val number = Regex("""(?:\d[ -]?){9}|\b(?:account|acct?|a/c|card)\b.{0,30}\d{4}""")
private val boundary = Regex("""(?<=[.!?])\s+|[\r\n]+""")

/** Bound the work of the code finder even for a pasted document. */
private fun unsafe(text: String, lower: String): Boolean {
    if (link.containsMatchIn(lower) || number.containsMatchIn(lower)) return true
    for (start in text.indices step 512) {
        if (findCode(text.substring(start, minOf(start + 768, text.length))) != null) return true
    }
    return false
}

private fun excerpt(text: String): String {
    if (text.length <= 140) return text
    val end = (139 downTo 1).firstOrNull { text[it].isWhitespace() } ?: return ""
    return text.take(end).trimEnd() + "…"
}

private data class Quote(val text: String, val terms: Set<String>, val plan: Boolean)

/** Count each word once per sentence so repetition alone cannot win. */
private fun highlights(quotes: List<Quote>, limit: Int): List<String> {
    if (limit <= 0) return emptyList()
    val counts = mutableMapOf<String, Int>()
    for (q in quotes) for (term in q.terms) counts[term] = (counts[term] ?: 0) + 1
    val buckets = mutableMapOf<Int, MutableList<Int>>()
    var top = 0
    for ((i, q) in quotes.withIndex()) {
        val position = if (i == 0 || i == quotes.lastIndex) 1 else 0
        val score = q.terms.sumOf { counts.getValue(it) } + position + if (q.plan) 5 else 0
        buckets.getOrPut(score) { mutableListOf() }.add(i)
        top = maxOf(top, score)
    }
    val selected = BooleanArray(quotes.size)
    var left = minOf(limit, quotes.size)
    for (score in top downTo 0) {
        if (left == 0) break
        for (i in buckets[score] ?: continue) {
            selected[i] = true
            if (--left == 0) break
        }
    }
    return quotes.filterIndexed { i, _ -> selected[i] }.map { it.text }
}

/** A request can be a plan and a question at once. With a time it is a plan, and without one it waits for a reply. */
fun Gist.saidOnce(): Gist {
    val dated = plans.filter { it.at != null }.map { it.text }.toSet()
    val waiting = questions.filter { it !in dated }
    return copy(plans = plans.filter { it.text !in waiting }, questions = waiting)
}

/** Read backwards so a reply or cancellation applies only to earlier lines. */
fun gist(lines: List<Line>, zone: ZoneId, limit: Int = 3): Gist? {
    val quotes = linkedMapOf<String, Quote>()
    val plans = linkedMapOf<String, Plan>()
    val questions = linkedMapOf<String, String>()
    var replied = false
    var cancelled: Long? = null
    var count = 0
    for (i in lines.indices.reversed()) {
        val line = lines[i]
        if (line.mine) replied = true
        if (unsafe(line.text, line.text.lowercase())) continue
        for (part in boundary.split(line.text).asReversed()) {
            val raw = part.trim()
            val key = spaces.replace(raw.lowercase(), " ")
            if (greeting.matches(key)) continue
            val tokens = words.findAll(key).map { it.value }.toList()
            if (tokens.isEmpty()) continue
            count += tokens.size
            val cancellation = cancel.containsMatchIn(key)
            if (cancellation) cancelled = minOf(cancelled ?: line.time, line.time)
            val text = excerpt(raw)
            if (text.isEmpty()) continue
            val id = key
            if (!replied && raw.endsWith('?')) {
                questions.remove(id)
                questions[id] = text
            }
            val at = whenSaid(key, line.time, zone)
            val plan = action.containsMatchIn(key) || (at != null && verb.containsMatchIn(key))
            if (plan) {
                if (cancellation || cancelled != null && (at == null || at > cancelled)) continue
                plans.remove(id)
                plans[id] = Plan(text, at, i)
            }
            quotes.remove(id)
            quotes[id] = Quote(text, tokens.filterNot { it in stop }.toSet(), plan)
        }
    }
    if (plans.isEmpty() && (lines.size < 3 || count < 12 || quotes.isEmpty())) return null
    return Gist(
        highlights(quotes.values.toList().asReversed(), limit),
        plans.values.toList().asReversed(),
        questions.values.toList().asReversed(),
    )
}
