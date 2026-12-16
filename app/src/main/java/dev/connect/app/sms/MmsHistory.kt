package dev.connect.app.sms

import android.content.Context
import android.net.Uri
import android.provider.Telephony.Mms
import dev.connect.app.Download
import dev.connect.app.Interaction
import dev.connect.app.Media
import dev.connect.app.localTime

private class Content(val text: StringBuilder = StringBuilder(), val media: MutableList<Media> = mutableListOf())

// A saved message never changes its sender.
private val senders = java.util.concurrent.ConcurrentHashMap<Long, String>()

internal fun forgetSender(row: Long) {
    senders.remove(row)
}

private fun <T> Context.rows(
    uri: Uri,
    columns: Array<String>,
    where: String? = null,
    read: (android.database.Cursor) -> T,
): List<T> =
    contentResolver.query(uri, columns, where, null, null)?.use {
        buildList { while (it.moveToNext()) add(read(it)) }
    } ?: error("Photo messages unavailable")

/** Who each conversation is with. One query each, however many messages there are. */
internal fun recipients(context: Context): Map<Long, List<String>> {
    val addresses =
        context
            .rows(
                Uri.parse("content://mms-sms/canonical-addresses"),
                arrayOf("_id", "address"),
            ) {
                it.getString(0) to it.getString(1).orEmpty()
            }
            .toMap()
    return context
        .rows(
            Uri.parse("content://mms-sms/conversations?simple=true"),
            arrayOf("_id", "recipient_ids"),
        ) {
            it.getLong(0) to
                it.getString(1).orEmpty().split(' ').mapNotNull(addresses::get).distinct()
        }
        .toMap()
}

private fun sender(context: Context, row: Long): String? =
    senders[row]
        ?: context
            .rows(Uri.parse("content://mms/$row/addr"), arrayOf(Mms.Addr.ADDRESS), "type=137") {
                it.getString(0)
            }
            .firstOrNull()
            ?.also { senders[row] = it }

internal fun mediaLabel(media: List<Media>): String {
    val first = media.firstOrNull() ?: return "Message"
    return when {
        first.image -> if (media.size > 1) "${media.size} photos" else "Photo"
        first.type.startsWith("video/") -> "Video"
        first.type.startsWith("audio/") -> "Audio"
        first.type.contains("vcard", true) -> "Contact card"
        else -> "Attachment"
    }
}

internal fun photoMessages(context: Context): List<Interaction> {
    data class Row(
        val id: Long,
        val thread: Long,
        val date: Long,
        val box: Int,
        val type: Int,
        val read: Boolean,
        val state: Int,
        val response: Int,
        val subject: String,
        val line: Int,
        val expires: Long,
        val size: Long,
        val source: String,
    )
    val rows =
        context.rows(
            Mms.CONTENT_URI,
            arrayOf(
                Mms._ID,
                Mms.THREAD_ID,
                Mms.DATE,
                Mms.MESSAGE_BOX,
                Mms.MESSAGE_TYPE,
                Mms.READ,
                Mms.STATUS,
                Mms.RESPONSE_STATUS,
                Mms.SUBJECT,
                Mms.SUBJECT_CHARSET,
                Mms.SUBSCRIPTION_ID,
                Mms.EXPIRY,
                Mms.MESSAGE_SIZE,
                Mms.CONTENT_LOCATION,
                Mms.TRANSACTION_ID,
            ),
            "msg_box<>${Mms.MESSAGE_BOX_DRAFTS} AND m_type IN ($M_SEND,$M_NOTICE,$M_RECEIVED)",
        ) {
            val raw = it.getString(8).orEmpty()
            val subject =
                if (it.getInt(9) == 106) String(raw.toByteArray(Charsets.ISO_8859_1)) else raw
            Row(
                it.getLong(0),
                it.getLong(1),
                it.getLong(2) * 1000,
                it.getInt(3),
                it.getInt(4),
                it.getInt(5) != 0,
                it.getInt(6),
                it.getInt(7),
                subject.takeUnless { s -> s.filter(Char::isLetter).equals("nosubject", true) }
                    .orEmpty(),
                it.getInt(10),
                it.getLong(11) * 1000,
                it.getLong(12),
                it.getString(13).orEmpty() + "\n" + it.getString(14).orEmpty(),
            )
        }
    if (rows.isEmpty()) return emptyList()
    val contents = HashMap<Long, Content>()
    context.rows(
        Uri.parse("content://mms/part"),
        arrayOf(Mms.Part.MSG_ID, Mms.Part._ID, Mms.Part.CONTENT_TYPE, Mms.Part.TEXT, Mms.Part.NAME),
        "ct<>'application/smil'",
    ) {
        val content = contents.getOrPut(it.getLong(0), ::Content)
        val type = it.getString(2).orEmpty()
        if (type == "text/plain") {
            if (content.text.isNotEmpty()) content.text.append('\n')
            content.text.append(it.getString(3).orEmpty())
        } else content.media += Media(it.getLong(1), type, it.getString(4))
    }
    val threads = recipients(context)
    val now = System.currentTimeMillis()
    // While a download is being saved, both its notice and the new copy exist.
    val waiting = rows.filter { it.type == M_NOTICE }.map { it.source }.toSet()
    return rows
        .filterNot { it.type == M_RECEIVED && it.source in waiting }
        .map { row ->
            val incoming = row.box == Mms.MESSAGE_BOX_INBOX
            val members = threads[row.thread].orEmpty()
            val group = members.size > 1
            val content = contents[row.id] ?: Content()
            val caption = listOf(row.subject, content.text.toString()).filter { it.isNotBlank() }
                .joinToString("\n")
            val download =
                if (row.type != M_NOTICE) null
                else
                    when {
                        row.state == DOWNLOADING -> Download.Running
                        row.state == DOWNLOAD_REFUSED || row.expires in 1..<now -> Download.Gone
                        row.state == DOWNLOAD_FAILED -> Download.Failed
                        else -> Download.Waiting
                    }
            Interaction(
                "mms-" + row.id,
                "",
                if (download != null) "Photo message" else caption.ifBlank { mediaLabel(content.media) },
                localTime(row.date),
                // Letters in this name also keep it from being dialled or replied to.
                if (group) "Group " + members.sorted().joinToString(" ")
                else members.firstOrNull() ?: HIDDEN_SENDER,
                row.date,
                incoming = incoming,
                unread = incoming && !row.read,
                failed = row.box == Mms.MESSAGE_BOX_FAILED,
                pending = row.box == Mms.MESSAGE_BOX_OUTBOX,
                unconfirmed = row.response == UNCONFIRMED,
                line = row.line.takeIf { it >= 0 },
                thread = row.thread,
                media = content.media,
                caption = caption,
                download = download,
                size = row.size,
                members = if (group) members else emptyList(),
                sender = if (group && incoming) sender(context, row.id) else null,
            )
        }
}
