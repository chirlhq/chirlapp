package dev.connect.app.data

import java.io.ByteArrayOutputStream
import java.time.LocalDate
import java.time.MonthDay
import java.util.Base64

data class Card(
    val name: String,
    val phones: List<String>,
    val emails: List<String> = emptyList(),
    val company: String = "",
    val birthday: String = "",
    val note: String = "",
    val photo: ByteArray? = null,
) {
    override fun equals(other: Any?) =
        other is Card && name == other.name && phones == other.phones && emails == other.emails &&
            company == other.company && birthday == other.birthday && note == other.note &&
            photo.contentEquals(other.photo)

    override fun hashCode() = 31 * listOf(name, phones, emails, company, birthday, note).hashCode() + photo.contentHashCode()
}

private const val PHOTO_LIMIT = 1024 * 1024

private fun escape(value: String) =
    value.replace("\\", "\\\\").replace("\r\n", "\n").replace('\r', '\n')
        .replace("\n", "\\n").replace(",", "\\,").replace(";", "\\;")

fun writeCards(cards: List<Card>): String = buildString {
    fun line(value: String) {
        var width = 0
        var i = 0
        while (i < value.length) {
            val point = value.codePointAt(i)
            val size = when {
                point < 128 -> 1
                point < 2048 -> 2
                point < 65536 -> 3
                else -> 4
            }
            if (width + size > 75) {
                append("\r\n ")
                width = 1
            }
            appendCodePoint(point)
            width += size
            i += Character.charCount(point)
        }
        append("\r\n")
    }
    for (card in cards) {
        line("BEGIN:VCARD")
        line("VERSION:3.0")
        line("N:" + escape(card.name) + ";;;;")
        line("FN:" + escape(card.name))
        card.phones.forEach { line("TEL:" + escape(it)) }
        card.emails.forEach { line("EMAIL:" + escape(it)) }
        if (card.company.isNotEmpty()) line("ORG:" + escape(card.company))
        if (card.birthday.isNotEmpty()) line("BDAY:" + escape(card.birthday))
        card.photo?.takeIf { it.size <= PHOTO_LIMIT }?.let {
            line("PHOTO;ENCODING=b:" + Base64.getEncoder().encodeToString(it))
        }
        line("END:VCARD")
    }
}

private fun components(value: String): List<String> {
    val parts = mutableListOf<String>()
    val part = StringBuilder()
    var escaped = false
    for (c in value) {
        when {
            escaped -> {
                part.append(if (c == 'n' || c == 'N') '\n' else c)
                escaped = false
            }
            c == '\\' -> escaped = true
            c == ';' -> {
                parts.add(part.toString())
                part.clear()
            }
            else -> part.append(c)
        }
    }
    parts.add(part.toString())
    return parts
}

private fun quoted(value: String, header: String): String {
    val encoding = header.split(';').firstOrNull { it.startsWith("CHARSET=") }
        ?.substringAfter('=')?.trim('"') ?: "UTF-8"
    val bytes = ByteArrayOutputStream()
    var i = 0
    while (i < value.length) {
        if (value[i] == '=') {
            require(i + 2 < value.length)
            bytes.write(value.substring(i + 1, i + 3).toInt(16))
            i += 3
        } else {
            val end = value.indexOf('=', i).let { if (it < 0) value.length else it }
            bytes.write(value.substring(i, end).toByteArray(charset(encoding)))
            i = end
        }
    }
    return String(bytes.toByteArray(), charset(encoding))
}

private fun birthday(value: String): String = runCatching {
    val date = when {
        value.matches(Regex("[0-9]{8}")) -> value.take(4) + "-" + value.substring(4, 6) + "-" + value.takeLast(2)
        value.matches(Regex("--[0-9]{4}")) -> value.take(4) + "-" + value.takeLast(2)
        else -> value
    }
    if (date.startsWith("--")) MonthDay.parse(date).toString() else LocalDate.parse(date).toString()
}.getOrDefault("")

private fun parseCard(lines: List<String>): Card? {
    var name = ""
    var fallback = ""
    val phones = mutableListOf<String>()
    val emails = mutableListOf<String>()
    var company = ""
    var date = ""
    var note = ""
    var photo: ByteArray? = null
    for (line in lines) {
        val header = line.substringBefore(':').uppercase()
        val field = header.substringBefore(';').substringAfterLast('.')
        val raw = line.substringAfter(':', "")
        if (field == "PHOTO") {
            val data = raw.substringAfter("base64,", raw)
            if (data.length <= (PHOTO_LIMIT + 2) / 3 * 4) {
                photo = runCatching { Base64.getDecoder().decode(data) }.getOrNull()?.takeIf { it.size <= PHOTO_LIMIT }
            }
            continue
        }
        val parts = components(if ("QUOTED-PRINTABLE" in header) quoted(raw, header) else raw)
        val value = parts.joinToString(";")
        when (field) {
            "FN" -> name = value
            "N" -> fallback = listOf(3, 1, 2, 0, 4).mapNotNull { parts.getOrNull(it) }
                .filter(String::isNotBlank).joinToString(" ")
            "TEL" -> value.replaceFirst(Regex("(?i)^tel:"), "").takeIf(String::isNotBlank)?.let(phones::add)
            "EMAIL" -> if (value.isNotBlank()) emails.add(value)
            "ORG" -> company = parts.first()
            "BDAY" -> date = birthday(value)
            "NOTE" -> note = value
        }
    }
    if (name.isBlank()) name = fallback
    if (name.isBlank() && phones.isEmpty()) return null
    return Card(name, phones, emails, company, date, note, photo)
}

fun readCards(text: String, limit: Int = 5000): List<Card> {
    if (limit <= 0) return emptyList()
    val cards = mutableListOf<Card>()
    val lines = mutableListOf<String>()
    val pending = StringBuilder()
    var active = false
    var qp = false
    var photo = false
    fun flush() {
        if (pending.isNotEmpty()) lines.add(pending.toString())
        pending.clear()
    }
    for (line in text.removePrefix("\uFEFF").lineSequence()) {
        when {
            line.equals("BEGIN:VCARD", true) -> {
                lines.clear()
                pending.clear()
                active = true
                qp = false
                photo = false
            }
            !active -> continue
            line.equals("END:VCARD", true) -> {
                flush()
                runCatching { parseCard(lines) }.getOrNull()?.let(cards::add)
                if (cards.size >= limit) break
                active = false
            }
            qp && pending.lastOrNull() == '=' -> {
                pending.setLength(pending.length - 1)
                pending.append(line.trimStart(' ', '\t'))
            }
            line.startsWith(' ') || line.startsWith('\t') -> pending.append(line, 1, line.length)
            photo && ':' !in line -> pending.append(line)
            else -> {
                flush()
                val header = line.substringBefore(':').uppercase()
                qp = "QUOTED-PRINTABLE" in header
                photo = header.substringBefore(';').substringAfterLast('.') == "PHOTO"
                pending.append(line)
            }
        }
    }
    return cards
}
