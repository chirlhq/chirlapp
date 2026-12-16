package dev.connect.app.sms

import java.io.ByteArrayOutputStream
import java.nio.charset.Charset

/** Reads and writes the MMS messages Connect needs, from OMA-TS-MMS_ENC and WAP-230-WSP. */
sealed interface MmsPdu {
    /** A photo message is waiting on the carrier's server. */
    data class Notice(
        val transaction: String,
        val location: String,
        val from: String?,
        val size: Long,
        /** Seconds. Relative to now unless [absolute]. */
        val expiry: Long?,
        val absolute: Boolean,
        val subject: String?,
    ) : MmsPdu

    /** A downloaded message. [status] is null or 0x80 when it holds the real content. */
    data class Message(
        val transaction: String?,
        val messageId: String?,
        val from: String?,
        val to: List<String>,
        val date: Long?,
        val subject: String?,
        val status: Int?,
        val parts: List<MmsPart>,
    ) : MmsPdu

    /** The carrier's answer to a message Connect sent. */
    data class SendResult(val status: Int, val messageId: String?) : MmsPdu
}

class MmsPart(val type: String, val name: String?, val data: ByteArray, val charset: Int? = null) {
    val text: String
        get() = String(data, charsetOf(charset))
}

const val MMS_OK = 0x80
private const val TYPE_SEND = 0x80
private const val TYPE_SEND_RESULT = 0x81
private const val TYPE_NOTICE = 0x82
private const val TYPE_RECEIVED = 0x83
private const val TYPE_MESSAGE = 0x84
private const val UTF8 = 106

private const val CC = 0x02
private const val CONTENT_LOCATION = 0x03
private const val CONTENT_TYPE = 0x04
private const val DATE = 0x05
private const val EXPIRY = 0x08
private const val FROM = 0x09
private const val MESSAGE_ID = 0x0B
private const val MESSAGE_TYPE = 0x0C
private const val VERSION = 0x0D
private const val SIZE = 0x0E
private const val RESPONSE_STATUS = 0x12
private const val STATUS = 0x15
private const val SUBJECT = 0x16
private const val TO = 0x17
private const val TRANSACTION = 0x18
private const val RETRIEVE_STATUS = 0x19

private fun charsetOf(code: Int?): Charset =
    runCatching {
            Charset.forName(
                when (code) {
                    3 -> "US-ASCII"
                    4 -> "ISO-8859-1"
                    17 -> "Shift_JIS"
                    113 -> "GBK"
                    1000, 1015 -> "UTF-16"
                    1013 -> "UTF-16BE"
                    1014 -> "UTF-16LE"
                    2025 -> "GB2312"
                    2026 -> "Big5"
                    else -> "UTF-8"
                }
            )
        }
        .getOrDefault(Charsets.UTF_8)

private val mediaTypes =
    mapOf(
        0x02 to "text/html",
        0x03 to "text/plain",
        0x06 to "text/x-vcalendar",
        0x07 to "text/x-vcard",
        0x0C to "multipart/mixed",
        0x0F to "multipart/alternative",
        0x1D to "image/gif",
        0x1E to "image/jpeg",
        0x1F to "image/tiff",
        0x20 to "image/png",
        0x21 to "image/vnd.wap.wbmp",
        0x23 to "application/vnd.wap.multipart.mixed",
        0x26 to "application/vnd.wap.multipart.alternative",
        0x33 to "application/vnd.wap.multipart.related",
    )

/** Throws on malformed input. Every length is checked, because the bytes come from outside. */
fun parseMms(bytes: ByteArray): MmsPdu? {
    val input = Wsp(bytes)
    val fields = HashMap<Int, MutableList<ByteArray>>()
    var parts = emptyList<MmsPart>()
    while (input.more) {
        val name = input.peek()
        if (name < 0x80) {
            // An application header: text name, then text value.
            input.value()
            input.value()
            continue
        }
        input.byte()
        val value = input.value()
        if (name and 0x7F == CONTENT_TYPE) {
            val type = contentType(value)
            parts =
                if (isMultipart(type.type)) multipart(input, 0)
                else listOf(MmsPart(type.type, type.name, input.rest(), type.charset))
            break
        }
        fields.getOrPut(name and 0x7F) { mutableListOf() } += value
    }
    fun first(field: Int) = fields[field]?.first()
    fun text(field: Int) = first(field)?.let { encodedText(it) }
    fun status(field: Int) = first(field)?.let { it[0].toInt() and 0xFF }
    return when (status(MESSAGE_TYPE)) {
        TYPE_NOTICE -> {
            val expiry = first(EXPIRY)?.let { Wsp(it).inner() }
            val token = expiry?.byte()
            MmsPdu.Notice(
                transaction = requireNotNull(text(TRANSACTION)),
                location = requireNotNull(text(CONTENT_LOCATION)),
                from = first(FROM)?.let(::sender),
                size = first(SIZE)?.let(::integer) ?: 0,
                expiry = expiry?.let { integer(it.value()) },
                absolute = token == 0x80,
                subject = text(SUBJECT),
            )
        }
        TYPE_MESSAGE ->
            MmsPdu.Message(
                transaction = text(TRANSACTION),
                messageId = text(MESSAGE_ID),
                from = first(FROM)?.let(::sender),
                to = (fields[TO].orEmpty() + fields[CC].orEmpty()).map { address(encodedText(it)) },
                date = first(DATE)?.let(::integer),
                subject = text(SUBJECT),
                status = status(RETRIEVE_STATUS),
                parts = parts,
            )
        TYPE_SEND_RESULT ->
            MmsPdu.SendResult(status(RESPONSE_STATUS) ?: 0, text(MESSAGE_ID))
        else -> null
    }
}

private fun isMultipart(type: String) =
    type.startsWith("multipart/") || type.startsWith("application/vnd.wap.multipart.")

private fun address(raw: String) = raw.substringBefore("/TYPE=").trim()

private fun sender(value: ByteArray): String? {
    val input = Wsp(value).inner()
    // 0x80 is followed by an address. 0x81 means the sender is hidden.
    return if (input.byte() == 0x80) address(encodedText(input.value())).ifEmpty { null } else null
}

/** Short integer, or a length followed by a big-endian number. */
private fun integer(value: ByteArray): Long {
    val first = value[0].toInt() and 0xFF
    if (first >= 0x80) return (first and 0x7F).toLong()
    require(first in 1..8 && value.size == first + 1)
    return value.drop(1).fold(0L) { sum, b -> (sum shl 8) or (b.toLong() and 0xFF) }
}

private fun plainText(value: ByteArray): String {
    // Text may start with a quote mark that is not part of it.
    val quoted = value.isNotEmpty() && value[0].toInt() in listOf(0x7F, 0x22)
    val start = if (quoted) 1 else 0
    val end = if (value.isNotEmpty() && value.last().toInt() == 0) value.size - 1 else value.size
    return String(value, start, maxOf(0, end - start), Charsets.UTF_8)
}

private fun encodedText(value: ByteArray): String {
    val first = value[0].toInt() and 0xFF
    if (first >= 0x20) return plainText(value)
    val input = Wsp(value).inner()
    val charset = integer(input.value()).toInt()
    val raw = input.rest()
    val bytes = if (raw.firstOrNull()?.toInt() == 0x7F) raw.copyOfRange(1, raw.size) else raw
    val wide = charset in listOf(1000, 1013, 1014, 1015)
    val text = if (wide) bytes else bytes.takeWhile { it.toInt() != 0 }.toByteArray()
    return String(text, charsetOf(charset)).trimEnd('\u0000')
}

private class ContentType(val type: String, val name: String?, val charset: Int?)

private fun contentType(value: ByteArray): ContentType {
    fun media(raw: ByteArray): String {
        val first = raw[0].toInt() and 0xFF
        return if (first in 0x20..0x7F) plainText(raw).substringBefore(';').trim().lowercase()
        else mediaTypes[integer(raw).toInt()] ?: "application/octet-stream"
    }
    if ((value[0].toInt() and 0xFF) >= 0x20) return ContentType(media(value), null, null)
    val input = Wsp(value).inner()
    val type = media(input.value())
    var name: String? = null
    var charset: Int? = null
    while (input.more) {
        val key = input.value()
        if (!input.more) break
        val item = input.value()
        val first = item[0].toInt() and 0xFF
        when (key[0].toInt() and 0xFF) {
            0x81 -> if (first !in 0x20..0x7F) charset = integer(item).toInt()
            0x85, 0x86, 0x97, 0x98 -> if (first in 0x20..0x7F) name = plainText(item)
        }
    }
    return ContentType(type, name, charset)
}

private fun multipart(input: Wsp, depth: Int): List<MmsPart> {
    require(depth < 4)
    val count = input.uintvar()
    val parts = mutableListOf<MmsPart>()
    // Some servers send a wrong count, so the data decides when to stop.
    while (input.more && parts.size < maxOf(count, 1) + 50) {
        val headerSize = input.uintvar()
        val dataSize = input.uintvar()
        val headers = Wsp(input.take(headerSize))
        val data = input.take(dataSize)
        val type = contentType(headers.value())
        var name = type.name
        while (headers.more) {
            val key = headers.value()
            if (!headers.more) break
            val value = headers.value()
            if ((key[0].toInt() and 0xFF) == 0x8E && name == null) name = plainText(value)
        }
        if (isMultipart(type.type)) parts += multipart(Wsp(data), depth + 1)
        else parts += MmsPart(type.type, name, data, type.charset)
    }
    return parts
}

private class Wsp(private val bytes: ByteArray) {
    private var at = 0
    val more
        get() = at < bytes.size

    fun peek() = bytes[at].toInt() and 0xFF

    fun byte(): Int {
        require(more)
        return bytes[at++].toInt() and 0xFF
    }

    fun take(size: Int): ByteArray {
        require(size in 0..bytes.size - at)
        return bytes.copyOfRange(at, at + size).also { at += size }
    }

    fun rest() = take(bytes.size - at)

    fun uintvar(): Int {
        var result = 0L
        repeat(5) {
            val next = byte()
            result = (result shl 7) or (next and 0x7F).toLong()
            if (next < 0x80) {
                require(result <= Int.MAX_VALUE)
                return result.toInt()
            }
        }
        error("Number too long")
    }

    /** One complete encoded value, including its length prefix or final zero. */
    fun value(): ByteArray {
        val start = at
        val first = byte()
        when {
            first < 0x1F -> take(first)
            first == 0x1F -> take(uintvar())
            first < 0x80 -> while (byte() != 0) Unit
        }
        return bytes.copyOfRange(start, at)
    }

    /** The content after this value's length prefix. */
    fun inner(): Wsp {
        val first = byte()
        require(first <= 0x1F)
        return Wsp(take(if (first == 0x1F) uintvar() else first))
    }
}

private class WspWriter {
    val out = ByteArrayOutputStream()

    fun byte(value: Int) = apply { out.write(value) }

    fun bytes(value: ByteArray) = apply { out.write(value) }

    fun field(name: Int) = byte(name or 0x80)

    fun uintvar(value: Int) = apply {
        val groups = generateSequence(value) { (it ushr 7).takeIf { n -> n > 0 } }.toList()
        groups.indices.reversed().forEach {
            byte((groups[it] and 0x7F) or if (it > 0) 0x80 else 0)
        }
    }

    fun text(value: String) = apply {
        val encoded = value.toByteArray()
        require(encoded.none { it.toInt() == 0 })
        if (encoded.isNotEmpty() && encoded[0] < 0) byte(0x7F)
        bytes(encoded).byte(0)
    }

    fun lengthed(write: WspWriter.() -> Unit) = apply {
        val inner = WspWriter().apply(write).out.toByteArray()
        if (inner.size < 0x1F) byte(inner.size) else byte(0x1F).uintvar(inner.size)
        bytes(inner)
    }

    fun long(value: Long) = apply {
        val raw = value.toBigInteger().toByteArray().dropWhile { it.toInt() == 0 }.toByteArray()
        byte(raw.size).bytes(raw)
    }
}

/** [now] is in seconds. Text goes last so phones show photos first, then the caption. */
fun composeMms(transaction: String, to: List<String>, now: Long, parts: List<MmsPart>): ByteArray {
    val names = parts.indices.map { "part$it" }
    val layout =
        // A contact card has no place on a page. It travels as an attachment.
        parts.indices.filter { parts[it].type != "text/x-vcard" }
            .joinToString("", "<smil><body>", "</body></smil>") {
            val tag = if (parts[it].type.startsWith("text/")) "text" else "img"
            "<par dur=\"5000ms\"><$tag src=\"${names[it]}\"/></par>"
        }
    val all =
        listOf(Triple("smil", "application/smil", layout.toByteArray())) +
            parts.mapIndexed { i, it -> Triple(names[i], it.type, it.data) }
    return WspWriter()
        .apply {
            field(MESSAGE_TYPE).byte(TYPE_SEND)
            field(TRANSACTION).text(transaction)
            field(VERSION).byte(0x92)
            field(DATE).long(now)
            // The carrier fills in the sender's number.
            field(FROM).byte(1).byte(0x81)
            to.forEach { field(TO).text(it + if ('@' in it) "" else "/TYPE=PLMN") }
            field(CONTENT_TYPE).lengthed {
                byte(0x33 or 0x80)
                byte(0x8A).text("<smil>")
                byte(0x89).text("application/smil")
            }
            uintvar(all.size)
            all.forEach { (name, type, data) ->
                val headers =
                    WspWriter()
                        .lengthed {
                            text(type)
                            if (type.startsWith("text/")) byte(0x81).byte(UTF8 or 0x80)
                            byte(0x85).text(name)
                        }
                        .byte(0xC0)
                        .text("\"<$name>")
                        .byte(0x8E)
                        .text(name)
                        .out
                        .toByteArray()
                uintvar(headers.size).uintvar(data.size).bytes(headers).bytes(data)
            }
        }
        .out
        .toByteArray()
}

/** Tells the carrier that the photo message arrived, so it stops announcing it. */
fun composeReceived(transaction: String): ByteArray =
    WspWriter()
        .apply {
            field(MESSAGE_TYPE).byte(TYPE_RECEIVED)
            field(TRANSACTION).text(transaction)
            field(VERSION).byte(0x92)
            field(STATUS).byte(0x81)
        }
        .out
        .toByteArray()
